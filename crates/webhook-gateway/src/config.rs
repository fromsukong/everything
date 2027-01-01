use crate::forward::{ForwardError, ForwardTarget};
use std::collections::HashSet;
use std::fmt;
use std::net::SocketAddr;
use std::path::PathBuf;
use thiserror::Error;

pub const DEFAULT_BIND: &str = "127.0.0.1:8789";
pub const DEFAULT_DEDUPE_DB: &str = "./data/gateway-dedupe.db";
pub const DEFAULT_FORWARD_URL: &str = "http://127.0.0.1:8788";
pub const MIN_INTERNAL_TOKEN_LEN: usize = 32;

#[derive(Debug, Clone, Error, PartialEq, Eq)]
pub enum ConfigError {
    #[error("invalid GATEWAY_BIND address")]
    InvalidBind,
    #[error("invalid GATEWAY_FORWARD_URL: {0}")]
    InvalidForwardUrl(#[from] ForwardError),
    #[error(
        "GATEWAY_INTERNAL_TOKEN is required and must be at least 32 printable ASCII characters"
    )]
    InvalidInternalToken,
    #[error("invalid character in {0}")]
    InvalidProviderConfig(&'static str),
    #[error("at least one provider secret must be configured")]
    NoProviderConfigured,
}

#[derive(Clone)]
pub struct GatewayConfig {
    pub bind_addr: SocketAddr,
    pub dedupe_db: PathBuf,
    pub forward_target: ForwardTarget,
    pub internal_token: String,
    pub google_channel_token: Option<String>,
    pub google_channel_ids: HashSet<String>,
    pub github_webhook_secret: Option<String>,
    pub line_channel_secret: Option<String>,
    pub meta_app_secret: Option<String>,
    pub meta_verify_token: Option<String>,
}

impl fmt::Debug for GatewayConfig {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("GatewayConfig")
            .field("bind_addr", &self.bind_addr)
            .field("dedupe_db", &self.dedupe_db)
            .field("forward_target", &self.forward_target)
            .field("internal_token", &"[redacted]")
            .field(
                "google_channel_token",
                &redact_opt(&self.google_channel_token),
            )
            .field("google_channel_ids_count", &self.google_channel_ids.len())
            .field(
                "github_webhook_secret",
                &redact_opt(&self.github_webhook_secret),
            )
            .field(
                "line_channel_secret",
                &redact_opt(&self.line_channel_secret),
            )
            .field("meta_app_secret", &redact_opt(&self.meta_app_secret))
            .field("meta_verify_token", &redact_opt(&self.meta_verify_token))
            .finish()
    }
}

impl GatewayConfig {
    pub fn from_env() -> Result<Self, ConfigError> {
        Self::from_lookup(|key| std::env::var(key).ok())
    }

    pub fn from_lookup<F>(mut lookup: F) -> Result<Self, ConfigError>
    where
        F: FnMut(&str) -> Option<String>,
    {
        let bind_raw = lookup("GATEWAY_BIND")
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| DEFAULT_BIND.to_string());
        let bind_addr: SocketAddr = bind_raw
            .trim()
            .parse()
            .map_err(|_| ConfigError::InvalidBind)?;

        let dedupe_db = PathBuf::from(
            lookup("GATEWAY_DEDUPE_DB")
                .filter(|s| !s.trim().is_empty())
                .unwrap_or_else(|| DEFAULT_DEDUPE_DB.to_string()),
        );

        let forward_raw = lookup("GATEWAY_FORWARD_URL")
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| DEFAULT_FORWARD_URL.to_string());
        let forward_target = ForwardTarget::parse(forward_raw.trim())?;

        let internal_token = lookup("GATEWAY_INTERNAL_TOKEN")
            .map(|s| s.trim().to_string())
            .filter(|s| {
                s.len() >= MIN_INTERNAL_TOKEN_LEN && s.bytes().all(|b| b.is_ascii_graphic())
            })
            .ok_or(ConfigError::InvalidInternalToken)?;

        let google_channel_token = optional_secret(&mut lookup, "GOOGLE_CHANNEL_TOKEN");
        let google_channel_ids = parse_id_list(lookup("GOOGLE_CHANNEL_IDS"))?;
        let github_webhook_secret = optional_secret(&mut lookup, "GITHUB_WEBHOOK_SECRET");
        let line_channel_secret = optional_secret(&mut lookup, "LINE_CHANNEL_SECRET");
        let meta_app_secret = optional_secret(&mut lookup, "META_APP_SECRET");
        let meta_verify_token = optional_secret(&mut lookup, "META_VERIFY_TOKEN");

        let cfg = Self {
            bind_addr,
            dedupe_db,
            forward_target,
            internal_token,
            google_channel_token,
            google_channel_ids,
            github_webhook_secret,
            line_channel_secret,
            meta_app_secret,
            meta_verify_token,
        };
        if !cfg.has_any_provider() {
            return Err(ConfigError::NoProviderConfigured);
        }
        Ok(cfg)
    }

    pub fn has_any_provider(&self) -> bool {
        self.google_channel_token.is_some()
            || self.github_webhook_secret.is_some()
            || self.line_channel_secret.is_some()
            || self.meta_app_secret.is_some()
            || self.meta_verify_token.is_some()
    }
}

fn optional_secret<F>(lookup: &mut F, key: &str) -> Option<String>
where
    F: FnMut(&str) -> Option<String>,
{
    lookup(key)
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
}

fn parse_id_list(raw: Option<String>) -> Result<HashSet<String>, ConfigError> {
    let mut ids = HashSet::new();
    let Some(raw) = raw else {
        return Ok(ids);
    };
    for part in raw.split(',') {
        let trimmed = part.trim();
        if trimmed.is_empty() {
            continue;
        }
        if !trimmed.bytes().all(|b| b.is_ascii_graphic()) {
            return Err(ConfigError::InvalidProviderConfig("GOOGLE_CHANNEL_IDS"));
        }
        ids.insert(trimmed.to_string());
    }
    Ok(ids)
}

fn redact_opt(val: &Option<String>) -> &'static str {
    if val.is_some() {
        "Some([redacted])"
    } else {
        "None"
    }
}
