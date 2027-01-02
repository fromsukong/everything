use crate::error::AppError;
use crate::features::career::validate::ValidatedPayInput;
use everything_domain::CareerPay;
use rusqlite::{Connection, OptionalExtension, params};

pub fn list_pay_for_role(conn: &Connection, role_id: &str) -> Result<Vec<CareerPay>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, effective_date, monthly_satang, bonus_satang, note
         FROM career_pay
         WHERE role_id = ?1 AND deleted_at IS NULL
         ORDER BY effective_date ASC, id ASC",
    )?;
    let rows = stmt.query_map(params![role_id], |r| {
        Ok(CareerPay {
            id: r.get(0)?,
            effective_date: r.get(1)?,
            monthly_satang: r.get(2)?,
            bonus_satang: r.get(3)?,
            note: r.get(4)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn upsert_pay(
    conn: &mut Connection,
    input: &ValidatedPayInput,
    now_iso: &str,
) -> Result<(CareerPay, bool), AppError> {
    let tx = conn.transaction()?;
    let role_exists: Option<i64> = tx
        .query_row(
            "SELECT 1 FROM career_roles WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![input.role_id],
            |r| r.get(0),
        )
        .optional()?;
    if role_exists.is_none() {
        return Err(AppError::NotFound("role not found".to_string()));
    }
    let existing: Option<(String, Option<String>)> = tx
        .query_row(
            "SELECT role_id, deleted_at FROM career_pay WHERE id = ?1",
            params![input.id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .optional()?;
    let created = match existing {
        Some((owner_role_id, None)) => {
            if owner_role_id != input.role_id {
                return Err(AppError::Conflict(
                    "pay id belongs to another role".to_string(),
                ));
            }
            tx.execute(
                "UPDATE career_pay SET effective_date = ?1, monthly_satang = ?2, bonus_satang = ?3,
                    note = ?4, updated_at = ?5 WHERE id = ?6",
                params![
                    input.effective_date,
                    input.monthly_satang,
                    input.bonus_satang,
                    input.note,
                    now_iso,
                    input.id,
                ],
            )?;
            false
        }
        Some((_, Some(_))) => {
            tx.execute(
                "UPDATE career_pay SET role_id = ?1, effective_date = ?2, monthly_satang = ?3,
                    bonus_satang = ?4, note = ?5, created_at = ?6, updated_at = ?6, deleted_at = NULL
                 WHERE id = ?7",
                params![
                    input.role_id,
                    input.effective_date,
                    input.monthly_satang,
                    input.bonus_satang,
                    input.note,
                    now_iso,
                    input.id,
                ],
            )?;
            true
        }
        None => {
            tx.execute(
                "INSERT INTO career_pay (id, role_id, effective_date, monthly_satang, bonus_satang,
                    note, created_at, updated_at, deleted_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7, NULL)",
                params![
                    input.id,
                    input.role_id,
                    input.effective_date,
                    input.monthly_satang,
                    input.bonus_satang,
                    input.note,
                    now_iso,
                ],
            )?;
            true
        }
    };
    tx.commit()?;
    Ok((
        CareerPay {
            id: input.id.clone(),
            effective_date: input.effective_date.clone(),
            monthly_satang: input.monthly_satang,
            bonus_satang: input.bonus_satang,
            note: input.note.clone(),
        },
        created,
    ))
}

pub fn soft_delete_pay(
    conn: &mut Connection,
    role_id: &str,
    id: &str,
    now_iso: &str,
) -> Result<(), AppError> {
    conn.execute(
        "UPDATE career_pay SET deleted_at = ?1, updated_at = ?1
         WHERE id = ?2 AND role_id = ?3 AND deleted_at IS NULL",
        params![now_iso, id, role_id],
    )?;
    Ok(())
}
