pub mod activity;
pub mod blocks;
pub mod calendar;
pub mod career;
pub mod contacts;
pub mod goals;
pub mod habits;
pub mod health;
pub mod images;
pub mod mcp;
pub mod money;
pub mod para;
pub mod places;
pub mod profile;
pub mod routines;
pub mod tasks;
pub mod timeline;
pub mod today;

use crate::state::AppState;
use axum::Router;

pub fn v1_router() -> Router<AppState> {
    Router::new()
        .merge(activity::routes::router())
        .merge(blocks::routes::router())
        .merge(contacts::routes::router())
        .merge(para::routes::router())
        .merge(places::routes::router())
        .merge(calendar::routes::router())
        .merge(career::routes::router())
        .merge(routines::routes::router())
        .merge(tasks::routes::router())
        .merge(timeline::routes::router())
        .merge(goals::routes::router())
        .merge(habits::routes::router())
        .merge(health::routes::v1_router())
        .merge(money::routes::router())
        .merge(profile::routes::router())
        .merge(today::routes::router())
}
