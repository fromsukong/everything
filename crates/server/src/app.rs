use crate::features::{
    activity, blocks, calendar, career, contacts, goals, habits, health, mcp, money, para, profile,
    tasks, timeline, today,
};
use crate::middleware::auth::require_auth;
use crate::state::AppState;
use axum::http::header::{AUTHORIZATION, CONTENT_TYPE};
use axum::http::{HeaderValue, Method};
use axum::middleware::from_fn_with_state;
use axum::{Router, extract::DefaultBodyLimit};
use std::net::SocketAddr;
use tower_http::cors::{AllowOrigin, CorsLayer};

const MAX_BODY_BYTES: usize = 1_048_576;

pub fn parse_loopback_bind(raw: &str) -> Result<SocketAddr, String> {
    let addr: SocketAddr = raw
        .trim()
        .parse()
        .map_err(|e| format!("invalid EVERYTHING_BIND address '{raw}': {e}"))?;
    if !addr.ip().is_loopback() {
        return Err(format!(
            "refusing to bind non-loopback address {addr}; EVERYTHING_BIND must be loopback"
        ));
    }
    Ok(addr)
}

pub fn build_router(state: AppState) -> Router {
    let auth = from_fn_with_state(state.clone(), require_auth);
    let cors = build_cors(&state.allowed_origins);

    let v1 = Router::new()
        .merge(activity::routes::router())
        .merge(blocks::routes::router())
        .merge(contacts::routes::router())
        .merge(para::routes::router())
        .merge(calendar::routes::router())
        .merge(career::routes::router())
        .merge(tasks::routes::router())
        .merge(timeline::routes::router())
        .merge(goals::routes::router())
        .merge(habits::routes::router())
        .merge(health::routes::v1_router())
        .merge(money::routes::router())
        .merge(profile::routes::router())
        .merge(today::routes::router())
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
        .allow_methods([
            Method::GET,
            Method::POST,
            Method::PUT,
            Method::PATCH,
            Method::DELETE,
            Method::OPTIONS,
        ])
        .allow_headers([AUTHORIZATION, CONTENT_TYPE])
}
