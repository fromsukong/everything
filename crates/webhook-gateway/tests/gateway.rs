use base64::Engine as _;
use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use everything_webhook_gateway::app::{GatewayState, build_router};
use everything_webhook_gateway::config::{ConfigError, GatewayConfig};
use everything_webhook_gateway::dedupe::{DedupeStore, GoogleSeqOutcome};
use everything_webhook_gateway::forward::ForwardTarget;
use everything_webhook_gateway::verify::{
    VerifyError, verify_github, verify_google_channel, verify_line, verify_meta,
    verify_meta_challenge,
};
use hmac::{Hmac, Mac};
use sha2::Sha256;
use std::collections::{HashMap, HashSet};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

type HmacSha256 = Hmac<Sha256>;
type TestResult = Result<(), Box<dyn std::error::Error>>;

const TEST_TOKEN: &str = "test-internal-bearer-token-0123456789";

fn hmac_bytes(secret: &str, body: &[u8]) -> Result<Vec<u8>, Box<dyn std::error::Error>> {
    let mut mac = HmacSha256::new_from_slice(secret.as_bytes())?;
    mac.update(body);
    Ok(mac.finalize().into_bytes().to_vec())
}

fn sha256_header(secret: &str, body: &[u8]) -> Result<String, Box<dyn std::error::Error>> {
    Ok(format!("sha256={}", hex::encode(hmac_bytes(secret, body)?)))
}

fn line_sig_header(secret: &str, body: &[u8]) -> Result<String, Box<dyn std::error::Error>> {
    Ok(BASE64_STANDARD.encode(hmac_bytes(secret, body)?))
}

fn base_env() -> HashMap<String, String> {
    let mut map = HashMap::new();
    map.insert("GATEWAY_INTERNAL_TOKEN".to_string(), TEST_TOKEN.to_string());
    map.insert(
        "GITHUB_WEBHOOK_SECRET".to_string(),
        "gh-test-secret".to_string(),
    );
    map.insert(
        "LINE_CHANNEL_SECRET".to_string(),
        "line-test-secret".to_string(),
    );
    map.insert(
        "META_APP_SECRET".to_string(),
        "meta-test-secret".to_string(),
    );
    map.insert(
        "META_VERIFY_TOKEN".to_string(),
        "meta-verify-secret".to_string(),
    );
    map.insert(
        "GOOGLE_CHANNEL_TOKEN".to_string(),
        "goog-test-token".to_string(),
    );
    map.insert(
        "GOOGLE_CHANNEL_IDS".to_string(),
        "chan-alpha, chan-beta".to_string(),
    );
    map
}

fn config_from_map(map: &HashMap<String, String>) -> Result<GatewayConfig, ConfigError> {
    GatewayConfig::from_lookup(|k| map.get(k).cloned())
}

async fn send_raw_http(
    addr: std::net::SocketAddr,
    req: &str,
) -> Result<(u16, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    stream.write_all(req.as_bytes()).await?;
    stream.flush().await?;
    let mut buf = Vec::new();
    stream.read_to_end(&mut buf).await?;
    let text = String::from_utf8(buf)?;
    let first_line = text.lines().next().ok_or("missing status line")?;
    let code: u16 = first_line
        .split_ascii_whitespace()
        .nth(1)
        .ok_or("missing status code")?
        .parse()?;
    let body = text
        .split_once("\r\n\r\n")
        .map(|(_, b)| b.to_string())
        .unwrap_or_default();
    Ok((code, body))
}

async fn read_full_http_request(stream: &mut TcpStream) -> std::io::Result<String> {
    let mut buf = Vec::new();
    let mut tmp = [0u8; 1024];
    loop {
        let n = stream.read(&mut tmp).await?;
        if n == 0 {
            break;
        }
        buf.extend_from_slice(tmp.get(..n).unwrap_or(&[]));
        let text = String::from_utf8_lossy(&buf);
        if let Some((head, body)) = text.split_once("\r\n\r\n") {
            let content_len = head
                .lines()
                .find_map(|line| {
                    let (k, v) = line.split_once(':')?;
                    if k.eq_ignore_ascii_case("content-length") {
                        v.trim().parse::<usize>().ok()
                    } else {
                        None
                    }
                })
                .unwrap_or(0);
            if body.len() >= content_len {
                break;
            }
        }
    }
    Ok(String::from_utf8_lossy(&buf).to_string())
}

#[test]
fn config_requires_internal_token_and_provider() -> TestResult {
    let mut env = base_env();
    env.remove("GATEWAY_INTERNAL_TOKEN");
    assert_eq!(
        config_from_map(&env).err(),
        Some(ConfigError::InvalidInternalToken)
    );

    env.insert(
        "GATEWAY_INTERNAL_TOKEN".to_string(),
        "too-short".to_string(),
    );
    assert_eq!(
        config_from_map(&env).err(),
        Some(ConfigError::InvalidInternalToken)
    );

    let mut no_providers = HashMap::new();
    no_providers.insert("GATEWAY_INTERNAL_TOKEN".to_string(), TEST_TOKEN.to_string());
    assert_eq!(
        config_from_map(&no_providers).err(),
        Some(ConfigError::NoProviderConfigured)
    );

    let cfg = config_from_map(&base_env())?;
    let dbg = format!("{cfg:?}");
    assert!(!dbg.contains(TEST_TOKEN));
    assert!(!dbg.contains("gh-test-secret"));
    assert!(ForwardTarget::parse("https://example.com").is_err());
    assert_eq!(
        ForwardTarget::parse("http://127.0.0.1:8788/")?.request_path("github")?,
        "/v1/hooks/github"
    );
    assert_eq!(
        ForwardTarget::parse("http://[::1]:8788/sub/")?.request_path("meta")?,
        "/sub/v1/hooks/meta"
    );
    Ok(())
}

#[test]
fn github_and_meta_hex_hmac_verification() -> TestResult {
    let body = br#"{"action":"ping","n":1}"#;
    let sig = sha256_header("gh-test-secret", body)?;
    assert_eq!(verify_github("gh-test-secret", body, Some(&sig)), Ok(()));
    assert_eq!(verify_meta("gh-test-secret", body, Some(&sig)), Ok(()));

    let sha1_sig = format!("sha1={}", "a".repeat(40));
    assert_eq!(
        verify_github("gh-test-secret", body, Some(&sha1_sig)),
        Err(VerifyError::MalformedSignature)
    );
    assert_eq!(
        verify_github("gh-test-secret", body, None),
        Err(VerifyError::MissingHeader)
    );
    assert_eq!(
        verify_github("gh-test-secret", body, Some("sha256=zzzz")),
        Err(VerifyError::MalformedSignature)
    );
    let wrong = sha256_header("other-secret", body)?;
    assert_eq!(
        verify_meta("gh-test-secret", body, Some(&wrong)),
        Err(VerifyError::InvalidSignature)
    );
    Ok(())
}

#[test]
fn meta_challenge_requires_subscribe_token_and_digits() {
    assert_eq!(
        verify_meta_challenge(
            "verify-tok",
            Some("subscribe"),
            Some("verify-tok"),
            Some("123456789")
        ),
        Ok("123456789")
    );
    assert_eq!(
        verify_meta_challenge(
            "verify-tok",
            Some("unsubscribe"),
            Some("verify-tok"),
            Some("12345")
        ),
        Err(VerifyError::InvalidMode)
    );
    assert_eq!(
        verify_meta_challenge(
            "verify-tok",
            Some("subscribe"),
            Some("wrong-tok"),
            Some("12345")
        ),
        Err(VerifyError::InvalidSignature)
    );
    assert_eq!(
        verify_meta_challenge(
            "verify-tok",
            Some("subscribe"),
            Some("verify-tok"),
            Some("123abc")
        ),
        Err(VerifyError::InvalidChallenge)
    );
    assert_eq!(
        verify_meta_challenge(
            "verify-tok",
            Some("subscribe"),
            Some("verify-tok"),
            Some("")
        ),
        Err(VerifyError::InvalidChallenge)
    );
    let too_long = "9".repeat(129);
    assert_eq!(
        verify_meta_challenge(
            "verify-tok",
            Some("subscribe"),
            Some("verify-tok"),
            Some(&too_long)
        ),
        Err(VerifyError::InvalidChallenge)
    );
}

#[test]
fn line_base64_hmac_verification() -> TestResult {
    let body = br#"{"events":[]}"#;
    let sig = line_sig_header("line-test-secret", body)?;
    assert_eq!(verify_line("line-test-secret", body, Some(&sig)), Ok(()));
    assert_eq!(
        verify_line("line-test-secret", body, Some("not-base64!!!")),
        Err(VerifyError::MalformedSignature)
    );
    let wrong = line_sig_header("wrong-secret", body)?;
    assert_eq!(
        verify_line("line-test-secret", body, Some(&wrong)),
        Err(VerifyError::InvalidSignature)
    );
    Ok(())
}

#[test]
fn google_channel_and_monotonic_dedupe() -> TestResult {
    let allowed: HashSet<String> = ["chan-alpha".to_string()].into_iter().collect();
    assert_eq!(
        verify_google_channel(
            "goog-tok",
            &allowed,
            Some("chan-alpha"),
            Some("goog-tok"),
            Some("7")
        ),
        Ok(7)
    );
    assert_eq!(
        verify_google_channel(
            "goog-tok",
            &allowed,
            Some("chan-evil"),
            Some("goog-tok"),
            Some("7")
        ),
        Err(VerifyError::ChannelNotAllowed)
    );
    assert_eq!(
        verify_google_channel(
            "goog-tok",
            &allowed,
            Some("chan-alpha"),
            Some("bad"),
            Some("7")
        ),
        Err(VerifyError::InvalidSignature)
    );
    assert_eq!(
        verify_google_channel(
            "goog-tok",
            &allowed,
            Some("chan-alpha"),
            Some("goog-tok"),
            Some("0")
        ),
        Err(VerifyError::InvalidMessageNumber)
    );
    assert_eq!(
        verify_google_channel(
            "goog-tok",
            &allowed,
            Some("chan-alpha"),
            Some("goog-tok"),
            Some("-1")
        ),
        Err(VerifyError::InvalidMessageNumber)
    );
    assert_eq!(
        verify_google_channel(
            "goog-tok",
            &HashSet::new(),
            Some("chan-alpha"),
            Some("goog-tok"),
            Some("1")
        ),
        Err(VerifyError::ChannelNotAllowed)
    );

    let store = DedupeStore::open_in_memory()?;
    assert!(store.record_delivery("github", "d-1", 100)?);
    assert!(!store.record_delivery("github", "d-1", 101)?);
    assert_eq!(store.cleanup_expired(105)?, 1);
    assert!(store.record_delivery("github", "d-1", 110)?);

    assert_eq!(
        store.record_google_message("chan-alpha", 5, "chan-alpha:5", 200)?,
        GoogleSeqOutcome::Accepted {
            previous_msg_num: None
        }
    );
    assert_eq!(
        store.record_google_message("chan-alpha", 5, "chan-alpha:5", 201)?,
        GoogleSeqOutcome::Stale
    );
    assert_eq!(
        store.record_google_message("chan-alpha", 3, "chan-alpha:3", 202)?,
        GoogleSeqOutcome::Stale
    );
    assert_eq!(
        store.record_google_message("chan-alpha", 6, "chan-alpha:6", 203)?,
        GoogleSeqOutcome::Accepted {
            previous_msg_num: Some(5)
        }
    );
    store.release_google_message("chan-alpha", 6, Some(5), "chan-alpha:6")?;
    assert_eq!(
        store.record_google_message("chan-alpha", 6, "chan-alpha:6", 204)?,
        GoogleSeqOutcome::Accepted {
            previous_msg_num: Some(5)
        }
    );
    Ok(())
}

#[tokio::test]
async fn router_enforces_404_meta_challenge_line_verify_and_forward() -> TestResult {
    let upstream = TcpListener::bind("127.0.0.1:0").await?;
    let upstream_addr = upstream.local_addr()?;
    let upstream_task = tokio::spawn(async move {
        let mut received = String::new();
        if let Ok((mut sock, _)) = upstream.accept().await {
            received = read_full_http_request(&mut sock).await.unwrap_or_default();
            let _ = sock
                .write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 11\r\nConnection: close\r\n\r\n{\"ok\":true}")
                .await;
        }
        received
    });

    let mut env = base_env();
    env.insert(
        "GATEWAY_FORWARD_URL".to_string(),
        format!("http://{upstream_addr}"),
    );
    let cfg = config_from_map(&env)?;
    let router = build_router(GatewayState::new(cfg, DedupeStore::open_in_memory()?));

    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let gw_addr = listener.local_addr()?;
    let server = tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });

    let (code, _) = send_raw_http(
        gw_addr,
        "GET /v1/tasks HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n",
    )
    .await?;
    assert_eq!(code, 404);
    let (code, _) = send_raw_http(
        gw_addr,
        "POST /mcp HTTP/1.1\r\nHost: x\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
    )
    .await?;
    assert_eq!(code, 404);
    let (code, _) = send_raw_http(
        gw_addr,
        "GET /health HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n",
    )
    .await?;
    assert_eq!(code, 200);

    let (code, body) = send_raw_http(
        gw_addr,
        "GET /hooks/meta?hub.mode=subscribe&hub.verify_token=meta-verify-secret&hub.challenge=4242 HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n",
    )
    .await?;
    assert_eq!(code, 200);
    assert_eq!(body, "4242");

    let verify_body = r#"{"events":[]}"#;
    let verify_sig = line_sig_header("line-test-secret", verify_body.as_bytes())?;
    let verify_req = format!(
        "POST /hooks/line HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nX-Line-Signature: {verify_sig}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{verify_body}",
        verify_body.len()
    );
    let (code, _) = send_raw_http(gw_addr, &verify_req).await?;
    assert_eq!(code, 200);

    let gh_body = r#"{"action":"opened"}"#;
    let gh_sig = sha256_header("gh-test-secret", gh_body.as_bytes())?;
    let gh_req = format!(
        "POST /hooks/github HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\nX-Hub-Signature-256: {gh_sig}\r\nX-GitHub-Delivery: deliv-1\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{gh_body}",
        gh_body.len()
    );
    let (code, _) = send_raw_http(gw_addr, &gh_req).await?;
    assert_eq!(code, 200);
    let (code, replay_body) = send_raw_http(gw_addr, &gh_req).await?;
    assert_eq!(code, 200);
    assert!(replay_body.contains("duplicate"));

    let captured = upstream_task.await?;
    assert!(captured.starts_with("POST /v1/hooks/github HTTP/1.1\r\n"));
    assert!(captured.contains(&format!("Authorization: Bearer {TEST_TOKEN}")));
    assert!(captured.contains("\"deliveryId\":\"deliv-1\""));
    server.abort();
    Ok(())
}
