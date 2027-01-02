use crate::commands::{connect, emit_error, print_json};
use chrono::NaiveDate;
use clap::Subcommand;
use everything_domain::ProfileView;
use serde_json::json;
use std::process::ExitCode;

#[derive(Debug, Subcommand)]
pub(crate) enum ProfileCommands {
    /// Show the stored birth date and personal year/quarter periods.
    Show,
    /// Set or clear the stored birth date (YYYY-MM-DD).
    SetBirthDate {
        /// Birth date in YYYY-MM-DD format.
        #[arg(required_unless_present = "clear", conflicts_with = "clear")]
        date: Option<String>,
        /// Clear the stored birth date.
        #[arg(long)]
        clear: bool,
    },
}

fn validate_birth_date(raw: &str) -> Result<String, &'static str> {
    let trimmed = raw.trim();
    if trimmed.len() != 10 {
        return Err("birth date must use YYYY-MM-DD format");
    }
    NaiveDate::parse_from_str(trimmed, "%Y-%m-%d")
        .map(|d| d.format("%Y-%m-%d").to_string())
        .map_err(|_| "birth date must use YYYY-MM-DD format")
}

fn print_profile(view: &ProfileView) {
    match view.birth_date.as_deref() {
        Some(bd) => println!("Birth date: {bd}"),
        None => println!("Birth date: (unset)"),
    }
    let Some(periods) = view.periods.as_ref() else {
        return;
    };
    println!("Age: {}", periods.age);
    println!(
        "Personal year: {} to {}",
        periods.year.start, periods.year.end
    );
    println!(
        "Current quarter: Q{} ({} to {})",
        periods.current.number, periods.current.start, periods.current.end
    );
    println!("Upcoming:");
    for q in &periods.upcoming {
        println!("  Age {} Q{}: {} to {}", q.age, q.number, q.start, q.end);
    }
}

pub(crate) fn cmd_profile(json_mode: bool, action: ProfileCommands) -> ExitCode {
    let client = match connect(json_mode) {
        Ok(c) => c,
        Err(code) => return code,
    };
    match action {
        ProfileCommands::Show => match client.get_profile() {
            Ok(view) => {
                if json_mode {
                    print_json(&json!(view))
                } else {
                    print_profile(&view);
                    ExitCode::SUCCESS
                }
            }
            Err(err) => emit_error(json_mode, err),
        },
        ProfileCommands::SetBirthDate { date, clear } => {
            let value = if clear {
                None
            } else if let Some(ref raw) = date {
                match validate_birth_date(raw) {
                    Ok(valid) => Some(valid),
                    Err(msg) => return emit_error(json_mode, msg),
                }
            } else {
                return emit_error(json_mode, "provide YYYY-MM-DD or --clear");
            };
            match client.set_birth_date(value.as_deref()) {
                Ok(view) => {
                    if json_mode {
                        print_json(&json!(view))
                    } else {
                        print_profile(&view);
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
    use super::validate_birth_date;

    #[test]
    fn validates_birth_date_format() {
        assert_eq!(
            validate_birth_date("2000-03-15").ok(),
            Some("2000-03-15".to_string())
        );
        assert!(validate_birth_date("2000-3-15").is_err());
        assert!(validate_birth_date("2001-02-29").is_err());
        assert!(validate_birth_date("not-a-date").is_err());
    }
}
