use crate::db;
use chrono::Utc;
use rusqlite::{Connection, params};
use std::path::Path;

struct SeedPara {
    id: &'static str,
    slug: &'static str,
    title: &'static str,
    kind: &'static str,
    status: &'static str,
    github_repos_json: &'static str,
    review_cadence_days: i64,
}

const DEFAULT_PARA: &[SeedPara] = &[
    SeedPara {
        id: "area-health",
        slug: "health",
        title: "Health",
        kind: "area",
        status: "active",
        github_repos_json: "[]",
        review_cadence_days: 14,
    },
    SeedPara {
        id: "proj-everything",
        slug: "everything",
        title: "Everything",
        kind: "project",
        status: "active",
        github_repos_json: r#"["fromsukong/everything"]"#,
        review_cadence_days: 7,
    },
    SeedPara {
        id: "area-personal",
        slug: "personal",
        title: "Personal",
        kind: "area",
        status: "active",
        github_repos_json: "[]",
        review_cadence_days: 14,
    },
    SeedPara {
        id: "res-reference",
        slug: "reference",
        title: "Reference",
        kind: "resource",
        status: "active",
        github_repos_json: "[]",
        review_cadence_days: 30,
    },
    SeedPara {
        id: "arch-old",
        slug: "archive",
        title: "Archive",
        kind: "archive",
        status: "archived",
        github_repos_json: "[]",
        review_cadence_days: 90,
    },
];

pub fn seed_defaults(conn: &mut Connection) -> Result<usize, rusqlite::Error> {
    let now_iso = Utc::now().to_rfc3339();
    let tx = conn.transaction()?;
    let mut inserted = 0usize;
    {
        let mut stmt = tx.prepare_cached(
            "INSERT OR IGNORE INTO para_items (
                id, slug, title, type, original_type, status, parent_id, role,
                drive_folder_id, github_repos_json, obsidian_path, review_cadence_days,
                last_activity_at, last_reviewed_at, created_at, updated_at
             ) VALUES (?1, ?2, ?3, ?4, NULL, ?5, NULL, NULL, NULL, ?6, NULL, ?7, NULL, NULL, ?8, ?8)",
        )?;
        for row in DEFAULT_PARA {
            inserted += stmt.execute(params![
                row.id,
                row.slug,
                row.title,
                row.kind,
                row.status,
                row.github_repos_json,
                row.review_cadence_days,
                now_iso,
            ])?;
        }
    }
    tx.commit()?;
    Ok(inserted)
}

pub fn run_seed_cli(db_path: &Path) -> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_sqlite(db_path)?;
    let inserted = seed_defaults(&mut conn)?;
    db::checkpoint_wal(&conn)?;
    println!("{{\"seeded\":{inserted}}}");
    Ok(())
}
