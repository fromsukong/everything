use chrono::Utc;
use everything_webhook_gateway::app::{GatewayState, build_router};
use everything_webhook_gateway::config::GatewayConfig;
use everything_webhook_gateway::dedupe::DedupeStore;
use std::time::Duration;

const CLEANUP_INTERVAL: Duration = Duration::from_secs(3600);
const DEDUPE_TTL_SECS: i64 = 7 * 24 * 3600;

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let config = GatewayConfig::from_env()?;
    let bind_addr = config.bind_addr;
    let dedupe = DedupeStore::open(&config.dedupe_db)?;
    let cleanup_store = dedupe.clone();
    let cleanup_task = tokio::spawn(async move {
        let mut interval = tokio::time::interval(CLEANUP_INTERVAL);
        loop {
            interval.tick().await;
            let cutoff = Utc::now().timestamp() - DEDUPE_TTL_SECS;
            let _ = cleanup_store.cleanup_expired(cutoff);
        }
    });

    let router = build_router(GatewayState::new(config, dedupe));
    let listener = tokio::net::TcpListener::bind(bind_addr).await?;
    eprintln!("webhook-gateway listening on http://{bind_addr}");
    let serve_res = axum::serve(listener, router)
        .with_graceful_shutdown(shutdown_signal())
        .await;
    cleanup_task.abort();
    serve_res?;
    Ok(())
}

async fn shutdown_signal() {
    let ctrl_c = async {
        if let Err(err) = tokio::signal::ctrl_c().await {
            eprintln!("ctrl-c handler error: {err}");
        }
    };
    #[cfg(unix)]
    let terminate = async {
        match tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate()) {
            Ok(mut sig) => {
                sig.recv().await;
            }
            Err(err) => {
                eprintln!("sigterm handler error: {err}");
                std::future::pending::<()>().await;
            }
        }
    };
    #[cfg(not(unix))]
    let terminate = std::future::pending::<()>();
    tokio::select! {
        () = ctrl_c => {},
        () = terminate => {},
    }
}
