use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::{app, db, state::AppState};
use std::net::SocketAddr;
use std::path::{Path, PathBuf};

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let db_path = resolve_db_path()?;
    let args: Vec<String> = std::env::args().collect();
    match args.get(1).map(String::as_str) {
        Some("issue-token") => return run_issue_token(&db_path, &args[2..]),
        Some("seed") => return db::seed::run_seed_cli(&db_path),
        _ => {}
    }
    let bind_addr: SocketAddr = std::env::var("EVERYTHING_BIND")
        .unwrap_or_else(|_| "127.0.0.1:8788".to_string())
        .parse()?;
    let origins =
        AppState::parse_allowed_origins(env_non_empty("EVERYTHING_ALLOWED_ORIGINS").as_deref());
    let root_id = env_non_empty("PARA_DRIVE_ROOT_ID");
    let (writer, reader) = db::open_pool(&db_path)?;
    let state = AppState::with_pool(writer, reader, origins, root_id);
    let listener = tokio::net::TcpListener::bind(bind_addr).await?;
    eprintln!("everything-server listening on http://{bind_addr}");
    axum::serve(listener, app::build_router(state.clone()))
        .with_graceful_shutdown(shutdown_signal())
        .await?;
    if let Err(err) = state.checkpoint_wal() {
        eprintln!("wal checkpoint failed: {}", err.public_message());
    }
    Ok(())
}

fn env_non_empty(key: &str) -> Option<String> {
    std::env::var(key)
        .ok()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
}

fn resolve_db_path() -> Result<PathBuf, Box<dyn std::error::Error>> {
    let raw = env_non_empty("EVERYTHING_DB_PATH")
        .unwrap_or_else(|| "/var/lib/everything/everything.db".to_string());
    let path = PathBuf::from(raw);
    let allow_rel = std::env::var("EVERYTHING_ALLOW_RELATIVE_DB").as_deref() == Ok("1");
    if path.is_relative() && !allow_rel {
        return Err(
            "EVERYTHING_DB_PATH must be absolute (or EVERYTHING_ALLOW_RELATIVE_DB=1)".into(),
        );
    }
    Ok(path)
}

fn run_issue_token(db_path: &Path, args: &[String]) -> Result<(), Box<dyn std::error::Error>> {
    let [label, scopes_raw, rest @ ..] = args else {
        return Err("usage: everything-server issue-token <label> <scopes> [device_id]".into());
    };
    let scopes = parse_scopes_csv(scopes_raw).map_err(|err| err.public_message())?;
    let conn = db::open_sqlite(db_path)?;
    let dev = rest.first().map(String::as_str);
    let (id, raw) =
        issue_token(&conn, label, &scopes, dev, None).map_err(|e| e.public_message())?;
    db::checkpoint_wal(&conn)?;
    println!("{{\"id\":\"{id}\",\"token\":\"{raw}\"}}");
    Ok(())
}

async fn shutdown_signal() {
    #[cfg(unix)]
    let term = async {
        if let Ok(mut s) = tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate())
        {
            s.recv().await;
        }
    };
    #[cfg(not(unix))]
    let term = std::future::pending::<()>();
    tokio::select! { _ = tokio::signal::ctrl_c() => {}, () = term => {} }
}
