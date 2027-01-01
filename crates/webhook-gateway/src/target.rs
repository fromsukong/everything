use crate::forward::ForwardError;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ForwardTarget {
    pub(crate) host: String,
    pub(crate) port: u16,
    pub(crate) host_header: String,
    base_path: String,
}

impl ForwardTarget {
    pub fn parse(raw: &str) -> Result<Self, ForwardError> {
        let rest = raw
            .strip_prefix("http://")
            .ok_or(ForwardError::UnsupportedScheme)?;
        if rest.bytes().any(|b| {
            b.is_ascii_control() || b.is_ascii_whitespace() || matches!(b, b'@' | b'?' | b'#')
        }) {
            return Err(ForwardError::DisallowedChars);
        }
        let (authority, path_part) = match rest.find('/') {
            Some(idx) => (&rest[..idx], &rest[idx..]),
            None => (rest, ""),
        };
        let (host, port, host_header) = parse_authority(authority)?;
        Ok(Self {
            host,
            port,
            host_header,
            base_path: path_part.trim_end_matches('/').to_string(),
        })
    }

    pub fn request_path(&self, provider: &str) -> Result<String, ForwardError> {
        if provider.is_empty()
            || !provider
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
        {
            return Err(ForwardError::InvalidProvider);
        }
        Ok(format!("{}/v1/hooks/{provider}", self.base_path))
    }
}

fn parse_authority(authority: &str) -> Result<(String, u16, String), ForwardError> {
    if authority.is_empty() {
        return Err(ForwardError::InvalidTarget);
    }
    if let Some(after_open) = authority.strip_prefix('[') {
        let (addr, rest) = after_open
            .split_once(']')
            .ok_or(ForwardError::InvalidTarget)?;
        if addr.is_empty() {
            return Err(ForwardError::InvalidTarget);
        }
        let port = if rest.is_empty() {
            80
        } else {
            parse_port(rest.strip_prefix(':').ok_or(ForwardError::InvalidTarget)?)?
        };
        let header = if rest.is_empty() {
            format!("[{addr}]")
        } else {
            format!("[{addr}]:{port}")
        };
        return Ok((addr.to_string(), port, header));
    }
    let (host, port_str) = match authority.rsplit_once(':') {
        Some((h, p)) => (h, Some(p)),
        None => (authority, None),
    };
    if host.is_empty() || host.contains(':') {
        return Err(ForwardError::InvalidTarget);
    }
    let port = match port_str {
        Some(p) => parse_port(p)?,
        None => 80,
    };
    let header = if port_str.is_some() {
        format!("{host}:{port}")
    } else {
        host.to_string()
    };
    Ok((host.to_string(), port, header))
}

fn parse_port(raw: &str) -> Result<u16, ForwardError> {
    let port: u16 = raw.parse().map_err(|_| ForwardError::InvalidTarget)?;
    if port == 0 {
        return Err(ForwardError::InvalidTarget);
    }
    Ok(port)
}
