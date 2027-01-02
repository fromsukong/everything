use crate::commands::{connect, emit_error, print_json};
use everything_domain::{ExternalTaskUpsert, ParaStatus, TaskStatus};
use serde::Deserialize;
use serde_json::{Value, json};
use std::collections::BTreeSet;
use std::process::{Command, ExitCode};

const MAX_NOTES_CHARS: usize = 8000;
const ISSUES_PER_PAGE: usize = 100;
const MAX_PAGES: u32 = 100;
const MAX_BATCH_ITEMS: usize = 50;
const MAX_BATCH_BYTES: usize = 128 * 1024;
const BATCH_ENVELOPE_BYTES: usize = r#"{"tasks":[]}"#.len();

#[derive(Debug, Clone, Deserialize)]
pub(crate) struct GhLabel {
    pub name: String,
}

#[derive(Debug, Clone, Deserialize)]
pub(crate) struct GhUser {
    pub login: String,
}

#[derive(Debug, Clone, Deserialize)]
pub(crate) struct GhIssue {
    pub number: u64,
    pub title: String,
    pub state: String,
    /// The web page. REST also sends `url` (the API address), which is ignored.
    #[serde(rename = "html_url")]
    pub url: String,
    #[serde(default)]
    pub body: Option<String>,
    #[serde(default)]
    pub labels: Vec<GhLabel>,
    #[serde(default)]
    pub pull_request: Option<Value>,
    /// The author. Null when GitHub no longer has the account.
    #[serde(default)]
    pub user: Option<GhUser>,
}

fn validate_repo_name(repo: &str) -> Result<String, String> {
    let trimmed = repo.trim();
    let Some((owner, name)) = trimmed.split_once('/') else {
        return Err(format!(
            "invalid repository `{trimmed}`: expected owner/name"
        ));
    };
    let valid_part = |s: &str| {
        !s.is_empty()
            && s != "."
            && s != ".."
            && s.chars()
                .all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.'))
    };
    if !valid_part(owner) || !valid_part(name) {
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
        if issue.pull_request.is_some() {
            continue;
        }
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

pub(crate) fn chunk_sync_batches(
    items: &[ExternalTaskUpsert],
    max_items: usize,
    max_bytes: usize,
) -> Result<Vec<Vec<ExternalTaskUpsert>>, String> {
    let mut batches: Vec<Vec<ExternalTaskUpsert>> = Vec::new();
    let mut current: Vec<ExternalTaskUpsert> = Vec::new();
    let mut current_bytes = BATCH_ENVELOPE_BYTES;
    for item in items {
        let item_bytes = serde_json::to_vec(item)
            .map_err(|err| format!("failed to serialize issue task: {err}"))?
            .len();
        if BATCH_ENVELOPE_BYTES + item_bytes > max_bytes {
            return Err(format!(
                "issue task `{}` exceeds batch size limit of {max_bytes} bytes",
                item.external_id
            ));
        }
        let sep = usize::from(!current.is_empty());
        if !current.is_empty()
            && (current.len() >= max_items || current_bytes + sep + item_bytes > max_bytes)
        {
            batches.push(current);
            current = Vec::new();
            current_bytes = BATCH_ENVELOPE_BYTES;
        }
        let next_sep = usize::from(!current.is_empty());
        current_bytes += next_sep + item_bytes;
        current.push(item.clone());
    }
    if !current.is_empty() {
        batches.push(current);
    }
    Ok(batches)
}

fn repo_owner(repo: &str) -> &str {
    repo.split_once('/').map_or(repo, |(owner, _)| owner)
}

/// A stranger can open an issue on a public repo, and agents read task text over MCP.
fn written_by(issue: &GhIssue, owner: &str) -> bool {
    issue
        .user
        .as_ref()
        .is_some_and(|user| user.login.eq_ignore_ascii_case(owner))
}

/// Collects up to `limit` issues, leaving out pull requests and other people's issues.
fn paginate_issues<F>(owner: &str, limit: u32, mut fetch_page: F) -> Result<Vec<GhIssue>, String>
where
    F: FnMut(u32) -> Result<Vec<GhIssue>, String>,
{
    let cap = usize::try_from(limit).unwrap_or(1000).min(1000);
    let mut collected = Vec::new();
    for page in 1..=MAX_PAGES {
        let raw_items = fetch_page(page)?;
        let raw_len = raw_items.len();
        for item in raw_items {
            if item.pull_request.is_none() && written_by(&item, owner) {
                collected.push(item);
                if collected.len() >= cap {
                    return Ok(collected);
                }
            }
        }
        if raw_len < ISSUES_PER_PAGE {
            break;
        }
    }
    Ok(collected)
}

fn issues_endpoint(repo: &str, state: &str, page: u32) -> String {
    let owner = repo_owner(repo);
    format!(
        "repos/{repo}/issues?state={state}&creator={owner}&per_page={ISSUES_PER_PAGE}&page={page}"
    )
}

fn fetch_gh_issue_page(repo: &str, state: &str, page: u32) -> Result<Vec<GhIssue>, String> {
    let endpoint = issues_endpoint(repo, state, page);
    let output = Command::new("gh")
        .args(["api", &endpoint])
        .output()
        .map_err(|err| format!("failed to run `gh` CLI: {err}"))?;
    if !output.status.success() {
        let stderr = String::from_utf8_lossy(&output.stderr);
        let detail = stderr.trim();
        return Err(if detail.is_empty() {
            format!("`gh api {endpoint}` exited with {}", output.status)
        } else {
            format!("`gh api {endpoint}` failed: {detail}")
        });
    }
    serde_json::from_slice(&output.stdout)
        .map_err(|err| format!("failed to parse `gh` JSON output for {repo} page {page}: {err}"))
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
        let gh_issues = match paginate_issues(repo_owner(target_repo), limit, |page| {
            fetch_gh_issue_page(target_repo, state, page)
        }) {
            Ok(list) => list,
            Err(err) => return emit_error(json_mode, err),
        };
        let mapped = match map_gh_issues(target_repo, linked_para_id.as_deref(), &gh_issues) {
            Ok(list) => list,
            Err(err) => return emit_error(json_mode, err),
        };
        let batches = match chunk_sync_batches(&mapped, MAX_BATCH_ITEMS, MAX_BATCH_BYTES) {
            Ok(list) => list,
            Err(err) => return emit_error(json_mode, err),
        };
        let count = mapped.len();
        total_issues += count;
        let result = if batches.is_empty() {
            json!({ "skipped": true })
        } else {
            let mut accepted = 0u64;
            let mut updated = 0u64;
            let batch_count = batches.len();
            for batch in &batches {
                match client.sync_external_tasks(batch) {
                    Ok(val) => {
                        accepted += val.get("accepted").and_then(Value::as_u64).unwrap_or(0);
                        updated += val.get("updated").and_then(Value::as_u64).unwrap_or(0);
                    }
                    Err(err) => return emit_error(json_mode, err),
                }
            }
            json!({ "accepted": accepted, "updated": updated, "batches": batch_count })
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
    }

    #[test]
    fn map_gh_issues_supports_rest_html_url_skips_prs_and_truncates_at_8000()
    -> Result<(), Box<dyn std::error::Error>> {
        let long_body = "a".repeat(9000);
        let raw = json!([
            {
                "number": 12,
                "title": " Ship REST client ",
                "state": "open",
                "url": "https://api.github.com/repos/example/repo/issues/12",
                "html_url": "https://github.com/example/repo/issues/12",
                "body": long_body,
                "labels": [{"name": "p1"}]
            },
            {
                "number": 13,
                "title": "A PR",
                "state": "open",
                "html_url": "https://github.com/example/repo/pull/13",
                "pull_request": { "url": "https://api.github.com/repos/example/repo/pulls/13" }
            },
            {
                "number": 7,
                "title": "Old cleanup",
                "state": "closed",
                "html_url": "https://github.com/example/repo/issues/7",
                "body": "   ",
                "labels": []
            }
        ]);
        let parsed: Vec<GhIssue> = serde_json::from_value(raw)?;
        let mapped = map_gh_issues("example/repo", Some("para-1"), &parsed)?;
        assert_eq!(mapped.len(), 2);
        assert_eq!(
            mapped[0].external_url,
            "https://github.com/example/repo/issues/12"
        );
        assert_eq!(
            mapped[0].notes.as_deref().map(|s| s.chars().count()),
            Some(8000)
        );
        assert_eq!(mapped[0].status, TaskStatus::Todo);
        assert_eq!(mapped[0].priority, Some(1));
        assert_eq!(mapped[1].external_id, "example/repo#7");
        assert_eq!(mapped[1].status, TaskStatus::Done);
        Ok(())
    }

    #[test]
    fn paginate_issues_fetches_multiple_pages_skips_prs_and_caps_limit()
    -> Result<(), Box<dyn std::error::Error>> {
        let make = |n: u64, is_pr: bool| GhIssue {
            number: n,
            title: format!("Issue {n}"),
            state: "open".to_string(),
            url: format!("https://github.com/example/repo/issues/{n}"),
            body: None,
            labels: vec![],
            pull_request: is_pr.then(|| json!({})),
            user: Some(GhUser {
                login: "example".to_string(),
            }),
        };
        let mut calls = 0u32;
        let fetched = paginate_issues("example", 120, |page| {
            calls += 1;
            match page {
                1 => Ok((1..=100).map(|n| make(n, n % 10 == 0)).collect()), // 90 issues, 10 PRs
                2 => Ok((101..=160).map(|n| make(n, false)).collect()),     // 60 issues (< 100)
                _ => Err("unexpected extra page".to_string()),
            }
        })?;
        assert_eq!(calls, 2);
        assert_eq!(fetched.len(), 120);
        assert!(fetched.iter().all(|i| i.pull_request.is_none()));
        Ok(())
    }

    #[test]
    fn chunk_sync_batches_respects_item_and_byte_limits() -> Result<(), Box<dyn std::error::Error>>
    {
        let make_task = |n: usize, body_len: usize| ExternalTaskUpsert {
            external_source: "github".to_string(),
            external_id: format!("example/repo#{n}"),
            external_url: format!("https://github.com/example/repo/issues/{n}"),
            title: format!("Issue {n}"),
            notes: (body_len > 0).then(|| "x".repeat(body_len)),
            status: TaskStatus::Todo,
            priority: Some(3),
            para_item_id: None,
        };

        // 51 tiny items -> 50 + 1.
        let many: Vec<_> = (0..51).map(|n| make_task(n, 0)).collect();
        let by_count = chunk_sync_batches(&many, MAX_BATCH_ITEMS, MAX_BATCH_BYTES)?;
        assert_eq!(by_count.len(), 2);
        assert_eq!(by_count[0].len(), 50);
        assert_eq!(by_count[1].len(), 1);

        // 20 large items (~8 KiB each) -> split to stay <= 128 KiB.
        let heavy: Vec<_> = (0..20).map(|n| make_task(n, 8000)).collect();
        let by_bytes = chunk_sync_batches(&heavy, MAX_BATCH_ITEMS, MAX_BATCH_BYTES)?;
        assert!(by_bytes.len() >= 2);
        for batch in &by_bytes {
            let wire = serde_json::to_vec(&json!({ "tasks": batch }))?;
            assert!(wire.len() <= MAX_BATCH_BYTES);
        }

        // Single oversized item fails explicitly.
        let huge = vec![make_task(1, MAX_BATCH_BYTES + 100)];
        assert!(chunk_sync_batches(&huge, MAX_BATCH_ITEMS, MAX_BATCH_BYTES).is_err());
        Ok(())
    }

    #[test]
    fn only_the_repository_owners_issues_are_imported() -> Result<(), Box<dyn std::error::Error>> {
        let raw = |number: u64, user: Value| {
            json!({
                "number": number,
                "title": "Synthetic",
                "state": "open",
                "html_url": format!("https://github.com/Example/repo/issues/{number}"),
                "user": user,
                "author_association": "NONE"
            })
        };
        let page: Vec<GhIssue> = serde_json::from_value(json!([
            raw(1, json!({ "login": "stranger" })),
            raw(2, json!({ "login": "example" })),
            raw(3, Value::Null),
            raw(4, json!({ "login": "example-bot" })),
            raw(5, json!({ "login": "Example" })),
        ]))?;

        // Others' issues do not use up the limit.
        let fetched = paginate_issues(repo_owner("Example/repo"), 2, |_| Ok(page.clone()))?;
        let numbers: Vec<u64> = fetched.iter().map(|issue| issue.number).collect();
        assert_eq!(numbers, [2, 5]);
        assert_eq!(
            issues_endpoint("Example/repo", "all", 3),
            "repos/Example/repo/issues?state=all&creator=Example&per_page=100&page=3"
        );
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
            pull_request: None,
            user: None,
        }];
        assert!(map_gh_issues("example/repo", None, &bad).is_err());
    }

    #[test]
    fn validate_repo_name_checks_owner_slash_name() {
        assert!(validate_repo_name("owner/repo").is_ok());
        assert!(validate_repo_name("owner").is_err());
        assert!(validate_repo_name("owner/").is_err());
        assert!(validate_repo_name("/repo").is_err());
        assert!(validate_repo_name("../repo").is_err());
        assert!(validate_repo_name("a/b/c").is_err());
        assert!(validate_repo_name("a/b c").is_err());
    }
}
