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
fn career_client_calls_expected_routes() -> Result<(), Box<dyn std::error::Error>> {
    let role_json = json!({
        "role": {
            "id": "r1",
            "company": "Cedar Works",
            "title": "Engineer",
            "startDate": "2024-01-01",
            "endDate": null,
            "notes": null,
            "months": 12,
            "pay": []
        }
    })
    .to_string();
    let pay_json = json!({
        "pay": {
            "id": "p1",
            "effectiveDate": "2024-01-01",
            "monthlySatang": 4_500_000,
            "bonusSatang": null,
            "note": null
        }
    })
    .to_string();
    let view_json = json!({
        "roles": [{
            "id": "r1",
            "company": "Cedar Works",
            "title": "Engineer",
            "startDate": "2024-01-01",
            "endDate": null,
            "notes": null,
            "months": 12,
            "pay": [{
                "id": "p1",
                "effectiveDate": "2024-01-01",
                "monthlySatang": 4_500_000,
                "bonusSatang": null,
                "note": null
            }]
        }],
        "summary": {
            "currentMonthlySatang": 4_500_000,
            "firstMonthlySatang": 4_500_000,
            "changePercent": 0,
            "totalMonths": 12
        }
    })
    .to_string();

    let (base_url, handle) = spawn_mock(vec![
        ("PUT", "/v1/career/roles/r1", "201 Created", role_json),
        ("PUT", "/v1/career/roles/r1/pay/p1", "201 Created", pay_json),
        ("GET", "/v1/career", "200 OK", view_json),
        (
            "DELETE",
            "/v1/career/roles/r1/pay/p1",
            "204 No Content",
            String::new(),
        ),
        (
            "DELETE",
            "/v1/career/roles/r1",
            "204 No Content",
            String::new(),
        ),
    ])?;

    let client = EverythingClient::new(ClientConfig {
        base_url,
        token: "test-token-for-loopback-mock-only-01".to_string(),
    });
    let role = client.put_career_role(
        "r1",
        &json!({
            "company": "Cedar Works",
            "title": "Engineer",
            "startDate": "2024-01-01"
        }),
    )?;
    assert_eq!(role.id, "r1");
    let pay = client.put_career_pay(
        "r1",
        "p1",
        &json!({
            "effectiveDate": "2024-01-01",
            "monthlySatang": 4_500_000
        }),
    )?;
    assert_eq!(pay.monthly_satang, 4_500_000);
    let view = client.get_career()?;
    assert_eq!(view.summary.total_months, 12);
    client.delete_career_pay("r1", "p1")?;
    client.delete_career_role("r1")?;

    handle.join().map_err(|_| "mock thread panicked")?;
    Ok(())
}
