//! Writing and sending mail: building the message, the draft on the server, SMTP, the copy in
//! "Sent". The flow follows Maillet Android: the mail lies on the server as a draft first, then
//! waits (undoable), is sent, copied to Sent and the draft is removed.

use anyhow::{bail, Context, Result};
use lettre::address::Envelope;
use lettre::message::header::{self, ContentType, HeaderName, HeaderValue, Headers};
use lettre::message::{Attachment, Mailbox, Mailboxes, MultiPart, SinglePart};
use lettre::{AsyncTransport, Message};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::sync::{Mutex, Notify};

use super::imap::Commands;
use crate::base::config::AccountConfig;

/// A mail the user wrote.
#[derive(Debug, Clone, Default, Deserialize)]
pub struct Outgoing {
    pub to: Vec<String>,
    #[serde(default)]
    pub cc: Vec<String>,
    /// Gets the mail too, unknown to the others.
    #[serde(default)]
    pub bcc: Vec<String>,
    pub subject: String,
    pub body: String,
    /// Message-ID of the mail this answers (reply), with its `References`.
    #[serde(default)]
    pub in_reply_to: Option<String>,
    #[serde(default)]
    pub references: Vec<String>,
    /// Message-ID of the draft this was written on; the new one replaces it.
    #[serde(default)]
    pub draft: Option<String>,
    /// An answer is expected: the copy in Sent gets the star.
    #[serde(default)]
    pub expects: bool,
    /// The files sent along, as ids of the compose store (`app::compose::ComposeFiles`).
    #[serde(default)]
    pub attachments: Vec<String>,
    /// Their content, filled in from the store before the message is built.
    #[serde(skip)]
    pub files: Vec<Enclosure>,
}

/// A file sent along with a mail: name, MIME type, content.
#[derive(Debug, Clone)]
pub struct Enclosure {
    pub name: String,
    pub mime: String,
    pub data: Vec<u8>,
}

/// At most this much is sent along in one mail, as on Android (A51): more is refused by many services.
pub const MAX_ATTACHMENTS: usize = 20 * 1024 * 1024;

/// The MIME type of a file by its extension; unknown ones go as plain bytes.
pub fn mime_for(name: &str) -> &'static str {
    let ext = name.rsplit_once('.').map(|(_, e)| e.to_ascii_lowercase()).unwrap_or_default();
    match ext.as_str() {
        "pdf" => "application/pdf",
        "jpg" | "jpeg" => "image/jpeg",
        "png" => "image/png",
        "gif" => "image/gif",
        "webp" => "image/webp",
        "svg" => "image/svg+xml",
        "txt" | "log" | "md" => "text/plain",
        "csv" => "text/csv",
        "html" | "htm" => "text/html",
        "ics" => "text/calendar",
        "vcf" => "text/vcard",
        "zip" => "application/zip",
        "odt" => "application/vnd.oasis.opendocument.text",
        "ods" => "application/vnd.oasis.opendocument.spreadsheet",
        "odp" => "application/vnd.oasis.opendocument.presentation",
        "doc" => "application/msword",
        "docx" => "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" => "application/vnd.ms-excel",
        "xlsx" => "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" => "application/vnd.ms-powerpoint",
        "pptx" => "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "mp3" => "audio/mpeg",
        "mp4" => "video/mp4",
        _ => "application/octet-stream",
    }
}

/// A finished message: its Message-ID, the user's own copy (draft, Sent), and what goes to the SMTP server.
pub struct Built {
    pub message_id: String,
    /// Names the Bcc recipients, unlike `message`.
    pub raw: Vec<u8>,
    message: Message,
}

fn mailbox(addr: &str) -> Result<Mailbox> {
    addr.trim().parse().with_context(|| format!("'{}' is not a valid address", addr.trim()))
}

fn bracket(id: &str) -> String {
    format!("<{}>", id.trim().trim_matches(['<', '>']))
}

/// Builds the message of `account` (UTF-8 text; headers encoded as needed).
pub fn build(account: &AccountConfig, out: &Outgoing) -> Result<Built> {
    if out.to.iter().chain(&out.cc).chain(&out.bcc).all(|a| a.trim().is_empty()) {
        bail!("Enter at least one recipient");
    }
    compose(account, out, false)
}

/// With `draft`, recipients may be missing or unfinished: they are kept as typed.
fn compose(account: &AccountConfig, out: &Outgoing, draft: bool) -> Result<Built> {
    let from_addr = account.sender_address()?;
    let mut from = mailbox(&from_addr)?;
    let name = account.display_name.split_whitespace().collect::<Vec<_>>().join(" ");
    from.name = Some(name).filter(|n| !n.is_empty()).or(from.name);
    let domain = from_addr.rsplit_once('@').map(|(_, d)| d).unwrap_or("maillet.local");
    let message_id = format!("<{}@{}>", uuid::Uuid::new_v4().simple(), domain);
    let mut b = Message::builder().from(from.clone()).subject(out.subject.trim()).message_id(Some(message_id.clone()));
    if draft {
        // lettre wants someone to send to; a draft goes nowhere.
        b = b.envelope(Envelope::new(Some(from.email.clone()), vec![from.email])?);
    }
    for (name, list) in [("To", &out.to), ("Cc", &out.cc)] {
        let list: Vec<&str> = list.iter().map(|a| a.trim()).filter(|a| !a.is_empty()).collect();
        if draft && list.iter().any(|a| mailbox(a).is_err()) {
            b = b.raw_header(HeaderValue::new(HeaderName::new_from_ascii_str(name), list.join(", ")));
            continue;
        }
        for a in list {
            b = if name == "To" { b.to(mailbox(a)?) } else { b.cc(mailbox(a)?) };
        }
    }
    // lettre delivers to them and leaves the header out of the message; the own copy keeps it.
    let bcc: Vec<&str> = out.bcc.iter().map(|a| a.trim()).filter(|a| !a.is_empty()).collect();
    let mut hidden = Headers::new();
    if draft && bcc.iter().any(|a| mailbox(a).is_err()) {
        hidden.insert_raw(HeaderValue::new(HeaderName::new_from_ascii_str("Bcc"), bcc.join(", ")));
    } else if !bcc.is_empty() {
        let list = bcc.iter().map(|a| mailbox(a)).collect::<Result<Vec<_>>>()?;
        for m in &list {
            b = b.bcc(m.clone());
        }
        hidden.set(header::Bcc::from(list.into_iter().collect::<Mailboxes>()));
    }
    if let Some(r) = out.in_reply_to.as_deref().filter(|r| !r.trim().is_empty()) {
        b = b.in_reply_to(bracket(r));
        let mut refs: Vec<String> = out.references.iter().map(|r| bracket(r)).collect();
        if !refs.contains(&bracket(r)) {
            refs.push(bracket(r));
        }
        b = b.references(refs.join(" "));
    }
    let text = out.body.replace("\r\n", "\n");
    let message = if out.files.is_empty() {
        b.header(ContentType::TEXT_PLAIN).body(text)?
    } else {
        let mut parts = MultiPart::mixed().singlepart(SinglePart::plain(text));
        for f in &out.files {
            let kind = ContentType::parse(&f.mime).unwrap_or_else(|_| ContentType::parse("application/octet-stream").expect("valid type"));
            parts = parts.singlepart(Attachment::new(f.name.clone()).body(f.data.clone(), kind));
        }
        b.multipart(parts)?
    };
    let mut raw = hidden.to_string().into_bytes();
    raw.extend(message.formatted());
    Ok(Built { message_id, raw, message })
}

/// "Re: x" for an answer, without piling up prefixes (also German "AW:").
pub fn reply_subject(s: &str) -> String {
    prefixed(s, "Re: ", &["re:", "aw:"])
}

/// "Fwd: x" for a forward (also German "WG:").
pub fn forward_subject(s: &str) -> String {
    prefixed(s, "Fwd: ", &["fwd:", "fw:", "wg:"])
}

fn prefixed(s: &str, prefix: &str, known: &[&str]) -> String {
    let s = s.trim();
    let low = s.to_lowercase();
    if known.iter().any(|k| low.starts_with(k)) { s.to_string() } else { format!("{prefix}{s}") }
}

/// The quoted original below the reply: "On <date>, <who> wrote:" and the text with "> ".
pub fn quote(lang: &str, date: &str, who: &str, text: &str) -> String {
    let head = if lang == "de" { format!("Am {date} schrieb {who}:") } else { format!("On {date}, {who} wrote:") };
    let body: String = text.trim_end().lines().map(|l| if l.is_empty() { ">\n".to_string() } else { format!("> {l}\n") }).collect();
    format!("\n\n{head}\n{body}")
}

/// What happened to a mail on its way. Waiting is not among them: [`Outbox::prepare`] returns then.
#[derive(Debug, Clone, serde::Serialize, PartialEq)]
#[serde(rename_all = "snake_case", tag = "state")]
pub enum SendState {
    Sending,
    Sent,
    /// Cancelled in time: the draft stays.
    Cancelled,
    /// The mail is out, but something after it failed (copy in Sent, draft, archiving).
    Incomplete { error: String },
    /// Not sent; the draft stays. `uncertain`: the connection broke on the way, so the server may
    /// have taken the mail all the same.
    Failed { error: String, uncertain: bool },
}

/// A mail that lies on the server as a draft and can leave.
pub struct Prepared {
    built: Built,
    expects: bool,
    drafts: String,
    cancel: Arc<Notify>,
    /// Until this is dropped, Maillet does not quit.
    _under_way: Option<UnderWay>,
}

impl Prepared {
    /// Message-ID of the draft, the same as of the mail once sent.
    pub fn message_id(&self) -> &str {
        &self.built.message_id
    }
}

/// Counts a mail as under way as long as it lives.
struct UnderWay(Arc<AtomicUsize>);

impl UnderWay {
    fn new(count: &Arc<AtomicUsize>) -> Self {
        count.fetch_add(1, Ordering::SeqCst);
        Self(count.clone())
    }
}

impl Drop for UnderWay {
    fn drop(&mut self) {
        self.0.fetch_sub(1, Ordering::SeqCst);
    }
}

/// A mail that was to be sent when Maillet ended before it had.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Left {
    job: String,
    pub subject: String,
    /// It was being handed to the server, so it may have left all the same.
    pub sending: bool,
}

/// Pending sends, so "Undo" can reach them.
#[derive(Default)]
pub struct Outbox {
    /// A job is in here as long as it can be cancelled; whoever takes it out decides.
    jobs: Mutex<HashMap<String, Arc<Notify>>>,
    under_way: Arc<AtomicUsize>,
    /// Notes which mails are under way, for the next start should Maillet end meanwhile. No text, only the subject.
    file: Option<PathBuf>,
    notes: std::sync::Mutex<Vec<Left>>,
}

impl Outbox {
    pub fn kept_in(file: Option<PathBuf>) -> Self {
        Self { file, ..Default::default() }
    }

    /// Is a mail waiting or on its way?
    pub fn busy(&self) -> bool {
        self.under_way.load(Ordering::SeqCst) > 0
    }

    /// The mails the last run did not get done with. Told once: asked at the start, before anything is sent.
    pub fn take_left(&self) -> Vec<Left> {
        let Some(file) = &self.file else { return vec![] };
        let left = std::fs::read(file).ok().and_then(|text| serde_json::from_slice(&text).ok()).unwrap_or_default();
        let _ = std::fs::remove_file(file);
        left
    }

    fn note(&self, change: impl FnOnce(&mut Vec<Left>)) {
        let mut notes = self.notes.lock().unwrap_or_else(|e| e.into_inner());
        change(&mut notes);
        let Some(file) = &self.file else { return };
        if let Err(e) = write_notes(file, &notes) {
            tracing::warn!("{} not written: {e:#}", file.display());
        }
    }

    /// Cancels a waiting mail; false if it is not waiting any more.
    pub async fn cancel(&self, job: &str) -> bool {
        match self.jobs.lock().await.remove(job) {
            Some(n) => {
                n.notify_one();
                true
            }
            None => false,
        }
    }

    /// Checks the mail and saves it as a draft (in place of the one it was written on). From here
    /// on nothing is lost, and `job` can be cancelled.
    pub async fn prepare(&self, commands: &Commands, account: &AccountConfig, out: &Outgoing, job: &str) -> Result<Prepared> {
        let under_way = UnderWay::new(&self.under_way);
        let built = build(account, out)?;
        // Before the draft is there: a missing server is a mistake in the settings, not a failed send.
        super::smtp::transport(account)?;
        let drafts = store_draft(commands, account, out, &built).await?;
        let cancel = Arc::new(Notify::new());
        self.jobs.lock().await.insert(job.to_string(), cancel.clone());
        self.note(|n| n.push(Left { job: job.to_string(), subject: out.subject.clone(), sending: false }));
        Ok(Prepared { built, expects: out.expects, drafts, cancel, _under_way: Some(under_way) })
    }

    /// Waits `wait` seconds (undoable), sends, files the copy and tidies the draft. True if the mail
    /// left; `progress` hears how it went.
    pub async fn finish(&self, commands: &Commands, account: &AccountConfig, mail: &Prepared, wait: u32, job: &str, progress: impl Fn(SendState)) -> bool {
        let left = self.deliver_after(commands, account, mail, wait, job, progress).await;
        self.note(|n| n.retain(|l| l.job != job));
        left
    }

    async fn deliver_after(&self, commands: &Commands, account: &AccountConfig, mail: &Prepared, wait: u32, job: &str, progress: impl Fn(SendState)) -> bool {
        tokio::select! {
            _ = tokio::time::sleep(Duration::from_secs(wait as u64)) => {}
            _ = mail.cancel.notified() => {}
        }
        // Undo and the end of the wait may meet: only who still finds the job here sends it.
        if self.jobs.lock().await.remove(job).is_none() {
            progress(SendState::Cancelled);
            return false;
        }
        progress(SendState::Sending);
        self.note(|n| n.iter_mut().filter(|l| l.job == job).for_each(|l| l.sending = true));
        if let Err((error, uncertain)) = deliver(account, &mail.built).await {
            progress(SendState::Failed { error, uncertain });
            return false;
        }
        progress(SendState::Sent);
        // From here on the mail is gone: problems with the housekeeping are not a failed send.
        if let Err(e) = file_copy(commands, account, mail).await {
            tracing::warn!("[{}] sent, but filing the copy failed: {e:#}", account.label);
            progress(SendState::Incomplete { error: format!("{e:#}") });
        }
        true
    }
}

/// Only for the user's eyes; without notes there is no file.
fn write_notes(file: &std::path::Path, notes: &[Left]) -> Result<()> {
    use std::io::Write;
    use std::os::unix::fs::{DirBuilderExt, OpenOptionsExt};
    if notes.is_empty() {
        return match std::fs::remove_file(file) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e.into()),
            _ => Ok(()),
        };
    }
    if let Some(dir) = file.parent() {
        std::fs::DirBuilder::new().recursive(true).mode(0o700).create(dir)?;
    }
    let new = file.with_extension("json.new");
    let _ = std::fs::remove_file(&new);
    let mut out = std::fs::OpenOptions::new().write(true).create_new(true).mode(0o600).open(&new)?;
    out.write_all(&serde_json::to_vec(notes)?)?;
    out.sync_all()?;
    std::fs::rename(new, file)?;
    Ok(())
}

/// Saves an unfinished mail as a draft, in place of the one it was written on. Returns its Message-ID.
pub async fn save_draft(commands: &Commands, account: &AccountConfig, out: &Outgoing) -> Result<String> {
    let built = compose(account, out, true)?;
    store_draft(commands, account, out, &built).await?;
    Ok(built.message_id)
}

/// Puts the message into the drafts folder and removes the draft it replaces. Returns the folder.
async fn store_draft(commands: &Commands, account: &AccountConfig, out: &Outgoing, built: &Built) -> Result<String> {
    let drafts = commands.role_folder(account, "drafts").await?;
    commands.append(account, &drafts, "(\\Seen \\Draft)", &built.raw).await.context("The draft could not be saved on the server")?;
    if let Some(old) = out.draft.as_deref().filter(|d| !d.trim().is_empty())
        && let Err(e) = commands.remove_message_id(account, &drafts, old).await {
            tracing::warn!("[{}] the replaced draft stays: {e:#}", account.label);
        }
    Ok(drafts)
}

/// Sends a mail nobody wants to see again: no draft, no copy in Sent (Gmail files one all the same).
pub async fn send_plain(account: &AccountConfig, out: &Outgoing) -> Result<()> {
    deliver(account, &build(account, out)?).await.map_err(|(e, _)| anyhow::anyhow!(e))
}

/// Result of attempting to send a mail from the offline outbox.
#[derive(Debug)]
pub enum QueueError {
    /// Network or temporary failure: keep waiting and retry automatically.
    Transient(String),
    /// Permanent server/auth/validation failure: keep in outbox for the user to inspect.
    Permanent(String),
    /// Connection broke mid-send: mail may have left; keep stuck so it is not sent twice.
    Uncertain(String),
}

/// Sends a queued offline mail, files a copy in Sent, and removes any replaced draft.
/// Returns `Ok(Some(warning))` if sent cleanly but Sent/draft housekeeping failed.
pub async fn deliver_queued(commands: &Commands, account: &AccountConfig, out: &Outgoing) -> std::result::Result<Option<String>, QueueError> {
    let built = build(account, out).map_err(|e| QueueError::Permanent(format!("{e:#}")))?;
    let transport = super::smtp::transport(account).map_err(|e| QueueError::Permanent(format!("{e:#}")))?;
    match transport.send(built.message.clone()).await {
        Ok(_) => {}
        Err(e) => {
            let text = e.to_string();
            if let Some(refused) = super::smtp::refused(account, &e) {
                return Err(QueueError::Permanent(refused.to_string()));
            }
            if e.is_permanent() || e.is_client() {
                return Err(QueueError::Permanent(text));
            }
            if e.is_transient() || e.is_tls() || text.starts_with("Connection error") || text.to_lowercase().contains("dns") || text.to_lowercase().contains("timed out") {
                return Err(QueueError::Transient(text));
            }
            return Err(QueueError::Uncertain(text));
        }
    }
    let housekeeping = async {
        let sent = commands.role_folder(account, "sent").await?;
        let mut found = false;
        for attempt in 0..3 {
            if attempt > 0 {
                tokio::time::sleep(Duration::from_millis(1200)).await;
            }
            if commands.has_message_id(account, &sent, &built.message_id).await? {
                found = true;
                break;
            }
        }
        if !found {
            commands.append(account, &sent, if out.expects { "(\\Seen \\Flagged)" } else { "(\\Seen)" }, &built.raw).await?;
        } else if out.expects {
            commands.flag_message_id(account, &sent, &built.message_id, true).await?;
        }
        if let Some(old) = out.draft.as_deref().filter(|d| !d.trim().is_empty())
            && let Ok(drafts) = commands.role_folder(account, "drafts").await {
                let _ = commands.remove_message_id(account, &drafts, old).await;
            }
        anyhow::Ok(())
    }
    .await;
    Ok(housekeeping.err().map(|e| format!("{e:#}")))
}

/// Hands the mail to the SMTP server. The error tells whether the mail may have left all the same.
async fn deliver(account: &AccountConfig, built: &Built) -> Result<(), (String, bool)> {
    let transport = super::smtp::transport(account).map_err(|e| (format!("{e:#}"), false))?;
    match transport.send(built.message.clone()).await {
        Ok(_) => Ok(()),
        Err(e) => {
            let text = e.to_string();
            // A clear answer of the server, or no connection in the first place: not sent.
            let sure = e.is_permanent() || e.is_transient() || e.is_tls() || e.is_client() || text.starts_with("Connection error");
            Err((super::smtp::refused(account, &e).map_or(text, |r| r.to_string()), !sure))
        }
    }
}

/// The copy in Sent (services that file it themselves, like Gmail, get no second one), then the
/// draft goes away. Without a copy the draft stays: it is the only one.
async fn file_copy(commands: &Commands, account: &AccountConfig, mail: &Prepared) -> Result<()> {
    let (built, expects) = (&mail.built, mail.expects);
    let sent = commands.role_folder(account, "sent").await?;
    let mut found = false;
    for attempt in 0..3 {
        if attempt > 0 {
            tokio::time::sleep(Duration::from_millis(1200)).await;
        }
        if commands.has_message_id(account, &sent, &built.message_id).await? {
            found = true;
            break;
        }
    }
    if !found {
        commands.append(account, &sent, if expects { "(\\Seen \\Flagged)" } else { "(\\Seen)" }, &built.raw).await?;
    } else if expects {
        commands.flag_message_id(account, &sent, &built.message_id, true).await?;
    }
    commands.remove_message_id(account, &mail.drafts, &built.message_id).await.context("The draft could not be removed")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn account() -> AccountConfig {
        AccountConfig { user: "anna@example.org".into(), ..Default::default() }
    }

    fn text(b: &Built) -> String {
        String::from_utf8_lossy(&b.raw).to_string()
    }

    #[test]
    fn test_headers_of_a_reply() {
        let out = Outgoing {
            to: vec!["Bob <bob@example.com>".into()],
            cc: vec!["carl@example.com".into()],
            subject: "Re: Plan".into(),
            body: "Ja.".into(),
            in_reply_to: Some("c@x".into()),
            references: vec!["<a@x>".into(), "<b@x>".into()],
            draft: None,
            expects: false,
            ..Default::default()
        };
        let b = build(&account(), &out).unwrap();
        let t = text(&b);
        assert!(t.contains("In-Reply-To: <c@x>"), "{t}");
        assert!(t.contains("References: <a@x> <b@x> <c@x>"), "{t}");
        assert!(t.contains("Cc: carl@example.com"));
        assert!(t.contains(&format!("Message-ID: {}", b.message_id)));
        assert!(b.message_id.ends_with("@example.org>"));
        assert!(!text(&build(&account(), &Outgoing { to: vec!["a@b.de".into()], ..Default::default() }).unwrap()).contains("In-Reply-To"));
    }

    #[test]
    fn test_umlauts_survive_in_subject_and_body() {
        let out = Outgoing { to: vec!["bob@example.com".into()], subject: "Grüße aus Köln".into(), body: "Schöne Grüße\r\nÜber alle Maßen".into(), ..Default::default() };
        let b = build(&account(), &out).unwrap();
        let parsed = mail_parser::MessageParser::default().parse(&b.raw).unwrap();
        assert_eq!(parsed.subject(), Some("Grüße aus Köln"));
        assert_eq!(parsed.body_text(0).unwrap().replace("\r\n", "\n").trim_end(), "Schöne Grüße\nÜber alle Maßen");
    }

    #[test]
    fn test_attachments_go_along_and_a_draft_keeps_them() {
        let pdf = Enclosure { name: "Angebot Gärtnerei.pdf".into(), mime: mime_for("x.PDF").into(), data: (0..3000u32).map(|i| (i % 251) as u8).collect() };
        let out = Outgoing { to: vec!["bob@example.com".into()], subject: "Mit Anhang".into(), body: "Siehe Anhang".into(), files: vec![pdf.clone()], ..Default::default() };
        let b = build(&account(), &out).unwrap();
        let parsed = mail_parser::MessageParser::default().parse(&b.raw).unwrap();
        assert_eq!(parsed.body_text(0).unwrap().trim_end(), "Siehe Anhang");
        let att = parsed.attachment(0).unwrap();
        assert_eq!(mail_parser::MimeHeaders::attachment_name(att), Some("Angebot Gärtnerei.pdf"));
        assert_eq!(att.contents(), pdf.data.as_slice());
        let draft = crate::mail::parse::parse_draft(&b.raw);
        assert!(!draft.richer, "attachments alone are written on");
        assert_eq!(draft.files.len(), 1);
        assert_eq!(draft.files[0].name, "Angebot Gärtnerei.pdf");
        assert_eq!(draft.files[0].mime, "application/pdf");
        assert_eq!(draft.files[0].data, pdf.data);
        assert!(draft.body.starts_with("Siehe Anhang"));
    }

    #[test]
    fn test_bad_input_is_explained() {
        let e = |out: Outgoing| build(&account(), &out).err().unwrap().to_string();
        assert!(e(Outgoing::default()).contains("recipient"));
        assert!(e(Outgoing { to: vec!["not an address".into()], ..Default::default() }).contains("not a valid address"));
        let no_from = AccountConfig { user: "anna".into(), ..Default::default() };
        assert!(build(&no_from, &Outgoing { to: vec!["a@b.de".into()], ..Default::default() }).is_err());
    }

    #[test]
    fn test_bcc_stays_with_the_sender() {
        let out = Outgoing { to: vec!["bob@example.com".into()], bcc: vec!["Jörg <joerg@example.com>".into(), "eve@example.com".into()], ..Default::default() };
        let b = build(&account(), &out).unwrap();
        let sent = String::from_utf8(b.message.formatted()).unwrap();
        assert!(!sent.to_lowercase().contains("bcc") && !sent.contains("eve@example.com") && !sent.contains("joerg@"), "{sent}");
        assert_eq!(b.message.envelope().to().iter().map(|a| a.to_string()).collect::<Vec<_>>(), ["bob@example.com", "joerg@example.com", "eve@example.com"]);
        let own = crate::mail::parse::parse_draft(&b.raw);
        assert_eq!((own.bcc, own.richer), (vec!["joerg@example.com".to_string(), "eve@example.com".into()], false));
        // Nobody else in sight is fine; half typed it is kept in the draft.
        assert!(build(&account(), &Outgoing { bcc: out.bcc.clone(), ..Default::default() }).is_ok());
        let half = compose(&account(), &Outgoing { bcc: vec!["ev".into()], ..Default::default() }, true).unwrap();
        assert_eq!(crate::mail::parse::parse_draft(&half.raw).bcc, ["ev"]);
        assert!(build(&account(), &Outgoing { bcc: vec!["eve@example.com\r\nX: y".into()], ..Default::default() }).is_err());
    }

    #[test]
    fn test_recipients_see_the_name() {
        let from = |name: &str| {
            let b = build(&AccountConfig { display_name: name.into(), ..account() }, &Outgoing { to: vec!["bob@example.com".into()], ..Default::default() }).unwrap();
            let m = mail_parser::MessageParser::default().parse(&b.raw).unwrap().into_owned();
            let a = m.from().unwrap().first().unwrap().clone();
            assert!(m.bcc().is_none());
            (a.name().map(str::to_string), a.address().unwrap().to_string())
        };
        let addr = account().sender_address().unwrap();
        assert_eq!(from("Jörg, der Ältere"), (Some("Jörg, der Ältere".into()), addr.clone()));
        assert_eq!(from("Eve\r\nBcc: x@y.example"), (Some("Eve Bcc: x@y.example".into()), addr.clone()));
        assert_eq!(from("  "), (None, addr));
    }

    #[test]
    fn test_line_breaks_cannot_add_headers() {
        let out = Outgoing { to: vec!["bob@example.com".into()], subject: "Hi\r\nBcc: eve@example.com".into(), in_reply_to: Some("a@x>\r\nBcc: eve@example.com".into()), ..Default::default() };
        let t = text(&build(&account(), &out).unwrap());
        assert!(!t.lines().any(|l| l.to_lowercase().starts_with("bcc")), "{t}");
        assert!(build(&account(), &Outgoing { to: vec!["bob@example.com\r\nBcc: eve@example.com".into()], ..Default::default() }).is_err());
    }

    #[test]
    fn test_drafts_keep_what_is_unfinished() {
        let out = Outgoing { to: vec!["bob@example.com".into(), "Car".into()], subject: "Halb".into(), body: "Eins\n\n\nzwei".into(), in_reply_to: Some("a@x".into()), ..Default::default() };
        let d = crate::mail::parse::parse_draft(&compose(&account(), &out, true).unwrap().raw);
        assert_eq!(d.to, ["bob@example.com", "Car"]);
        assert_eq!((d.subject.as_str(), d.body.trim_end()), ("Halb", "Eins\n\n\nzwei"));
        assert_eq!(d.in_reply_to.as_deref(), Some("a@x"));
        assert!(!d.richer);
        // Nothing but text yet.
        assert!(compose(&account(), &Outgoing { body: "x".into(), ..Default::default() }, true).is_ok());
        let html = b"To: a@b.de\r\nSubject: x\r\nContent-Type: text/html\r\n\r\n<b>fett</b>";
        assert!(crate::mail::parse::parse_draft(html).richer);
    }

    #[tokio::test]
    async fn test_a_cancelled_job_never_leaves() {
        // Undo wins even if the wait is over at the same moment: the job is gone, so nothing is sent.
        let outbox = Outbox::default();
        let mail = Prepared { built: build(&local_account(), &Outgoing { to: vec!["a@b.de".into()], ..Default::default() }).unwrap(), expects: false, drafts: "Drafts".into(), cancel: Default::default(), _under_way: None };
        outbox.jobs.lock().await.insert("j".into(), mail.cancel.clone());
        assert!(outbox.cancel("j").await);
        let states = std::sync::Mutex::new(vec![]);
        assert!(!outbox.finish(&Commands::default(), &local_account(), &mail, 0, "j", |s| states.lock().unwrap().push(s)).await);
        assert_eq!(*states.lock().unwrap(), [SendState::Cancelled]);
        assert!(!outbox.cancel("j").await, "gone: nothing left to undo");
    }

    #[tokio::test]
    async fn test_what_is_under_way_is_noted_until_it_is_done() {
        let dir = std::env::temp_dir().join(format!("maillet-outbox-{}", std::process::id()));
        let file = dir.join("sending.json");
        let outbox = Outbox::kept_in(Some(file.clone()));
        assert!(outbox.take_left().is_empty());
        let left = |job: &str| Left { job: job.into(), subject: "Plan".into(), sending: false };
        let mut account = local_account();
        account.smtp.port = 1; // nobody listens here
        let mail = Prepared {
            built: build(&account, &Outgoing { to: vec!["a@b.de".into()], ..Default::default() }).unwrap(),
            expects: false,
            drafts: "Drafts".into(),
            cancel: Default::default(),
            _under_way: Some(UnderWay::new(&outbox.under_way)),
        };
        outbox.jobs.lock().await.insert("j".into(), mail.cancel.clone());
        outbox.note(|n| n.extend([left("j"), left("k")]));
        assert!(outbox.busy());
        // While it is handed over the note says so; a failure was told, so its note goes.
        let seen = std::sync::Mutex::new(vec![]);
        let read = || serde_json::from_slice::<Vec<Left>>(&std::fs::read(&file).unwrap()).unwrap();
        assert!(!outbox.finish(&Commands::default(), &account, &mail, 0, "j", |s| if matches!(s, SendState::Failed { .. }) { seen.lock().unwrap().extend(read()) }).await);
        assert_eq!(*seen.lock().unwrap(), [Left { sending: true, ..left("j") }, left("k")]);
        drop(mail);
        assert!(!outbox.busy());
        // Maillet ends here: the next run hears of the other one, once.
        let next = Outbox::kept_in(Some(file.clone()));
        assert_eq!(next.take_left(), [left("k")]);
        assert!(next.take_left().is_empty());
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[tokio::test]
    async fn test_without_a_connection_the_mail_is_surely_not_sent() {
        let mut account = local_account();
        account.smtp.port = 1; // nobody listens here
        let built = build(&account, &Outgoing { to: vec!["a@b.de".into()], ..Default::default() }).unwrap();
        let (error, uncertain) = deliver(&account, &built).await.unwrap_err();
        assert!(!uncertain, "{error}");
    }

    #[test]
    fn test_subjects_and_quote() {
        assert_eq!(reply_subject("Plan"), "Re: Plan");
        assert_eq!(reply_subject("AW: Plan"), "AW: Plan");
        assert_eq!(reply_subject(" re: Plan"), "re: Plan");
        assert_eq!(forward_subject("Plan"), "Fwd: Plan");
        assert_eq!(forward_subject("WG: Plan"), "WG: Plan");
        assert_eq!(quote("de", "1. Mai 2026", "Bob", "Hallo\n\nWelt\n"), "\n\nAm 1. Mai 2026 schrieb Bob:\n> Hallo\n>\n> Welt\n");
        assert!(quote("en", "May 1", "Bob", "Hi").contains("On May 1, Bob wrote:\n> Hi"));
    }

    fn local_account() -> AccountConfig {
        AccountConfig {
            id: "send-test".into(),
            label: "Test".into(),
            server: "127.0.0.1".into(),
            port: 31993,
            allow_invalid_certs: true,
            user: "test@maillet.example".into(),
            pass: "testpass".into(),
            smtp: crate::base::config::SmtpConfig { server: "127.0.0.1".into(), port: 31025, security: crate::base::config::Security::Starttls, user: String::new() },
            ..Default::default()
        }
    }

    async fn smtp_messages() -> serde_json::Value {
        let body = reqwest::get("http://127.0.0.1:31080/api/messages?pageSize=100").await.unwrap().text().await.unwrap();
        serde_json::from_str(&body).unwrap()
    }

    /// Needs Dovecot (see DEVELOPMENT.md) and smtp4dev on 127.0.0.1:31025 (mail) / 31080 (API):
    /// `cargo test send_flow -- --ignored`
    #[tokio::test]
    #[ignore]
    async fn test_send_flow_against_local_servers() {
        let account = local_account();
        let commands = Commands::default();
        let outbox = Outbox::default();
        let subject = format!("Flow {}", uuid::Uuid::new_v4().simple());
        let out = Outgoing { to: vec!["bob@example.com".into()], cc: vec!["cat@example.com".into()], bcc: vec!["eve@example.com".into()], subject: subject.clone(), body: "Grüße".into(), in_reply_to: Some("<orig@example.com>".into()), ..Default::default() };
        let states = std::sync::Mutex::new(vec![]);

        // Cancelled in time: the draft stays, nothing is sent.
        let cancel_subject = format!("{subject} cancel");
        let cancel_out = Outgoing { subject: cancel_subject.clone(), ..out.clone() };
        let waiting = outbox.prepare(&commands, &account, &cancel_out, "j1").await.unwrap();
        let (left, cancelled) = tokio::join!(outbox.finish(&commands, &account, &waiting, 5, "j1", |_| {}), outbox.cancel("j1"));
        assert!(cancelled && !left);
        let drafts = commands.role_folder(&account, "drafts").await.unwrap();
        let in_drafts = commands.folder_mails(&account, &drafts, 50).await.unwrap();
        assert!(in_drafts.iter().any(|m| m.subject == cancel_subject), "draft stays after undo");
        assert!(!smtp_messages().await["results"].as_array().unwrap().iter().any(|m| m["subject"] == cancel_subject.as_str()));

        // Sent: SMTP got it, a copy is in Sent, the draft is gone.
        // Written on the cancelled draft, which it replaces.
        let out = Outgoing { draft: Some(waiting.message_id().into()), expects: true, ..out };
        let mail = outbox.prepare(&commands, &account, &out, "j2").await.unwrap();
        let id = mail.message_id().to_string();
        assert!(!commands.has_message_id(&account, &drafts, waiting.message_id()).await.unwrap(), "old draft replaced");
        assert!(outbox.finish(&commands, &account, &mail, 0, "j2", |st| states.lock().unwrap().push(st)).await);
        assert_eq!(*states.lock().unwrap(), [SendState::Sending, SendState::Sent]);
        let got = smtp_messages().await;
        let m = got["results"].as_array().unwrap().iter().find(|m| m["subject"] == subject.as_str()).expect("smtp4dev has it");
        let to: Vec<_> = m["to"].as_array().unwrap().iter().map(|a| a.as_str().unwrap()).collect();
        assert_eq!(to, ["bob@example.com", "cat@example.com", "eve@example.com"]);
        let source = reqwest::get(format!("http://127.0.0.1:31080/api/messages/{}/raw", m["id"].as_str().unwrap())).await.unwrap().text().await.unwrap();
        assert!(source.contains("cat@example.com") && !source.contains("eve@"), "nobody learns of the Bcc: {source}");
        let sent = commands.role_folder(&account, "sent").await.unwrap();
        assert!(commands.has_message_id(&account, &sent, &id).await.unwrap(), "copy in Sent");
        let own = commands.content_by_message_id(&account, vec![sent.clone()], &id).await.unwrap().raw;
        assert_eq!(crate::mail::parse::parse_draft(&own).bcc, ["eve@example.com"], "the own copy names the Bcc");
        assert!(!commands.has_message_id(&account, &drafts, &id).await.unwrap(), "draft removed");
        // The expected answer is the star on the copy, and ends with it.
        let waits = || async { commands.flagged_mails(&account, &sent, 50).await.unwrap().iter().any(|m| m.subject == subject && m.in_reply_to.as_deref() == Some("orig@example.com")) };
        assert!(waits().await, "copy has the star");
        commands.flag_message_id(&account, &sent, &id, false).await.unwrap();
        assert!(!waits().await);
        // An unfinished draft without a recipient is saved and replaced by the next version.
        let first = save_draft(&commands, &account, &Outgoing { body: "a".into(), ..Default::default() }).await.unwrap();
        let second = save_draft(&commands, &account, &Outgoing { body: "b".into(), draft: Some(first.clone()), ..Default::default() }).await.unwrap();
        assert!(!commands.has_message_id(&account, &drafts, &first).await.unwrap());
        assert!(commands.has_message_id(&account, &drafts, &second).await.unwrap());
        // It can be read again to write on, and discarded.
        let raw = commands.content_by_message_id(&account, vec![drafts.clone()], &second).await.unwrap().raw;
        assert_eq!(crate::mail::parse::parse_draft(&raw).body.trim_end(), "b");
        commands.remove_message_id(&account, &drafts, &second).await.unwrap();
        assert!(!commands.has_message_id(&account, &drafts, &second).await.unwrap());
    }

    /// Unsubscribing by mail reaches the sender and leaves nothing behind (servers as above).
    #[tokio::test]
    #[ignore]
    async fn test_unsubscribe_send_flow_against_local_servers() {
        use crate::mail::unsubscribe::{leave, LeaveMail, Offer, Outcome};
        let (account, commands) = (local_account(), Commands::default());
        let subject = format!("off {}", uuid::Uuid::new_v4().simple());
        let mail = LeaveMail { to: "leave@example.com".into(), subject: subject.clone(), body: "unsubscribe".into() };
        // The request is refused on the way (own network): the mail is next, the page is not needed.
        let offer = Offer { one_click: Some("https://127.0.0.1/u".into()), mail: Some(mail), web: Some("https://shop.example/u".into()) };
        assert_eq!(leave(&account, &offer).await.unwrap(), Outcome::Sent);
        let got = smtp_messages().await;
        let m = got["results"].as_array().unwrap().iter().find(|m| m["subject"] == subject.as_str()).expect("smtp4dev has it");
        assert_eq!(m["to"][0], "leave@example.com");
        for role in ["sent", "drafts"] {
            let folder = commands.role_folder(&account, role).await.unwrap();
            assert!(!commands.folder_mails(&account, &folder, 50).await.unwrap().iter().any(|m| m.subject == subject), "nothing in {role}");
        }
    }
}
