use crate::commands::{connect, emit_error, print_json};
use clap::{Args, Subcommand};
use everything_domain::{CareerPay, CareerRole, CareerView};
use serde_json::{Map, Value, json};
use std::process::ExitCode;
use uuid::Uuid;

const MAX_AMOUNT_SATANG: i64 = 10_000_000_000_000;

#[derive(Debug, Subcommand)]
pub(crate) enum CareerCommands {
    /// List work history, pay entries, and summary.
    List,
    /// Add or update a role.
    AddRole(AddRoleArgs),
    /// Add or update a pay entry for a role.
    AddPay(AddPayArgs),
}

#[derive(Debug, Args)]
pub(crate) struct AddRoleArgs {
    /// Company or organization name.
    #[arg(long)]
    company: String,
    /// Role title.
    #[arg(long)]
    title: String,
    /// Start date (YYYY-MM-DD).
    #[arg(long)]
    start: String,
    /// End date (YYYY-MM-DD; omit for current role).
    #[arg(long)]
    end: Option<String>,
    /// Optional notes.
    #[arg(long)]
    notes: Option<String>,
    /// Optional explicit role ID (defaults to a new UUID).
    #[arg(long)]
    id: Option<String>,
}

#[derive(Debug, Args)]
pub(crate) struct AddPayArgs {
    /// Role ID.
    #[arg(long)]
    role: String,
    /// Effective date (YYYY-MM-DD).
    #[arg(long)]
    from: String,
    /// Monthly pay in baht (up to 2 decimal places).
    #[arg(long)]
    monthly_baht: String,
    /// Optional bonus in baht (up to 2 decimal places).
    #[arg(long)]
    bonus_baht: Option<String>,
    /// Optional note.
    #[arg(long)]
    note: Option<String>,
    /// Optional explicit pay ID (defaults to a new UUID).
    #[arg(long)]
    id: Option<String>,
}

fn parse_baht_to_satang(raw: &str, field: &str) -> Result<i64, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err(format!("{field} must be a positive baht amount"));
    }
    let (int_part, frac_part) = match trimmed.split_once('.') {
        Some((i, f)) => {
            if f.is_empty() || f.len() > 2 || f.contains('.') {
                return Err(format!("{field} accepts at most 2 decimal places"));
            }
            (i, f)
        }
        None => (trimmed, ""),
    };
    if int_part.is_empty()
        || !int_part.bytes().all(|b| b.is_ascii_digit())
        || !frac_part.bytes().all(|b| b.is_ascii_digit())
    {
        return Err(format!("{field} must be a positive baht amount"));
    }
    let whole: i128 = int_part
        .parse()
        .map_err(|_| format!("{field} is out of range"))?;
    let frac: i128 = match frac_part.len() {
        0 => 0,
        1 => {
            frac_part
                .parse::<i128>()
                .map_err(|_| format!("{field} is out of range"))?
                * 10
        }
        _ => frac_part
            .parse::<i128>()
            .map_err(|_| format!("{field} is out of range"))?,
    };
    let satang = whole
        .checked_mul(100)
        .and_then(|v| v.checked_add(frac))
        .ok_or_else(|| format!("{field} is out of range"))?;
    if satang <= 0 || satang > i128::from(MAX_AMOUNT_SATANG) {
        return Err(format!("{field} is out of range"));
    }
    i64::try_from(satang).map_err(|_| format!("{field} is out of range"))
}

fn fmt_baht(satang: i64) -> String {
    let whole = satang / 100;
    let frac = (satang % 100).abs();
    if frac == 0 {
        format!("฿{whole}")
    } else {
        format!("฿{whole}.{frac:02}")
    }
}

fn print_pay(p: &CareerPay) {
    let bonus = p
        .bonus_satang
        .map(|b| format!(" + bonus {}", fmt_baht(b)))
        .unwrap_or_default();
    let note = p
        .note
        .as_deref()
        .map(|n| format!(" ({n})"))
        .unwrap_or_default();
    println!(
        "    {}  {}{}{}  id={}",
        p.effective_date,
        fmt_baht(p.monthly_satang),
        bonus,
        note,
        p.id
    );
}

fn print_role(r: &CareerRole) {
    let end = r.end_date.as_deref().unwrap_or("present");
    println!(
        "{} — {} ({} to {}, {} mo)  id={}",
        r.company, r.title, r.start_date, end, r.months, r.id
    );
    if let Some(notes) = r.notes.as_deref() {
        println!("  notes: {notes}");
    }
    for p in &r.pay {
        print_pay(p);
    }
}

fn print_career(view: &CareerView) {
    let cur = view
        .summary
        .current_monthly_satang
        .map(fmt_baht)
        .unwrap_or_else(|| "—".to_string());
    let first = view
        .summary
        .first_monthly_satang
        .map(fmt_baht)
        .unwrap_or_else(|| "—".to_string());
    let pct = view
        .summary
        .change_percent
        .map(|p| format!("{p:+}%"))
        .unwrap_or_else(|| "—".to_string());
    println!(
        "Summary: current {cur} | first {first} | change {pct} | total {} mo",
        view.summary.total_months
    );
    if view.roles.is_empty() {
        println!("No roles.");
        return;
    }
    for r in &view.roles {
        print_role(r);
    }
}

pub(crate) fn cmd_career(json_mode: bool, action: CareerCommands) -> ExitCode {
    let client = match connect(json_mode) {
        Ok(c) => c,
        Err(code) => return code,
    };
    match action {
        CareerCommands::List => match client.get_career() {
            Ok(view) => {
                if json_mode {
                    print_json(&json!(view))
                } else {
                    print_career(&view);
                    ExitCode::SUCCESS
                }
            }
            Err(err) => emit_error(json_mode, err),
        },
        CareerCommands::AddRole(args) => {
            let id = args.id.unwrap_or_else(|| Uuid::new_v4().to_string());
            let mut body = Map::new();
            body.insert("company".to_string(), json!(args.company));
            body.insert("title".to_string(), json!(args.title));
            body.insert("startDate".to_string(), json!(args.start));
            if let Some(end) = args.end {
                body.insert("endDate".to_string(), json!(end));
            }
            if let Some(notes) = args.notes {
                body.insert("notes".to_string(), json!(notes));
            }
            match client.put_career_role(&id, &Value::Object(body)) {
                Ok(role) => {
                    if json_mode {
                        print_json(&json!({ "role": role }))
                    } else {
                        print_role(&role);
                        ExitCode::SUCCESS
                    }
                }
                Err(err) => emit_error(json_mode, err),
            }
        }
        CareerCommands::AddPay(args) => {
            let monthly = match parse_baht_to_satang(&args.monthly_baht, "--monthly-baht") {
                Ok(s) => s,
                Err(msg) => return emit_error(json_mode, msg),
            };
            let bonus = match args.bonus_baht {
                Some(ref raw) => match parse_baht_to_satang(raw, "--bonus-baht") {
                    Ok(s) => Some(s),
                    Err(msg) => return emit_error(json_mode, msg),
                },
                None => None,
            };
            let id = args.id.unwrap_or_else(|| Uuid::new_v4().to_string());
            let mut body = Map::new();
            body.insert("effectiveDate".to_string(), json!(args.from));
            body.insert("monthlySatang".to_string(), json!(monthly));
            if let Some(b) = bonus {
                body.insert("bonusSatang".to_string(), json!(b));
            }
            if let Some(note) = args.note {
                body.insert("note".to_string(), json!(note));
            }
            match client.put_career_pay(&args.role, &id, &Value::Object(body)) {
                Ok(pay) => {
                    if json_mode {
                        print_json(&json!({ "pay": pay }))
                    } else {
                        print_pay(&pay);
                        ExitCode::SUCCESS
                    }
                }
                Err(err) => emit_error(json_mode, err),
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::parse_baht_to_satang;

    #[test]
    fn parses_baht_amounts_without_floats() {
        assert_eq!(parse_baht_to_satang("50000", "m").ok(), Some(5_000_000));
        assert_eq!(parse_baht_to_satang("50000.5", "m").ok(), Some(5_000_050));
        assert_eq!(parse_baht_to_satang("50000.25", "m").ok(), Some(5_000_025));
        assert!(parse_baht_to_satang("0", "m").is_err());
        assert!(parse_baht_to_satang("-100", "m").is_err());
        assert!(parse_baht_to_satang("10.123", "m").is_err());
        assert!(parse_baht_to_satang("100000000000.01", "m").is_err());
        assert_eq!(
            parse_baht_to_satang("100000000000", "m").ok(),
            Some(10_000_000_000_000)
        );
    }
}
