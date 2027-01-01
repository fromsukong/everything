use base64::Engine as _;
use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};
use std::collections::HashSet;
use subtle::ConstantTimeEq;
use thiserror::Error;

type HmacSha256 = Hmac<Sha256>;

const SHA256_PREFIX: &str = "sha256=";
const SHA256_HEX_LEN: usize = 64;
const SHA256_BYTE_LEN: usize = 32;
const MAX_CHALLENGE_LEN: usize = 128;

#[derive(Debug, Clone, Copy, Error, PartialEq, Eq)]
pub enum VerifyError {
    #[error("provider secret is empty")]
    MissingSecret,
    #[error("missing verification header")]
    MissingHeader,
    #[error("malformed verification value")]
    MalformedSignature,
    #[error("signature verification failed")]
    InvalidSignature,
    #[error("invalid verification mode")]
    InvalidMode,
    #[error("invalid verification challenge")]
    InvalidChallenge,
    #[error("channel is not allowed")]
    ChannelNotAllowed,
    #[error("invalid message number")]
    InvalidMessageNumber,
}

pub fn sha256_hex(raw_body: &[u8]) -> String {
    hex::encode(Sha256::digest(raw_body))
}

pub fn verify_github(
    secret: &str,
    raw_body: &[u8],
    sig_256_header: Option<&str>,
) -> Result<(), VerifyError> {
    verify_sha256_hex_prefixed(secret, raw_body, sig_256_header)
}

pub fn verify_meta(
    secret: &str,
    raw_body: &[u8],
    sig_256_header: Option<&str>,
) -> Result<(), VerifyError> {
    verify_sha256_hex_prefixed(secret, raw_body, sig_256_header)
}

pub fn verify_meta_challenge<'a>(
    expected_verify_token: &str,
    mode: Option<&str>,
    token: Option<&str>,
    challenge: Option<&'a str>,
) -> Result<&'a str, VerifyError> {
    if expected_verify_token.is_empty() {
        return Err(VerifyError::MissingSecret);
    }
    if mode != Some("subscribe") {
        return Err(VerifyError::InvalidMode);
    }
    let provided = token.ok_or(VerifyError::MissingHeader)?;
    if !constant_time_eq_str(expected_verify_token, provided) {
        return Err(VerifyError::InvalidSignature);
    }
    let challenge = challenge.ok_or(VerifyError::InvalidChallenge)?;
    if challenge.is_empty()
        || challenge.len() > MAX_CHALLENGE_LEN
        || !challenge.bytes().all(|b| b.is_ascii_digit())
    {
        return Err(VerifyError::InvalidChallenge);
    }
    Ok(challenge)
}

pub fn verify_line(
    secret: &str,
    raw_body: &[u8],
    sig_b64_header: Option<&str>,
) -> Result<(), VerifyError> {
    if secret.is_empty() {
        return Err(VerifyError::MissingSecret);
    }
    let header = sig_b64_header.ok_or(VerifyError::MissingHeader)?;
    if header.is_empty() {
        return Err(VerifyError::MalformedSignature);
    }
    let decoded = BASE64_STANDARD
        .decode(header)
        .map_err(|_| VerifyError::MalformedSignature)?;
    if decoded.len() != SHA256_BYTE_LEN {
        return Err(VerifyError::MalformedSignature);
    }
    let expected = hmac_sha256(secret.as_bytes(), raw_body)?;
    if bool::from(expected.as_slice().ct_eq(decoded.as_slice())) {
        Ok(())
    } else {
        Err(VerifyError::InvalidSignature)
    }
}

pub fn verify_google_channel(
    expected_token: &str,
    allowed_ids: &HashSet<String>,
    channel_id: Option<&str>,
    token_header: Option<&str>,
    msg_number: Option<&str>,
) -> Result<i64, VerifyError> {
    if expected_token.is_empty() {
        return Err(VerifyError::MissingSecret);
    }
    let provided_token = token_header.ok_or(VerifyError::MissingHeader)?;
    if !constant_time_eq_str(expected_token, provided_token) {
        return Err(VerifyError::InvalidSignature);
    }
    let channel_id = channel_id.ok_or(VerifyError::ChannelNotAllowed)?;
    if channel_id.is_empty() || allowed_ids.is_empty() || !allowed_ids.contains(channel_id) {
        return Err(VerifyError::ChannelNotAllowed);
    }
    let raw_num = msg_number.ok_or(VerifyError::InvalidMessageNumber)?;
    if raw_num.is_empty() || !raw_num.bytes().all(|b| b.is_ascii_digit()) {
        return Err(VerifyError::InvalidMessageNumber);
    }
    let parsed: i64 = raw_num
        .parse()
        .map_err(|_| VerifyError::InvalidMessageNumber)?;
    if parsed <= 0 {
        return Err(VerifyError::InvalidMessageNumber);
    }
    Ok(parsed)
}

fn verify_sha256_hex_prefixed(
    secret: &str,
    raw_body: &[u8],
    sig_256_header: Option<&str>,
) -> Result<(), VerifyError> {
    if secret.is_empty() {
        return Err(VerifyError::MissingSecret);
    }
    let header = sig_256_header.ok_or(VerifyError::MissingHeader)?;
    let hex_part = header
        .strip_prefix(SHA256_PREFIX)
        .ok_or(VerifyError::MalformedSignature)?;
    if hex_part.len() != SHA256_HEX_LEN || !hex_part.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(VerifyError::MalformedSignature);
    }
    let decoded = hex::decode(hex_part).map_err(|_| VerifyError::MalformedSignature)?;
    let expected = hmac_sha256(secret.as_bytes(), raw_body)?;
    if bool::from(expected.as_slice().ct_eq(decoded.as_slice())) {
        Ok(())
    } else {
        Err(VerifyError::InvalidSignature)
    }
}

fn hmac_sha256(secret: &[u8], body: &[u8]) -> Result<[u8; SHA256_BYTE_LEN], VerifyError> {
    let mut mac = HmacSha256::new_from_slice(secret).map_err(|_| VerifyError::MissingSecret)?;
    mac.update(body);
    let bytes = mac.finalize().into_bytes();
    let out: [u8; SHA256_BYTE_LEN] = bytes
        .as_slice()
        .try_into()
        .map_err(|_| VerifyError::InvalidSignature)?;
    Ok(out)
}

fn constant_time_eq_str(expected: &str, actual: &str) -> bool {
    let lhs = Sha256::digest(expected.as_bytes());
    let rhs = Sha256::digest(actual.as_bytes());
    bool::from(lhs.as_slice().ct_eq(rhs.as_slice()))
}
