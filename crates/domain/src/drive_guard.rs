use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use unicode_normalization::UnicodeNormalization;

const SHORTCUT_MIME: &str = "application/vnd.google-apps.shortcut";

const DENIED_EXACT_NAMES: &[&str] = &["ssh", "gpg", "keys", "certs", "wallets"];

const DENIED_EXTENSIONS: &[&str] = &[
    "jks",
    "keystore",
    "key",
    "pem",
    "p12",
    "pfx",
    "p8",
    "ppk",
    "kdbx",
    "gpg",
    "asc",
    "age",
    "ovpn",
    "der",
    "crt",
    "mobileprovision",
    "tfstate",
    "tfvars",
];

const DENIED_SUBSTRINGS: &[&str] = &[
    "password",
    "passwd",
    "รหัสผ่าน",
    "secret",
    "secrets",
    "recovery",
    "backup-code",
    "backup_code",
    "backupcode",
    "2fa",
    "otp",
    "seed phrase",
    "mnemonic",
    "wallet.dat",
    "keepass",
    "bitwarden",
    "1password",
    "keystore",
    "api-key",
    "api_key",
    "service_account",
    "service-account",
    "client_secret",
    "private_key",
    "private-key",
    "credentials",
    "token.json",
    "google-services.json",
    "setup-signing",
    "everything-backups",
    "id_rsa",
    "id_ed25519",
    ".ssh",
    ".gnupg",
    ".npmrc",
    ".netrc",
    ".pypirc",
    ".envrc",
    "oauth",
];

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DriveNodeMetadata {
    pub id: String,
    pub name: String,
    pub mime_type: String,
    pub parents: Vec<String>,
    #[serde(default)]
    pub trashed: bool,
    #[serde(default)]
    pub drive_id: Option<String>,
    #[serde(default)]
    pub shortcut_target_id: Option<String>,
}

fn is_invisible_or_control(c: char) -> bool {
    matches!(c, '\u{200B}'..='\u{200F}' | '\u{202A}'..='\u{202E}' | '\u{2060}'..='\u{206F}' | '\u{FEFF}')
        || c.is_control()
}

fn normalize_text(raw: &str) -> String {
    raw.nfkc()
        .filter(|&c| !is_invisible_or_control(c))
        .collect::<String>()
        .trim()
        .to_lowercase()
}

fn is_blocked_node(node: &DriveNodeMetadata) -> bool {
    node.trashed
        || node.drive_id.is_some()
        || node.shortcut_target_id.is_some()
        || is_denied_drive_entry(&node.name, &node.mime_type)
}

pub fn is_denied_drive_entry(name: &str, mime_type: &str) -> bool {
    let lower = normalize_text(name);
    let mime = normalize_text(mime_type);

    if mime == SHORTCUT_MIME {
        return true;
    }
    if lower == ".env" || lower.starts_with(".env.") || lower.ends_with(".env") {
        return true;
    }
    if DENIED_EXACT_NAMES.contains(&lower.as_str()) {
        return true;
    }
    if lower
        .split('.')
        .next()
        .is_some_and(|stem| DENIED_EXACT_NAMES.contains(&stem))
    {
        return true;
    }
    if lower
        .split('.')
        .skip(1)
        .any(|seg| !seg.is_empty() && DENIED_EXTENSIONS.contains(&seg))
    {
        return true;
    }
    DENIED_SUBSTRINGS
        .iter()
        .any(|needle| lower.contains(needle))
}

pub fn is_allowed_drive_node(
    node: &DriveNodeMetadata,
    lookup: &HashMap<String, DriveNodeMetadata>,
    root_id: &str,
) -> bool {
    if root_id.trim().is_empty() || is_blocked_node(node) {
        return false;
    }
    if lookup.get(root_id).is_some_and(is_blocked_node) {
        return false;
    }
    if node.id == root_id {
        return true;
    }

    let mut visited = HashSet::new();
    visited.insert(node.id.as_str());
    let mut stack: Vec<&str> = node.parents.iter().map(String::as_str).collect();
    let mut reached_root = false;

    while let Some(parent_id) = stack.pop() {
        if parent_id == root_id {
            reached_root = true;
            continue;
        }
        if !visited.insert(parent_id) {
            continue;
        }
        let Some(parent) = lookup.get(parent_id) else {
            return false;
        };
        if is_blocked_node(parent) {
            return false;
        }
        for gp in &parent.parents {
            if !visited.contains(gp.as_str()) {
                stack.push(gp.as_str());
            }
        }
    }
    reached_root
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = "root-para-id";
    const FOLDER: &str = "application/vnd.google-apps.folder";
    const FILE: &str = "text/plain";

    fn node(id: &str, name: &str, mime: &str, parents: &[&str]) -> DriveNodeMetadata {
        DriveNodeMetadata {
            id: id.to_string(),
            name: name.to_string(),
            mime_type: mime.to_string(),
            parents: parents.iter().map(|s| (*s).to_string()).collect(),
            trashed: false,
            drive_id: None,
            shortcut_target_id: None,
        }
    }

    fn base_lookup() -> HashMap<String, DriveNodeMetadata> {
        let mut map = HashMap::new();
        map.insert(
            ROOT.to_string(),
            node(ROOT, "0 PARA", FOLDER, &["my-drive"]),
        );
        map.insert(
            "proj".to_string(),
            node("proj", "1 Project", FOLDER, &[ROOT]),
        );
        map.insert("pw".to_string(), node("pw", "Password", FOLDER, &[ROOT]));
        map
    }

    #[test]
    fn denylist_normalizes_unicode_bidi_and_control_chars() {
        assert!(is_denied_drive_entry(
            "\u{200B}Ｐａｓｓｗｏｒｄ\u{FEFF}",
            FOLDER
        ));
        assert!(is_denied_drive_entry("sample.\u{202E}jks", FILE));
        assert!(is_denied_drive_entry("sec\nret.txt", FILE));
        assert!(is_denied_drive_entry("รหัสผ่านธนาคาร.txt", FILE));
        assert!(is_denied_drive_entry(
            "notes.txt",
            "APPLICATION/VND.GOOGLE-APPS.SHORTCUT"
        ));
    }

    #[test]
    fn denylist_catches_segments_extensions_exact_names_and_dotfiles() {
        let denied = [
            ("sample-release.jks", FILE),
            ("sample-release.jks.bak", FILE),
            ("sample.pem.old", FILE),
            ("keys.zip", FILE),
            ("ssh", FOLDER),
            ("certs", FOLDER),
            ("wallets", FOLDER),
            ("gpg", FOLDER),
            ("archive.tar.age", FILE),
            ("prod.tfstate", FILE),
            ("vars.tfvars", FILE),
            ("vpn.ovpn", FILE),
            ("vault.kdbx", FILE),
            (".env", FILE),
            (".env.local", FILE),
            ("backup.env", FILE),
            ("google-services.json", FILE),
            ("token.json", FILE),
            ("setup-signing.sh", FILE),
            ("everything-backups", FOLDER),
            ("2fa-backup-code.txt", FILE),
            ("oauth-client_secret.json", FILE),
            ("id_ed25519", FILE),
            (".npmrc", FILE),
        ];
        for (name, mime) in denied {
            assert!(is_denied_drive_entry(name, mime), "expected denied: {name}");
        }
        assert!(!is_denied_drive_entry("weekly-plan.md", FILE));
        assert!(!is_denied_drive_entry("age-notes.md", FILE));
        assert!(!is_denied_drive_entry("ssh-guide.md", FILE));
    }

    #[test]
    fn rejects_empty_root_trashed_shared_drive_and_shortcuts() {
        let lookup = base_lookup();
        let ok = node("f1", "notes.md", FILE, &["proj"]);
        assert!(is_allowed_drive_node(&ok, &lookup, ROOT));
        assert!(!is_allowed_drive_node(&ok, &lookup, ""));
        assert!(!is_allowed_drive_node(&ok, &lookup, "   "));

        let mut trashed = ok.clone();
        trashed.trashed = true;
        assert!(!is_allowed_drive_node(&trashed, &lookup, ROOT));

        let mut shared = ok.clone();
        shared.drive_id = Some("shared-drive-1".to_string());
        assert!(!is_allowed_drive_node(&shared, &lookup, ROOT));

        let mut shortcut = ok;
        shortcut.shortcut_target_id = Some("target-1".to_string());
        assert!(!is_allowed_drive_node(&shortcut, &lookup, ROOT));
    }

    #[test]
    fn fails_closed_on_multi_parent_denied_missing_and_unreachable_ancestors() {
        let mut lookup = base_lookup();
        let multi_denied = node("m1", "notes.md", FILE, &[ROOT, "pw"]);
        assert!(!is_allowed_drive_node(&multi_denied, &lookup, ROOT));

        let multi_missing = node("m2", "notes.md", FILE, &[ROOT, "missing"]);
        assert!(!is_allowed_drive_node(&multi_missing, &lookup, ROOT));

        let orphan = node("o1", "notes.md", FILE, &[]);
        assert!(!is_allowed_drive_node(&orphan, &lookup, ROOT));

        lookup.insert("cyc-a".to_string(), node("cyc-a", "A", FOLDER, &["cyc-b"]));
        lookup.insert("cyc-b".to_string(), node("cyc-b", "B", FOLDER, &["cyc-a"]));
        assert!(!is_allowed_drive_node(
            &node("c1", "n.md", FILE, &["cyc-a"]),
            &lookup,
            ROOT
        ));

        let mut bad_root_lookup = base_lookup();
        if let Some(root) = bad_root_lookup.get_mut(ROOT) {
            root.trashed = true;
        }
        assert!(!is_allowed_drive_node(
            &node("f2", "n.md", FILE, &["proj"]),
            &bad_root_lookup,
            ROOT
        ));
    }
}
