use crate::features::{calendar, health, ingest, mcp, para, tasks, today, webhooks};
use crate::middleware::auth::require_auth;
use crate::state::AppState;
use axum::Router;
use axum::extract::DefaultBodyLimit;
use axum::http::header::{AUTHORIZATION, CONTENT_TYPE};
use axum::http::{HeaderValue, Method};
use axum::middleware::from_fn_with_state;
use tower_http::cors::{AllowOrigin, CorsLayer};

const MAX_BODY_BYTES: usize = 1_048_576;

pub fn build_router(state: AppState) -> Router {
    let auth = from_fn_with_state(state.clone(), require_auth);
    let cors = build_cors(&state.allowed_origins);

    let v1 = Router::new()
        .merge(para::routes::router())
        .merge(calendar::routes::router())
        .merge(tasks::routes::router())
        .merge(health::routes::v1_router())
        .merge(today::routes::router())
        .merge(ingest::routes::router())
        .merge(webhooks::routes::router())
        .route_layer(auth.clone());

    let mcp_router = mcp::routes::router().route_layer(auth);

    Router::new()
        .merge(health::routes::router())
        .nest("/v1", v1)
        .merge(mcp_router)
        .layer(DefaultBodyLimit::max(MAX_BODY_BYTES))
        .layer(cors)
        .with_state(state)
}

fn build_cors(origins: &[String]) -> CorsLayer {
    let parsed: Vec<HeaderValue> = origins
        .iter()
        .filter_map(|origin| origin.trim().parse::<HeaderValue>().ok())
        .collect();
    if parsed.is_empty() {
        return CorsLayer::new();
    }
    CorsLayer::new()
        .allow_origin(AllowOrigin::list(parsed))
        .allow_methods([Method::GET, Method::POST, Method::PATCH, Method::OPTIONS])
        .allow_headers([AUTHORIZATION, CONTENT_TYPE])
}
