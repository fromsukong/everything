//! Removes the parts of an address that tend to carry secrets before anything is stored.

use url::Url;

const MAX_URL_CHARS: usize = 2_048;
const MAX_TITLE_CHARS: usize = 300;

/// `raw` without query, fragment or userinfo; `None` unless it is http(s).
pub(crate) fn clean_url(raw: &str) -> Option<String> {
    let mut url = Url::parse(raw).ok()?;
    if !matches!(url.scheme(), "http" | "https") {
        return None;
    }
    url.set_query(None);
    url.set_fragment(None);
    url.set_username("").ok()?;
    url.set_password(None).ok()?;
    Some(url.as_str().chars().take(MAX_URL_CHARS).collect())
}

/// A browser may title an untitled page with its address, so titles are cleaned too.
pub(crate) fn clean_title(title: &str, raw_url: &str) -> String {
    if repeats_stripped_parts(title, raw_url) {
        return String::new();
    }
    let words: Vec<String> = title
        .split_whitespace()
        .filter_map(|word| {
            if word.contains("://") {
                clean_url(word)
            } else {
                Some(word.to_string())
            }
        })
        .collect();
    words.join(" ").chars().take(MAX_TITLE_CHARS).collect()
}

fn repeats_stripped_parts(title: &str, raw_url: &str) -> bool {
    let Ok(url) = Url::parse(raw_url) else {
        return false;
    };
    let has = |mark: char, part: Option<&str>| {
        part.is_some_and(|p| !p.is_empty() && title.contains(&format!("{mark}{p}")))
    };
    has('?', url.query())
        || has('#', url.fragment())
        || url
            .password()
            .is_some_and(|p| !p.is_empty() && title.contains(p))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strips_query_fragment_and_userinfo() {
        assert_eq!(
            clean_url("https://user:secret@Example.com:8443/a/b?token=1#frag").as_deref(),
            Some("https://example.com:8443/a/b")
        );
        assert_eq!(
            clean_url("http://user@example.com?q=1").as_deref(),
            Some("http://example.com/")
        );
    }

    #[test]
    fn keeps_only_http_and_https() {
        for raw in [
            "file:///tmp/a",
            "chrome://settings",
            "about:blank",
            "data:text/plain,hi",
            "ftp://example.com/x",
            "not a url",
        ] {
            assert_eq!(clean_url(raw), None);
        }
    }

    #[test]
    fn caps_long_urls() {
        let raw = format!("https://example.com/{}", "a".repeat(5_000));
        assert_eq!(clean_url(&raw).map(|u| u.len()), Some(MAX_URL_CHARS));
    }

    #[test]
    fn titles_never_bring_back_stripped_parts() {
        let raw = "https://example.com/cb?code=abc#state";
        assert_eq!(clean_title("example.com/cb?code=abc", raw), "");
        assert_eq!(
            clean_title("Go to https://u:p@example.com/x?code=zzz now", raw),
            "Go to https://example.com/x now"
        );
        assert_eq!(clean_title("What is state? ", raw), "What is state?");
        let long = "ก".repeat(400);
        assert_eq!(clean_title(&long, raw).chars().count(), MAX_TITLE_CHARS);
    }
}
