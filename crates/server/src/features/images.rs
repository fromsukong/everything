use crate::error::AppError;
use axum::body::Body;
use axum::http::header::{CACHE_CONTROL, CONTENT_TYPE};
use axum::http::{HeaderValue, StatusCode};
use axum::response::Response;
use std::fmt;

pub const MAX_IMAGE_BYTES: usize = 1_048_576;

pub struct StoredImage {
    pub mime: String,
    pub bytes: Vec<u8>,
    pub updated_at: String,
}

impl fmt::Debug for StoredImage {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("StoredImage")
            .field("mime", &self.mime)
            .field("byte_len", &self.bytes.len())
            .field("updated_at", &self.updated_at)
            .finish()
    }
}

pub fn detect_mime(bytes: &[u8]) -> Result<&'static str, AppError> {
    if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF {
        return Ok("image/jpeg");
    }
    if bytes.len() >= 8 && bytes[..8] == [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A] {
        return Ok("image/png");
    }
    if bytes.len() >= 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return Ok("image/webp");
    }
    Err(AppError::BadRequest(
        "image must be image/jpeg, image/png, or image/webp".to_string(),
    ))
}

pub fn image_response(image: StoredImage) -> Result<Response, AppError> {
    let content_type = HeaderValue::from_str(&image.mime)
        .map_err(|_| AppError::Internal("invalid stored image mime".to_string()))?;
    let mut resp = Response::new(Body::from(image.bytes));
    *resp.status_mut() = StatusCode::OK;
    resp.headers_mut().insert(CONTENT_TYPE, content_type);
    resp.headers_mut()
        .insert(CACHE_CONTROL, HeaderValue::from_static("private, no-store"));
    Ok(resp)
}
