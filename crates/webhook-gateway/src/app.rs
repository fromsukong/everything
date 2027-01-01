use crate::config::GatewayConfig;
use crate::dedupe::DedupeStore;
use crate::forward::Forwarder;
use crate::handlers;
use axum::Router;
use axum::extract::DefaultBodyLimit;
use axum::routing::{get, post};
use std::sync::Arc;

const GOOGLE_MAX_BYTES: usize = 64 * 1024;
const GITHUB_MAX_BYTES: usize = 1024 * 1024;
const LINE_MAX_BYTES: usize = 256 * 1024;
const META_MAX_BYTES: usize = 256 * 1024;

#[derive(Debug, Clone)]
pub struct GatewayState {
    pub config: Arc<GatewayConfig>,
    pub dedupe: DedupeStore,
    pub forwarder: Forwarder,
}

impl GatewayState {
    pub fn new(config: GatewayConfig, dedupe: DedupeStore) -> Self {
        let forwarder =
            Forwarder::new(config.forward_target.clone(), config.internal_token.clone());
        Self {
            config: Arc::new(config),
            dedupe,
            forwarder,
        }
    }
}

pub fn build_router(state: GatewayState) -> Router {
    Router::new()
        .route("/health", get(handlers::health))
        .route(
            "/hooks/google-calendar",
            post(handlers::google_calendar).layer(DefaultBodyLimit::max(GOOGLE_MAX_BYTES)),
        )
        .route(
            "/hooks/github",
            post(handlers::github).layer(DefaultBodyLimit::max(GITHUB_MAX_BYTES)),
        )
        .route(
            "/hooks/line",
            post(handlers::line).layer(DefaultBodyLimit::max(LINE_MAX_BYTES)),
        )
        .route(
            "/hooks/meta",
            get(handlers::meta_verify)
                .post(handlers::meta_event)
                .layer(DefaultBodyLimit::max(META_MAX_BYTES)),
        )
        .fallback(handlers::not_found)
        .with_state(state)
}
