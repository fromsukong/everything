use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fmt;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum OweKind {
    TheyOwe,
    IOwe,
    TheyPaid,
    IPaid,
}

impl OweKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::TheyOwe => "they_owe",
            Self::IOwe => "i_owe",
            Self::TheyPaid => "they_paid",
            Self::IPaid => "i_paid",
        }
    }

    pub fn parse(raw: &str) -> Option<Self> {
        match raw.trim() {
            "they_owe" => Some(Self::TheyOwe),
            "i_owe" => Some(Self::IOwe),
            "they_paid" => Some(Self::TheyPaid),
            "i_paid" => Some(Self::IPaid),
            _ => None,
        }
    }

    pub fn is_share(self) -> bool {
        matches!(self, Self::TheyOwe)
    }

    pub fn is_repayment(self) -> bool {
        matches!(self, Self::TheyPaid | Self::IPaid)
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Contact {
    pub id: String,
    pub name: String,
    pub note: Option<String>,
}

impl fmt::Debug for Contact {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Contact")
            .field("id", &self.id)
            .field("name", &"<redacted>")
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ContactView {
    pub id: String,
    pub name: String,
    pub note: Option<String>,
    pub balance_satang: i64,
    pub relationship: Option<String>,
    pub how_met: Option<String>,
    pub first_met_on: Option<String>,
    pub birthday: Option<String>,
    pub has_photo: bool,
    pub photo_updated_at: Option<String>,
    pub last_met_on: Option<String>,
    pub minutes_together_90d: i64,
}

impl fmt::Debug for ContactView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ContactView")
            .field("id", &self.id)
            .field("name", &"<redacted>")
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("balance_satang", &"<redacted>")
            .field(
                "relationship",
                &self.relationship.as_ref().map(|_| "<redacted>"),
            )
            .field("how_met", &self.how_met.as_ref().map(|_| "<redacted>"))
            .field(
                "first_met_on",
                &self.first_met_on.as_ref().map(|_| "<redacted>"),
            )
            .field("birthday", &self.birthday.as_ref().map(|_| "<redacted>"))
            .field("has_photo", &self.has_photo)
            .field("photo_updated_at", &self.photo_updated_at)
            .field("last_met_on", &self.last_met_on)
            .field("minutes_together_90d", &self.minutes_together_90d)
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyOwe {
    pub id: String,
    pub contact_id: String,
    pub kind: OweKind,
    pub amount_satang: i64,
    pub tx_id: Option<String>,
    pub occurred_on: String,
    pub note: Option<String>,
    pub space: Option<String>,
}

impl fmt::Debug for MoneyOwe {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyOwe")
            .field("id", &self.id)
            .field("contact_id", &self.contact_id)
            .field("kind", &self.kind)
            .field("amount_satang", &"<redacted>")
            .field("tx_id", &self.tx_id)
            .field("occurred_on", &self.occurred_on)
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("space", &self.space)
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct TxOweView {
    pub id: String,
    pub contact_id: String,
    pub contact_name: String,
    pub kind: String,
    pub amount_satang: i64,
}

impl fmt::Debug for TxOweView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("TxOweView")
            .field("id", &self.id)
            .field("contact_id", &self.contact_id)
            .field("contact_name", &"<redacted>")
            .field("kind", &self.kind)
            .field("amount_satang", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OweValidationError {
    InvalidAmount,
    TxForbidden,
    WrongDirection,
    MixedKinds,
    ExceedsTxAmount,
    Overflow,
}

impl OweValidationError {
    pub fn message(self) -> &'static str {
        match self {
            Self::InvalidAmount => "amountSatang must be > 0",
            Self::TxForbidden => "i_owe cannot be attached to a transaction",
            Self::WrongDirection => "owe kind does not match transaction direction",
            Self::MixedKinds => "a transaction cannot carry both shares and repayments",
            Self::ExceedsTxAmount => "owes on this transaction exceed its amount",
            Self::Overflow => "amount overflow",
        }
    }
}

/// Positive means the contact owes the owner; negative means the owner owes them.
pub fn contact_balance_delta(kind: OweKind, amount_satang: i64) -> i64 {
    match kind {
        OweKind::TheyOwe => amount_satang,
        OweKind::TheyPaid => amount_satang.saturating_neg(),
        OweKind::IOwe => amount_satang.saturating_neg(),
        OweKind::IPaid => amount_satang,
    }
}

/// Returns per-contact views (same order as `contacts`) plus `(owed_to_me_satang, i_owe_satang)`.
/// Only owes belonging to contacts present in `contacts` are included.
pub fn compute_contact_balances(
    contacts: &[Contact],
    owes: &[MoneyOwe],
) -> (Vec<ContactView>, i64, i64) {
    let mut balances: HashMap<&str, i64> = contacts.iter().map(|c| (c.id.as_str(), 0)).collect();
    for owe in owes {
        if let Some(bal) = balances.get_mut(owe.contact_id.as_str()) {
            *bal = bal.saturating_add(contact_balance_delta(owe.kind, owe.amount_satang));
        }
    }
    let mut owed_to_me = 0i64;
    let mut i_owe = 0i64;
    let views = contacts
        .iter()
        .map(|c| {
            let balance_satang = balances.get(c.id.as_str()).copied().unwrap_or(0);
            if balance_satang > 0 {
                owed_to_me = owed_to_me.saturating_add(balance_satang);
            } else if balance_satang < 0 {
                i_owe = i_owe.saturating_add(balance_satang.saturating_neg());
            }
            ContactView {
                id: c.id.clone(),
                name: c.name.clone(),
                note: c.note.clone(),
                balance_satang,
                relationship: None,
                how_met: None,
                first_met_on: None,
                birthday: None,
                has_photo: false,
                photo_updated_at: None,
                last_met_on: None,
                minutes_together_90d: 0,
            }
        })
        .collect();
    (views, owed_to_me, i_owe)
}

/// Validates placing or updating an owe (`self_id`) on a transaction of signed `tx_amount_satang`.
/// `existing_on_tx` may already include the previous version of `self_id`, which is excluded.
pub fn validate_owe_against_tx(
    kind: OweKind,
    amount_satang: i64,
    tx_amount_satang: i64,
    existing_on_tx: &[&MoneyOwe],
    self_id: &str,
) -> Result<(), OweValidationError> {
    if amount_satang <= 0 {
        return Err(OweValidationError::InvalidAmount);
    }
    match kind {
        OweKind::IOwe => return Err(OweValidationError::TxForbidden),
        OweKind::TheyOwe | OweKind::IPaid if tx_amount_satang >= 0 => {
            return Err(OweValidationError::WrongDirection);
        }
        OweKind::TheyPaid if tx_amount_satang <= 0 => {
            return Err(OweValidationError::WrongDirection);
        }
        _ => {}
    }
    let max_mag = tx_amount_satang
        .checked_abs()
        .ok_or(OweValidationError::Overflow)?;
    let mut total = 0i64;
    for other in existing_on_tx {
        if other.id == self_id {
            continue;
        }
        if (kind.is_share() && other.kind.is_repayment())
            || (kind.is_repayment() && other.kind.is_share())
        {
            return Err(OweValidationError::MixedKinds);
        }
        total = total
            .checked_add(other.amount_satang)
            .ok_or(OweValidationError::Overflow)?;
    }
    let new_total = total
        .checked_add(amount_satang)
        .ok_or(OweValidationError::Overflow)?;
    if new_total > max_mag {
        return Err(OweValidationError::ExceedsTxAmount);
    }
    Ok(())
}

/// Computes the owner's signed portion of a transaction after subtracting attached owes.
/// Outgoing (`< 0`) stays `<= 0`; incoming (`> 0`) stays `>= 0`.
pub fn effective_tx_amount(tx_amount_satang: i64, owes: &[&MoneyOwe]) -> i64 {
    if tx_amount_satang < 0 {
        let excluded: i64 = owes
            .iter()
            .filter(|o| matches!(o.kind, OweKind::TheyOwe | OweKind::IPaid))
            .fold(0i64, |acc, o| acc.saturating_add(o.amount_satang.max(0)));
        tx_amount_satang.saturating_add(excluded).min(0)
    } else if tx_amount_satang > 0 {
        let excluded: i64 = owes
            .iter()
            .filter(|o| matches!(o.kind, OweKind::TheyPaid))
            .fold(0i64, |acc, o| acc.saturating_add(o.amount_satang.max(0)));
        tx_amount_satang.saturating_sub(excluded).max(0)
    } else {
        0
    }
}
