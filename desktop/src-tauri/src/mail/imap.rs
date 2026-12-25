//! IMAP access: one watching connection per account (IDLE) and a short-lived
//! command connection for reading, marking and moving mails.

use anyhow::{bail, Context, Result};
use async_imap::extensions::idle::IdleResponse;
use async_imap::types::NameAttribute;
use async_trait::async_trait;
use futures_util::TryStreamExt;
use native_tls::TlsConnector;
use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tauri::AppHandle;
use tokio::net::TcpStream;
use tokio::sync::{Mutex, Notify};
use tokio_native_tls::TlsConnector as TokioTlsConnector;

use super::roles::RawFolder;
use super::model::{Glance, MailAt, MailBody, MailContent, MailSummary};
use super::parse::{self, Origin};
use super::search::{Query, Text};
use super::store::MailStore;
use super::utf7::{decode, encode};
use crate::base::config::{AccountConfig, Security};
use crate::base::{log, status};

/// Re-issue IDLE this often. Short enough to notice silently dropped
/// connections (NAT, VPN, suspend) quickly; the server must answer DONE.
const IDLE_TIMEOUT: Duration = Duration::from_secs(5 * 60);
/// Max time for the server to answer while leaving IDLE / checking.
const CONNECT_TIMEOUT: Duration = Duration::from_secs(30);
const COMMAND_TIMEOUT: Duration = Duration::from_secs(30);
/// Unread mails shown per account; the count still covers all of them.
const LIST_LIMIT: usize = 200;
/// Kept (flagged) mails shown per account.
const KEPT_LIMIT: usize = 50;
/// Bytes of the body fetched for the preview.
const PREVIEW_BYTES: u32 = 8192;
/// … and of mails a calendar sent: the appointment stands behind the text and its HTML.
const INVITE_BYTES: u32 = 128 * 1024;
/// UIDs per FETCH command.
const FETCH_CHUNK: usize = 50;
/// A command connection unused for this long is replaced by a new one.
const COMMAND_SESSION_MAX_IDLE: Duration = Duration::from_secs(4 * 60);

/// Max time for a kept command connection to show that it is alive; then a new one is opened.
const PROBE_TIMEOUT: Duration = Duration::from_secs(5);

type Session = async_imap::Session<tokio_native_tls::TlsStream<TcpStream>>;

/// What the mail core asks of the features layer, without knowing any feature.
#[async_trait]
pub trait MailHook: Send + Sync {
    /// Does any feature need the full body of this new mail?
    fn wants_body(&self, account: &AccountConfig, mail: &MailSummary) -> bool;
    /// Lets features look at a new mail; they add findings to it.
    async fn on_new_mail(&self, account: &AccountConfig, mail: &mut MailSummary, body: Option<&MailBody>);
    /// A mail that was there before: features judge by subject and preview alone, and nothing is announced.
    fn on_listed_mail(&self, mail: &mut MailSummary);
}

async fn with_timeout<T>(fut: impl std::future::Future<Output = Result<T, async_imap::error::Error>>) -> Result<T> {
    tokio::time::timeout(COMMAND_TIMEOUT, fut)
        .await
        .context("Server did not respond – connection lost")?
        .map_err(Into::into)
}

pub async fn connect(account: &AccountConfig) -> Result<Session> {
    if account.is_retired() {
        bail!(crate::base::i18n::t("acc.retired", &[]));
    }
    tokio::time::timeout(CONNECT_TIMEOUT, connect_inner(account))
        .await
        .with_context(|| format!("Timeout connecting to {}", account.server))?
}

async fn connect_inner(account: &AccountConfig) -> Result<Session> {
    let addr = format!("{}:{}", account.server, account.port);
    let tcp = TcpStream::connect(&addr)
        .await
        .with_context(|| format!("Failed to connect to {addr}"))?;

    let tcp = match account.security {
        Security::Ssl => tcp,
        Security::Starttls => {
            let mut plain = async_imap::Client::new(tcp);
            plain
                .read_response()
                .await
                .context("No greeting from server")?
                .context("Connection closed before greeting")?;
            plain
                .run_command_and_check_ok("STARTTLS", None)
                .await
                .context("STARTTLS failed – try SSL/TLS instead")?;
            plain.into_inner()
        }
    };

    let tls = TokioTlsConnector::from(
        TlsConnector::builder()
            .danger_accept_invalid_certs(account.allow_invalid_certs)
            .danger_accept_invalid_hostnames(account.allow_invalid_certs)
            .build()?,
    );
    let tls_stream = tls.connect(&account.server, tcp).await.map_err(|e| {
        let msg = e.to_string();
        let hint = if msg.contains("wrong version number") && account.security == Security::Ssl {
            " – the server expects STARTTLS, change the encryption"
        } else if msg.contains("certificate") && !account.allow_invalid_certs {
            " – self-signed certificate? enable \"Accept self-signed certificate\""
        } else {
            ""
        };
        anyhow::anyhow!("TLS handshake failed: {msg}{hint}")
    })?;

    async_imap::Client::new(tls_stream)
        .login(&account.user, &account.pass)
        .await
        .map_err(|(e, _)| {
            let refused = matches!(e, async_imap::error::Error::No(_));
            super::google::refused(&account.server, refused, &e.to_string()).unwrap_or_else(|| anyhow::anyhow!("Login failed for {}: {e}", account.label))
        })
}

/// Logs in and opens the mailbox, for the "Test connection" button.
pub async fn test_connection(account: &AccountConfig) -> Result<String> {
    let mut session = connect(account).await?;
    let mailbox = session
        .select(encode(&account.mailbox))
        .await
        .with_context(|| format!("Login OK, but mailbox '{}' not found", account.mailbox))?;
    session.logout().await.ok();
    Ok(crate::base::i18n::t("acc.test_imap", &[("n", &mailbox.exists.to_string()), ("box", &account.mailbox)]))
}

// ---------------------------------------------------------------- Watcher

/// Everything a watcher needs; shared across reconnects.
pub struct Watch {
    pub app: AppHandle,
    pub account: AccountConfig,
    pub check: Arc<Notify>,
    /// Highest UID handed to the features; survives reconnects so nothing is analysed twice.
    pub last_uid: Arc<AtomicU32>,
    pub store: Arc<MailStore>,
    pub hook: Arc<dyn MailHook>,
    /// The user's person/bulk corrections; they override the header detection.
    pub kinds: Arc<super::classify::SenderKinds>,
}

/// Connects, loads the unread mails and then waits for changes (IDLE).
/// Returns only on errors; the caller reconnects.
pub async fn run_watcher(w: &Watch) -> Result<()> {
    let account = &w.account;
    status::set(&w.app, &account.id, "connecting", crate::base::i18n::t("acc.connecting", &[("server", &account.server)]));
    log::event(&w.app, &account.id, &account.label, "info", format!("Connecting to {}:{}", account.server, account.port));

    let mut session = connect(account).await?;
    let mut uid_validity = open_watched(&mut session, w, true).await?;
    tracing::info!("[{}] Connected to {} – watching {}", account.label, account.server, account.mailbox);
    log::event(&w.app, &account.id, &account.label, "info", format!("Connected – watching {}", account.mailbox));

    sync(&mut session, w, uid_validity).await?;

    loop {
        let mut handle = session.idle();
        handle.init().await.context("Failed to init IDLE")?;
        let idle_started = Instant::now();
        let response = {
            let (wait_fut, stop) = handle.wait_with_timeout(IDLE_TIMEOUT);
            tokio::pin!(wait_fut);
            tokio::select! {
                r = &mut wait_fut => r?,
                _ = w.check.notified() => {
                    drop(stop);
                    wait_fut.await?
                }
            }
        };
        let quiet = !matches!(response, IdleResponse::NewData(_));
        match response {
            IdleResponse::NewData(_) => {
                tracing::debug!("[{}] IDLE woke up after {:.1?}", account.label, idle_started.elapsed());
                log::event(&w.app, &account.id, &account.label, "info", "Server reported new data (IDLE)");
            }
            IdleResponse::Timeout => tracing::debug!("[{}] IDLE timeout – re-checking", account.label),
            IdleResponse::ManualInterrupt => log::event(&w.app, &account.id, &account.label, "info", "Manual check"),
        }
        session = tokio::time::timeout(COMMAND_TIMEOUT, handle.done())
            .await
            .context("Server did not respond – connection lost")?
            .context("Failed to end IDLE")?;
        // The numbering is only told on opening: look again now and then, and when a command found it changed.
        if quiet {
            uid_validity = open_watched(&mut session, w, false).await?;
        }
        sync(&mut session, w, uid_validity).await?;
    }
}

/// Opens the watched mailbox and returns its numbering (UIDVALIDITY). Features only see mails arriving
/// from now on: at the first look, and again after the server renumbered the mailbox.
async fn open_watched(session: &mut Session, w: &Watch, connecting: bool) -> Result<u32> {
    let mailbox = with_timeout(session.select(encode(&w.account.mailbox)))
        .await
        .with_context(|| format!("Failed to select mailbox '{}'", w.account.mailbox))?;
    let validity = mailbox.uid_validity.unwrap_or(0);
    if let Some(next) = mailbox.uid_next {
        let seen = w.last_uid.load(Ordering::Relaxed);
        let renumbered = next <= seen || w.store.known(&w.account.id).values().any(|m| !same_numbering(m, validity));
        if renumbered || (connecting && seen == 0) {
            w.last_uid.store(next.saturating_sub(1), Ordering::Relaxed);
        }
    }
    Ok(validity)
}

/// Whether the number of a mail read before still means that mail.
fn same_numbering(mail: &MailSummary, validity: u32) -> bool {
    MailAt::of_id(&mail.id).is_some_and(|(_, at)| at.validity == validity)
}

/// Brings the store in line with the server and hands new mails to the features.
async fn sync(session: &mut Session, w: &Watch, uid_validity: u32) -> Result<()> {
    let account = &w.account;
    let started = Instant::now();
    let origin = |uid| Origin { account_id: &account.id, account: &account.label, uid_validity, uid };

    // Everything in the inbox is listed until it leaves it; read or not only changes the look.
    let mut inbox: Vec<u32> = with_timeout(session.uid_search("NOT DELETED")).await.context("SEARCH failed")?.into_iter().collect();
    inbox.sort_unstable();
    let inbox_total = inbox.len();
    let shown: Vec<u32> = inbox.iter().rev().take(LIST_LIMIT).copied().collect();
    let unseen: HashSet<u32> = with_timeout(session.uid_search("UNSEEN NOT DELETED")).await.context("SEARCH UNSEEN failed")?.into_iter().collect();
    let total = unseen.len();
    let mut flagged: Vec<u32> = with_timeout(session.uid_search("FLAGGED NOT DELETED")).await.context("SEARCH FLAGGED failed")?.into_iter().collect();
    flagged.sort_unstable();
    let flagged_set: HashSet<u32> = flagged.iter().copied().collect();
    let kept: Vec<u32> = flagged.iter().rev().take(KEPT_LIMIT).copied().collect();

    // New since the last check, read or not: another client may already
    // have marked a code mail as read.
    let seen = w.last_uid.load(Ordering::Relaxed);
    let mut fresh: Vec<u32> = with_timeout(session.uid_search(format!("UID {}:*", seen + 1)))
        .await
        .context("UID SEARCH failed")?
        .into_iter()
        // `n:*` always includes the newest mail, even if its UID is below n.
        .filter(|&uid| uid > seen)
        .collect();
    fresh.sort_unstable();

    let mut known = w.store.known(&account.id);
    known.retain(|_, m| same_numbering(m, uid_validity));
    let to_fetch: Vec<u32> = shown.iter().chain(fresh.iter()).chain(kept.iter()).copied().filter(|uid| !known.contains_key(uid)).collect::<HashSet<_>>().into_iter().collect();
    let mut fetched = fetch_summaries(session, &to_fetch, &origin).await?;
    for mail in fetched.values_mut() {
        if let Some(bulk) = mail.from_addr.as_deref().and_then(|a| w.kinds.get(a)) {
            mail.bulk = bulk;
        }
    }

    for uid in &fresh {
        let Some(mail) = fetched.get_mut(uid) else { continue };
        let body = if w.hook.wants_body(account, mail) { Some(fetch_body(session, *uid).await?) } else { None };
        w.hook.on_new_mail(account, mail, body.as_ref()).await;
        w.last_uid.store(*uid, Ordering::Relaxed);
    }

    for (_, mail) in fetched.iter_mut().filter(|(uid, _)| !fresh.contains(uid)) {
        w.hook.on_listed_mail(mail);
    }

    // Known mails keep their findings, but read and kept may have changed elsewhere.
    let pick = |uid: &u32| {
        known.get(uid).or_else(|| fetched.get(uid)).cloned().map(|mut m| {
            m.seen = !unseen.contains(uid);
            m.flagged = flagged_set.contains(uid);
            m
        })
    };
    let mails: Vec<MailSummary> = shown.iter().filter_map(pick).collect();
    let kept_mails: Vec<MailSummary> = kept.iter().filter_map(pick).collect();
    w.store.set_account(&account.id, &account.label, total, inbox_total, mails, kept_mails);

    let message = crate::base::i18n::t("acc.connected", &[("n", &inbox_total.to_string()), ("u", &total.to_string())]);
    status::set(&w.app, &account.id, "ok", message);
    if !fresh.is_empty() {
        let message = format!("Mailbox checked – {} new after {} ms", fresh.len(), started.elapsed().as_millis());
        log::event(&w.app, &account.id, &account.label, "info", message);
    }
    Ok(())
}

/// Header plus the first bytes of the body, in chunks.
async fn fetch_summaries<'a>(session: &mut Session, uids: &[u32], origin: &(dyn Fn(u32) -> Origin<'a> + Sync)) -> Result<HashMap<u32, MailSummary>> {
    let mut out = HashMap::new();
    for chunk in uids.chunks(FETCH_CHUNK) {
        let set = chunk.iter().map(u32::to_string).collect::<Vec<_>>().join(",");
        let query = format!("(UID FLAGS BODY.PEEK[HEADER] BODY.PEEK[TEXT]<0.{PREVIEW_BYTES}>)");
        let stream = with_timeout(session.uid_fetch(&set, &query)).await.context("FETCH failed")?;
        let fetches: Vec<_> = tokio::time::timeout(COMMAND_TIMEOUT, stream.try_collect())
            .await
            .context("Server did not respond – connection lost")??;
        let mut deeper = vec![];
        for f in fetches {
            let Some(uid) = f.uid else { continue };
            let mut summary = parse::summarize(&origin(uid), f.header().unwrap_or(&[]), f.text().unwrap_or(&[]));
            if summary.invite.is_none() && f.text().is_some_and(|t| t.len() >= PREVIEW_BYTES as usize) && parse::from_a_calendar(f.header().unwrap_or(&[])) {
                deeper.push(uid.to_string());
            }
            for flag in f.flags() {
                match flag {
                    async_imap::types::Flag::Seen => summary.seen = true,
                    async_imap::types::Flag::Flagged => summary.flagged = true,
                    _ => {}
                }
            }
            out.insert(uid, summary);
        }
        // The calendar file stands behind the HTML: for the few mails a calendar sent, look further.
        if !deeper.is_empty() {
            let query = format!("(UID BODY.PEEK[HEADER] BODY.PEEK[TEXT]<0.{INVITE_BYTES}>)");
            let stream = with_timeout(session.uid_fetch(deeper.join(","), &query)).await.context("FETCH failed")?;
            let fetches: Vec<_> = tokio::time::timeout(COMMAND_TIMEOUT, stream.try_collect())
                .await
                .context("Server did not respond – connection lost")??;
            for f in fetches {
                let Some((uid, listed)) = f.uid.and_then(|uid| Some((uid, out.get_mut(&uid)?))) else { continue };
                listed.invite = parse::summarize(&origin(uid), f.header().unwrap_or(&[]), f.text().unwrap_or(&[])).invite;
            }
        }
    }
    Ok(out)
}

async fn fetch_raw(session: &mut Session, uid: u32) -> Result<Vec<u8>> {
    let stream = with_timeout(session.uid_fetch(uid.to_string(), "BODY.PEEK[]")).await.context("FETCH failed")?;
    let fetches: Vec<_> = tokio::time::timeout(COMMAND_TIMEOUT, stream.try_collect())
        .await
        .context("Server did not respond – connection lost")??;
    match fetches.iter().find_map(|f| f.body()) {
        Some(raw) => Ok(raw.to_vec()),
        None => bail!("Mail no longer exists"),
    }
}

async fn fetch_body(session: &mut Session, uid: u32) -> Result<MailBody> {
    Ok(parse::parse_body(&fetch_raw(session, uid).await?))
}

// ---------------------------------------------------------------- Commands

/// Command connections per account. The watching connection sits in IDLE,
/// so reading and moving mails needs a second one; it is kept for reuse.
#[derive(Default)]
pub struct Commands {
    sessions: Mutex<HashMap<String, (Session, Instant)>>,
    /// Resolved folder names per account, e.g. "Tasks" → "Folders/Tasks" on Proton.
    folders: Mutex<HashMap<(String, String), String>>,
    /// Told when a mailbox turned out to be renumbered: the watchers then read it anew.
    renumbered: Arc<Notify>,
}

/// The number of a mail belongs to an older numbering of the mailbox: nothing was done, as the
/// number may mean another mail by now.
#[derive(Debug)]
pub struct Renumbered;

impl std::fmt::Display for Renumbered {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&crate::base::i18n::t("mail.renumbered", &[]))
    }
}

impl std::error::Error for Renumbered {}

impl Commands {
    /// `renumbered` is told when a mailbox turned out to be renumbered.
    pub fn telling(renumbered: Arc<Notify>) -> Self {
        Self { renumbered, ..Default::default() }
    }

    async fn checkout(&self, account: &AccountConfig) -> Result<Session> {
        let kept = self.sessions.lock().await.remove(&account.id);
        if let Some((mut session, used)) = kept {
            // NOOP first: a server tells a connection about mail that arrived meanwhile only with its
            // next command. Without it, a new mail was "no longer there" when opened for the first time.
            // It also shows a connection that died, before a command is lost on it.
            if used.elapsed() < COMMAND_SESSION_MAX_IDLE && matches!(tokio::time::timeout(PROBE_TIMEOUT, session.noop()).await, Ok(Ok(()))) {
                return Ok(session);
            }
        }
        let mut session = connect(account).await?;
        with_timeout(session.select(encode(&account.mailbox)))
            .await
            .with_context(|| format!("Failed to select mailbox '{}'", account.mailbox))?;
        Ok(session)
    }

    async fn checkin(&self, account: &AccountConfig, session: Session) {
        self.sessions.lock().await.insert(account.id.clone(), (session, Instant::now()));
    }

    /// Runs `op` on a command connection; a broken connection is replaced once.
    async fn run<T>(&self, account: &AccountConfig, op: impl AsyncOp<T>) -> Result<T> {
        for attempt in 0..2 {
            let mut session = self.checkout(account).await?;
            match op.call(&mut session).await {
                Ok(v) => {
                    self.checkin(account, session).await;
                    return Ok(v);
                }
                Err(e) if e.is::<Renumbered>() => {
                    self.renumbered.notify_waiters();
                    return Err(e);
                }
                Err(e) if attempt == 0 && is_connection_error(&e) => continue,
                Err(e) => return Err(e),
            }
        }
        unreachable!()
    }

    /// Like [`Self::run`], for an operation on one mail: only if its number still means that mail.
    async fn run_on<T>(&self, account: &AccountConfig, at: MailAt, op: impl AsyncOp<T>) -> Result<T> {
        self.run(account, SameNumbering { validity: at.validity, mailbox: account.mailbox.clone(), op }).await
    }

    pub async fn content(&self, account: &AccountConfig, at: MailAt) -> Result<MailContent> {
        self.run_on(account, at, Content(at.uid)).await
    }

    pub async fn set_seen(&self, account: &AccountConfig, at: MailAt, seen: bool) -> Result<()> {
        self.run_on(account, at, SetSeen(at.uid, seen)).await
    }

    /// Marks the mail as read and moves it to the archive folder. Returns the folder.
    pub async fn archive(&self, account: &AccountConfig, at: MailAt) -> Result<String> {
        self.run_on(account, at, Archive(at.uid, account.mailbox.clone(), account.archive_folder.clone())).await
    }

    /// Keeps (`\Flagged`, the star in most mail clients) or unkeeps a mail.
    pub async fn set_flagged(&self, account: &AccountConfig, at: MailAt, flagged: bool) -> Result<()> {
        self.run_on(account, at, SetFlag(at.uid, "\\Flagged", flagged)).await
    }

    /// Reads a mail found by Message-ID in one of `folders` (e.g. after it was archived).
    pub async fn content_by_message_id(&self, account: &AccountConfig, folders: Vec<String>, message_id: &str) -> Result<MailContent> {
        self.run(account, ContentById { folders, message_id: message_id.to_string(), mailbox: account.mailbox.clone() }).await
    }

    /// Looks for a mail by its Message-ID in all folders, those first where one would look: inbox,
    /// archive, the user's own, and what was thrown away last.
    pub async fn find_mail(&self, account: &AccountConfig, message_id: &str) -> Result<Option<FoundMail>> {
        let raw = self.list_folder_infos(account).await?;
        let mut folders = super::roles::classify(&super::roles::current(), &raw, &account.mailbox, "en");
        folders.retain(|f| f.selectable);
        folders.sort_by_key(|f| match f.role.as_deref() {
            _ if f.path == account.mailbox => 0,
            Some("archive") => 1,
            None | Some("inbox") => 2,
            Some("sent") => 3,
            Some("trash") => 5,
            Some("junk") => 6,
            Some(_) => 4,
        });
        let folders = folders.into_iter().map(|f| f.path).collect();
        self.run(account, FindMail { folders, message_id: message_id.to_string(), account_id: account.id.clone(), label: account.label.clone(), mailbox: account.mailbox.clone() }).await
    }

    /// Mails anywhere in the account, except drafts, spam and the trash; newest first. Also tells whether there
    /// may be more. Folder by folder, so that other commands get their turn; stops once `wanted` says no.
    pub async fn search(&self, account: &AccountConfig, query: &Query, wanted: impl Fn() -> bool) -> Result<(Vec<FoundMail>, bool)> {
        let raw = self.list_folder_infos(account).await?;
        let everything = raw.iter().any(|f| f.flags.iter().any(|x| x.eq_ignore_ascii_case("\\All")));
        let mut folders = super::roles::classify(&super::roles::current(), &raw, &account.mailbox, "en");
        folders.retain(|f| f.selectable && !matches!(f.role.as_deref(), Some("drafts" | "junk" | "trash")));
        // Gmail: what is anywhere is in "All Mail" too. The inbox stays first, its mails can be decided.
        if everything {
            folders.retain(|f| f.path == account.mailbox || f.role.as_deref() == Some("archive"));
        }
        folders.sort_by_key(|f| match f.role.as_deref() {
            _ if f.path == account.mailbox => 0,
            Some("archive") => 1,
            Some("sent") => 2,
            _ => 3,
        });
        let mut more = folders.len() > SEARCH_FOLDERS;
        let (mut out, mut seen, mut failed, mut read) = (Vec::<FoundMail>::new(), HashSet::new(), None, 0);
        for f in folders.into_iter().take(SEARCH_FOLDERS) {
            if !wanted() {
                break;
            }
            let op = SearchFolder { folder: f.path.clone(), query: query.clone(), account_id: account.id.clone(), label: account.label.clone(), mailbox: account.mailbox.clone() };
            match self.run(account, op).await {
                Ok((mails, cut)) => {
                    read += 1;
                    more |= cut;
                    let folder = (f.path != account.mailbox).then_some(f.path);
                    out.extend(mails.into_iter().filter(|m| m.message_id.as_ref().is_none_or(|id| seen.insert(id.clone()))).map(|mail| FoundMail { mail, folder: folder.clone() }));
                }
                Err(e) if is_connection_error(&e) => return Err(e),
                Err(e) => {
                    tracing::warn!("[{}] search in {}: {e:#}", account.label, f.path);
                    failed = Some(e);
                }
            }
        }
        match failed {
            Some(e) if read == 0 => Err(e),
            _ => {
                out.sort_by_key(|f| std::cmp::Reverse(f.mail.date.unwrap_or(0)));
                Ok((out, more))
            }
        }
    }

    /// Finds a folder by its last name part ("Tasks" matches "Folders/Tasks");
    /// with `create`, creates it if missing – at the top level, or below a
    /// "Folders" parent where the server allows no own top-level folders (Proton).
    pub async fn resolve_folder(&self, account: &AccountConfig, name: &str, create: bool) -> Result<Option<String>> {
        let key = (account.id.clone(), name.to_string());
        if let Some(found) = self.folders.lock().await.get(&key) {
            return Ok(Some(found.clone()));
        }
        let found = self.run(account, ResolveFolder { name: name.to_string(), create }).await?;
        if let Some(f) = &found {
            self.folders.lock().await.insert(key, f.clone());
        }
        Ok(found)
    }

    /// All selectable folders of the account (full names).
    pub async fn list_folders(&self, account: &AccountConfig) -> Result<Vec<String>> {
        self.run(account, ListFolders).await
    }

    /// All selectable and structural folders with their delimiter and special-use flags.
    pub async fn list_folder_infos(&self, account: &AccountConfig) -> Result<Vec<RawFolder>> {
        self.run(account, ListFolderInfos).await
    }

    /// How many mails a folder holds and how many of them are unread.
    pub async fn folder_count(&self, account: &AccountConfig, folder: &str) -> Result<(u32, u32)> {
        self.run(account, FolderCount(folder.to_string())).await
    }

    /// A short mark of `folder` that changes with every mail stored or deleted there: UIDVALIDITY, UIDNEXT and the
    /// number of mails, from one STATUS command, without opening the folder.
    pub async fn folder_mark(&self, account: &AccountConfig, folder: &str) -> Result<String> {
        self.run(account, FolderMark(folder.to_string())).await
    }

    /// A folder at a glance: counts, mails of the last `days` days and the newest `latest` mails.
    /// A few small requests, whatever the size of the folder; marks nothing as read.
    pub async fn glance(&self, account: &AccountConfig, folder: &str, days: u32, latest: u32) -> Result<Glance> {
        let op = FolderGlance { folder: folder.to_string(), since: imap_date_days_ago(days), latest, account_id: account.id.clone(), label: account.label.clone(), mailbox: account.mailbox.clone() };
        self.run(account, op).await
    }

    /// The folders of the given roles (`drafts`, `sent`, …), by the server's flag, else by the usual names.
    pub async fn find_roles<const N: usize>(&self, account: &AccountConfig, roles: [&str; N]) -> Result<[Option<String>; N]> {
        let raw = self.list_folder_infos(account).await?;
        let folders = super::roles::classify(&super::roles::current(), &raw, &account.mailbox, "en");
        Ok(roles.map(|role| folders.iter().find(|f| f.role.as_deref() == Some(role) && f.selectable).map(|f| f.path.clone())))
    }

    /// The folder of a role, created with the role's English name when the account has none.
    pub async fn role_folder(&self, account: &AccountConfig, role: &str) -> Result<String> {
        if let [Some(path)] = self.find_roles(account, [role]).await? {
            return Ok(path);
        }
        let name = super::roles::current().roles.iter().find(|r| r.id == role).map(|r| r.display.en.clone()).context("Unknown folder role")?;
        self.resolve_folder(account, &name, true).await?.with_context(|| format!("Folder '{name}' could not be created"))
    }

    /// Stores a message in `folder` with the given flags, e.g. `(\\Seen \\Draft)`.
    pub async fn append(&self, account: &AccountConfig, folder: &str, flags: &str, raw: &[u8]) -> Result<()> {
        self.run(account, Append { folder: folder.to_string(), flags: flags.to_string(), raw: raw.to_vec() }).await
    }

    /// The settings mails of `scope` in `folder` (A61): UID and the text of their JSON attachment.
    pub async fn read_settings(&self, account: &AccountConfig, folder: &str, scope: &str) -> Result<Vec<(u32, String)>> {
        self.run(account, ReadSettings { folder: folder.to_string(), scope: scope.to_string(), mailbox: account.mailbox.clone() }).await
    }

    /// Deletes these mails of `folder` for good (Gmail: into the trash, see [`gmail_trash`]).
    pub async fn delete_uids(&self, account: &AccountConfig, folder: &str, uids: &[u32]) -> Result<()> {
        self.run(account, DeleteUids { folder: folder.to_string(), uids: uids.to_vec(), mailbox: account.mailbox.clone() }).await
    }

    /// Whether `folder` holds a mail with this Message-ID.
    pub async fn has_message_id(&self, account: &AccountConfig, folder: &str, message_id: &str) -> Result<bool> {
        self.run(account, FindMessageId { folder: folder.to_string(), message_id: message_id.to_string(), remove: false, mailbox: account.mailbox.clone() }).await
    }

    /// Removes the mail with this Message-ID from `folder` for good (used for the finished draft; Gmail: into the
    /// trash, see [`gmail_trash`]).
    pub async fn remove_message_id(&self, account: &AccountConfig, folder: &str, message_id: &str) -> Result<()> {
        self.run(account, FindMessageId { folder: folder.to_string(), message_id: message_id.to_string(), remove: true, mailbox: account.mailbox.clone() }).await.map(|_| ())
    }

    /// Sets or ends the star of the mail with this Message-ID in `folder`.
    pub async fn flag_message_id(&self, account: &AccountConfig, folder: &str, message_id: &str, on: bool) -> Result<()> {
        self.run(account, FlagMessageId { folder: folder.to_string(), message_id: message_id.to_string(), on, mailbox: account.mailbox.clone() }).await
    }

    /// The newest mails with a star in `folder`.
    pub async fn flagged_mails(&self, account: &AccountConfig, folder: &str, limit: usize) -> Result<Vec<MailSummary>> {
        let op = FolderMails { folder: folder.to_string(), limit, since: None, flagged: true, account_id: account.id.clone(), label: account.label.clone(), mailbox: account.mailbox.clone() };
        Ok(self.run(account, op).await?.0)
    }

    /// The subfolder `child` of `parent` (full name), created on request.
    pub async fn resolve_child(&self, account: &AccountConfig, parent: &str, child: &str, create: bool) -> Result<Option<String>> {
        let key = (account.id.clone(), format!("{parent}\u{0}{child}"));
        if let Some(found) = self.folders.lock().await.get(&key) {
            return Ok(Some(found.clone()));
        }
        let found = self.run(account, ResolveChild { parent: parent.to_string(), child: child.to_string(), create }).await?;
        if let Some(f) = &found {
            self.folders.lock().await.insert(key, f.clone());
        }
        Ok(found)
    }

    /// Moves a mail of the watched mailbox to `folder`, creating the folder if needed.
    pub async fn move_to_folder(&self, account: &AccountConfig, at: MailAt, folder: &str) -> Result<()> {
        self.run_on(account, at, MoveUid { uid: at.uid, folder: folder.to_string() }).await
    }

    /// Mails in another folder (e.g. the task folder); empty if it does not exist.
    pub async fn folder_mails(&self, account: &AccountConfig, folder: &str, limit: usize) -> Result<Vec<MailSummary>> {
        Ok(self.folder_mails_since(account, folder, None, limit).await?.0)
    }

    /// Mails received in the last `days` days (newest `limit` at most), filtered
    /// on the server. Also tells whether older mails exist.
    pub async fn folder_mails_since(&self, account: &AccountConfig, folder: &str, days: Option<u32>, limit: usize) -> Result<(Vec<MailSummary>, bool)> {
        let since = days.map(imap_date_days_ago);
        self.run(account, FolderMails { folder: folder.to_string(), limit, since, flagged: false, account_id: account.id.clone(), label: account.label.clone(), mailbox: account.mailbox.clone() }).await
    }

    /// Moves a mail found by Message-ID from `from` to `to` (`None` = the archive
    /// folder). Marks it read, or unread when it goes back to the inbox.
    /// Returns the target folder.
    #[cfg_attr(not(test), allow(dead_code))]
    pub async fn move_by_message_id(&self, account: &AccountConfig, from: &str, message_id: &str, to: Option<&str>) -> Result<String> {
        self.move_found(account, &[from.to_string()], message_id, to, false).await
    }

    /// Like [`Self::move_by_message_id`], but looks for the mail in several
    /// folders in order – a server may report a move with delay, so the mail
    /// may not be where the window last saw it. Already in the target: done.
    pub async fn move_found(&self, account: &AccountConfig, from: &[String], message_id: &str, to: Option<&str>, keep: bool) -> Result<String> {
        self.run(account, MoveById { from: from.to_vec(), message_id: message_id.to_string(), to: to.map(str::to_string), mailbox: account.mailbox.clone(), archive_folder: account.archive_folder.clone(), keep }).await
    }

    /// Opens the command connection ahead of time, or keeps it alive with a
    /// NOOP, so that the first click in the window does not wait for a login.
    pub async fn keep_warm(&self, account: &AccountConfig) -> Result<()> {
        self.run(account, Noop).await
    }

    /// Moves archived mails (found by Message-ID) back to the watched mailbox
    /// as unread. Returns how many were found and moved.
    pub async fn unarchive(&self, account: &AccountConfig, folder: &str, message_ids: &[String], keep: bool) -> Result<usize> {
        self.run(account, Unarchive { folder: folder.to_string(), message_ids: message_ids.to_vec(), mailbox: account.mailbox.clone(), keep, untouched: false }).await
    }

    /// The inbox mails without a star that were received before day `cutoff` (days since 1970-01-01,
    /// UTC), oldest first, and the size of the whole inbox. Read or unread does not matter.
    pub async fn old_inbox(&self, account: &AccountConfig, cutoff: i64) -> Result<(usize, Vec<u32>)> {
        self.run(account, OldUids { before: imap_date(cutoff) }).await
    }

    /// Moves these inbox mails to the archive folder, untouched: read stays read, unread stays
    /// unread (unlike [`Self::archive`], which decides a mail). Returns the folder and the Message-IDs
    /// that [`Self::restore_old`] needs to bring the mails back.
    pub async fn archive_old(&self, account: &AccountConfig, uids: &[u32]) -> Result<(String, Vec<String>)> {
        self.run(account, ArchiveOld { uids: uids.to_vec(), mailbox: account.mailbox.clone(), chosen: account.archive_folder.clone() }).await
    }

    /// Brings mails moved by [`Self::archive_old`] back to the inbox, with their read state.
    pub async fn restore_old(&self, account: &AccountConfig, folder: &str, message_ids: &[String]) -> Result<usize> {
        self.run(account, Unarchive { folder: folder.to_string(), message_ids: message_ids.to_vec(), mailbox: account.mailbox.clone(), keep: false, untouched: true }).await
    }

    /// Moves a mail of another folder (archive, spam, an own folder, drafts), found by Message-ID, to
    /// the trash. Returns the trash folder, so the move can be undone.
    pub async fn trash_found(&self, account: &AccountConfig, from: &str, message_id: &str) -> Result<String> {
        self.run(account, TrashById { from: from.to_string(), message_id: message_id.to_string(), mailbox: account.mailbox.clone() }).await
    }

    /// Moves the mail to the trash (created as `Trash` if the server has none). Returns the folder,
    /// so the move can be undone.
    pub async fn delete(&self, account: &AccountConfig, at: MailAt) -> Result<String> {
        self.run_on(account, at, Delete(at.uid, account.mailbox.clone())).await
    }
}

fn is_connection_error(e: &anyhow::Error) -> bool {
    let msg = format!("{e:#}").to_lowercase();
    ["connection", "broken pipe", "closed", "timed out", "did not respond", "bye"].iter().any(|m| msg.contains(m))
}

/// An operation on a command connection (named types instead of async closures).
trait AsyncOp<T> {
    async fn call(&self, s: &mut Session) -> Result<T>;
}

/// Runs `op` only if the mailbox still has the numbering `validity`. Opened anew for it, because the
/// server tells the numbering only then.
struct SameNumbering<O> {
    validity: u32,
    mailbox: String,
    op: O,
}
impl<T, O: AsyncOp<T>> AsyncOp<T> for SameNumbering<O> {
    async fn call(&self, s: &mut Session) -> Result<T> {
        if self.validity != 0 {
            let now = with_timeout(s.select(encode(&self.mailbox))).await.context("SELECT failed")?.uid_validity;
            if now.is_some_and(|v| v != self.validity) {
                return Err(Renumbered.into());
            }
        }
        self.op.call(s).await
    }
}

struct Content(u32);
impl AsyncOp<MailContent> for Content {
    async fn call(&self, s: &mut Session) -> Result<MailContent> {
        Ok(parse::parse_content(&fetch_raw(s, self.0).await?))
    }
}

struct SetSeen(u32, bool);
impl AsyncOp<()> for SetSeen {
    async fn call(&self, s: &mut Session) -> Result<()> {
        let op = if self.1 { "+FLAGS.SILENT (\\Seen)" } else { "-FLAGS.SILENT (\\Seen)" };
        let stream = with_timeout(s.uid_store(self.0.to_string(), op)).await.context("STORE failed")?;
        let _: Vec<_> = stream.try_collect().await?;
        Ok(())
    }
}

/// Special-use folder (RFC 6154) or a folder with one of the usual names.
async fn find_folder(s: &mut Session, want: &[NameAttribute<'static>], names: &[String], not: &str) -> Result<Option<String>> {
    let list: Vec<_> = with_timeout(s.list(Some(""), Some("*"))).await?.try_collect().await?;
    let usable = |n: &&async_imap::types::Name| decode(n.name()) != not && !n.attributes().contains(&NameAttribute::NoSelect);
    for attr in want {
        if let Some(n) = list.iter().filter(usable).find(|n| n.attributes().contains(attr)) {
            return Ok(Some(decode(n.name())));
        }
    }
    Ok(list
        .iter()
        .filter(usable)
        .find(|n| {
            let leaf = decode(n.name()).rsplit(['/', '.']).next().unwrap_or("").to_lowercase();
            names.contains(&leaf)
        })
        .map(|n| decode(n.name())))
}

/// MOVE, or COPY + delete for servers without the MOVE extension.
async fn move_to(s: &mut Session, uid: u32, folder: &str) -> Result<()> {
    move_set(s, &uid.to_string(), folder).await
}

/// Moves a UID set (`1,2,5`) in one go.
async fn move_set(s: &mut Session, set: &str, folder: &str) -> Result<()> {
    if with_timeout(s.uid_mv(set, encode(folder))).await.is_ok() {
        return Ok(());
    }
    with_timeout(s.uid_copy(set, encode(folder))).await.with_context(|| format!("Failed to copy to '{folder}'"))?;
    let _: Vec<_> = with_timeout(s.uid_store(set, "+FLAGS.SILENT (\\Deleted)")).await?.try_collect().await?;
    let _: Vec<_> = with_timeout(s.uid_expunge(set)).await?.try_collect().await?;
    Ok(())
}

/// The folder archived mails go to: the one chosen in the account, else the one the server
/// marks as archive (Gmail: "All Mail"), else one named like it, else "Archive" is created.
async fn archive_folder(s: &mut Session, mailbox: &str, chosen: &str) -> Result<String> {
    let chosen = chosen.trim();
    if !chosen.is_empty() {
        ensure_folder(s, chosen).await?;
        return Ok(chosen.to_string());
    }
    if let Some(folder) = find_folder(s, &[NameAttribute::Archive, NameAttribute::All], &super::roles::current().names_of("archive"), mailbox).await? {
        return Ok(folder);
    }
    ensure_folder(s, "Archive")
        .await
        .context("No archive folder found on the server and \"Archive\" cannot be created – choose the archive folder in the account settings")?;
    Ok("Archive".into())
}

struct Archive(u32, String, String);
impl AsyncOp<String> for Archive {
    async fn call(&self, s: &mut Session) -> Result<String> {
        let folder = archive_folder(s, &self.1, &self.2).await?;
        SetSeen(self.0, true).call(s).await?;
        // Dealt with: the star ("kept") ends.
        SetFlag(self.0, "\\Flagged", false).call(s).await?;
        move_to(s, self.0, &folder).await?;
        Ok(folder)
    }
}

/// Creates a folder; "already exists" is fine.
async fn ensure_folder(s: &mut Session, folder: &str) -> Result<()> {
    match with_timeout(s.create(encode(folder))).await {
        Ok(()) => Ok(()),
        Err(e) if already_exists(&e) => Ok(()),
        // Some servers refuse CREATE for existing special folders (e.g. INBOX) without ALREADYEXISTS.
        Err(e) => {
            let list: Vec<_> = with_timeout(s.list(Some(""), Some("*"))).await?.try_collect().await?;
            if list.iter().any(|n| decode(n.name()) == folder) { Ok(()) } else { Err(e).with_context(|| format!("Failed to create folder '{folder}'")) }
        }
    }
}

struct MoveUid {
    uid: u32,
    folder: String,
}
impl AsyncOp<()> for MoveUid {
    async fn call(&self, s: &mut Session) -> Result<()> {
        // A mail that leaves the inbox has been dealt with: read.
        SetSeen(self.uid, true).call(s).await?;
        SetFlag(self.uid, "\\Flagged", false).call(s).await?;
        move_to(s, self.uid, &self.folder).await
    }
}

struct ResolveChild {
    parent: String,
    child: String,
    create: bool,
}
impl AsyncOp<Option<String>> for ResolveChild {
    async fn call(&self, s: &mut Session) -> Result<Option<String>> {
        let list: Vec<_> = with_timeout(s.list(Some(""), Some("*"))).await?.try_collect().await?;
        let delim = list.iter().find(|n| decode(n.name()) == self.parent).and_then(|n| n.delimiter()).unwrap_or("/").to_string();
        let full = format!("{}{delim}{}", self.parent, self.child);
        if list.iter().any(|n| decode(n.name()) == full) {
            return Ok(Some(full));
        }
        if !self.create {
            return Ok(None);
        }
        match with_timeout(s.create(encode(&full))).await {
            Ok(()) => Ok(Some(full)),
            // Already there (e.g. created meanwhile by another client) – just as good.
            Err(e) if already_exists(&e) => Ok(Some(full)),
            Err(e) => Err(e).with_context(|| format!("Failed to create folder '{full}'")),
        }
    }
}

struct ListFolderInfos;
impl AsyncOp<Vec<RawFolder>> for ListFolderInfos {
    async fn call(&self, s: &mut Session) -> Result<Vec<RawFolder>> {
        let list: Vec<_> = with_timeout(s.list(Some(""), Some("*"))).await?.try_collect().await?;
        Ok(list
            .iter()
            .map(|n| RawFolder {
                name: decode(n.name()),
                delimiter: n.delimiter().map(str::to_string),
                flags: n
                    .attributes()
                    .iter()
                    .filter_map(|a| match a {
                        NameAttribute::NoSelect => Some("\\Noselect".to_string()),
                        NameAttribute::All => Some("\\All".to_string()),
                        NameAttribute::Archive => Some("\\Archive".to_string()),
                        NameAttribute::Drafts => Some("\\Drafts".to_string()),
                        NameAttribute::Flagged => Some("\\Flagged".to_string()),
                        NameAttribute::Junk => Some("\\Junk".to_string()),
                        NameAttribute::Sent => Some("\\Sent".to_string()),
                        NameAttribute::Trash => Some("\\Trash".to_string()),
                        NameAttribute::Extension(x) => Some(x.to_string()),
                        _ => None,
                    })
                    .collect(),
            })
            .collect())
    }
}

/// STATUS of a folder: messages and unread. Leaves the watched mailbox selected.
struct FolderCount(String);
impl AsyncOp<(u32, u32)> for FolderCount {
    async fn call(&self, s: &mut Session) -> Result<(u32, u32)> {
        let mb = with_timeout(s.status(encode(&self.0), "(MESSAGES UNSEEN)")).await.with_context(|| format!("STATUS of '{}' failed", self.0))?;
        Ok((mb.exists, mb.unseen.unwrap_or(0)))
    }
}

struct FolderMark(String);
impl AsyncOp<String> for FolderMark {
    async fn call(&self, s: &mut Session) -> Result<String> {
        let mb = with_timeout(s.status(encode(&self.0), "(MESSAGES UIDNEXT UIDVALIDITY)")).await.with_context(|| format!("STATUS of '{}' failed", self.0))?;
        Ok(format!("{}:{}:{}", mb.uid_validity.unwrap_or(0), mb.uid_next.unwrap_or(0), mb.exists))
    }
}

struct FolderGlance {
    folder: String,
    since: String,
    latest: u32,
    account_id: String,
    label: String,
    mailbox: String,
}
impl AsyncOp<Glance> for FolderGlance {
    async fn call(&self, s: &mut Session) -> Result<Glance> {
        let (count, unread) = FolderCount(self.folder.clone()).call(s).await?;
        if count == 0 {
            return Ok(Glance { recent: Some(0), ..Default::default() });
        }
        let result = async {
            let mb = with_timeout(s.select(encode(&self.folder))).await.with_context(|| format!("Failed to open '{}'", self.folder))?;
            let recent = with_timeout(s.uid_search(format!("NOT DELETED SINCE {}", self.since))).await?.len() as u32;
            let mut latest = vec![];
            if mb.exists > 0 {
                // By position: the server need not look through the whole folder.
                let from = mb.exists.saturating_sub(self.latest - 1).max(1);
                let uids: Vec<u32> = with_timeout(s.uid_search(format!("{from}:{} NOT DELETED", mb.exists))).await?.into_iter().collect();
                let origin = |uid| Origin { account_id: &self.account_id, account: &self.label, uid_validity: mb.uid_validity.unwrap_or(0), uid };
                latest = fetch_summaries(s, &uids, &origin).await?.into_values().collect();
                latest.sort_by_key(|m| std::cmp::Reverse(m.uid));
            }
            Ok(Glance { count, unread, recent: Some(recent), latest })
        }
        .await;
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result
    }
}

struct Append {
    folder: String,
    flags: String,
    raw: Vec<u8>,
}
impl AsyncOp<()> for Append {
    async fn call(&self, s: &mut Session) -> Result<()> {
        with_timeout(s.append(encode(&self.folder), Some(&self.flags), None, &self.raw)).await.with_context(|| format!("Failed to store the mail in '{}'", self.folder))
    }
}

/// The settings mails of one scope: all mails of the folder are looked at, as not every server searches its own headers.
struct ReadSettings {
    folder: String,
    scope: String,
    mailbox: String,
}
impl AsyncOp<Vec<(u32, String)>> for ReadSettings {
    async fn call(&self, s: &mut Session) -> Result<Vec<(u32, String)>> {
        let result = async {
            let mb = with_timeout(s.select(encode(&self.folder))).await.with_context(|| format!("Failed to open '{}'", self.folder))?;
            if mb.exists == 0 {
                return Ok(vec![]);
            }
            let query = format!("(UID FLAGS BODY.PEEK[HEADER.FIELDS ({})])", crate::base::shared::HEADER);
            let stream = with_timeout(s.uid_fetch("1:*", &query)).await.context("FETCH failed")?;
            let fetches: Vec<_> = tokio::time::timeout(COMMAND_TIMEOUT, stream.try_collect()).await.context("Server did not respond – connection lost")??;
            let mut uids = vec![];
            for f in &fetches {
                let Some(uid) = f.uid else { continue };
                if f.flags().any(|x| matches!(x, async_imap::types::Flag::Deleted)) {
                    continue;
                }
                let head = String::from_utf8_lossy(f.header().unwrap_or(&[])).to_string();
                let value = head.split_once(':').map(|(_, v)| v.trim().to_string()).unwrap_or_default();
                if value.eq_ignore_ascii_case(&self.scope) {
                    uids.push(uid);
                }
            }
            let mut out = vec![];
            for uid in uids {
                let raw = fetch_raw(s, uid).await?;
                if let Some(text) = settings_text(&raw) {
                    out.push((uid, text));
                }
            }
            Ok::<_, anyhow::Error>(out)
        }
        .await;
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result
    }
}

/// The JSON attachment of a settings mail.
pub(crate) fn settings_text(raw: &[u8]) -> Option<String> {
    use mail_parser::MimeHeaders;
    let msg = mail_parser::MessageParser::default().parse(raw)?;
    let text = msg
        .attachments()
        .find(|p| p.attachment_name() == Some(crate::base::shared::FILE) || p.content_type().is_some_and(|c| c.c_type.eq_ignore_ascii_case("application") && c.subtype().is_some_and(|t| t.eq_ignore_ascii_case("json"))))
        .map(|p| String::from_utf8_lossy(p.contents()).to_string());
    text
}

struct DeleteUids {
    folder: String,
    uids: Vec<u32>,
    mailbox: String,
}
impl AsyncOp<()> for DeleteUids {
    async fn call(&self, s: &mut Session) -> Result<()> {
        if self.uids.is_empty() {
            return Ok(());
        }
        let set = self.uids.iter().map(u32::to_string).collect::<Vec<_>>().join(",");
        let result = async {
            let trash = gmail_trash(s, &self.folder, &self.mailbox).await?;
            with_timeout(s.select(encode(&self.folder))).await.with_context(|| format!("Failed to open '{}'", self.folder))?;
            if let Some(trash) = trash {
                return move_set(s, &set, &trash).await;
            }
            let _: Vec<_> = with_timeout(s.uid_store(&set, "+FLAGS.SILENT (\\Deleted)")).await?.try_collect().await?;
            // Servers without UIDPLUS refuse this; the mails are marked as deleted, which hides them.
            if let Ok(gone) = with_timeout(s.uid_expunge(&set)).await {
                let _: std::result::Result<Vec<_>, _> = gone.try_collect().await;
            }
            Ok::<_, anyhow::Error>(())
        }
        .await;
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result
    }
}

/// Looks for a Message-ID in a folder; with `remove` the hits are deleted and expunged.
/// A mail and where it is.
#[derive(Debug, serde::Serialize)]
pub struct FoundMail {
    #[serde(flatten)]
    pub mail: MailSummary,
    /// None in the inbox, as with the mails the window knows.
    pub folder: Option<String>,
}

/// A search reads at most so many folders of an account, and hits of a folder.
const SEARCH_FOLDERS: usize = 60;
const SEARCH_HITS: usize = 40;

struct SearchFolder {
    folder: String,
    query: Query,
    account_id: String,
    label: String,
    mailbox: String,
}
impl AsyncOp<(Vec<MailSummary>, bool)> for SearchFolder {
    async fn call(&self, s: &mut Session) -> Result<(Vec<MailSummary>, bool)> {
        let text = if self.query.is_ascii() {
            Text::Quoted
        } else {
            let caps = with_timeout(s.capabilities()).await?;
            if caps.has_str("LITERAL+") || caps.has_str("LITERAL-") { Text::Literal } else { Text::Quoted }
        };
        let result = async {
            let mb = with_timeout(s.select(encode(&self.folder))).await.with_context(|| format!("Failed to open '{}'", self.folder))?;
            if mb.exists == 0 {
                return Ok((vec![], false));
            }
            let mut uids: Vec<u32> = with_timeout(s.uid_search(self.query.imap(text))).await.context("SEARCH failed")?.into_iter().collect();
            uids.sort_unstable_by(|a, b| b.cmp(a));
            let cut = uids.len() > SEARCH_HITS;
            uids.truncate(SEARCH_HITS);
            if uids.is_empty() {
                return Ok((vec![], false));
            }
            let origin = |uid| Origin { account_id: &self.account_id, account: &self.label, uid_validity: mb.uid_validity.unwrap_or(0), uid };
            Ok((fetch_summaries(s, &uids, &origin).await?.into_values().collect(), cut))
        }
        .await;
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result
    }
}

struct FindMail {
    folders: Vec<String>,
    message_id: String,
    account_id: String,
    label: String,
    mailbox: String,
}
impl AsyncOp<Option<FoundMail>> for FindMail {
    async fn call(&self, s: &mut Session) -> Result<Option<FoundMail>> {
        let id = self.message_id.trim_matches(['<', '>']).replace('"', "");
        let result = async {
            for folder in &self.folders {
                let mb = match with_timeout(s.select(encode(folder))).await {
                    Ok(mb) => mb,
                    Err(e) if is_connection_error(&e) => return Err(e),
                    // Not every folder can be opened.
                    Err(_) => continue,
                };
                if mb.exists == 0 {
                    continue;
                }
                let uids = with_timeout(s.uid_search(format!("NOT DELETED HEADER Message-ID \"{id}\""))).await?;
                let uids: Vec<u32> = uids.into_iter().collect();
                let origin = |uid| Origin { account_id: &self.account_id, account: &self.label, uid_validity: mb.uid_validity.unwrap_or(0), uid };
                // The server also finds an id that only contains this one.
                let mails = if uids.is_empty() { HashMap::new() } else { fetch_summaries(s, &uids, &origin).await? };
                if let Some(mail) = mails.into_values().filter(|m| m.message_id.as_deref() == Some(id.as_str())).max_by_key(|m| m.uid) {
                    return Ok(Some(FoundMail { mail, folder: (*folder != self.mailbox).then(|| folder.clone()) }));
                }
            }
            Ok(None)
        }
        .await;
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result
    }
}

struct FindMessageId {
    folder: String,
    message_id: String,
    remove: bool,
    mailbox: String,
}
impl AsyncOp<bool> for FindMessageId {
    async fn call(&self, s: &mut Session) -> Result<bool> {
        let id = self.message_id.trim_matches(['<', '>']).replace('"', "");
        let result = async {
            let trash = if self.remove { gmail_trash(s, &self.folder, &self.mailbox).await? } else { None };
            with_timeout(s.select(encode(&self.folder))).await.with_context(|| format!("Failed to open '{}'", self.folder))?;
            let uids = with_timeout(s.uid_search(format!("NOT DELETED HEADER Message-ID \"{id}\""))).await?;
            if self.remove {
                for uid in &uids {
                    if let Some(trash) = &trash {
                        if !gmail_sent(s, *uid, &self.folder, &self.mailbox).await? {
                            move_to(s, *uid, trash).await?;
                            continue;
                        }
                    }
                    let _: Vec<_> = with_timeout(s.uid_store(uid.to_string(), "+FLAGS.SILENT (\\Deleted)")).await?.try_collect().await?;
                    // Servers without UIDPLUS refuse this; the mail is marked as deleted, which hides it.
                    if let Ok(gone) = with_timeout(s.uid_expunge(uid.to_string())).await {
                        let _: std::result::Result<Vec<_>, _> = gone.try_collect().await;
                    }
                }
            }
            Ok::<_, anyhow::Error>(!uids.is_empty())
        }
        .await;
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result
    }
}

struct FlagMessageId {
    folder: String,
    message_id: String,
    on: bool,
    mailbox: String,
}
impl AsyncOp<()> for FlagMessageId {
    async fn call(&self, s: &mut Session) -> Result<()> {
        let id = self.message_id.trim_matches(['<', '>']).replace('"', "");
        let result = async {
            with_timeout(s.select(encode(&self.folder))).await.with_context(|| format!("Failed to open '{}'", self.folder))?;
            let uids = with_timeout(s.uid_search(format!("HEADER Message-ID \"{id}\""))).await?;
            if uids.is_empty() {
                bail!("Mail not found in '{}'", self.folder);
            }
            for uid in uids {
                SetFlag(uid, "\\Flagged", self.on).call(s).await?;
            }
            Ok(())
        }
        .await;
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result
    }
}

struct ListFolders;
impl AsyncOp<Vec<String>> for ListFolders {
    async fn call(&self, s: &mut Session) -> Result<Vec<String>> {
        let list: Vec<_> = with_timeout(s.list(Some(""), Some("*"))).await?.try_collect().await?;
        let mut names: Vec<String> = list.iter().filter(|n| !n.attributes().contains(&NameAttribute::NoSelect)).map(|n| decode(n.name())).collect();
        names.sort();
        Ok(names)
    }
}

fn already_exists(e: &anyhow::Error) -> bool {
    let msg = format!("{e:#}").to_lowercase();
    msg.contains("alreadyexists") || msg.contains("already exists")
}

struct ResolveFolder {
    name: String,
    create: bool,
}
impl AsyncOp<Option<String>> for ResolveFolder {
    async fn call(&self, s: &mut Session) -> Result<Option<String>> {
        let list: Vec<_> = with_timeout(s.list(Some(""), Some("*"))).await?.try_collect().await?;
        let wanted = self.name.to_lowercase();
        let leaf = |n: &async_imap::types::Name| {
            let d = n.delimiter().unwrap_or("/");
            decode(n.name()).rsplit(d).next().unwrap_or("").to_lowercase()
        };
        let selectable = |n: &&async_imap::types::Name| !n.attributes().contains(&NameAttribute::NoSelect);
        // A full path ("Folders/Receipts") first, then the last name part.
        if let Some(n) = list.iter().filter(selectable).find(|n| decode(n.name()).to_lowercase() == wanted) {
            return Ok(Some(decode(n.name())));
        }
        if let Some(n) = list.iter().filter(selectable).find(|n| leaf(n) == wanted) {
            return Ok(Some(decode(n.name())));
        }
        if !self.create {
            return Ok(None);
        }
        let top_level = with_timeout(s.create(encode(&self.name))).await;
        if top_level.is_ok() || top_level.as_ref().is_err_and(already_exists) {
            return Ok(Some(self.name.clone()));
        }
        // Proton Mail Bridge: own folders only below "Folders/".
        if let Some(parent) = list.iter().find(|n| n.name().eq_ignore_ascii_case("Folders")) {
            let full = format!("{}{}{}", decode(parent.name()), parent.delimiter().unwrap_or("/"), self.name);
            with_timeout(s.create(encode(&full))).await.with_context(|| format!("Failed to create folder '{full}'"))?;
            return Ok(Some(full));
        }
        top_level.map(|_| None).with_context(|| format!("Failed to create folder '{}'", self.name))
    }
}

/// IMAP date (`10-Nov-2026`) of the day `days` days ago (UTC).
pub fn imap_date_days_ago(days: u32) -> String {
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_secs() as i64;
    imap_date(now / 86_400 - days as i64)
}

/// Days since 1970-01-01 → `DD-Mon-YYYY` (civil calendar, H. Hinnant's algorithm).
pub(super) fn imap_date(days_since_epoch: i64) -> String {
    let z = days_since_epoch + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = doy - (153 * mp + 2) / 5 + 1;
    let month = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = yoe + era * 400 + i64::from(month <= 2);
    const MONTHS: [&str; 12] = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    format!("{day:02}-{}-{year}", MONTHS[(month - 1) as usize])
}

struct FolderMails {
    folder: String,
    limit: usize,
    /// IMAP date: only mails received since then.
    since: Option<String>,
    /// Only mails with a star.
    flagged: bool,
    account_id: String,
    label: String,
    mailbox: String,
}
impl AsyncOp<(Vec<MailSummary>, bool)> for FolderMails {
    async fn call(&self, s: &mut Session) -> Result<(Vec<MailSummary>, bool)> {
        // The watched mailbox is already selected on a command connection, but a
        // fresh SELECT is still needed for current UIDVALIDITY and EXISTS.
        let other = self.folder != self.mailbox;
        let Ok(mb) = with_timeout(s.select(encode(&self.folder))).await else {
            if other {
                with_timeout(s.select(encode(&self.mailbox))).await?;
            }
            return Ok((vec![], false));
        };
        let result = async {
            let mut query = self.since.as_ref().map_or("NOT DELETED".to_string(), |d| format!("NOT DELETED SINCE {d}"));
            if self.flagged {
                query.push_str(" FLAGGED");
            }
            let mut uids: Vec<u32> = with_timeout(s.uid_search(&query)).await?.into_iter().collect();
            // More mails in the folder than found since the date: older ones exist.
            // Saves a second SEARCH round trip.
            let older = (mb.exists as usize) > uids.len();
            uids.sort_unstable();
            let newest: Vec<u32> = uids.iter().rev().take(self.limit).copied().collect();
            let uv = mb.uid_validity.unwrap_or(0);
            let origin = |uid| Origin { account_id: &self.account_id, account: &self.label, uid_validity: uv, uid };
            let mut mails: Vec<MailSummary> = fetch_summaries(s, &newest, &origin).await?.into_values().collect();
            mails.sort_by_key(|m| std::cmp::Reverse(m.uid));
            Ok::<_, anyhow::Error>((mails, older || uids.len() > self.limit))
        }
        .await;
        if other {
            with_timeout(s.select(encode(&self.mailbox))).await?;
        }
        result
    }
}

struct Noop;
impl AsyncOp<()> for Noop {
    async fn call(&self, s: &mut Session) -> Result<()> {
        with_timeout(s.noop()).await?;
        Ok(())
    }
}

struct MoveById {
    from: Vec<String>,
    message_id: String,
    to: Option<String>,
    mailbox: String,
    archive_folder: String,
    /// Back in the inbox as a kept mail (undo of "done" for a kept mail).
    keep: bool,
}
impl AsyncOp<String> for MoveById {
    async fn call(&self, s: &mut Session) -> Result<String> {
        let target = match &self.to {
            Some(f) => {
                ensure_folder(s, f).await?;
                f.clone()
            }
            None => archive_folder(s, &self.from[0], &self.archive_folder).await?,
        };
        let id = self.message_id.trim_matches(['<', '>']).replace('"', "");
        let result = async {
            for folder in &self.from {
                if with_timeout(s.select(encode(folder))).await.is_err() {
                    continue;
                }
                let Some(uid) = with_timeout(s.uid_search(format!("HEADER Message-ID \"{id}\""))).await?.into_iter().max() else { continue };
                if *folder == target {
                    return Ok(());
                }
                // Out of the inbox it has been dealt with: read. Back in the inbox it is open again: unread.
                SetSeen(uid, target != self.mailbox).call(s).await?;
                // Leaving the inbox ends the star; coming back, an undone "kept" gets it again.
                SetFlag(uid, "\\Flagged", target == self.mailbox && self.keep).call(s).await?;
                return move_to(s, uid, &target).await;
            }
            // Not in any source: maybe it already reached the target.
            if with_timeout(s.select(encode(&target))).await.is_ok() && !with_timeout(s.uid_search(format!("HEADER Message-ID \"{id}\""))).await?.is_empty() {
                return Ok(());
            }
            bail!("Mail not found – it may have been moved or deleted elsewhere")
        }
        .await;
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result.map(|_| target)
    }
}

struct SetFlag(u32, &'static str, bool);
impl AsyncOp<()> for SetFlag {
    async fn call(&self, s: &mut Session) -> Result<()> {
        let op = format!("{}FLAGS.SILENT ({})", if self.2 { "+" } else { "-" }, self.1);
        let stream = with_timeout(s.uid_store(self.0.to_string(), &op)).await.context("STORE failed")?;
        let _: Vec<_> = stream.try_collect().await?;
        Ok(())
    }
}

struct ContentById {
    folders: Vec<String>,
    message_id: String,
    mailbox: String,
}
impl AsyncOp<MailContent> for ContentById {
    async fn call(&self, s: &mut Session) -> Result<MailContent> {
        let id = self.message_id.trim_matches(['<', '>']).replace('"', "");
        let mut found = None;
        for folder in &self.folders {
            if with_timeout(s.select(encode(folder))).await.is_err() {
                continue;
            }
            let uids = with_timeout(s.uid_search(format!("HEADER Message-ID \"{id}\""))).await?;
            if let Some(uid) = uids.into_iter().max() {
                found = Some(fetch_raw(s, uid).await);
                break;
            }
        }
        // The command connection is expected to have the watched mailbox selected.
        with_timeout(s.select(encode(&self.mailbox))).await?;
        match found {
            Some(raw) => Ok(parse::parse_content(&raw?)),
            None => bail!("Mail not found – it may have been deleted or moved"),
        }
    }
}

struct Unarchive {
    folder: String,
    message_ids: Vec<String>,
    mailbox: String,
    /// The mails were kept before: they get the star back.
    keep: bool,
    /// Leave the read state alone (undo of tidying up the old inbox); otherwise they come back unread.
    untouched: bool,
}
impl AsyncOp<usize> for Unarchive {
    async fn call(&self, s: &mut Session) -> Result<usize> {
        with_timeout(s.select(encode(&self.folder))).await.with_context(|| format!("Failed to open '{}'", self.folder))?;
        let mut moved = 0;
        let result = async {
            for id in &self.message_ids {
                let id = id.trim_matches(['<', '>']).replace('"', "");
                let uids = with_timeout(s.uid_search(format!("HEADER Message-ID \"{id}\""))).await?;
                for uid in uids {
                    if !self.untouched {
                        SetSeen(uid, false).call(s).await?;
                    }
                    if self.keep {
                        SetFlag(uid, "\\Flagged", true).call(s).await?;
                    }
                    move_to(s, uid, &self.mailbox).await?;
                    moved += 1;
                }
            }
            Ok::<_, anyhow::Error>(())
        }
        .await;
        // The command connection is expected to have the watched mailbox selected.
        with_timeout(s.select(encode(&self.mailbox))).await?;
        result.map(|_| moved)
    }
}

struct OldUids {
    /// IMAP date: mails received before it.
    before: String,
}
impl AsyncOp<(usize, Vec<u32>)> for OldUids {
    async fn call(&self, s: &mut Session) -> Result<(usize, Vec<u32>)> {
        let total = with_timeout(s.uid_search("NOT DELETED")).await.context("SEARCH failed")?.len();
        let mut old: Vec<u32> = with_timeout(s.uid_search(format!("NOT DELETED NOT FLAGGED BEFORE {}", self.before))).await.context("SEARCH failed")?.into_iter().collect();
        old.sort_unstable();
        Ok((total, old))
    }
}

struct ArchiveOld {
    uids: Vec<u32>,
    mailbox: String,
    chosen: String,
}
impl AsyncOp<(String, Vec<String>)> for ArchiveOld {
    async fn call(&self, s: &mut Session) -> Result<(String, Vec<String>)> {
        let folder = archive_folder(s, &self.mailbox, &self.chosen).await?;
        let origin = |uid| Origin { account_id: "", account: "", uid_validity: 0, uid };
        // Headers only; the Message-IDs let the mails be found again in the archive.
        let mut message_ids = vec![];
        for chunk in self.uids.chunks(FETCH_CHUNK) {
            let set = chunk.iter().map(u32::to_string).collect::<Vec<_>>().join(",");
            let stream = with_timeout(s.uid_fetch(&set, "(UID BODY.PEEK[HEADER])")).await.context("FETCH failed")?;
            let fetches: Vec<_> = tokio::time::timeout(COMMAND_TIMEOUT, stream.try_collect()).await.context("Server did not respond – connection lost")??;
            message_ids.extend(fetches.iter().filter_map(|f| f.uid.and_then(|uid| parse::summarize(&origin(uid), f.header().unwrap_or(&[]), &[]).message_id)));
        }
        let set = self.uids.iter().map(u32::to_string).collect::<Vec<_>>().join(",");
        move_set(s, &set, &folder).await?;
        Ok((folder, message_ids))
    }
}

struct Delete(u32, String);
impl AsyncOp<String> for Delete {
    async fn call(&self, s: &mut Session) -> Result<String> {
        // Never expunge: without a trash folder one is created, so deleting can be undone.
        let trash = trash_folder(s, &self.1).await?;
        // Deleted mails count as dealt with: read.
        SetSeen(self.0, true).call(s).await?;
        SetFlag(self.0, "\\Flagged", false).call(s).await?;
        move_to(s, self.0, &trash).await?;
        Ok(trash)
    }
}

/// The trash of a Gmail account, None anywhere else. Gmail has labels, not folders: a mail expunged from
/// one stays in "All Mail" for ever. Only from the trash does it go away (after 30 days).
async fn gmail_trash(s: &mut Session, folder: &str, mailbox: &str) -> Result<Option<String>> {
    if !with_timeout(s.capabilities()).await?.has_str("X-GM-EXT-1") {
        return Ok(None);
    }
    Ok(find_folder(s, &[NameAttribute::Trash], &super::roles::current().names_of("trash"), mailbox).await?.filter(|t| t != folder))
}

/// Whether Gmail holds this mail of `folder` in Sent as well. A draft leaves with its own Message-ID, so Gmail may
/// keep the draft and the sent mail as one; in the trash both would be gone. Leaves `folder` selected.
async fn gmail_sent(s: &mut Session, uid: u32, folder: &str, mailbox: &str) -> Result<bool> {
    let Some(sent) = find_folder(s, &[NameAttribute::Sent], &super::roles::current().names_of("sent"), mailbox).await? else { return Ok(false) };
    let fetched: Vec<_> = with_timeout(s.uid_fetch(uid.to_string(), "(UID X-GM-MSGID)")).await?.try_collect().await?;
    // Without a clear answer the mail counts as sent: then only the draft's label goes.
    let Some(id) = fetched.iter().find_map(|f| f.gmail_msg_id().copied()) else { return Ok(true) };
    with_timeout(s.select(encode(&sent))).await?;
    let found = with_timeout(s.uid_search(format!("X-GM-MSGID {id}"))).await;
    with_timeout(s.select(encode(folder))).await?;
    Ok(!found?.is_empty())
}

/// The trash folder, created as `Trash` if the server has none: deleting never expunges.
async fn trash_folder(s: &mut Session, mailbox: &str) -> Result<String> {
    Ok(match find_folder(s, &[NameAttribute::Trash], &super::roles::current().names_of("trash"), mailbox).await? {
        Some(trash) => trash,
        None => {
            ensure_folder(s, "Trash").await?;
            "Trash".to_string()
        }
    })
}

struct TrashById {
    from: String,
    message_id: String,
    mailbox: String,
}
impl AsyncOp<String> for TrashById {
    async fn call(&self, s: &mut Session) -> Result<String> {
        let trash = trash_folder(s, &self.mailbox).await?;
        let id = self.message_id.trim_matches(['<', '>']).replace('"', "");
        with_timeout(s.select(encode(&self.from))).await.context("SELECT failed")?;
        let uid = with_timeout(s.uid_search(format!("HEADER Message-ID \"{id}\""))).await?.into_iter().max()
            .context("Mail not found – it may have been moved or deleted elsewhere")?;
        SetSeen(uid, true).call(s).await?;
        SetFlag(uid, "\\Flagged", false).call(s).await?;
        move_to(s, uid, &trash).await?;
        Ok(trash)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A mail by its number alone, without a check of the numbering.
    fn at(uid: u32) -> MailAt {
        MailAt { uid, validity: 0 }
    }

    /// Needs the local Dovecot test server: `cargo test invite_behind -- --ignored`
    #[tokio::test]
    #[ignore]
    async fn test_invite_behind_a_long_html_against_dovecot() {
        let account = AccountConfig {
            id: "t".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31993,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            ..Default::default()
        };
        let mut s = connect(&account).await.unwrap();
        s.create("Termine").await.ok();
        let html = "<p>Lange Zeile einer Einladung</p>\r\n".repeat(1200);
        for (id, class) in [("google", "Sender: Google Calendar <calendar-notification@google.com>\r\n"), ("other", "")] {
            let raw = format!("Message-ID: <{id}@x.example>\r\nFrom: Mira <mira@x.example>\r\n{class}Subject: Einladung\r\nMIME-Version: 1.0\r\nContent-Type: multipart/alternative; boundary=b\r\n\r\n--b\r\nContent-Type: text/html\r\n\r\n{html}\r\n--b\r\nContent-Type: text/calendar; method=REQUEST\r\n\r\nBEGIN:VCALENDAR\r\nMETHOD:REQUEST\r\nBEGIN:VEVENT\r\nDTSTART:20270112T173000Z\r\nSUMMARY:Elternabend\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n--b--\r\n");
            s.append("Termine", None, None, raw.as_bytes()).await.unwrap();
        }
        s.select("Termine").await.unwrap();
        let origin = |uid| Origin { account_id: "t", account: "Test", uid_validity: 1, uid };
        let found = fetch_summaries(&mut s, &[1, 2], &origin).await.unwrap();
        assert_eq!(found[&1].invite, Some("request"), "looked further down");
        assert_eq!(found[&2].invite, None, "only a calendar is read further");
        let opened = parse::parse_content(&fetch_raw(&mut s, 2).await.unwrap());
        assert_eq!(opened.invite.unwrap().title, "Elternabend");
        s.logout().await.ok();
    }

    /// Needs the local Dovecot test server: `cargo test search_on -- --ignored`
    #[tokio::test]
    #[ignore]
    async fn test_search_on_the_server_against_dovecot() {
        let account = AccountConfig {
            id: "t".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31993,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            ..Default::default()
        };
        let cmds = Commands::default();
        let mut s = connect(&account).await.unwrap();
        let put = async |s: &mut Session, folder: &str, subject: &str, id: &str| {
            s.create(folder).await.ok();
            let raw = format!("Message-ID: <{id}@x.example>\r\nFrom: Jörg <joerg@x.example>\r\nTo: test@maillet.example\r\nCc: Mira <mira@x.example>\r\nSubject: {subject}\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nDas Kennwort lautet Zwiebelkuchen.\r\n");
            s.append(folder, None, None, raw.as_bytes()).await.unwrap();
        };
        put(&mut s, "Suche.Tief", "Grüße aus dem Harz", "deep").await;
        put(&mut s, "Trash", "Grüße aus dem Müll", "trash").await;
        let find = async |words: &[&str], from: &[&str], in_text: bool| {
            let list = |l: &[&str]| l.iter().map(|w| w.to_string()).collect::<Vec<_>>();
            let (hits, _) = cmds.search(&account, &Query { words: list(words), from: list(from), before: None, in_text }, || true).await.unwrap();
            hits.into_iter().map(|h| (h.mail.message_id.unwrap_or_default(), h.folder)).collect::<Vec<_>>()
        };
        let deep = vec![("deep@x.example".to_string(), Some("Suche.Tief".to_string()))];
        assert_eq!(find(&["grüße", "harz"], &[], false).await, deep);
        assert_eq!(find(&["mira", "Harz"], &["joerg"], false).await, deep);
        assert!(find(&["Zwiebelkuchen"], &[], false).await.is_empty());
        assert_eq!(find(&["Zwiebelkuchen"], &[], true).await, deep, "nothing from the trash");
        assert!(find(&["harz"], &["mira"], false).await.is_empty());
        // The inbox is searched too, and names no folder; both ways to send umlauts work.
        assert!(find(&["Atlas"], &[], false).await.iter().any(|h| h.1.is_none()));
        s.select("Suche.Tief").await.unwrap();
        let q = Query { words: vec!["Grüße".into()], ..Default::default() };
        for text in [Text::Literal, Text::Quoted] {
            assert_eq!(s.uid_search(q.imap(text)).await.unwrap().len(), 1);
        }
        // Not wanted any more: nothing is asked.
        assert!(cmds.search(&account, &q, || false).await.unwrap().0.is_empty());
    }

    /// Needs a local Dovecot test server with the mails from the seed script
    /// (see DEVELOPMENT.md): `cargo test imap_commands -- --ignored`
    #[tokio::test]
    #[ignore]
    async fn test_imap_commands_against_dovecot() {
        let account = AccountConfig {
            id: "t".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31993,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            ..Default::default()
        };
        let mut s = connect(&account).await.unwrap();
        let mb = s.select("INBOX").await.unwrap();
        let all: Vec<u32> = s.uid_search("ALL").await.unwrap().into_iter().collect();
        let unseen = s.uid_search("UNSEEN").await.unwrap();
        assert!(all.len() >= 4, "seed mails missing: {all:?}");
        let origin = |uid| Origin { account_id: "t", account: "Test", uid_validity: mb.uid_validity.unwrap_or(0), uid };
        let summaries = fetch_summaries(&mut s, &all, &origin).await.unwrap();
        assert_eq!(summaries.len(), all.len());
        let jana = summaries.values().find(|m| m.from_name.as_deref() == Some("Jana Wolff")).expect("mail from Jana");
        assert!(jana.preview.starts_with("Hallo, anbei die Spezifikation für"), "{}", jana.preview);
        assert!(jana.has_attachments);
        assert!(summaries.values().any(|m| m.bulk));
        assert!(summaries.values().find(|m| m.subject == "Bereits gelesen").unwrap().seen, "\\Seen flag is fetched");
        assert!(!jana.seen || !unseen.is_empty());
        // Fetching the preview must not mark anything as read.
        assert_eq!(s.uid_search("UNSEEN").await.unwrap().len(), unseen.len());

        let cmds = Commands::default();
        // Period filter on the server: all seed mails are from today, nothing older.
        let (recent, older) = cmds.folder_mails_since(&account, "INBOX", Some(7), 500).await.unwrap();
        assert_eq!(recent.len(), all.len());
        assert!(!older);
        let content = cmds.content(&account, at(jana.uid)).await.unwrap();
        assert!(content.text.contains("Login-Flow (v0.9)"));
        let names: Vec<_> = content.attachments.iter().map(|a| a.name.as_str()).collect();
        assert_eq!(names, vec!["Atlas-Spec-v0.9.pdf"]);
        let (name, data) = parse::attachment(&content.raw, 0).expect("attachment");
        assert_eq!(name, "Atlas-Spec-v0.9.pdf");
        assert_eq!(data.len(), content.attachments[0].size);

        cmds.set_seen(&account, at(jana.uid), true).await.unwrap();
        s.noop().await.unwrap();
        assert!(!s.uid_search("UNSEEN").await.unwrap().contains(&jana.uid));
        cmds.set_seen(&account, at(jana.uid), false).await.unwrap();
        s.noop().await.unwrap();
        assert!(s.uid_search("UNSEEN").await.unwrap().contains(&jana.uid));

        // A number of an older numbering of the mailbox: nothing is touched, and the watchers are told.
        let (_, right) = MailAt::of_id(&jana.id).unwrap();
        assert_ne!(right.validity, 0);
        let told = cmds.renumbered.notified();
        let stale = MailAt { validity: right.validity + 1, ..right };
        for e in [cmds.archive(&account, stale).await.unwrap_err(), cmds.delete(&account, stale).await.unwrap_err(), cmds.set_seen(&account, stale, true).await.unwrap_err()] {
            assert!(e.is::<Renumbered>(), "{e:#}");
        }
        tokio::time::timeout(Duration::from_secs(1), told).await.expect("the watchers hear of it");
        s.noop().await.unwrap();
        assert!(s.uid_search("UNSEEN").await.unwrap().contains(&jana.uid), "untouched");
        assert!(cmds.content(&account, right).await.unwrap().text.contains("Login-Flow (v0.9)"));

        // The reused command connection must keep working.
        let folder = cmds.archive(&account, at(jana.uid)).await.unwrap();
        assert_eq!(folder, "Archive");
        s.noop().await.unwrap();
        assert!(!s.uid_search("ALL").await.unwrap().contains(&jana.uid));

        // Undo: found again by Message-ID, back in the inbox and unread.
        let mid = jana.message_id.clone().expect("seed mail has a Message-ID");
        assert_eq!(cmds.unarchive(&account, "Archive", &[mid], false).await.unwrap(), 1);
        s.noop().await.unwrap();
        let unseen_now = s.uid_search("UNSEEN").await.unwrap();
        let jana_back = s.uid_search("FROM \"jana.wolff@firma.example\"").await.unwrap();
        assert_eq!(jana_back.len(), 1);
        assert!(unseen_now.contains(jana_back.iter().next().unwrap()));
        // The command connection still works on the inbox afterwards.
        cmds.set_seen(&account, at(*jana_back.iter().next().unwrap()), true).await.unwrap();

        let tom = summaries.values().find(|m| m.subject == "Mittag heute?").unwrap();
        assert_eq!(cmds.delete(&account, at(tom.uid)).await.unwrap(), "Trash");
        s.noop().await.unwrap();
        assert!(!s.uid_search("ALL").await.unwrap().contains(&tom.uid));
        s.select("Trash").await.unwrap();
        assert_eq!(s.uid_search("ALL").await.unwrap().len(), 1);
        assert!(s.uid_search("UNSEEN").await.unwrap().is_empty(), "deleted mails are read");
        // Deleting can be undone like archiving.
        let tom_mid = tom.message_id.clone().expect("seed mail has a Message-ID");
        assert_eq!(cmds.unarchive(&account, "Trash", &[tom_mid], false).await.unwrap(), 1);
        s.noop().await.unwrap();
        assert!(s.uid_search("ALL").await.unwrap().is_empty());
        s.logout().await.ok();
    }

    #[test]
    fn test_a_number_counts_only_in_its_numbering() {
        let mail = |id: &str| parse::summarize(&Origin { account_id: id, account: "", uid_validity: 7, uid: 42 }, b"", b"");
        // Account ids may hold a colon themselves.
        assert_eq!(MailAt::of_id(&mail("a:b").id), Some(("a:b", MailAt { uid: 42, validity: 7 })));
        assert_eq!(MailAt::of_id("42"), None);
        assert!(same_numbering(&mail("a"), 7));
        assert!(!same_numbering(&mail("a"), 8));
        assert!(!is_connection_error(&Renumbered.into()), "not tried a second time");
    }

    #[test]
    fn test_imap_date_of_a_day_number() {
        assert_eq!(imap_date(0), "01-Jan-1970");
        assert_eq!(imap_date(20_800), "13-Dec-2026");
    }

    /// Needs the local Dovecot test server with `seed.py old` (see DEVELOPMENT.md):
    /// `cargo test old_inbox -- --ignored`. The mails are moved and brought back; nothing is lost.
    #[tokio::test]
    #[ignore]
    async fn test_old_inbox_against_dovecot() {
        let account = AccountConfig {
            id: "t".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31993,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            ..Default::default()
        };
        let cmds = Commands::default();
        let today = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_secs() as i64 / 86_400;
        let mut s = connect(&account).await.unwrap();
        s.select("INBOX").await.unwrap();
        let unseen_before = s.uid_search("UNSEEN").await.unwrap().len();
        let total_before = s.uid_search("ALL").await.unwrap().len();

        // 60 mails from 30 days ago, 6 of them starred: 54 are old.
        let (total, old) = cmds.old_inbox(&account, today - 14).await.unwrap();
        assert_eq!(total, total_before);
        assert_eq!(old.len(), 54, "old mails without a star: {old:?}");
        // The cutoff is a fixed day: a day before the mails arrived, none are old.
        assert!(cmds.old_inbox(&account, today - 40).await.unwrap().1.is_empty());
        // Today's mails are never old.
        assert!(!old.iter().any(|uid| *uid > total_before as u32));

        let chunk = &old[..20];
        let (folder, ids) = cmds.archive_old(&account, chunk).await.unwrap();
        assert_eq!(folder, "Archive");
        assert_eq!(ids.len(), 20, "every mail has a Message-ID");
        s.noop().await.unwrap();
        assert_eq!(s.uid_search("ALL").await.unwrap().len(), total_before - 20);
        assert_eq!(cmds.old_inbox(&account, today - 14).await.unwrap().1.len(), 34, "the rest is still to move");
        // Read stays read, unread stays unread, in the archive too.
        s.select("Archive").await.unwrap();
        let in_archive = s.uid_search("ALL").await.unwrap().len();
        let unseen_archived = s.uid_search("UNSEEN").await.unwrap().len();
        assert!(in_archive >= 20 && unseen_archived > 0 && unseen_archived < in_archive, "{unseen_archived} of {in_archive}");

        // Undo: back in the inbox with their read state; starred and recent mails were never touched.
        assert_eq!(cmds.restore_old(&account, &folder, &ids).await.unwrap(), 20);
        s.select("INBOX").await.unwrap();
        assert_eq!(s.uid_search("ALL").await.unwrap().len(), total_before);
        assert_eq!(s.uid_search("UNSEEN").await.unwrap().len(), unseen_before, "the read state survived the round trip");
        assert_eq!(cmds.old_inbox(&account, today - 14).await.unwrap().1.len(), 54);
        s.logout().await.ok();
    }

    /// Needs the local Dovecot test server (see DEVELOPMENT.md):
    /// `cargo test tasks_against -- --ignored`
    #[tokio::test]
    #[ignore]
    async fn test_pin_and_tasks_against_dovecot() {
        let account = AccountConfig {
            id: "t".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31993,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            ..Default::default()
        };
        let mut s = connect(&account).await.unwrap();
        let mb = s.select("INBOX").await.unwrap();
        let all: Vec<u32> = s.uid_search("ALL").await.unwrap().into_iter().collect();
        let origin = |uid| Origin { account_id: "t", account: "Test", uid_validity: mb.uid_validity.unwrap_or(0), uid };
        let summaries = fetch_summaries(&mut s, &all, &origin).await.unwrap();
        let malte = summaries.values().find(|m| m.from_addr.as_deref() == Some("m.mueller@nordwind.example")).unwrap().clone();
        let mid = malte.message_id.clone().unwrap();
        let cmds = Commands::default();

        // Pin = \Flagged
        cmds.set_flagged(&account, at(malte.uid), true).await.unwrap();
        s.noop().await.unwrap();
        assert!(s.uid_search("FLAGGED").await.unwrap().contains(&malte.uid));
        cmds.set_flagged(&account, at(malte.uid), false).await.unwrap();
        s.noop().await.unwrap();
        assert!(!s.uid_search("FLAGGED").await.unwrap().contains(&malte.uid));

        // Task: into the folder (created on demand), listed, readable there.
        assert_eq!(cmds.resolve_folder(&account, "Tasks", false).await.unwrap(), None);
        let folder = cmds.resolve_folder(&account, "Tasks", true).await.unwrap().unwrap();
        assert_eq!(folder, "Tasks");
        cmds.move_to_folder(&account, at(malte.uid), &folder).await.unwrap();
        s.noop().await.unwrap();
        assert!(!s.uid_search("ALL").await.unwrap().contains(&malte.uid));
        let tasks = cmds.folder_mails(&account, "Tasks", 100).await.unwrap();
        assert_eq!(tasks.len(), 1);
        assert_eq!(tasks[0].message_id.as_deref(), Some(mid.as_str()));
        // States as subfolders: open → in progress → back to open.
        assert_eq!(cmds.resolve_child(&account, &folder, "In Progress", false).await.unwrap(), None);
        let progress = cmds.resolve_child(&account, &folder, "In Progress", true).await.unwrap().unwrap();
        assert_eq!(progress, "Tasks/In Progress");
        // A category may name an existing folder by its full path.
        assert_eq!(cmds.resolve_folder(&account, "tasks/in progress", false).await.unwrap().as_deref(), Some("Tasks/In Progress"));
        assert!(cmds.list_folders(&account).await.unwrap().contains(&"Tasks/In Progress".to_string()));
        cmds.move_by_message_id(&account, &folder, &mid, Some(&progress)).await.unwrap();
        assert!(cmds.folder_mails(&account, &folder, 100).await.unwrap().is_empty(), "subfolder mails are not listed with the parent");
        assert_eq!(cmds.folder_mails(&account, &progress, 100).await.unwrap().len(), 1);
        // Stale view: the window thinks the mail is still open (base folder) – found anyway.
        cmds.move_found(&account, &[folder.clone(), progress.clone()], &mid, Some(&folder), false).await.unwrap();
        assert_eq!(cmds.folder_mails(&account, &folder, 100).await.unwrap().len(), 1);
        // Already in the target: success without moving.
        cmds.move_found(&account, std::slice::from_ref(&progress), &mid, Some(&folder), false).await.unwrap();
        let text = cmds.content_by_message_id(&account, vec!["Tasks".into(), "INBOX".into()], &mid).await.unwrap().text;
        assert!(text.contains("drei Rückfragen"));

        // Done → archive, undo → back into the task folder, then back to the inbox.
        let folder = cmds.move_by_message_id(&account, "Tasks", &mid, None).await.unwrap();
        assert_eq!(folder, "Archive");
        // Its address finds it there, and part of an address finds nothing.
        let found = cmds.find_mail(&account, &mid).await.unwrap().expect("found in the archive");
        assert_eq!((found.folder.as_deref(), found.mail.message_id.as_deref()), (Some("Archive"), Some(mid.trim_matches(['<', '>']))));
        assert!(cmds.find_mail(&account, &mid.trim_matches(['<', '>'])[1..]).await.unwrap().is_none());
        assert!(cmds.folder_mails(&account, "Tasks", 100).await.unwrap().is_empty());
        cmds.move_by_message_id(&account, &folder, &mid, Some("Tasks")).await.unwrap();
        assert_eq!(cmds.folder_mails(&account, "Tasks", 100).await.unwrap().len(), 1);
        cmds.move_by_message_id(&account, "Tasks", &mid, Some("INBOX")).await.unwrap();
        s.noop().await.unwrap();
        let mid_search = format!("HEADER Message-ID \"{}\"", mid.trim_matches(['<', '>']));
        assert_eq!(s.uid_search(&mid_search).await.unwrap().len(), 1);
        assert_eq!(s.uid_search(format!("UNSEEN {mid_search}")).await.unwrap().len(), 1, "back in the inbox: unread");
        // Out of the inbox into a task state folder (e.g. "Done"): read.
        cmds.move_by_message_id(&account, "INBOX", &mid, Some(&progress)).await.unwrap();
        assert!(cmds.folder_mails(&account, &progress, 100).await.unwrap()[0].seen, "moved out of the inbox: read");
        // A missing folder lists as empty, not as error.
        assert!(cmds.folder_mails(&account, "GibtEsNicht", 10).await.unwrap().is_empty());

        // Keeping: the star ends when the mail leaves the inbox and comes back with undo.
        cmds.move_by_message_id(&account, &progress, &mid, Some("INBOX")).await.unwrap();
        s.noop().await.unwrap();
        let back = s.uid_search(&mid_search).await.unwrap().into_iter().next().unwrap();
        cmds.set_flagged(&account, at(back), true).await.unwrap();
        let archive = cmds.move_by_message_id(&account, "INBOX", &mid, None).await.unwrap();
        s.select(&archive).await.unwrap();
        assert!(s.uid_search(format!("FLAGGED {mid_search}")).await.unwrap().is_empty(), "archived: no star");
        cmds.move_found(&account, std::slice::from_ref(&archive), &mid, Some("INBOX"), true).await.unwrap();
        s.select("INBOX").await.unwrap();
        assert_eq!(s.uid_search(format!("FLAGGED {mid_search}")).await.unwrap().len(), 1, "undone: star back");
        s.logout().await.ok();
    }

    /// Needs the local Dovecot test server (see DEVELOPMENT.md): `cargo test mailboxes_against -- --ignored`
    #[tokio::test]
    #[ignore]
    async fn test_mailboxes_against_dovecot() {
        let account = AccountConfig {
            id: "t".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31993,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            mailbox: "INBOX".into(),
            ..Default::default()
        };
        let cmds = Commands::default();
        cmds.resolve_folder(&account, "Projekte", true).await.unwrap();
        let raw = cmds.list_folder_infos(&account).await.unwrap();
        let folders = crate::mail::roles::classify(&crate::mail::roles::current(), &raw, "INBOX", "de");
        let inbox = folders.iter().find(|f| f.role.as_deref() == Some("inbox")).expect("inbox");
        assert_eq!(inbox.name, "Eingang");
        assert!(folders.iter().any(|f| f.path == "Projekte" && f.role.is_none()), "{folders:?}");
        let (all, unseen) = cmds.folder_count(&account, "INBOX").await.unwrap();
        assert!(all >= unseen);
        assert_eq!(cmds.folder_count(&account, "Projekte").await.unwrap(), (0, 0));
        // At a glance: the newest first, nothing gets read by looking.
        let glance = cmds.glance(&account, "INBOX", 7, 2).await.unwrap();
        assert_eq!((glance.count, glance.unread), (all, unseen));
        assert_eq!(glance.recent, Some(all));
        assert_eq!(glance.latest.len(), 2);
        assert!(glance.latest[0].uid > glance.latest[1].uid);
        assert_eq!(cmds.folder_count(&account, "INBOX").await.unwrap(), (all, unseen));
        assert_eq!(cmds.glance(&account, "Projekte", 7, 2).await.unwrap().count, 0);
        // Names beyond ASCII: created, listed and opened as plain text.
        assert_eq!(cmds.resolve_folder(&account, "Büro & Köln", true).await.unwrap().as_deref(), Some("Büro & Köln"));
        assert!(cmds.list_folders(&account).await.unwrap().contains(&"Büro & Köln".to_string()));
        assert_eq!(cmds.folder_count(&account, "Büro & Köln").await.unwrap(), (0, 0));
        // The command connection still has the watched mailbox selected.
        assert!(cmds.folder_mails(&account, "INBOX", 5).await.is_ok());
    }

    /// Needs the local Dovecot test server (see DEVELOPMENT.md): `cargo test new_mail_against -- --ignored`
    ///
    /// A mail that arrives while the command connection is open: the server tells that connection
    /// only with the next command, so the first one on the new mail must not miss it.
    #[tokio::test]
    #[ignore]
    async fn test_new_mail_against_dovecot() {
        let account = AccountConfig {
            id: "t".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31993,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            mailbox: "INBOX".into(),
            ..Default::default()
        };
        let cmds = Commands::default();
        cmds.keep_warm(&account).await.unwrap();
        let mut other = connect(&account).await.unwrap();
        for action in ["archive", "read"] {
            let raw = format!("From: a@b.example\r\nSubject: New {action}\r\nMessage-ID: <new-{action}-{}@b.example>\r\n\r\nHello\r\n", uuid::Uuid::new_v4());
            other.append("INBOX", None, None, raw.as_bytes()).await.unwrap();
            other.select("INBOX").await.unwrap();
            let uid = other.uid_search("ALL").await.unwrap().into_iter().max().unwrap();
            if action == "read" {
                assert_eq!(cmds.content(&account, at(uid)).await.expect("first opening").text.trim(), "Hello");
            } else {
                cmds.archive(&account, at(uid)).await.unwrap();
                other.noop().await.unwrap();
                assert!(!other.uid_search("ALL").await.unwrap().contains(&uid), "left the inbox");
            }
        }
        other.logout().await.ok();
    }

    #[test]
    fn test_imap_date() {
        assert_eq!(imap_date(0), "01-Jan-1970");
        assert_eq!(imap_date(20_402), "10-Nov-2025");
        assert_eq!(imap_date(19_782), "29-Feb-2024");
        assert_eq!(imap_date(20_768), "11-Nov-2026");
    }

    /// Needs the test server and `tests/dovecot/gmail.py` before it: `cargo test gmail_keeps -- --ignored`
    #[tokio::test]
    #[ignore]
    async fn test_gmail_keeps_nothing_deleted_for_good() {
        let account = AccountConfig {
            id: "g".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31994,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            ..Default::default()
        };
        let cmds = Commands::default();
        let mut s = connect(&account).await.unwrap();
        for f in ["Drafts", "Sent", "Trash", "Maillet"] {
            ensure_folder(&mut s, f).await.unwrap();
        }
        let raw = |id: &str| format!("Message-ID: <{id}@x>\r\nFrom: a@b.example\r\nSubject: {id}\r\n\r\nText\r\n").into_bytes();
        let has = |f: &'static str, id: &'static str| { let (c, a) = (&cmds, &account); async move { c.has_message_id(a, f, &format!("{id}@x")).await.unwrap() } };
        for (folder, id) in [("Drafts", "dropped"), ("Drafts", "left"), ("Sent", "left"), ("Maillet", "old"), ("Maillet", "new")] {
            cmds.append(&account, folder, "(\\Seen)", &raw(id)).await.unwrap();
        }
        // A discarded draft goes to the trash.
        cmds.remove_message_id(&account, "Drafts", "dropped@x").await.unwrap();
        assert!(!has("Drafts", "dropped").await && has("Trash", "dropped").await);
        // One that was sent is the same mail as the copy in Sent: that must not end in the trash.
        cmds.remove_message_id(&account, "Drafts", "left@x").await.unwrap();
        assert!(!has("Drafts", "left").await && has("Sent", "left").await && !has("Trash", "left").await);
        // Old settings mails, and only those.
        s.select("Maillet").await.unwrap();
        let old: Vec<u32> = s.uid_search("HEADER Message-ID \"old@x\"").await.unwrap().into_iter().collect();
        cmds.delete_uids(&account, "Maillet", &old).await.unwrap();
        assert!(!has("Maillet", "old").await && has("Trash", "old").await && has("Maillet", "new").await);
        // Any other server deletes for good.
        let plain = AccountConfig { id: "p".into(), port: 31993, ..account.clone() };
        cmds.remove_message_id(&plain, "Maillet", "new@x").await.unwrap();
        assert!(!has("Maillet", "new").await && !has("Trash", "new").await);
    }

    /// Needs a running Proton Mail Bridge: `cargo test -- --ignored`
    #[tokio::test]
    #[ignore]
    async fn test_starttls_proton_bridge() {
        let mut account = AccountConfig {
            label: "Bridge".into(),
            server: "127.0.0.1".into(),
            port: 1143,
            security: Security::Starttls,
            user: "nobody@example.com".into(),
            pass: "wrong".into(),
            ..Default::default()
        };
        let err = connect(&account).await.err().unwrap().to_string();
        assert!(err.contains("self-signed certificate?"), "{err}");
        account.security = Security::Ssl;
        let err = connect(&account).await.err().unwrap().to_string();
        assert!(err.contains("expects STARTTLS"), "{err}");
        account.security = Security::Starttls;
        account.allow_invalid_certs = true;
        let err = connect(&account).await.err().unwrap().to_string();
        assert!(err.contains("Login failed"), "{err}");
    }
}
