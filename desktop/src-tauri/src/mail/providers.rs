//! Mail services Maillet can set up from an address alone (server names, ports, sign-in kind).
//! The list lives in `bespex/Data` (`mail-providers/v1/providers.json`, shared with Maillet Android).
//! The address never leaves the computer: the list is fetched whole and searched here.

use std::sync::{Arc, LazyLock, RwLock};

use anyhow::{bail, Result};
use serde::{Deserialize, Serialize};

use crate::base::config::Security;
use crate::base::data::{self, Dataset, Source};

pub const SOURCE: Source = Source {
    path: "mail-providers/v1/providers.json",
    cache: "mail-providers-v1.json",
    bundled: include_str!("../../data/mail-providers-v1.json"),
};

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct Text {
    pub de: String,
    pub en: String,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct Server {
    pub host: String,
    pub port: u16,
    pub security: Security,
}

#[derive(Debug, Clone, Copy, Deserialize, Serialize, PartialEq)]
#[serde(rename_all = "kebab-case")]
pub enum Method {
    Password,
    AppPassword,
    Oauth2,
}

#[derive(Debug, Clone, Copy, Deserialize, Serialize, PartialEq)]
#[serde(rename_all = "kebab-case")]
pub enum Username {
    Address,
    LocalPart,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct Auth {
    pub method: Method,
    pub username: Username,
}

#[derive(Debug, Clone, Default, Deserialize, Serialize)]
pub struct Links {
    pub app_password: Option<String>,
    pub docs: Option<String>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct Provider {
    pub id: String,
    pub name: String,
    pub domains: Vec<String>,
    pub imap: Server,
    pub smtp: Server,
    pub auth: Auth,
    pub note: Option<Text>,
    #[serde(default)]
    pub links: Links,
    pub archive_folder: Option<String>,
    pub tested: bool,
    pub checked: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProviderList {
    schema: u32,
    updated: String,
    pub providers: Vec<Provider>,
}

fn is_host(h: &str) -> bool {
    h.contains('.') && h.split('.').all(|p| !p.is_empty() && p.len() <= 63 && !p.starts_with('-') && !p.ends_with('-') && p.chars().all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '-'))
}

fn is_https(u: &str) -> bool {
    u.strip_prefix("https://").is_some_and(|r| !r.is_empty() && !r.contains(char::is_whitespace))
}

impl Dataset for ProviderList {
    /// A broken known field rejects the whole file; unknown fields are skipped by serde, and a
    /// provider with a way to sign in that this version does not know is left out.
    fn parse(json: &str) -> Result<Self> {
        let mut raw: serde_json::Value = serde_json::from_str(json)?;
        if let Some(all) = raw.get_mut("providers").and_then(|p| p.as_array_mut()) {
            all.retain(|p| {
                let unknown = |key: &str, known: &[&str]| p["auth"][key].as_str().is_some_and(|v| !known.contains(&v));
                !unknown("method", &["password", "app-password", "oauth2"]) && !unknown("username", &["address", "local-part"])
            });
        }
        let list: ProviderList = serde_json::from_value(raw)?;
        if list.schema != 1 {
            bail!("schema must be 1, is {}", list.schema);
        }
        let mut domains: Vec<&str> = vec![];
        for (i, p) in list.providers.iter().enumerate() {
            if p.id.is_empty() || p.name.is_empty() || list.providers[..i].iter().any(|o| o.id == p.id) {
                bail!("provider {:?}: empty or duplicate id/name", p.id);
            }
            if p.domains.is_empty() {
                bail!("{}: no domains", p.id);
            }
            for d in &p.domains {
                if !is_host(d) || domains.contains(&d.as_str()) {
                    bail!("{}: domain {d:?} is invalid or used twice", p.id);
                }
                domains.push(d);
            }
            for s in [&p.imap, &p.smtp] {
                if !is_host(&s.host) || s.port == 0 {
                    bail!("{}: server {:?}:{} is invalid", p.id, s.host, s.port);
                }
            }
            if let Some(n) = &p.note {
                if n.de.is_empty() || n.en.is_empty() {
                    bail!("{}: note needs both languages", p.id);
                }
            }
            for u in [&p.links.app_password, &p.links.docs].into_iter().flatten() {
                if !is_https(u) {
                    bail!("{}: link {u:?} must be https", p.id);
                }
            }
            match p.auth.method {
                Method::AppPassword if p.links.app_password.is_none() && p.note.is_none() => bail!("{}: an app-password provider needs a note or link", p.id),
                Method::Oauth2 if p.note.is_none() => bail!("{}: an oauth2 provider needs a note", p.id),
                _ => {}
            }
            if p.tested && p.checked.is_none() {
                bail!("{}: tested without a checked date", p.id);
            }
        }
        Ok(list)
    }

    fn updated(&self) -> &str {
        &self.updated
    }
}

static CURRENT: LazyLock<RwLock<Arc<ProviderList>>> = LazyLock::new(|| RwLock::new(Arc::new(data::load_local(&SOURCE))));

/// The list in use: the shipped copy or the cache at the start, a fresh one after [`refresh`].
pub fn current() -> Arc<ProviderList> {
    CURRENT.read().unwrap().clone()
}

pub async fn refresh() {
    let fresh: ProviderList = data::load(&SOURCE).await;
    *CURRENT.write().unwrap() = Arc::new(fresh);
}

/// Services of the shared list that are no goal of Maillet: neither offered nor filled in. Accounts set up by hand work.
const LEFT_OUT: [&str; 1] = ["icloud"];

impl ProviderList {
    /// What "Add account" offers: every service Maillet can sign in to with a password.
    pub fn offered(&self) -> impl Iterator<Item = &Provider> {
        self.providers.iter().filter(|p| p.auth.method != Method::Oauth2 && !LEFT_OUT.contains(&p.id.as_str()))
    }

    /// The provider whose domains contain the part after `@` of `address`; also one Maillet cannot sign in to, to say so.
    pub fn find(&self, address: &str) -> Option<&Provider> {
        let domain = address.trim().rsplit_once('@')?.1.trim().to_lowercase();
        self.providers.iter().find(|p| p.domains.contains(&domain) && !LEFT_OUT.contains(&p.id.as_str()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn list() -> ProviderList {
        ProviderList::parse(SOURCE.bundled).unwrap()
    }

    #[test]
    fn test_the_shipped_list_is_valid_and_finds_by_domain() {
        let l = list();
        assert_eq!(l.find("Anna@GMail.com").unwrap().id, "gmail");
        assert_eq!(l.find(" x@googlemail.com ").unwrap().id, "gmail");
        assert!(l.find("x@example.org").is_none());
        assert!(l.find("no-at-sign").is_none());
        assert_eq!(l.find("a@outlook.de").unwrap().auth.method, Method::Oauth2);
        assert!(l.find("a@icloud.com").is_none());
        let offered: Vec<&str> = l.offered().map(|p| p.id.as_str()).collect();
        assert!(offered.contains(&"mailbox-org") && offered.contains(&"gmail"));
        assert!(!offered.contains(&"outlook") && !offered.contains(&"icloud"));
    }

    #[test]
    fn test_unknown_fields_are_skipped_but_broken_known_ones_reject() {
        let v: serde_json::Value = serde_json::from_str(SOURCE.bundled).unwrap();
        let mut extra = v.clone();
        extra["providers"][0]["future"] = serde_json::json!(true);
        extra["something"] = serde_json::json!(1);
        assert!(ProviderList::parse(&extra.to_string()).is_ok());
        for (path, bad) in [("port", serde_json::json!(0)), ("security", serde_json::json!("none"))] {
            let mut b = v.clone();
            b["providers"][0]["imap"][path] = bad;
            assert!(ProviderList::parse(&b.to_string()).is_err(), "{path}");
        }
        let mut newer = v.clone();
        newer["providers"][0]["auth"]["method"] = serde_json::json!("passkey");
        assert_eq!(ProviderList::parse(&newer.to_string()).unwrap().providers.len(), list().providers.len() - 1);
        let mut dup = v.clone();
        dup["providers"][1]["domains"] = dup["providers"][0]["domains"].clone();
        assert!(ProviderList::parse(&dup.to_string()).is_err());
        assert!(ProviderList::parse("{").is_err());
    }
}
