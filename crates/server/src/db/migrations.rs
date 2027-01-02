use rusqlite::Connection;

pub fn apply(conn: &Connection) -> Result<(), rusqlite::Error> {
    let current: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    if current < 1 {
        super::schema_v4::apply_step(conn, super::schema_base::SCHEMA_V1, 1)?;
    }
    if current < 2 {
        super::schema_v4::apply_step(conn, super::schema_base::SCHEMA_V2, 2)?;
    }
    if current < 3 {
        super::schema_v4::apply_step(conn, super::schema_v3::SCHEMA_V3, 3)?;
    }
    super::schema_v4::apply_if_needed(conn, current)?;
    super::schema_v5::apply_if_needed(conn, current)?;
    super::schema_v6::apply_if_needed(conn, current)?;
    super::schema_v7::apply_if_needed(conn, current)?;
    super::schema_v8::apply_if_needed(conn, current)?;
    super::schema_v9::apply_if_needed(conn, current)?;
    super::schema_v10::apply_if_needed(conn, current)?;
    super::schema_v11::apply_if_needed(conn, current)?;
    super::schema_v12::apply_if_needed(conn, current)?;
    super::schema_v13::apply_if_needed(conn, current)?;
    super::schema_v14::apply_if_needed(conn, current)?;
    super::schema_v15::apply_if_needed(conn, current)?;
    super::schema_v16::apply_if_needed(conn, current)?;
    super::schema_v17::apply_if_needed(conn, current)?;
    super::schema_v18::apply_if_needed(conn, current)?;
    super::schema_v19::apply_if_needed(conn, current)?;
    super::schema_v20::apply_if_needed(conn, current)?;
    super::schema_v21::apply_if_needed(conn, current)?;
    super::schema_v22::apply_if_needed(conn, current)?;
    super::schema_v23::apply_if_needed(conn, current)
}
