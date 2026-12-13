//! Shared data files of the be spex apps (`bespex/Data`): a copy ships with the app, the last good
//! download is cached, and a fresh one is fetched from the `main` branch. The newest valid one wins;
//! offline, or with a broken download, the app runs on what it has. Data only, never instructions:
//! every file goes through the parser of its dataset, which rejects it as a whole if it breaks a rule.

use std::path::Path;
use std::time::Duration;

use anyhow::Result;

use super::config;

const BASE_URL: &str = "https://raw.githubusercontent.com/bespex/Data/main/";
const FETCH_TIMEOUT: Duration = Duration::from_secs(10);
/// The files are a few kilobytes; larger answers are refused.
pub const MAX_SIZE: usize = 512 * 1024;

/// One dataset file: where it lives in `Data`, its cache name and the copy shipped with the app.
pub struct Source {
    /// Path below the `main` branch, e.g. `folder-roles/v1/roles.json`.
    pub path: &'static str,
    /// File name in the config folder for the last good download.
    pub cache: &'static str,
    pub bundled: &'static str,
}

/// A parsed dataset with the date of its last change (`YYYY-MM-DD`, compared as text).
pub trait Dataset: Sized {
    fn parse(json: &str) -> Result<Self>;
    fn updated(&self) -> &str;
}

/// The shipped copy; a build with a broken one is a bug (tests check it).
pub fn bundled<T: Dataset>(source: &Source) -> T {
    T::parse(source.bundled).expect("the bundled data file is valid")
}

/// Picks the newest of shipped copy, cached download and fresh download; on equal dates the fresher
/// source wins. Files that fail to parse are skipped (and a bad cache is ignored).
pub fn newest<T: Dataset>(source: &Source, cached: Option<&str>, fetched: Option<&str>) -> T {
    let candidates = [fetched, cached, Some(source.bundled)];
    let mut best: Option<T> = None;
    for json in candidates.into_iter().flatten() {
        match T::parse(json) {
            Ok(list) if best.as_ref().is_none_or(|b| list.updated() > b.updated()) => best = Some(list),
            Ok(_) => {}
            Err(e) => tracing::warn!("{}: ignored ({e:#})", source.path),
        }
    }
    best.unwrap_or_else(|| bundled(source))
}

async fn fetch(path: &str) -> Result<String> {
    let client = reqwest::Client::builder().timeout(FETCH_TIMEOUT).user_agent(concat!("Maillet/", env!("CARGO_PKG_VERSION"))).build()?;
    let resp = client.get(format!("{BASE_URL}{path}")).send().await?.error_for_status()?;
    if resp.content_length().is_some_and(|n| n as usize > MAX_SIZE) {
        anyhow::bail!("answer is larger than {MAX_SIZE} bytes");
    }
    let text = resp.text().await?;
    anyhow::ensure!(text.len() <= MAX_SIZE, "answer is larger than {MAX_SIZE} bytes");
    Ok(text)
}

fn read_cache(dir: &Path, source: &Source) -> Option<String> {
    std::fs::read_to_string(dir.join(source.cache)).ok().filter(|s| s.len() <= MAX_SIZE)
}

/// Loads a dataset: fetches the fresh file (and caches it if it is valid), then picks the newest.
/// Never fails; without network the cache or the shipped copy is used.
pub async fn load<T: Dataset>(source: &Source) -> T {
    let dir = config::config_dir().ok();
    let cached = dir.as_deref().and_then(|d| read_cache(d, source));
    let fetched = match fetch(source.path).await {
        Ok(json) => match T::parse(&json) {
            Ok(_) => {
                if let Some(d) = dir.as_deref() {
                    if let Err(e) = std::fs::write(d.join(source.cache), &json) {
                        tracing::warn!("{}: cache not written: {e}", source.path);
                    }
                }
                Some(json)
            }
            Err(e) => {
                tracing::warn!("{}: download rejected ({e:#})", source.path);
                None
            }
        },
        Err(e) => {
            tracing::info!("{}: not fetched ({e:#}), using the copy at hand", source.path);
            None
        }
    };
    newest(source, cached.as_deref(), fetched.as_deref())
}

/// Like [`load`], but only from the shipped copy and the cache, without any network: for the start.
pub fn load_local<T: Dataset>(source: &Source) -> T {
    let cached = config::config_dir().ok().and_then(|d| read_cache(&d, source));
    newest(source, cached.as_deref(), None)
}

#[cfg(test)]
mod tests {
    use super::*;
    use anyhow::Context;

    struct Doc(String, String);
    impl Dataset for Doc {
        fn parse(json: &str) -> Result<Self> {
            let (date, name) = json.split_once(':').context("no colon")?;
            Ok(Doc(date.to_string(), name.to_string()))
        }
        fn updated(&self) -> &str {
            &self.0
        }
    }
    fn src(bundled: &'static str) -> Source {
        Source { path: "x/v1/x.json", cache: "x.json", bundled }
    }

    #[test]
    fn test_the_newest_valid_file_wins() {
        let s = src("2026-01-01:shipped");
        assert_eq!(newest::<Doc>(&s, None, None).1, "shipped");
        assert_eq!(newest::<Doc>(&s, Some("2026-02-01:cache"), None).1, "cache");
        assert_eq!(newest::<Doc>(&s, Some("2026-02-01:cache"), Some("2026-03-01:fresh")).1, "fresh");
        // An older download does not replace a newer copy.
        assert_eq!(newest::<Doc>(&s, Some("2026-02-01:cache"), Some("2025-12-01:old")).1, "cache");
        // Same date: the fresher source.
        assert_eq!(newest::<Doc>(&s, None, Some("2026-01-01:fresh")).1, "fresh");
    }

    #[test]
    fn test_broken_files_are_skipped() {
        let s = src("2026-01-01:shipped");
        assert_eq!(newest::<Doc>(&s, Some("garbage"), Some("also garbage")).1, "shipped");
    }
}
