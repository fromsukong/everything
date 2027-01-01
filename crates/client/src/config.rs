use std::fmt;
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

#[derive(Clone, PartialEq, Eq)]
pub struct ClientConfig {
    pub base_url: String,
    pub token: String,
}

impl fmt::Debug for ClientConfig {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ClientConfig")
            .field("base_url", &self.base_url)
            .field("token", &redact_token(&self.token))
            .finish()
    }
}

#[derive(Clone, Default, PartialEq, Eq)]
pub struct PartialConfig {
    pub base_url: Option<String>,
    pub token: Option<String>,
}

impl fmt::Debug for PartialConfig {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PartialConfig")
            .field("base_url", &self.base_url)
            .field("token", &self.token.as_deref().map(redact_token))
            .finish()
    }
}

#[derive(Debug, thiserror::Error)]
pub enum ConfigError {
    #[error("neither XDG_CONFIG_HOME nor HOME is set")]
    NoConfigDir,
    #[error("server URL is not configured; run `ev config set-url <url>` or set EVERYTHING_URL")]
    MissingUrl,
    #[error(
        "bearer token is not configured; run `ev config set-token --stdin` or set EVERYTHING_TOKEN"
    )]
    MissingToken,
    #[error("invalid server URL: {0}")]
    InvalidUrl(String),
    #[error("invalid bearer token: {0}")]
    InvalidToken(String),
    #[error("invalid config file at line {line}: {reason}")]
    ParseError { line: usize, reason: String },
    #[error("config I/O error at {path}: {source}")]
    Io {
        path: PathBuf,
        #[source]
        source: std::io::Error,
    },
}

pub fn redact_token(token: &str) -> String {
    let trimmed = token.trim();
    if trimmed.is_empty() {
        "(unset)".to_string()
    } else if trimmed.starts_with("ev_") {
        "ev_...****".to_string()
    } else {
        "****".to_string()
    }
}

fn non_empty_env(key: &str) -> Option<String> {
    std::env::var(key).ok().filter(|val| !val.trim().is_empty())
}

fn non_empty_env_path(key: &str) -> Option<PathBuf> {
    std::env::var_os(key)
        .filter(|val| !val.is_empty())
        .map(PathBuf::from)
}

pub fn default_config_path() -> Result<PathBuf, ConfigError> {
    if let Some(config_home) = non_empty_env_path("XDG_CONFIG_HOME") {
        return Ok(config_home.join("everything/config.toml"));
    }
    if let Some(home) = non_empty_env_path("HOME") {
        return Ok(home.join(".config/everything/config.toml"));
    }
    Err(ConfigError::NoConfigDir)
}

pub fn validate_base_url(raw: &str) -> Result<String, ConfigError> {
    let trimmed = raw.trim().trim_end_matches('/');
    if trimmed.is_empty() {
        return Err(ConfigError::InvalidUrl("URL must not be empty".to_string()));
    }
    if trimmed.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return Err(ConfigError::InvalidUrl(
            "URL must not contain whitespace or control characters".to_string(),
        ));
    }
    let (is_http, rest) = if let Some(r) = trimmed.strip_prefix("https://") {
        (false, r)
    } else if let Some(r) = trimmed.strip_prefix("http://") {
        (true, r)
    } else {
        return Err(ConfigError::InvalidUrl(
            "URL must start with http:// or https://".to_string(),
        ));
    };
    let authority = rest.split(['/', '?', '#']).next().unwrap_or("");
    if authority.is_empty() || authority.contains('@') {
        return Err(ConfigError::InvalidUrl(
            "URL host must not be empty or contain userinfo".to_string(),
        ));
    }
    let host = parse_authority_host(authority)?;
    if is_http && !is_loopback_http_host(host) {
        return Err(ConfigError::InvalidUrl(
            "http:// is only allowed for 127.0.0.1, ::1, or localhost; use https://".to_string(),
        ));
    }
    Ok(trimmed.to_string())
}

fn parse_authority_host(authority: &str) -> Result<&str, ConfigError> {
    if let Some(after_open) = authority.strip_prefix('[') {
        let Some((host, after_close)) = after_open.split_once(']') else {
            return Err(ConfigError::InvalidUrl(
                "unterminated IPv6 literal in URL".to_string(),
            ));
        };
        if host.is_empty() {
            return Err(ConfigError::InvalidUrl(
                "URL host must not be empty".to_string(),
            ));
        }
        if !after_close.is_empty() {
            let port_str = after_close.strip_prefix(':').ok_or_else(|| {
                ConfigError::InvalidUrl("invalid port syntax after IPv6 host".to_string())
            })?;
            validate_port(port_str)?;
        }
        return Ok(host);
    }
    if let Some((host, port_str)) = authority.split_once(':') {
        if host.is_empty() || port_str.contains(':') {
            return Err(ConfigError::InvalidUrl("invalid URL host".to_string()));
        }
        validate_port(port_str)?;
        return Ok(host);
    }
    Ok(authority)
}

fn validate_port(port_str: &str) -> Result<(), ConfigError> {
    let port: u16 = port_str
        .parse()
        .map_err(|_| ConfigError::InvalidUrl("invalid port in URL".to_string()))?;
    if port == 0 {
        return Err(ConfigError::InvalidUrl(
            "port must be 1..=65535".to_string(),
        ));
    }
    Ok(())
}

fn is_loopback_http_host(host: &str) -> bool {
    host.eq_ignore_ascii_case("localhost") || host == "127.0.0.1" || host == "::1"
}

pub fn validate_token(raw: &str) -> Result<String, ConfigError> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err(ConfigError::InvalidToken(
            "token must not be empty".to_string(),
        ));
    }
    if trimmed.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return Err(ConfigError::InvalidToken(
            "token must not contain whitespace or control characters".to_string(),
        ));
    }
    Ok(trimmed.to_string())
}

fn unescape_toml_string(raw: &str, line: usize) -> Result<String, ConfigError> {
    let inner = raw
        .strip_prefix('"')
        .and_then(|s| s.strip_suffix('"'))
        .ok_or_else(|| ConfigError::ParseError {
            line,
            reason: "value must be a double-quoted string".to_string(),
        })?;
    let mut out = String::with_capacity(inner.len());
    let mut chars = inner.chars();
    while let Some(ch) = chars.next() {
        if ch == '\\' {
            match chars.next() {
                Some('"') => out.push('"'),
                Some('\\') => out.push('\\'),
                Some(other) => {
                    return Err(ConfigError::ParseError {
                        line,
                        reason: format!("unsupported escape sequence \\{other}"),
                    });
                }
                None => {
                    return Err(ConfigError::ParseError {
                        line,
                        reason: "trailing backslash in string".to_string(),
                    });
                }
            }
        } else {
            out.push(ch);
        }
    }
    Ok(out)
}

fn escape_toml_string(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    for ch in value.chars() {
        match ch {
            '\\' => out.push_str("\\\\"),
            '"' => out.push_str("\\\""),
            other => out.push(other),
        }
    }
    out
}

pub fn parse_config_toml(content: &str) -> Result<PartialConfig, ConfigError> {
    let mut cfg = PartialConfig::default();
    for (idx, raw_line) in content.lines().enumerate() {
        let line_no = idx + 1;
        let line = raw_line.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let Some((key_raw, val_raw)) = line.split_once('=') else {
            return Err(ConfigError::ParseError {
                line: line_no,
                reason: "expected `key = \"value\"`".to_string(),
            });
        };
        let key = key_raw.trim();
        let val = unescape_toml_string(val_raw.trim(), line_no)?;
        match key {
            "base_url" => {
                if !val.trim().is_empty() {
                    cfg.base_url = Some(validate_base_url(&val)?);
                }
            }
            "token" => {
                if !val.trim().is_empty() {
                    cfg.token = Some(validate_token(&val)?);
                }
            }
            other => {
                return Err(ConfigError::ParseError {
                    line: line_no,
                    reason: format!("unknown config key `{other}`"),
                });
            }
        }
    }
    Ok(cfg)
}

pub fn format_config_toml(cfg: &PartialConfig) -> String {
    let mut out = String::new();
    if let Some(url) = &cfg.base_url {
        out.push_str("base_url = \"");
        out.push_str(&escape_toml_string(url));
        out.push_str("\"\n");
    }
    if let Some(token) = &cfg.token {
        out.push_str("token = \"");
        out.push_str(&escape_toml_string(token));
        out.push_str("\"\n");
    }
    out
}

pub fn load_partial_config_from(
    path: &Path,
    env_url: Option<&str>,
    env_token: Option<&str>,
) -> Result<PartialConfig, ConfigError> {
    let mut cfg = match fs::read_to_string(path) {
        Ok(content) => parse_config_toml(&content)?,
        Err(err) if err.kind() == std::io::ErrorKind::NotFound => PartialConfig::default(),
        Err(source) => {
            return Err(ConfigError::Io {
                path: path.to_path_buf(),
                source,
            });
        }
    };
    if let Some(url) = env_url.filter(|s| !s.trim().is_empty()) {
        cfg.base_url = Some(validate_base_url(url)?);
    }
    if let Some(token) = env_token.filter(|s| !s.trim().is_empty()) {
        cfg.token = Some(validate_token(token)?);
    }
    Ok(cfg)
}

pub fn load_partial_config() -> Result<PartialConfig, ConfigError> {
    let path = default_config_path()?;
    let env_url = non_empty_env("EVERYTHING_URL");
    let env_token = non_empty_env("EVERYTHING_TOKEN");
    load_partial_config_from(&path, env_url.as_deref(), env_token.as_deref())
}

pub fn load_config_from(
    path: &Path,
    env_url: Option<&str>,
    env_token: Option<&str>,
) -> Result<ClientConfig, ConfigError> {
    let partial = load_partial_config_from(path, env_url, env_token)?;
    let base_url = partial.base_url.ok_or(ConfigError::MissingUrl)?;
    let token = partial.token.ok_or(ConfigError::MissingToken)?;
    Ok(ClientConfig { base_url, token })
}

pub fn load_config() -> Result<ClientConfig, ConfigError> {
    let path = default_config_path()?;
    let env_url = non_empty_env("EVERYTHING_URL");
    let env_token = non_empty_env("EVERYTHING_TOKEN");
    load_config_from(&path, env_url.as_deref(), env_token.as_deref())
}

#[cfg(unix)]
fn create_private_dir(parent: &Path) -> Result<(), ConfigError> {
    use std::os::unix::fs::{DirBuilderExt, PermissionsExt};
    let map_io = |source| ConfigError::Io {
        path: parent.to_path_buf(),
        source,
    };
    fs::DirBuilder::new()
        .recursive(true)
        .mode(0o700)
        .create(parent)
        .map_err(map_io)?;
    fs::set_permissions(parent, fs::Permissions::from_mode(0o700)).map_err(map_io)
}

#[cfg(not(unix))]
fn create_private_dir(parent: &Path) -> Result<(), ConfigError> {
    fs::create_dir_all(parent).map_err(|source| ConfigError::Io {
        path: parent.to_path_buf(),
        source,
    })
}

#[cfg(unix)]
fn open_private_temp(path: &Path) -> Result<fs::File, ConfigError> {
    use std::os::unix::fs::OpenOptionsExt;
    OpenOptions::new()
        .write(true)
        .create_new(true)
        .mode(0o600)
        .open(path)
        .map_err(|source| ConfigError::Io {
            path: path.to_path_buf(),
            source,
        })
}

#[cfg(not(unix))]
fn open_private_temp(path: &Path) -> Result<fs::File, ConfigError> {
    OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(path)
        .map_err(|source| ConfigError::Io {
            path: path.to_path_buf(),
            source,
        })
}

pub fn save_config_to(path: &Path, cfg: &PartialConfig) -> Result<(), ConfigError> {
    let parent = path.parent().ok_or_else(|| ConfigError::Io {
        path: path.to_path_buf(),
        source: std::io::Error::new(
            std::io::ErrorKind::InvalidInput,
            "config path has no parent directory",
        ),
    })?;
    create_private_dir(parent)?;

    let stamp = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos();
    let tmp_path = parent.join(format!(".config.toml.tmp.{}.{stamp}", std::process::id()));
    let content = format_config_toml(cfg);
    let mut file = open_private_temp(&tmp_path)?;
    if let Err(source) = file
        .write_all(content.as_bytes())
        .and_then(|()| file.sync_all())
    {
        drop(file);
        let _ = fs::remove_file(&tmp_path);
        return Err(ConfigError::Io {
            path: tmp_path,
            source,
        });
    }
    drop(file);
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        if let Err(source) = fs::set_permissions(&tmp_path, fs::Permissions::from_mode(0o600)) {
            let _ = fs::remove_file(&tmp_path);
            return Err(ConfigError::Io {
                path: tmp_path,
                source,
            });
        }
    }
    if let Err(source) = fs::rename(&tmp_path, path) {
        let _ = fs::remove_file(&tmp_path);
        return Err(ConfigError::Io {
            path: path.to_path_buf(),
            source,
        });
    }
    Ok(())
}

pub fn save_config_url_to(path: &Path, url: &str) -> Result<PartialConfig, ConfigError> {
    let validated = validate_base_url(url)?;
    let mut existing = match fs::read_to_string(path) {
        Ok(content) => parse_config_toml(&content)?,
        Err(err) if err.kind() == std::io::ErrorKind::NotFound => PartialConfig::default(),
        Err(source) => {
            return Err(ConfigError::Io {
                path: path.to_path_buf(),
                source,
            });
        }
    };
    existing.base_url = Some(validated);
    save_config_to(path, &existing)?;
    Ok(existing)
}

pub fn save_config_token_to(path: &Path, token: &str) -> Result<PartialConfig, ConfigError> {
    let validated = validate_token(token)?;
    let mut existing = match fs::read_to_string(path) {
        Ok(content) => parse_config_toml(&content)?,
        Err(err) if err.kind() == std::io::ErrorKind::NotFound => PartialConfig::default(),
        Err(source) => {
            return Err(ConfigError::Io {
                path: path.to_path_buf(),
                source,
            });
        }
    };
    existing.token = Some(validated);
    save_config_to(path, &existing)?;
    Ok(existing)
}

pub fn save_config_url(url: &str) -> Result<PathBuf, ConfigError> {
    let path = default_config_path()?;
    save_config_url_to(&path, url)?;
    Ok(path)
}

pub fn save_config_token(token: &str) -> Result<PathBuf, ConfigError> {
    let path = default_config_path()?;
    save_config_token_to(&path, token)?;
    Ok(path)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_config_dir(label: &str) -> PathBuf {
        let stamp = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos();
        std::env::temp_dir().join(format!(
            "everything-client-test-{label}-{}-{stamp}",
            std::process::id()
        ))
    }

    #[test]
    fn url_validation_trims_trailing_slash_and_rejects_bad_inputs()
    -> Result<(), Box<dyn std::error::Error>> {
        assert_eq!(
            validate_base_url("  https://example.invalid:8788///  ")?,
            "https://example.invalid:8788"
        );
        assert_eq!(
            validate_base_url("http://127.0.0.1:8788/")?,
            "http://127.0.0.1:8788"
        );
        assert_eq!(
            validate_base_url("http://localhost:8788/")?,
            "http://localhost:8788"
        );
        assert_eq!(validate_base_url("http://LOCALHOST/")?, "http://LOCALHOST");
        assert_eq!(
            validate_base_url("http://[::1]:8788/")?,
            "http://[::1]:8788"
        );
        assert!(validate_base_url("").is_err());
        assert!(validate_base_url("ftp://example.invalid").is_err());
        assert!(validate_base_url("https://").is_err());
        assert!(validate_base_url("https://example.invalid/has space").is_err());
        assert!(validate_base_url("https://example.invalid/\nline").is_err());
        assert!(validate_base_url("http://example.invalid").is_err());
        assert!(validate_base_url("http://192.0.2.1:8788").is_err());
        assert!(validate_base_url("http://127.0.0.2:8788").is_err());
        assert!(validate_base_url("http://localhost.evil.invalid").is_err());
        assert!(validate_base_url("http://127.0.0.1.evil.invalid").is_err());
        assert!(validate_base_url("http://localhost@evil.invalid").is_err());
        assert!(validate_base_url("http://[::ffff:127.0.0.1]:8788").is_err());
        assert!(validate_base_url("http://127.0.0.1:0").is_err());
        assert!(validate_base_url("http://[::1").is_err());
        Ok(())
    }

    #[test]
    fn token_is_redacted_in_debug_and_helper() {
        let secret = "ev_sample_placeholder_token_value";
        let cfg = ClientConfig {
            base_url: "http://127.0.0.1:8788".to_string(),
            token: secret.to_string(),
        };
        let debug = format!("{cfg:?}");
        assert!(!debug.contains(secret));
        assert!(debug.contains("ev_...****"));
        assert_eq!(redact_token(secret), "ev_...****");
        assert_eq!(redact_token("opaque_token"), "****");
        assert_eq!(redact_token("   "), "(unset)");
    }

    #[test]
    fn config_round_trip_env_override_and_permissions() -> Result<(), Box<dyn std::error::Error>> {
        let dir = temp_config_dir("perms");
        let path = dir.join("everything/config.toml");
        save_config_url_to(&path, "http://127.0.0.1:8788/")?;
        save_config_token_to(&path, "ev_file_token_placeholder")?;

        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let file_mode = fs::metadata(&path)?.permissions().mode() & 0o777;
            let parent_mode = fs::metadata(path.parent().ok_or("missing parent")?)?
                .permissions()
                .mode()
                & 0o777;
            assert_eq!(file_mode, 0o600);
            assert_eq!(parent_mode, 0o700);
        }

        let loaded = load_config_from(&path, None, None)?;
        assert_eq!(loaded.base_url, "http://127.0.0.1:8788");
        assert_eq!(loaded.token, "ev_file_token_placeholder");

        let overridden = load_config_from(
            &path,
            Some("https://override.example.invalid/"),
            Some("ev_env_token_placeholder"),
        )?;
        assert_eq!(overridden.base_url, "https://override.example.invalid");
        assert_eq!(overridden.token, "ev_env_token_placeholder");

        let _ = fs::remove_dir_all(&dir);
        Ok(())
    }

    #[test]
    fn parse_rejects_malformed_or_unknown_lines() {
        assert!(parse_config_toml("base_url https://example.invalid").is_err());
        assert!(parse_config_toml("unknown = \"x\"").is_err());
        assert!(parse_config_toml("base_url = unquoted").is_err());
        assert!(parse_config_toml("token = \"line1\\nline2\"").is_err());
    }
}
