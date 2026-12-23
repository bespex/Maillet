//! One running Maillet, and what Spex may ask of it. The first start holds a lock and listens on a
//! socket only this user can open; a second start shows the window of the first instead.
//!
//! One line of JSON there, one back: `{"result": …}` or `{"error": {"code": …, "message": …}}`.
//! - `show`: open the window.
//! - `find_mails {words}`: loaded mails of the inboxes, newest first, at most [`MOST_FOUND`].
//! - `tools`: `list_mails` and `read_mails` as `maillet mcp` lists them ([`super::ai`]).
//! - `list_mails {folder, from, until, query, …}`: a folder of all accounts as the server has it.
//! - `read_mails {ids}`: their text, by the ids of either list. Nothing is marked as read.
//! - `compose {subject, body, to, reply}`: a mail with this text to go on writing, not sent; `reply` is
//!   the id of a listed mail it answers.
//! - `trash_mail {id}`: one listed mail into the trash, never out of it. Spex asks the user before each
//!   one; `maillet mcp` does not offer it.
//!
//! Login codes and links are left out of everything that goes out here. Nothing can send a mail or
//! delete it for good.

use std::fs::{self, File, OpenOptions, TryLockError};
use std::io::{self, BufRead, BufReader, Read, Write};
use std::os::unix::fs::{DirBuilderExt, PermissionsExt};
use std::os::unix::net::{UnixListener, UnixStream};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::Duration;

use serde::Deserialize;
use serde_json::{json, Value};
use tauri::{async_runtime, AppHandle, Manager};

use super::{ai, compose, locate, windows, AppState};
use crate::features::otp::hide;
use crate::mail::model::MailSummary;

const MOST_FOUND: usize = 50;
const MOST_READ: usize = 20;
/// Longest text of a mail, in characters.
pub const LONGEST: usize = 20_000;
/// How long an answer may take: at once, or with a look at the mail servers.
const QUICK: Duration = Duration::from_secs(5);
const PATIENT: Duration = Duration::from_secs(90);
/// Longest request line.
const MAX_LINE: u64 = 1024 * 1024;

#[derive(Debug, Deserialize)]
#[serde(rename_all = "snake_case", tag = "cmd")]
enum Request {
    Show,
    FindMails {
        #[serde(default)]
        words: Vec<String>,
    },
    Tools,
    ListMails(ai::Filter),
    ReadMails {
        ids: Vec<String>,
    },
    Compose(compose::Given),
    TrashMail {
        id: String,
    },
}

/// A code for the asking program and a message for the curious.
pub type Failure = (&'static str, String);

/// The lock of the running Maillet; let go before an update starts the new version.
#[derive(Default)]
pub struct Lock(Mutex<Option<File>>);

impl Lock {
    pub fn release(&self) {
        self.0.lock().unwrap().take();
    }
}

pub enum Start {
    /// The first one; without a lock if there is no place for it, which is no reason not to start.
    First(Option<File>),
    Running,
}

/// Next to the socket of Spex; `SPEX_CONFIG_DIR` keeps tests apart from the Maillet of the user.
fn socket() -> Option<PathBuf> {
    match std::env::var_os("SPEX_CONFIG_DIR").filter(|d| !d.is_empty()) {
        Some(dir) => Some(PathBuf::from(dir).join("maillet.sock")),
        None => Some(dirs::runtime_dir()?.join("bespex/maillet.sock")),
    }
}

/// Be the running Maillet, or show the one that is.
pub fn claim() -> Start {
    let Some(path) = socket() else { return Start::First(None) };
    match lock(&path) {
        Ok(Some(file)) => Start::First(Some(file)),
        Ok(None) => {
            if let Err(e) = send(&path, &json!({ "cmd": "show" }), QUICK) {
                eprintln!("maillet: already running, but it does not answer: {e}");
            }
            Start::Running
        }
        Err(e) => {
            eprintln!("maillet: cannot tell whether it runs already: {e}");
            Start::First(None)
        }
    }
}

/// The lock, or none if another Maillet holds it.
fn lock(socket: &Path) -> io::Result<Option<File>> {
    if let Some(dir) = socket.parent() {
        fs::DirBuilder::new().recursive(true).mode(0o700).create(dir)?;
    }
    let file = OpenOptions::new().create(true).truncate(false).write(true).open(socket.with_extension("lock"))?;
    match file.try_lock() {
        Ok(()) => Ok(Some(file)),
        Err(TryLockError::WouldBlock) => Ok(None),
        Err(TryLockError::Error(e)) => Err(e),
    }
}

/// One request to the running Maillet. It may still be starting, so a missing socket is tried again.
fn send(path: &Path, request: &Value, patience: Duration) -> io::Result<String> {
    let mut tries = 0;
    let mut stream = loop {
        match UnixStream::connect(path) {
            Ok(stream) => break stream,
            Err(e) if tries == 30 => return Err(e),
            Err(_) => tries += 1,
        }
        std::thread::sleep(Duration::from_millis(100));
    };
    stream.set_read_timeout(Some(patience))?;
    stream.write_all(format!("{request}\n").as_bytes())?;
    let mut line = String::new();
    BufReader::new(stream).read_line(&mut line)?;
    Ok(line)
}

/// Whether a Maillet runs that answers.
pub fn runs() -> bool {
    socket().is_some_and(|path| UnixStream::connect(path).is_ok())
}

/// A question to the running Maillet: its result, or its message.
pub fn ask(request: &Value) -> Result<Value, String> {
    let path = socket().ok_or("no place for a socket")?;
    let reply = send(&path, request, PATIENT).map_err(|e| format!("Maillet does not answer: {e}"))?;
    let mut reply: Value = serde_json::from_str(&reply).map_err(|e| e.to_string())?;
    let gone = reply["error"]["code"] == "gone";
    let unknown = format!("unknown variant `{}`", request["cmd"].as_str().unwrap_or_default());
    match reply["error"]["message"].as_str() {
        Some(id) if gone => Err(format!("there is no mail {id} (any more)")),
        Some(why) if why.starts_with(&unknown) => Err("the running Maillet is an older version; ask the user to restart it".into()),
        Some(why) => Err(why.to_string()),
        None => Ok(reply["result"].take()),
    }
}

/// Keep the lock and answer from now on.
pub fn listen(app: &AppHandle, file: Option<File>) {
    let (Some(file), Some(path)) = (file, socket()) else { return };
    *app.state::<Lock>().0.lock().unwrap() = Some(file);
    let app = app.clone();
    let answer = move |request| async_runtime::block_on(handle(&app, request));
    if let Err(e) = serve(&path, answer) {
        tracing::error!("Cannot listen on {}: {e}", path.display());
    }
}

fn serve(path: &Path, answer: impl Fn(Request) -> Result<Value, Failure> + Clone + Send + 'static) -> io::Result<()> {
    // Left over from the last run; the lock says it is ours now.
    let _ = fs::remove_file(path);
    let listener = UnixListener::bind(path)?;
    fs::set_permissions(path, fs::Permissions::from_mode(0o600))?;
    std::thread::spawn(move || {
        for stream in listener.incoming().flatten() {
            let answer = answer.clone();
            std::thread::spawn(move || {
                let _ = talk(stream, answer);
            });
        }
    });
    Ok(())
}

fn talk(mut stream: UnixStream, answer: impl Fn(Request) -> Result<Value, Failure>) -> io::Result<()> {
    stream.set_read_timeout(Some(Duration::from_secs(5)))?;
    let mut line = String::new();
    BufReader::new(stream.try_clone()?.take(MAX_LINE)).read_line(&mut line)?;
    let result = serde_json::from_str(&line).map_err(|e| ("bad_request", e.to_string())).and_then(answer);
    let reply = match result {
        Ok(value) => json!({ "result": value }),
        Err((code, message)) => json!({ "error": { "code": code, "message": message } }),
    };
    stream.write_all(format!("{reply}\n").as_bytes())
}

async fn handle(app: &AppHandle, request: Request) -> Result<Value, Failure> {
    match request {
        Request::Show => {
            on_main(app, |app| windows::show_main(app, None))?;
            Ok(Value::Null)
        }
        Request::FindMails { words } => {
            let state = app.state::<AppState>();
            let watched = state.config.lock().await.accounts.iter().filter(|a| !a.disabled).count();
            let snapshot = state.store.snapshot();
            // A star lists a mail twice.
            let mut seen = std::collections::HashSet::new();
            let mut mails: Vec<MailSummary> = snapshot.mails.into_iter().chain(snapshot.kept).filter(|m| seen.insert(m.id.clone())).collect();
            mails.sort_by_key(|m| std::cmp::Reverse(m.date.unwrap_or(0)));
            Ok(json!({ "loading": snapshot.accounts.len() < watched, "mails": find(&mails, &words) }))
        }
        Request::Tools => Ok(ai::tools().into()),
        Request::ListMails(filter) => ai::list(app, filter).await,
        Request::ReadMails { ids } => {
            let state = app.state::<AppState>();
            let mut mails = vec![];
            for id in ids.iter().take(MOST_READ) {
                if let Some(mail) = ai::read(app, id).await {
                    mails.push(mail?);
                    continue;
                }
                let summary = state.store.find(id).ok_or(("gone", id.clone()))?;
                let (account, uid) = locate(&state, id).await.map_err(|e| ("offline", e))?;
                let content = state.commands.content(&account, uid).await.map_err(|e| ("offline", format!("{e:#}")))?;
                let mut mail = outline(&summary);
                let text: String = hide::hide(&content.text, &secrets(&summary)).chars().take(LONGEST).collect();
                mail["text"] = text.into();
                mails.push(mail);
            }
            Ok(json!({ "items": mails, "mails": mails }))
        }
        Request::TrashMail { id } => {
            ai::trash(app, &id).await?;
            Ok(Value::Null)
        }
        Request::Compose(mut given) => {
            let can_send = app.state::<AppState>().config.lock().await.accounts.iter().any(|a| !a.disabled && !a.is_graph() && a.smtp.is_set());
            if !can_send {
                return Err(("no_smtp", "no account can send".into()));
            }
            if let Some(id) = &given.reply {
                given.mail = Some(ai::listed(app, id).ok_or(("gone", id.clone()))?);
            }
            on_main(app, |app| compose::open_given(app, given))?;
            Ok(Value::Null)
        }
    }
}

fn on_main(app: &AppHandle, work: impl FnOnce(&AppHandle) + Send + 'static) -> Result<(), Failure> {
    let handle = app.clone();
    app.run_on_main_thread(move || work(&handle)).map_err(|e| ("offline", e.to_string()))
}

/// Codes found in a mail when it came in.
pub fn secrets(m: &MailSummary) -> Vec<&str> {
    m.findings.iter().filter(|f| f.feature == "otp").map(|f| f.value.as_str()).collect()
}

/// What another program gets to know of a mail without opening it.
fn outline(m: &MailSummary) -> Value {
    let secrets = secrets(m);
    json!({ "id": m.id, "from": m.from_name, "address": m.from_addr, "date": m.date,
        "subject": hide::hide(&m.subject, &secrets), "preview": hide::hide(&m.preview, &secrets) })
}

/// Whether `text` (lower case) has the word, also with another ending ("Rechnungen").
fn has(text: &str, word: &str) -> bool {
    let length = word.chars().count();
    let stem: String = word.chars().take(length.saturating_sub(2).max(4)).collect();
    text.contains(word) || (length > 4 && text.contains(&stem))
}

/// Mails with at least one of the words, all without any. `fits` says how well: all words in the
/// sender (`from`), in sender and subject (`subject`), or only some of them somewhere (`some`).
fn find(mails: &[MailSummary], words: &[String]) -> Vec<Value> {
    let words: Vec<String> = words.iter().map(|w| w.to_lowercase()).filter(|w| !w.trim().is_empty()).collect();
    mails
        .iter()
        .filter_map(|m| {
            let from = format!("{} {}", m.from_name.as_deref().unwrap_or(""), m.from_addr.as_deref().unwrap_or("")).to_lowercase();
            let head = format!("{from} {}", m.subject.to_lowercase());
            let whole = format!("{head} {}", m.preview.to_lowercase());
            let fits = if words.iter().all(|w| has(&from, w)) {
                "from"
            } else if words.iter().all(|w| has(&head, w)) {
                "subject"
            } else if words.iter().any(|w| has(&whole, w)) {
                "some"
            } else {
                return None;
            };
            let mut mail = outline(m);
            mail["fits"] = fits.into();
            Some(mail)
        })
        .take(MOST_FOUND)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::mail::model::Finding;

    fn mail(id: &str, from: &str, subject: &str, preview: &str) -> MailSummary {
        MailSummary {
            id: id.into(),
            account_id: "a".into(),
            account: "A".into(),
            uid: 1,
            from_name: Some(from.into()),
            from_addr: Some("post@example.org".into()),
            subject: subject.into(),
            date: Some(1),
            preview: preview.into(),
            has_attachments: false,
            seen: false,
            flagged: false,
            message_id: None,
            in_reply_to: None,
            references: vec![],
            to: vec![],
            bulk: false,
            findings: vec![],
        }
    }

    fn found(words: &[&str]) -> Vec<(String, String)> {
        let mails = [
            mail("1", "Anna Beispiel", "Samstag", "Bringst du Salat mit?"),
            mail("2", "Tom", "Grüße von Anna", ""),
            mail("3", "Stadtwerke", "Ihre Rechnung", "für Dezember"),
        ];
        let words: Vec<String> = words.iter().map(|w| w.to_string()).collect();
        find(&mails, &words).iter().map(|m| (m["id"].as_str().unwrap().into(), m["fits"].as_str().unwrap().into())).collect()
    }

    fn pairs(list: &[(&str, &str)]) -> Vec<(String, String)> {
        list.iter().map(|(a, b)| (a.to_string(), b.to_string())).collect()
    }

    #[test]
    fn finds_by_sender_subject_and_preview() {
        assert_eq!(found(&["Anna"]), pairs(&[("1", "from"), ("2", "subject")]));
        assert_eq!(found(&["anna", "samstag"]), pairs(&[("1", "subject"), ("2", "some")]));
        assert_eq!(found(&["Rechnungen"]), pairs(&[("3", "subject")]));
        assert_eq!(found(&["Salat"]), pairs(&[("1", "some")]));
        assert_eq!(found(&["Urlaub"]), vec![]);
        assert_eq!(found(&[]).len(), 3);
    }

    #[test]
    fn a_code_does_not_go_out() {
        let mut m = mail("1", "Shop", "QX7-RT2 ist dein Schlüssel", "Gib QX7-RT2 ein");
        m.findings = vec![Finding { feature: "otp".into(), kind: "code".into(), value: "QX7-RT2".into(), label: "r".into() }];
        assert!(!find(&[m], &[])[0].to_string().contains("QX7"));
    }

    #[test]
    fn only_one_runs_and_it_answers() {
        let dir = std::env::temp_dir().join(format!("maillet-one-{}", uuid::Uuid::new_v4()));
        let path = dir.join("maillet.sock");
        let first = lock(&path).unwrap();
        assert!(first.is_some());
        assert!(lock(&path).unwrap().is_none());
        serve(&path, |request| match request {
            Request::Show => Ok(Value::Null),
            Request::FindMails { words } => Ok(json!(words)),
            _ => Err(("gone", "m".into())),
        })
        .unwrap();
        assert_eq!(fs::metadata(&path).unwrap().permissions().mode() & 0o777, 0o600);
        for (request, reply) in [
            (json!({ "cmd": "show" }), json!({ "result": null })),
            (json!({ "cmd": "find_mails", "words": ["a"] }), json!({ "result": ["a"] })),
            (json!({ "cmd": "read_mails", "ids": [] }), json!({ "error": { "code": "gone", "message": "m" } })),
        ] {
            assert_eq!(serde_json::from_str::<Value>(&send(&path, &request, QUICK).unwrap()).unwrap(), reply);
        }
        // An id is needed: nothing goes into the trash by mistake.
        assert!(serde_json::from_value::<Request>(json!({ "cmd": "trash_mail" })).is_err());
        assert!(!ai::tools().iter().any(|t| t["name"] == "trash_mail"), "not for assistants");
        let wrong: Value = serde_json::from_str(&send(&path, &json!({ "cmd": "send_mail" }), QUICK).unwrap()).unwrap();
        assert_eq!(wrong["error"]["code"], "bad_request");
        // As before an update: the next one takes over.
        drop(first);
        assert!(lock(&path).unwrap().is_some());
        fs::remove_dir_all(dir).unwrap();
    }
}
