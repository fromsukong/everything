use everything_client::{ClientConfig, EverythingClient};
use serde_json::json;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::thread;

fn spawn_mock(
    responses: Vec<(&'static str, &'static str, &'static str, String)>,
) -> Result<(String, thread::JoinHandle<()>), Box<dyn std::error::Error>> {
    let listener = TcpListener::bind("127.0.0.1:0")?;
    let addr = listener.local_addr()?.to_string();
    let handle = thread::spawn(move || {
        for (method, path, status, body) in responses {
            if let Ok((mut stream, _)) = listener.accept() {
                let mut buf = [0u8; 4096];
                let n = stream.read(&mut buf).unwrap_or(0);
                let req = String::from_utf8_lossy(&buf[..n]);
                let first_line = req.lines().next().unwrap_or("");
                assert!(
                    first_line.starts_with(&format!("{method} {path} ")),
                    "expected {method} {path}, got {first_line}"
                );
                let resp = format!(
                    "HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                    body.len()
                );
                let _ = stream.write_all(resp.as_bytes());
            }
        }
    });
    Ok((format!("http://{addr}"), handle))
}

#[test]
fn profile_client_calls_expected_routes() -> Result<(), Box<dyn std::error::Error>> {
    let set_json = json!({
        "birthDate": "2000-03-15",
        "periods": {
            "age": 26,
            "year": { "start": "2026-03-15", "end": "2027-03-14" },
            "current": { "number": 4, "start": "2026-12-15", "end": "2027-03-14" },
            "upcoming": [
                { "age": 26, "number": 4, "start": "2026-12-15", "end": "2027-03-14" }
            ]
        }
    })
    .to_string();
    let empty_json = json!({ "birthDate": null, "periods": null }).to_string();

    let (base_url, handle) = spawn_mock(vec![
        ("GET", "/v1/profile", "200 OK", empty_json.clone()),
        ("PUT", "/v1/profile", "200 OK", set_json),
        ("PUT", "/v1/profile", "200 OK", empty_json),
    ])?;

    let client = EverythingClient::new(ClientConfig {
        base_url,
        token: "test-token-for-loopback-mock-only-01".to_string(),
    });
    let initial = client.get_profile()?;
    assert_eq!(initial.birth_date, None);
    assert_eq!(initial.periods, None);

    let updated = client.set_birth_date(Some("2000-03-15"))?;
    assert_eq!(updated.birth_date.as_deref(), Some("2000-03-15"));
    assert_eq!(updated.periods.map(|p| p.age), Some(26));

    let cleared = client.set_birth_date(None)?;
    assert_eq!(cleared.birth_date, None);

    handle.join().map_err(|_| "mock thread panicked")?;
    Ok(())
}
