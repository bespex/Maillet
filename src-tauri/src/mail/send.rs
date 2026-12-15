//! Writing and sending mail: building the message, the draft on the server, SMTP, the copy in
//! "Sent". The flow follows Maillet Android: the mail lies on the server as a draft first, then
//! waits (undoable), is sent, copied to Sent and the draft is removed.

use anyhow::{bail, Context, Result};
use lettre::address::Envelope;
use lettre::message::header::{ContentType, HeaderName, HeaderValue};
use lettre::message::{Attachment, Mailbox, MultiPart, SinglePart};
use lettre::{AsyncTransport, Message};
use serde::Deserialize;
use std::collections::HashMap;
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

/// A finished message: its Message-ID, the bytes as sent, and the envelope for SMTP.
pub struct Built {
    pub message_id: String,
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
    if out.to.iter().all(|a| a.trim().is_empty()) {
        bail!("Enter at least one recipient");
    }
    compose(account, out, false)
}

/// With `draft`, recipients may be missing or unfinished: they are kept as typed.
fn compose(account: &AccountConfig, out: &Outgoing, draft: bool) -> Result<Built> {
    let from_addr = account.sender_address()?;
    let from = mailbox(&from_addr)?;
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
    Ok(Built { message_id, raw: message.formatted(), message })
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
}

impl Prepared {
    /// Message-ID of the draft, the same as of the mail once sent.
    pub fn message_id(&self) -> &str {
        &self.built.message_id
    }
}

/// Pending sends, so "Undo" can reach them.
#[derive(Default)]
pub struct Outbox {
    /// A job is in here as long as it can be cancelled; whoever takes it out decides.
    jobs: Mutex<HashMap<String, Arc<Notify>>>,
}

impl Outbox {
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
        let built = build(account, out)?;
        // Before the draft is there: a missing server is a mistake in the settings, not a failed send.
        super::smtp::transport(account)?;
        let drafts = store_draft(commands, account, out, &built).await?;
        let cancel = Arc::new(Notify::new());
        self.jobs.lock().await.insert(job.to_string(), cancel.clone());
        Ok(Prepared { built, expects: out.expects, drafts, cancel })
    }

    /// Waits `wait` seconds (undoable), sends, files the copy and tidies the draft. True if the mail
    /// left; `progress` hears how it went.
    pub async fn finish(&self, commands: &Commands, account: &AccountConfig, mail: &Prepared, wait: u32, job: &str, progress: impl Fn(SendState)) -> bool {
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
    if let Some(old) = out.draft.as_deref().filter(|d| !d.trim().is_empty()) {
        if let Err(e) = commands.remove_message_id(account, &drafts, old).await {
            tracing::warn!("[{}] the replaced draft stays: {e:#}", account.label);
        }
    }
    Ok(drafts)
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
            Err((text, !sure))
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
        let mail = Prepared { built: build(&local_account(), &Outgoing { to: vec!["a@b.de".into()], ..Default::default() }).unwrap(), expects: false, drafts: "Drafts".into(), cancel: Default::default() };
        outbox.jobs.lock().await.insert("j".into(), mail.cancel.clone());
        assert!(outbox.cancel("j").await);
        let states = std::sync::Mutex::new(vec![]);
        assert!(!outbox.finish(&Commands::default(), &local_account(), &mail, 0, "j", |s| states.lock().unwrap().push(s)).await);
        assert_eq!(*states.lock().unwrap(), [SendState::Cancelled]);
        assert!(!outbox.cancel("j").await, "gone: nothing left to undo");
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
        let out = Outgoing { to: vec!["bob@example.com".into()], subject: subject.clone(), body: "Grüße".into(), in_reply_to: Some("<orig@example.com>".into()), ..Default::default() };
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
        assert_eq!(m["to"][0], "bob@example.com");
        let sent = commands.role_folder(&account, "sent").await.unwrap();
        assert!(commands.has_message_id(&account, &sent, &id).await.unwrap(), "copy in Sent");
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
}
