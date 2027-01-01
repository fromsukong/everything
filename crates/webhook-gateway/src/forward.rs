pub use crate::target::ForwardTarget;
use serde::Serialize;
use serde_json::Value;
use std::fmt;
use std::time::Duration;
use thiserror::Error;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;

const DEFAULT_TIMEOUT: Duration = Duration::from_secs(5);
const MAX_RETRIES: usize = 3;
const BACKOFF_MS: [u64; MAX_RETRIES] = [100, 250, 500];
const MAX_STATUS_LINE_BYTES: usize = 4096;

#[derive(Debug, Clone, Error, PartialEq, Eq)]
pub enum ForwardError {
    #[error("forward URL must start with http://")]
    UnsupportedScheme,
    #[error("forward URL contains disallowed characters")]
    DisallowedChars,
    #[error("forward URL host or port is invalid")]
    InvalidTarget,
    #[error("invalid provider name")]
    InvalidProvider,
    #[error("failed to serialize envelope")]
    Serialize,
    #[error("connect failed")]
    Connect,
    #[error("request timed out")]
    Timeout,
    #[error("transport io error")]
    Io,
    #[error("invalid upstream HTTP response")]
    InvalidResponse,
    #[error("upstream returned 5xx status {0}")]
    UpstreamServerError(u16),
    #[error("upstream rejected request with status {0}")]
    UpstreamRejected(u16),
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ForwardEnvelope {
    pub provider: String,
    pub delivery_id: String,
    pub received_at: String,
    pub body_sha256: String,
    pub body: Value,
}

#[derive(Clone)]
pub struct Forwarder {
    target: ForwardTarget,
    internal_token: String,
    timeout: Duration,
}

impl fmt::Debug for Forwarder {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Forwarder")
            .field("target", &self.target)
            .field("internal_token", &"[redacted]")
            .field("timeout", &self.timeout)
            .finish()
    }
}

impl Forwarder {
    pub fn new(target: ForwardTarget, internal_token: String) -> Self {
        Self {
            target,
            internal_token,
            timeout: DEFAULT_TIMEOUT,
        }
    }

    pub async fn forward(&self, envelope: &ForwardEnvelope) -> Result<(), ForwardError> {
        let path = self.target.request_path(&envelope.provider)?;
        let payload = serde_json::to_vec(envelope).map_err(|_| ForwardError::Serialize)?;
        let head = format!(
            "POST {path} HTTP/1.1\r\nHost: {}\r\nAuthorization: Bearer {}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
            self.target.host_header,
            self.internal_token,
            payload.len()
        );

        let mut last_err = ForwardError::Connect;
        for attempt in 0..=MAX_RETRIES {
            match self.send_once(head.as_bytes(), &payload).await {
                Ok(code) if (200..300).contains(&code) => {
                    eprintln!(
                        "forwarded webhook provider={} delivery_id={}",
                        envelope.provider, envelope.delivery_id
                    );
                    return Ok(());
                }
                Ok(code) if (500..600).contains(&code) => {
                    last_err = ForwardError::UpstreamServerError(code);
                }
                Ok(code) => return Err(ForwardError::UpstreamRejected(code)),
                Err(err) => last_err = err,
            }
            if attempt < MAX_RETRIES {
                let delay_ms = BACKOFF_MS.get(attempt).copied().unwrap_or(500);
                tokio::time::sleep(Duration::from_millis(delay_ms)).await;
            }
        }
        eprintln!(
            "forward failed provider={} delivery_id={} err={last_err}",
            envelope.provider, envelope.delivery_id
        );
        Err(last_err)
    }

    async fn send_once(&self, head: &[u8], body: &[u8]) -> Result<u16, ForwardError> {
        let mut stream = tokio::time::timeout(
            self.timeout,
            TcpStream::connect((self.target.host.as_str(), self.target.port)),
        )
        .await
        .map_err(|_| ForwardError::Timeout)?
        .map_err(|_| ForwardError::Connect)?;

        tokio::time::timeout(self.timeout, async {
            stream.write_all(head).await.map_err(|_| ForwardError::Io)?;
            stream.write_all(body).await.map_err(|_| ForwardError::Io)?;
            stream.flush().await.map_err(|_| ForwardError::Io)?;
            let line = read_status_line(&mut stream).await?;
            parse_status_code(&line)
        })
        .await
        .map_err(|_| ForwardError::Timeout)?
    }
}

async fn read_status_line(stream: &mut TcpStream) -> Result<String, ForwardError> {
    let mut buf = [0u8; MAX_STATUS_LINE_BYTES];
    let mut filled = 0usize;
    while filled < buf.len() {
        let Some(slice) = buf.get_mut(filled..) else {
            break;
        };
        let n = stream.read(slice).await.map_err(|_| ForwardError::Io)?;
        if n == 0 {
            break;
        }
        filled += n;
        if let Some(window) = buf.get(..filled)
            && let Some(pos) = window.iter().position(|&b| b == b'\n')
        {
            let line_bytes = window.get(..pos).unwrap_or(window);
            let trimmed = line_bytes.strip_suffix(b"\r").unwrap_or(line_bytes);
            return std::str::from_utf8(trimmed)
                .map(ToOwned::to_owned)
                .map_err(|_| ForwardError::InvalidResponse);
        }
    }
    Err(ForwardError::InvalidResponse)
}

fn parse_status_code(line: &str) -> Result<u16, ForwardError> {
    let mut parts = line.split_ascii_whitespace();
    let version = parts.next().ok_or(ForwardError::InvalidResponse)?;
    if !version.starts_with("HTTP/1.") {
        return Err(ForwardError::InvalidResponse);
    }
    let code_str = parts.next().ok_or(ForwardError::InvalidResponse)?;
    if code_str.len() != 3 || !code_str.bytes().all(|b| b.is_ascii_digit()) {
        return Err(ForwardError::InvalidResponse);
    }
    code_str
        .parse::<u16>()
        .map_err(|_| ForwardError::InvalidResponse)
}
