use crate::commands::{connect, emit_error, print_json};
use everything_domain::{ExternalTaskUpsert, ParaStatus, TaskStatus};
use serde::Deserialize;
use serde_json::{Value, json};
use std::collections::BTreeSet;
use std::process::{Command, ExitCode};

const MAX_NOTES_CHARS: usize = 4000;

#[derive(Debug, Clone, Deserialize)]
pub(crate) struct GhLabel {
    pub name: String,
}

#[derive(Debug, Clone, Deserialize)]
pub(crate) struct GhIssue {
    pub number: u64,
    pub title: String,
    pub state: String,
    pub url: String,
    #[serde(default)]
    pub body: Option<String>,
    #[serde(default)]
    pub labels: Vec<GhLabel>,
}

fn validate_repo_name(repo: &str) -> Result<String, String> {
    let trimmed = repo.trim();
    let Some((owner, name)) = trimmed.split_once('/') else {
        return Err(format!(
            "invalid repository `{trimmed}`: expected owner/name"
        ));
    };
    if owner.is_empty()
        || name.is_empty()
        || name.contains('/')
        || trimmed.chars().any(|c| c.is_whitespace() || c.is_control())
    {
        return Err(format!(
            "invalid repository `{trimmed}`: expected owner/name"
        ));
    }
    Ok(trimmed.to_string())
}

pub(crate) fn extract_priority(labels: &[GhLabel]) -> i64 {
    let mut best: Option<i64> = None;
    for label in labels {
        let mapped = match label.name.trim().to_ascii_lowercase().as_str() {
            "p1" => Some(1),
            "p2" => Some(2),
            "p4" => Some(4),
            _ => None,
        };
        if let Some(prio) = mapped {
            best = Some(best.map_or(prio, |cur| cur.min(prio)));
        }
    }
    best.unwrap_or(3)
}

fn truncate_chars(text: &str, max_chars: usize) -> String {
    text.chars().take(max_chars).collect()
}

pub(crate) fn map_gh_issues(
    repo: &str,
    para_item_id: Option<&str>,
    issues: &[GhIssue],
) -> Result<Vec<ExternalTaskUpsert>, String> {
    let mut out = Vec::with_capacity(issues.len());
    for issue in issues {
        let status = match issue.state.trim().to_ascii_uppercase().as_str() {
            "OPEN" => TaskStatus::Todo,
            "CLOSED" => TaskStatus::Done,
            other => {
                return Err(format!(
                    "unexpected GitHub issue state `{other}` for {repo}#{}",
                    issue.number
                ));
            }
        };
        let notes = issue.body.as_deref().and_then(|raw| {
            let trimmed = raw.trim();
            if trimmed.is_empty() {
                None
            } else {
                Some(truncate_chars(trimmed, MAX_NOTES_CHARS))
            }
        });
        out.push(ExternalTaskUpsert {
            external_source: "github".to_string(),
            external_id: format!("{repo}#{}", issue.number),
            external_url: issue.url.clone(),
            title: issue.title.trim().to_string(),
            notes,
            status,
            priority: Some(extract_priority(&issue.labels)),
            para_item_id: para_item_id.map(ToOwned::to_owned),
        });
    }
    Ok(out)
}

fn fetch_gh_issues(repo: &str, state: &str, limit: u32) -> Result<Vec<GhIssue>, String> {
    let limit_str = limit.to_string();
    let output = Command::new("gh")
        .args([
            "issue",
            "list",
            "--repo",
            repo,
            "--state",
            state,
            "--limit",
            &limit_str,
            "--json",
            "number,title,state,url,body,labels",
        ])
        .output()
        .map_err(|err| format!("failed to run `gh` CLI: {err}"))?;
    if !output.status.success() {
        let stderr = String::from_utf8_lossy(&output.stderr);
        let detail = stderr.trim();
        return Err(if detail.is_empty() {
            format!(
                "`gh issue list --repo {repo}` exited with {}",
                output.status
            )
        } else {
            format!("`gh issue list --repo {repo}` failed: {detail}")
        });
    }
    serde_json::from_slice(&output.stdout)
        .map_err(|err| format!("failed to parse `gh` JSON output for {repo}: {err}"))
}

pub(crate) fn cmd_issues_sync(
    json_mode: bool,
    repo: Option<&str>,
    para_item_id: Option<&str>,
    state: &str,
    limit: u32,
) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    let targets: Vec<(String, Option<String>)> = if let Some(raw_repo) = repo {
        let validated = match validate_repo_name(raw_repo) {
            Ok(name) => name,
            Err(err) => return emit_error(json_mode, err),
        };
        vec![(validated, para_item_id.map(ToOwned::to_owned))]
    } else {
        let items = match client.list_para() {
            Ok(items) => items,
            Err(err) => return emit_error(json_mode, err),
        };
        let mut seen = BTreeSet::new();
        let mut found = Vec::new();
        for item in items {
            if item.status != ParaStatus::Active {
                continue;
            }
            if let Some(filter_id) = para_item_id
                && item.id != filter_id
            {
                continue;
            }
            for raw_repo in item.github_repos {
                let trimmed = raw_repo.trim();
                if trimmed.is_empty() {
                    continue;
                }
                let validated = match validate_repo_name(trimmed) {
                    Ok(name) => name,
                    Err(err) => return emit_error(json_mode, err),
                };
                if seen.insert(validated.clone()) {
                    found.push((validated, Some(item.id.clone())));
                }
            }
        }
        found
    };

    if targets.is_empty() {
        if json_mode {
            return print_json(&json!({ "synced": [], "totalIssues": 0 }));
        }
        println!("no active PARA repositories configured for issue sync");
        return ExitCode::SUCCESS;
    }

    let mut reports: Vec<Value> = Vec::with_capacity(targets.len());
    let mut total_issues: usize = 0;

    for (target_repo, linked_para_id) in &targets {
        let gh_issues = match fetch_gh_issues(target_repo, state, limit) {
            Ok(list) => list,
            Err(err) => return emit_error(json_mode, err),
        };
        let mapped = match map_gh_issues(target_repo, linked_para_id.as_deref(), &gh_issues) {
            Ok(list) => list,
            Err(err) => return emit_error(json_mode, err),
        };
        let count = mapped.len();
        total_issues += count;
        let result = if mapped.is_empty() {
            json!({ "skipped": true })
        } else {
            match client.sync_external_tasks(&mapped) {
                Ok(val) => val,
                Err(err) => return emit_error(json_mode, err),
            }
        };
        if !json_mode {
            println!("synced {count} issue(s) from {target_repo}");
        }
        reports.push(json!({
            "repo": target_repo,
            "paraItemId": linked_para_id,
            "count": count,
            "result": result,
        }));
    }

    if json_mode {
        print_json(&json!({ "synced": reports, "totalIssues": total_issues }))
    } else {
        println!(
            "total synced: {total_issues} issue(s) across {} repo(s)",
            reports.len()
        );
        ExitCode::SUCCESS
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extract_priority_handles_known_labels_and_picks_highest() {
        assert_eq!(extract_priority(&[]), 3);
        assert_eq!(
            extract_priority(&[GhLabel {
                name: "bug".to_string()
            }]),
            3
        );
        assert_eq!(
            extract_priority(&[GhLabel {
                name: "P1".to_string()
            }]),
            1
        );
        assert_eq!(
            extract_priority(&[
                GhLabel {
                    name: "p4".to_string()
                },
                GhLabel {
                    name: "p2".to_string()
                },
            ]),
            2
        );
        assert_eq!(
            extract_priority(&[GhLabel {
                name: "p4".to_string()
            }]),
            4
        );
    }

    #[test]
    fn map_gh_issues_converts_json_payload_accurately() -> Result<(), Box<dyn std::error::Error>> {
        let raw = r#"[
            {
                "number": 12,
                "title": " Ship REST client ",
                "state": "OPEN",
                "url": "https://github.com/example/repo/issues/12",
                "body": "  Include config loader  ",
                "labels": [{"name": "p1"}, {"name": "cli"}]
            },
            {
                "number": 7,
                "title": "Old cleanup",
                "state": "CLOSED",
                "url": "https://github.com/example/repo/issues/7",
                "body": "   ",
                "labels": []
            }
        ]"#;
        let parsed: Vec<GhIssue> = serde_json::from_str(raw)?;
        let mapped = map_gh_issues("example/repo", Some("para-1"), &parsed)?;
        assert_eq!(mapped.len(), 2);

        assert_eq!(mapped[0].external_source, "github");
        assert_eq!(mapped[0].external_id, "example/repo#12");
        assert_eq!(
            mapped[0].external_url,
            "https://github.com/example/repo/issues/12"
        );
        assert_eq!(mapped[0].title, "Ship REST client");
        assert_eq!(mapped[0].notes.as_deref(), Some("Include config loader"));
        assert_eq!(mapped[0].status, TaskStatus::Todo);
        assert_eq!(mapped[0].priority, Some(1));
        assert_eq!(mapped[0].para_item_id.as_deref(), Some("para-1"));

        assert_eq!(mapped[1].external_id, "example/repo#7");
        assert_eq!(mapped[1].notes, None);
        assert_eq!(mapped[1].status, TaskStatus::Done);
        assert_eq!(mapped[1].priority, Some(3));
        Ok(())
    }

    #[test]
    fn map_gh_issues_rejects_unknown_state() {
        let bad = [GhIssue {
            number: 1,
            title: "Weird".to_string(),
            state: "DRAFT".to_string(),
            url: "https://github.com/example/repo/issues/1".to_string(),
            body: None,
            labels: vec![],
        }];
        assert!(map_gh_issues("example/repo", None, &bad).is_err());
    }

    #[test]
    fn validate_repo_name_checks_owner_slash_name() {
        assert!(validate_repo_name("owner/repo").is_ok());
        assert!(validate_repo_name("owner").is_err());
        assert!(validate_repo_name("owner/").is_err());
        assert!(validate_repo_name("/repo").is_err());
        assert!(validate_repo_name("a/b/c").is_err());
        assert!(validate_repo_name("a/b c").is_err());
    }
}
