use everything_server::features::money::{bitkub::BitkubTicker, prices::PriceBook};
use everything_server::middleware::tokens;
use everything_server::{app, db, state::AppState};
use std::path::PathBuf;
use std::sync::Arc;

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let db_path = resolve_db_path()?;
    let args: Vec<String> = std::env::args().collect();
    match args.get(1).map(String::as_str) {
        Some(cmd @ ("issue-token" | "list-tokens" | "revoke-token" | "grant-scope")) => {
            return tokens::run_cli(&db_path, cmd, &args[2..]);
        }
        Some("seed") => return db::seed::run_seed_cli(&db_path),
        _ => {}
    }
    let bind_raw =
        std::env::var("EVERYTHING_BIND").unwrap_or_else(|_| "127.0.0.1:8788".to_string());
    let bind_addr = app::parse_loopback_bind(&bind_raw)?;
    let origins =
        AppState::parse_allowed_origins(env_non_empty("EVERYTHING_ALLOWED_ORIGINS").as_deref());
    let root_id = env_non_empty("PARA_DRIVE_ROOT_ID");
    let (writer, reader) = db::open_pool(&db_path)?;
    let prices = PriceBook::new(Arc::new(BitkubTicker::new()));
    let state = AppState::with_pool(writer, reader, origins, root_id).with_price_book(prices);
    let _ = everything_server::features::money::ledger_service::backfill_unparsed(&state).await?;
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
