#![allow(dead_code)]

use chrono::{DateTime, Duration, NaiveDate, Utc};
use everything_domain::local_day_bkk;
use everything_server::app;
use everything_server::state::AppState;
use serde_json::Value;
use std::net::SocketAddr;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

pub type TestResult<T = ()> = Result<T, Box<dyn std::error::Error>>;

pub struct RawResponse {
    pub status: u16,
    pub headers: Vec<(String, String)>,
    pub body: Vec<u8>,
}

impl RawResponse {
    pub fn header(&self, name: &str) -> Option<&str> {
        let wanted = name.to_ascii_lowercase();
        self.headers
            .iter()
            .find(|(key, _)| *key == wanted)
            .map(|(_, value)| value.as_str())
    }

    pub fn text(&self) -> TestResult<String> {
        Ok(String::from_utf8(self.body.clone())?)
    }

    pub fn json(&self) -> TestResult<Value> {
        Ok(serde_json::from_slice(&self.body)?)
    }
}

pub async fn spawn(state: AppState) -> TestResult<SocketAddr> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    let router = app::build_router(state);
    tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });
    Ok(addr)
}

pub async fn send(
    addr: SocketAddr,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: &[u8],
    content_type: Option<&str>,
) -> TestResult<RawResponse> {
    let stream = TcpStream::connect(addr).await?;
    let mut head = format!(
        "{method} {path} HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\nContent-Length: {}\r\n",
        body.len()
    );
    if let Some(tok) = token {
        head.push_str(&format!("Authorization: Bearer {tok}\r\n"));
    }
    if let Some(ct) = content_type {
        head.push_str(&format!("Content-Type: {ct}\r\n"));
    }
    head.push_str("\r\n");
    let mut request = head.into_bytes();
    request.extend_from_slice(body);
    let (mut reader, mut writer) = stream.into_split();
    let write_fut = async move {
        // Large rejected bodies (for example >1 MiB photo uploads) may make the
        // server reply and close early; the response bytes still arrive. Keep
        // the write half alive until the response has been read so the server
        // never sees a half-closed request before it replies.
        let result = writer.write_all(&request).await;
        (writer, result)
    };
    let read_fut = async {
        let mut raw = Vec::new();
        loop {
            let mut chunk = [0u8; 4096];
            match reader.read(&mut chunk).await {
                Ok(0) => break,
                Ok(n) => raw.extend_from_slice(&chunk[..n]),
                Err(_) if !raw.is_empty() => break,
                Err(err) => return Err(Box::<dyn std::error::Error>::from(err)),
            }
        }
        Ok::<Vec<u8>, Box<dyn std::error::Error>>(raw)
    };
    let ((writer, _), raw) = tokio::join!(write_fut, read_fut);
    drop(writer);
    let raw = raw?;
    let split = raw
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .ok_or("invalid HTTP response without header terminator")?;
    let head_text = std::str::from_utf8(&raw[..split])?;
    let mut lines = head_text.split("\r\n");
    let status_line = lines.next().ok_or("missing HTTP status line")?;
    let status: u16 = status_line
        .split_whitespace()
        .nth(1)
        .ok_or("missing HTTP status code")?
        .parse()?;
    let mut headers = Vec::new();
    for line in lines {
        if let Some((name, value)) = line.split_once(':') {
            headers.push((name.trim().to_ascii_lowercase(), value.trim().to_string()));
        }
    }
    Ok(RawResponse {
        status,
        headers,
        body: raw[split + 4..].to_vec(),
    })
}

pub async fn send_json(
    addr: SocketAddr,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Option<Value>,
) -> TestResult<RawResponse> {
    let payload = body.map(|v| v.to_string()).unwrap_or_default();
    let content_type = (!payload.is_empty()).then_some("application/json");
    send(addr, method, path, token, payload.as_bytes(), content_type).await
}

pub fn today_bkk() -> TestResult<NaiveDate> {
    let raw = local_day_bkk(&Utc::now().to_rfc3339())?;
    Ok(NaiveDate::parse_from_str(&raw, "%Y-%m-%d")?)
}

pub fn shift_day(date: NaiveDate, days: i64) -> TestResult<NaiveDate> {
    date.checked_add_signed(Duration::days(days))
        .ok_or_else(|| "date overflow".into())
}

pub fn iso_at(date: NaiveDate, hhmmss: &str) -> String {
    format!("{date}T{hhmmss}+07:00")
}

pub fn epoch_ms(iso: &str) -> TestResult<i64> {
    Ok(DateTime::parse_from_rfc3339(iso)?.timestamp_millis())
}

pub async fn seed_contact(addr: SocketAddr, token: &str, id: &str, name: &str) -> TestResult {
    let response = send_json(
        addr,
        "PUT",
        &format!("/v1/contacts/{id}"),
        Some(token),
        Some(serde_json::json!({ "name": name })),
    )
    .await?;
    assert_eq!(
        response.status, 200,
        "seed contact failed: {:?}",
        response.body
    );
    Ok(())
}
