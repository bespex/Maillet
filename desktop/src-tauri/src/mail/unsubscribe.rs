//! Leaving a newsletter by what its header offers (RFC 2369, RFC 8058): a request that needs no page, a
//! mail, or a page in the browser. Nothing here runs without the user asking for it. The cases are shared
//! with the Android app (`Unsubscribe.kt`, `tools/check-shared.sh`).

use anyhow::{bail, Context, Result};
use regex::Regex;
use serde::{Deserialize, Serialize};
use std::net::{IpAddr, SocketAddr};
use std::sync::LazyLock;
use std::time::Duration;

use super::send::{self, Outgoing};
use crate::base::config::AccountConfig;
use crate::base::percent_decode;

const TIMEOUT: Duration = Duration::from_secs(20);

static ENTRY: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"<([^<>]*)>").unwrap());
static BLANK: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\s+").unwrap());
static DKIM_PASS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)(?:^|[;\s])dkim\s*=\s*pass\b([^;]*)").unwrap());
static DMARC_PASS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)(?:^|[;\s])dmarc\s*=\s*pass\b").unwrap());
static SIGNER: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)header\.[di]\s*=\s*(?:[^\s;@]*@)?([a-z0-9.-]+)").unwrap());

/// The ways out a mail offers.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct Offer {
    /// Leaves with one request. Only if the mail provider vouched for the sender.
    pub one_click: Option<String>,
    pub mail: Option<LeaveMail>,
    /// A page to finish on in the browser.
    pub web: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LeaveMail {
    pub to: String,
    pub subject: String,
    pub body: String,
}

/// What became of it.
#[derive(Debug, PartialEq, Serialize)]
#[serde(tag = "result", rename_all = "snake_case")]
pub enum Outcome {
    /// The request or the mail has left; whether the sender obeys is theirs.
    Sent,
    /// To be finished on this page.
    Page { url: String },
}

/// Reads the headers `List-Unsubscribe`, `List-Unsubscribe-Post` and the topmost `Authentication-Results`
/// (the one the own mail provider wrote). `None` if there is no way out.
pub fn offer(from: &str, unsubscribe: &str, post: Option<&str>, results: Option<&str>) -> Option<Offer> {
    let mut entries: Vec<String> = ENTRY.captures_iter(unsubscribe).map(|c| BLANK.replace_all(&c[1], "").into_owned()).collect();
    if entries.is_empty() {
        entries = unsubscribe.split(',').map(|s| s.trim().to_string()).collect();
    }
    let web = entries.iter().find(|u| public_url(u).is_some()).cloned();
    let mail = entries.iter().find_map(|u| leave_mail(u));
    if web.is_none() && mail.is_none() {
        return None;
    }
    let announced = post.is_some_and(|p| p.trim().eq_ignore_ascii_case("List-Unsubscribe=One-Click"));
    let one_click = entries
        .iter()
        .find(|u| u.to_ascii_lowercase().starts_with("https://") && public_url(u).is_some())
        .filter(|_| announced && results.is_some_and(|r| vouched(from, r)))
        .cloned();
    Some(Offer { one_click, mail, web })
}

/// Whether the provider found the mail signed by the sender's own domain.
fn vouched(from: &str, results: &str) -> bool {
    let domain = from.rsplit('@').next().unwrap_or("").to_ascii_lowercase();
    let same = |d: &str| {
        let d = d.trim_matches('.').to_ascii_lowercase();
        d.contains('.') && (d == domain || domain.ends_with(&format!(".{d}")) || d.ends_with(&format!(".{domain}")))
    };
    !domain.is_empty() && (DMARC_PASS.is_match(results) || DKIM_PASS.captures_iter(results).any(|c| SIGNER.captures_iter(&c[1]).any(|s| same(&s[1]))))
}

/// Host of an http(s) address out in the internet; `None` for anything that could point into the own network.
fn public_url(url: &str) -> Option<String> {
    let u = reqwest::Url::parse(url).ok()?;
    let host = u.host_str()?.trim_end_matches('.').to_ascii_lowercase();
    let inside = [".local", ".localhost", ".internal", ".lan", ".home", ".home.arpa", ".fritz.box"].iter().any(|s| host.ends_with(s));
    let named = host.contains('.') && !inside && host.parse::<IpAddr>().is_err() && !host.starts_with('[');
    (matches!(u.scheme(), "http" | "https") && u.username().is_empty() && u.password().is_none() && named).then_some(host)
}

fn public_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(a) => {
            let o = a.octets();
            let shared = o[0] == 100 && (64..128).contains(&o[1]);
            !(a.is_private() || a.is_loopback() || a.is_link_local() || a.is_unspecified() || a.is_multicast() || a.is_broadcast() || shared || o[0] == 0)
        }
        IpAddr::V6(a) => {
            if let Some(v4) = a.to_ipv4_mapped() {
                return public_ip(v4.into());
            }
            let s = a.segments()[0];
            !(a.is_loopback() || a.is_unspecified() || a.is_multicast() || (s & 0xfe00) == 0xfc00 || (s & 0xffc0) == 0xfe80)
        }
    }
}

fn leave_mail(url: &str) -> Option<LeaveMail> {
    let rest = url.get(..7).filter(|s| s.eq_ignore_ascii_case("mailto:")).map(|_| &url[7..])?;
    let (to, query) = rest.split_once('?').unwrap_or((rest, ""));
    let to = percent_decode(to);
    let plain = to.matches('@').count() == 1 && !to.starts_with('@') && !to.ends_with('@') && !to.contains(|c: char| c.is_whitespace() || c.is_control() || ",;<>\"".contains(c));
    if !plain {
        return None;
    }
    let field = |name: &str| {
        query.split('&').filter_map(|p| p.split_once('=')).find(|(k, _)| k.eq_ignore_ascii_case(name)).map(|(_, v)| percent_decode(v).chars().take(2000).collect::<String>())
    };
    let subject = field("subject").map(|s| BLANK.replace_all(&s, " ").trim().to_string()).filter(|s| !s.is_empty()).unwrap_or_else(|| "unsubscribe".into());
    let body = field("body").filter(|s| !s.trim().is_empty()).unwrap_or_else(|| "unsubscribe".into());
    Some(LeaveMail { to, subject, body })
}

/// Takes the simplest way that works; a page is the last one.
pub async fn leave(account: &AccountConfig, offer: &Offer) -> Result<Outcome> {
    let mut failed = None;
    if let Some(url) = &offer.one_click {
        match request(url).await {
            Ok(()) => return Ok(Outcome::Sent),
            Err(e) => failed = Some(e),
        }
    }
    if let Some(m) = offer.mail.as_ref().filter(|_| !account.is_retired() && account.smtp.is_set()) {
        let out = Outgoing { to: vec![m.to.clone()], subject: m.subject.clone(), body: m.body.clone(), ..Default::default() };
        match send::send_plain(account, &out).await {
            Ok(()) => return Ok(Outcome::Sent),
            Err(e) => failed = Some(e),
        }
    }
    if let Some(e) = &failed {
        tracing::warn!("Unsubscribing failed: {e:#}");
    }
    match offer.web.as_ref().filter(|u| public_url(u).is_some()) {
        Some(url) => Ok(Outcome::Page { url: url.clone() }),
        None => Err(failed.unwrap_or_else(|| anyhow::anyhow!(crate::base::i18n::t("send.no_smtp", &[])))),
    }
}

/// The request of RFC 8058, to an address out in the internet only.
async fn request(url: &str) -> Result<()> {
    let host = public_url(url).context("not a public address")?;
    let port = reqwest::Url::parse(url)?.port_or_known_default().unwrap_or(443);
    let addrs: Vec<SocketAddr> = tokio::net::lookup_host((host.as_str(), port)).await?.collect();
    if addrs.is_empty() || addrs.iter().any(|a| !public_ip(a.ip())) {
        bail!("{host} is not out in the internet");
    }
    // The addresses just checked are the ones used.
    post(url, reqwest::Client::builder().https_only(true).no_proxy().resolve_to_addrs(&host, &addrs)).await
}

/// Without cookies, and without following a redirect: a sender must not answer with one.
async fn post(url: &str, client: reqwest::ClientBuilder) -> Result<()> {
    let client = client.timeout(TIMEOUT).redirect(reqwest::redirect::Policy::none()).build()?;
    let answer = client.post(url).header("Content-Type", "application/x-www-form-urlencoded").body("List-Unsubscribe=One-Click").send().await?;
    if !answer.status().is_success() {
        bail!("the server answered {}", answer.status());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};

    #[derive(Deserialize)]
    struct Case {
        name: String,
        from: String,
        unsubscribe: String,
        post: Option<String>,
        results: Option<String>,
        one_click: Option<String>,
        mail: Option<LeaveMail>,
        web: Option<String>,
    }

    #[test]
    fn test_the_cases_shared_with_android() {
        let cases: Vec<Case> = serde_json::from_str(include_str!("unsubscribe-cases.json")).unwrap();
        for c in cases {
            let found = offer(&c.from, &c.unsubscribe, c.post.as_deref(), c.results.as_deref()).unwrap_or_default();
            assert_eq!(found, Offer { one_click: c.one_click, mail: c.mail, web: c.web }, "{}", c.name);
        }
    }

    #[test]
    fn test_addresses_of_the_own_network() {
        for ip in ["10.0.0.1", "192.168.0.1", "127.0.0.1", "169.254.1.1", "100.64.0.1", "0.0.0.0", "::1", "fd00::1", "fe80::1", "::ffff:10.0.0.1"] {
            assert!(!public_ip(ip.parse().unwrap()), "{ip}");
        }
        assert!(public_ip("93.184.216.34".parse().unwrap()) && public_ip("2606:2800:220:1::1".parse().unwrap()));
    }

    /// Answers one request with `status` and returns what was asked.
    async fn server(status: &'static str) -> (String, tokio::task::JoinHandle<String>) {
        let l = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let url = format!("http://{}/u?id=1", l.local_addr().unwrap());
        let asked = tokio::spawn(async move {
            let (mut s, _) = l.accept().await.unwrap();
            let mut got = String::new();
            let mut buf = [0u8; 4096];
            while !got.ends_with("One-Click") {
                let n = s.read(&mut buf).await.unwrap();
                if n == 0 {
                    break;
                }
                got.push_str(&String::from_utf8_lossy(&buf[..n]));
            }
            s.write_all(format!("HTTP/1.1 {status}\r\nLocation: http://127.0.0.1:1/\r\nContent-Length: 0\r\n\r\n").as_bytes()).await.unwrap();
            got
        });
        (url, asked)
    }

    #[tokio::test]
    async fn test_the_request() {
        let (url, asked) = server("200 OK").await;
        post(&url, reqwest::Client::builder()).await.unwrap();
        let asked = asked.await.unwrap();
        assert!(asked.starts_with("POST /u?id=1 HTTP/1.1") && asked.ends_with("\r\n\r\nList-Unsubscribe=One-Click"), "{asked}");
        assert!(!asked.to_lowercase().contains("cookie"));
        for refused in ["302 Found", "404 Not Found"] {
            let (url, _asked) = server(refused).await;
            assert!(post(&url, reqwest::Client::builder()).await.is_err(), "{refused}");
        }
        assert!(request("https://127.0.0.1/u").await.is_err());
    }

    #[tokio::test]
    async fn test_a_page_is_the_last_way() {
        let account = AccountConfig::default();
        let page = Offer { web: Some("https://shop.example/u".into()), ..Default::default() };
        assert_eq!(leave(&account, &page).await.unwrap(), Outcome::Page { url: "https://shop.example/u".into() });
        let mail = LeaveMail { to: "a@x.example".into(), subject: "s".into(), body: "b".into() };
        // This account cannot send.
        assert!(leave(&account, &Offer { mail: Some(mail), ..Default::default() }).await.is_err());
    }
}
