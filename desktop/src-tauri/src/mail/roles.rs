//! What a mail folder is for (inbox, sent, drafts, archive, spam, trash) and what it is called on
//! screen. The table lives in `bespex/Data` (`folder-roles/v1/roles.json`, shared with Maillet
//! Android): the server's special-use flags (RFC 6154) win, then the last part of the folder path is
//! compared with the usual names, else the folder is one of the user's own and keeps its name.

use std::sync::{Arc, LazyLock, RwLock};

use anyhow::{bail, Result};
use serde::{Deserialize, Serialize};

use crate::base::data::{self, Dataset, Source};

pub const SOURCE: Source = Source {
    path: "folder-roles/v1/roles.json",
    cache: "folder-roles-v1.json",
    bundled: include_str!("../../data/folder-roles-v1.json"),
};

const ROLE_IDS: [&str; 6] = ["inbox", "sent", "drafts", "archive", "junk", "trash"];
/// Start of a path that only names the server's namespace: it falls away in names.
const PREFIXES: [&str; 4] = ["inbox", "[gmail]", "[google mail]", "folders"];

#[derive(Debug, Clone, Deserialize)]
pub struct Text {
    pub de: String,
    pub en: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Role {
    pub id: String,
    #[serde(default)]
    pub flags: Vec<String>,
    pub names: Vec<String>,
    pub display: Text,
}

#[derive(Debug, Clone, Deserialize, Default)]
struct Hidden {
    #[serde(default)]
    flags: Vec<String>,
    #[serde(default)]
    paths: Vec<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RolesList {
    schema: u32,
    updated: String,
    pub roles: Vec<Role>,
    #[serde(default)]
    hidden: Hidden,
}

impl Dataset for RolesList {
    /// Rejects the whole file when it breaks a rule of `roles.schema.json` or `roles.check.py`.
    fn parse(json: &str) -> Result<Self> {
        let list: RolesList = serde_json::from_str(json)?;
        if list.schema != 1 {
            bail!("schema must be 1, is {}", list.schema);
        }
        let mut seen_names: Vec<(&str, &str)> = vec![];
        let mut seen_flags: Vec<(&str, &str)> = vec![];
        for (i, r) in list.roles.iter().enumerate() {
            if !ROLE_IDS.contains(&r.id.as_str()) || list.roles[..i].iter().any(|o| o.id == r.id) {
                bail!("role {:?}: unknown or duplicate", r.id);
            }
            if r.names.is_empty() || r.display.de.is_empty() || r.display.en.is_empty() {
                bail!("role {}: names and display texts are required", r.id);
            }
            for n in &r.names {
                if *n != n.to_lowercase() || seen_names.iter().any(|(name, role)| name == n && *role != r.id) {
                    bail!("role {}: name {n:?} must be lower case and belong to one role", r.id);
                }
                seen_names.push((n, &r.id));
            }
            for f in r.flags.iter().chain(&list.hidden.flags) {
                if !f.starts_with('\\') || f.len() < 2 {
                    bail!("role {}: flag {f:?} must look like \\Sent", r.id);
                }
            }
            for f in &r.flags {
                if seen_flags.iter().any(|(flag, role)| flag == f && *role != r.id) {
                    bail!("role {}: flag {f} belongs to another role", r.id);
                }
                seen_flags.push((f, &r.id));
            }
        }
        if !list.roles.iter().any(|r| r.id == "inbox") {
            bail!("the role inbox is missing");
        }
        if list.hidden.paths.iter().any(|p| *p != p.to_lowercase()) {
            bail!("hidden paths must be lower case");
        }
        Ok(list)
    }

    fn updated(&self) -> &str {
        &self.updated
    }
}

static CURRENT: LazyLock<RwLock<Arc<RolesList>>> = LazyLock::new(|| RwLock::new(Arc::new(data::load_local(&SOURCE))));

/// The table in use: the shipped copy or the cache at the start, a fresh one after [`refresh`].
pub fn current() -> Arc<RolesList> {
    CURRENT.read().unwrap().clone()
}

/// Fetches the table from `Data` (in the background at the start); keeps the one in use on failure.
pub async fn refresh() {
    let fresh: RolesList = data::load(&SOURCE).await;
    *CURRENT.write().unwrap() = Arc::new(fresh);
}

impl RolesList {
    /// Usual names (lower case) of a role, e.g. for finding the archive folder.
    pub fn names_of(&self, role: &str) -> Vec<String> {
        self.roles.iter().filter(|r| r.id == role).flat_map(|r| r.names.iter().cloned()).collect()
    }
}

/// A folder as the server lists it.
#[derive(Debug, Clone)]
pub struct RawFolder {
    pub name: String,
    pub delimiter: Option<String>,
    /// Attributes such as `\Sent`, `\Noselect`.
    pub flags: Vec<String>,
}

/// A folder as the window shows it.
#[derive(Debug, Clone, Serialize, PartialEq)]
pub struct Folder {
    pub path: String,
    pub delimiter: String,
    pub role: Option<String>,
    /// The name of the role in the app's language, or the last part of the path.
    pub name: String,
    /// The name with its parents, e.g. `Projects › Atlas`; the role's name for role folders.
    pub label: String,
    /// The folder this one sits in, if that is a folder of the user's own.
    pub parent: Option<String>,
    pub selectable: bool,
}

fn segments<'a>(name: &'a str, delimiter: &str) -> Vec<&'a str> {
    if delimiter.is_empty() { name.split(['/', '.']).collect() } else { name.split(delimiter).collect() }
}

fn leaf(f: &RawFolder) -> &str {
    segments(&f.name, f.delimiter.as_deref().unwrap_or("")).last().copied().unwrap_or("")
}

fn has_flag(f: &RawFolder, flag: &str) -> bool {
    f.flags.iter().any(|x| x.eq_ignore_ascii_case(flag))
}

/// Folders that apps do not list: Gmail's starred and important views.
fn is_hidden(list: &RolesList, f: &RawFolder) -> bool {
    // The folder of the shared settings (A61) is Maillet's own, not one to show or to file into.
    crate::base::shared::is_settings_folder(&f.name) || list.hidden.flags.iter().any(|h| has_flag(f, h)) || list.hidden.paths.contains(&f.name.to_lowercase())
}

/// Finds the folder of each role (flags first, then names, the shallowest wins), hides the virtual
/// folders, and names the rest. `mailbox` is the watched folder (the inbox of the account).
pub fn classify(list: &RolesList, folders: &[RawFolder], mailbox: &str, lang: &str) -> Vec<Folder> {
    let visible: Vec<&RawFolder> = folders.iter().filter(|f| !is_hidden(list, f)).collect();
    let depth = |f: &RawFolder| segments(&f.name, f.delimiter.as_deref().unwrap_or("")).len();
    let mut role_of: Vec<Option<&str>> = vec![None; visible.len()];
    for r in &list.roles {
        let mut found = None;
        if r.id == "inbox" {
            found = visible.iter().position(|f| f.name == mailbox).or_else(|| visible.iter().position(|f| f.name.eq_ignore_ascii_case("inbox")));
        }
        for flag in &r.flags {
            if found.is_some() {
                break;
            }
            found = visible.iter().enumerate().position(|(i, f)| role_of[i].is_none() && has_flag(f, flag));
        }
        if found.is_none() && r.id != "inbox" {
            found = visible
                .iter()
                .enumerate()
                .filter(|(i, f)| role_of[*i].is_none() && !has_flag(f, "\\Noselect") && r.names.contains(&leaf(f).to_lowercase()))
                .min_by_key(|(_, f)| depth(f))
                .map(|(i, _)| i);
        }
        if let Some(i) = found {
            role_of[i] = Some(&r.id);
        }
    }
    let name_of = |role: &str| list.roles.iter().find(|r| r.id == role).map(|r| if lang == "de" { r.display.de.clone() } else { r.display.en.clone() }).unwrap_or_default();
    let is_prefix_only = |f: &RawFolder| has_flag(f, "\\Noselect") && PREFIXES.contains(&f.name.to_lowercase().as_str());
    let paths: Vec<&str> = visible.iter().map(|f| f.name.as_str()).collect();
    visible
        .iter()
        .enumerate()
        .filter(|(_, f)| !is_prefix_only(f))
        .map(|(i, f)| {
            let delim = f.delimiter.clone().unwrap_or_default();
            let mut segs = segments(&f.name, &delim);
            // A namespace in front of the folder's own name is no part of its name.
            while segs.len() > 1 && PREFIXES.contains(&segs[0].to_lowercase().as_str()) {
                segs.remove(0);
            }
            let parent = (segs.len() > 1)
                .then(|| f.name.rsplit_once(if delim.is_empty() { '/' } else { delim.chars().next().unwrap_or('/') }).map(|(p, _)| p.to_string()))
                .flatten()
                .filter(|p| paths.contains(&p.as_str()) && !PREFIXES.contains(&p.to_lowercase().as_str()));
            let role = role_of[i].map(str::to_string);
            let own = segs.last().copied().unwrap_or("").to_string();
            let (name, label) = match &role {
                Some(r) => (name_of(r), name_of(r)),
                None => (own, segs.join(" › ")),
            };
            Folder { path: f.name.clone(), delimiter: delim, role, name, label, parent, selectable: !has_flag(f, "\\Noselect") }
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn raw(name: &str, delim: &str, flags: &[&str]) -> RawFolder {
        RawFolder { name: name.into(), delimiter: Some(delim.into()), flags: flags.iter().map(|s| s.to_string()).collect() }
    }
    fn roles() -> RolesList {
        RolesList::parse(SOURCE.bundled).unwrap()
    }
    fn role<'a>(fs: &'a [Folder], r: &str) -> Option<&'a str> {
        fs.iter().find(|f| f.role.as_deref() == Some(r)).map(|f| f.path.as_str())
    }

    #[test]
    fn test_the_shipped_table_is_valid() {
        let l = roles();
        assert!(l.names_of("archive").contains(&"archiv".to_string()));
    }

    #[test]
    fn test_a_broken_table_is_rejected() {
        let bad = SOURCE.bundled.replace("\"inbox\",\n      \"names\"", "\"nothing\",\n      \"names\"");
        assert!(RolesList::parse(&bad).is_err());
        assert!(RolesList::parse(&SOURCE.bundled.replace("\"schema\": 1", "\"schema\": 2")).is_err());
        assert!(RolesList::parse("{").is_err());
    }

    #[test]
    fn test_flags_win_over_names() {
        let fs = [
            raw("INBOX", "/", &[]),
            raw("Entwürfe", "/", &[]),
            raw("Eigener Entwurf", "/", &["\\Drafts"]),
            raw("Sent", "/", &["\\Sent"]),
            raw("Gesendet", "/", &[]),
        ];
        let out = classify(&roles(), &fs, "INBOX", "de");
        assert_eq!(role(&out, "drafts"), Some("Eigener Entwurf"));
        assert_eq!(role(&out, "sent"), Some("Sent"));
        // The other folder with a known name stays a folder of the user's own.
        assert!(out.iter().any(|f| f.path == "Gesendet" && f.role.is_none()));
    }

    #[test]
    fn test_names_of_common_services() {
        for (inbox, sent, trash, delim) in [("INBOX", "Sent Items", "Deleted Items", "/"), ("INBOX", "INBOX.Sent", "INBOX.Trash", "."), ("INBOX", "Gesendete Objekte", "Papierkorb", "/")] {
            let fs = [raw(inbox, delim, &[]), raw(sent, delim, &[]), raw(trash, delim, &[])];
            let out = classify(&roles(), &fs, "INBOX", "en");
            assert_eq!(role(&out, "inbox"), Some("INBOX"));
            assert_eq!(role(&out, "sent"), Some(sent), "{sent}");
            assert_eq!(role(&out, "trash"), Some(trash), "{trash}");
        }
    }

    #[test]
    fn test_gmail_hides_starred_and_names_the_rest() {
        let fs = [
            raw("INBOX", "/", &[]),
            raw("[Gmail]", "/", &["\\Noselect"]),
            raw("[Gmail]/Sent Mail", "/", &["\\Sent"]),
            raw("[Gmail]/All Mail", "/", &["\\All"]),
            raw("[Gmail]/Starred", "/", &["\\Flagged"]),
            raw("[Gmail]/Important", "/", &["\\Important"]),
            raw("[Gmail]/Spam", "/", &["\\Junk"]),
            raw("Reisen", "/", &[]),
        ];
        let out = classify(&roles(), &fs, "INBOX", "de");
        assert!(out.iter().all(|f| f.path != "[Gmail]" && f.path != "[Gmail]/Starred" && f.path != "[Gmail]/Important"));
        assert_eq!(role(&out, "archive"), Some("[Gmail]/All Mail"));
        assert_eq!(out.iter().find(|f| f.role.as_deref() == Some("junk")).unwrap().name, "Spam");
        assert_eq!(out.iter().find(|f| f.path == "[Gmail]/Sent Mail").unwrap().name, "Gesendet");
    }

    #[test]
    fn test_own_folders_keep_names_and_parents() {
        let fs = [raw("INBOX", ".", &[]), raw("INBOX.Projekte", ".", &[]), raw("INBOX.Projekte.Atlas", ".", &[]), raw("Folders/Belege", "/", &[]), raw("Folders", "/", &["\\Noselect"])];
        let out = classify(&roles(), &fs, "INBOX", "de");
        let atlas = out.iter().find(|f| f.path == "INBOX.Projekte.Atlas").unwrap();
        assert_eq!((atlas.name.as_str(), atlas.label.as_str()), ("Atlas", "Projekte › Atlas"));
        assert_eq!(atlas.parent.as_deref(), Some("INBOX.Projekte"));
        assert_eq!(out.iter().find(|f| f.path == "INBOX.Projekte").unwrap().parent, None);
        let belege = out.iter().find(|f| f.path == "Folders/Belege").unwrap();
        assert_eq!((belege.label.as_str(), belege.parent.clone()), ("Belege", None));
        assert!(out.iter().all(|f| f.path != "Folders"));
    }

    #[test]
    fn test_the_shallowest_folder_with_a_name_is_the_role() {
        let fs = [raw("INBOX", "/", &[]), raw("Projekte/Archiv", "/", &[]), raw("Archiv", "/", &[])];
        let out = classify(&roles(), &fs, "INBOX", "de");
        assert_eq!(role(&out, "archive"), Some("Archiv"));
    }
}
