use super::pay_repo::list_pay_for_role;
pub use super::pay_repo::{soft_delete_pay, upsert_pay};
use crate::error::AppError;
use crate::features::career::validate::ValidatedRoleInput;
use everything_domain::{CareerPay, CareerRoleInput};
use rusqlite::{Connection, OptionalExtension, params};
use std::collections::HashMap;

pub fn list_roles(conn: &Connection) -> Result<Vec<CareerRoleInput>, AppError> {
    let mut pay_stmt = conn.prepare_cached(
        "SELECT id, role_id, effective_date, monthly_satang, bonus_satang, note
         FROM career_pay WHERE deleted_at IS NULL ORDER BY effective_date ASC, id ASC",
    )?;
    let pay_rows = pay_stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(1)?,
            CareerPay {
                id: r.get(0)?,
                effective_date: r.get(2)?,
                monthly_satang: r.get(3)?,
                bonus_satang: r.get(4)?,
                note: r.get(5)?,
            },
        ))
    })?;
    let mut pay_by_role: HashMap<String, Vec<CareerPay>> = HashMap::new();
    for row in pay_rows {
        let (role_id, pay) = row?;
        pay_by_role.entry(role_id).or_default().push(pay);
    }

    let mut role_stmt = conn.prepare_cached(
        "SELECT id, company, title, start_date, end_date, notes
         FROM career_roles WHERE deleted_at IS NULL ORDER BY start_date DESC, id ASC",
    )?;
    let role_rows = role_stmt.query_map([], |r| {
        Ok(CareerRoleInput {
            id: r.get(0)?,
            company: r.get(1)?,
            title: r.get(2)?,
            start_date: r.get(3)?,
            end_date: r.get(4)?,
            notes: r.get(5)?,
            pay: Vec::new(),
        })
    })?;
    let mut roles = Vec::new();
    for row in role_rows {
        let mut role = row?;
        role.pay = pay_by_role.remove(&role.id).unwrap_or_default();
        roles.push(role);
    }
    Ok(roles)
}

pub fn upsert_role(
    conn: &mut Connection,
    input: &ValidatedRoleInput,
    now_iso: &str,
) -> Result<(CareerRoleInput, bool), AppError> {
    let tx = conn.transaction()?;
    let existing: Option<Option<String>> = tx
        .query_row(
            "SELECT deleted_at FROM career_roles WHERE id = ?1",
            params![input.id],
            |r| r.get(0),
        )
        .optional()?;
    let created = match existing {
        Some(None) => {
            tx.execute(
                "UPDATE career_roles SET company = ?1, title = ?2, start_date = ?3,
                    end_date = ?4, notes = ?5, updated_at = ?6 WHERE id = ?7",
                params![
                    input.company,
                    input.title,
                    input.start_date,
                    input.end_date,
                    input.notes,
                    now_iso,
                    input.id,
                ],
            )?;
            false
        }
        Some(Some(_)) => {
            tx.execute(
                "UPDATE career_roles SET company = ?1, title = ?2, start_date = ?3, end_date = ?4,
                    notes = ?5, created_at = ?6, updated_at = ?6, deleted_at = NULL WHERE id = ?7",
                params![
                    input.company,
                    input.title,
                    input.start_date,
                    input.end_date,
                    input.notes,
                    now_iso,
                    input.id,
                ],
            )?;
            true
        }
        None => {
            tx.execute(
                "INSERT INTO career_roles (id, company, title, start_date, end_date, notes,
                    created_at, updated_at, deleted_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7, NULL)",
                params![
                    input.id,
                    input.company,
                    input.title,
                    input.start_date,
                    input.end_date,
                    input.notes,
                    now_iso,
                ],
            )?;
            true
        }
    };
    let pay = list_pay_for_role(&tx, &input.id)?;
    tx.commit()?;
    Ok((
        CareerRoleInput {
            id: input.id.clone(),
            company: input.company.clone(),
            title: input.title.clone(),
            start_date: input.start_date.clone(),
            end_date: input.end_date.clone(),
            notes: input.notes.clone(),
            pay,
        },
        created,
    ))
}

pub fn soft_delete_role(conn: &mut Connection, id: &str, now_iso: &str) -> Result<(), AppError> {
    let tx = conn.transaction()?;
    tx.execute(
        "UPDATE career_roles SET deleted_at = ?1, updated_at = ?1 WHERE id = ?2 AND deleted_at IS NULL",
        params![now_iso, id],
    )?;
    tx.execute(
        "UPDATE career_pay SET deleted_at = ?1, updated_at = ?1 WHERE role_id = ?2 AND deleted_at IS NULL",
        params![now_iso, id],
    )?;
    tx.commit()?;
    Ok(())
}
