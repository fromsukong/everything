use serde::Deserialize;
use std::fmt;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutHoldingBody {
    pub asset: String,
    /// A decimal string. A JSON number is rejected so no float ever reaches the amount.
    pub quantity: String,
    pub place: String,
    pub as_of: String,
}

impl fmt::Debug for PutHoldingBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PutHoldingBody")
            .field("asset", &self.asset)
            .field("quantity", &"<redacted>")
            .field("place", &"<redacted>")
            .field("as_of", &self.as_of)
            .finish()
    }
}
