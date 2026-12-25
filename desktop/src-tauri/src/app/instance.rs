//! One running Maillet, and what Spex may ask of it. The lock, the socket and the form of the messages
//! come from `bespex-spexlet` of the kit (`docs/interop.md` there); a second start shows the window of
//! the first instead.
//!
//! - `show`: open the window.
//! - `tools`: what Maillet offers its siblings ([`super::ai::TOOLS`]).
//! - `call {name, arguments}`: call one of them. Each is also a request of its own, by its name, for a
//!   Spex from before `call`:
//! - `open_mail {message_id}`: show this mail, wherever it is; so does a second start with a `mid:` address.
//! - `find_mails {words}`: loaded mails of the inboxes, newest first, at most [`MOST_FOUND`].
//! - `list_mails {folder, from, until, query, …}`: a folder of all accounts as the server has it.
//! - `read_mails {ids}`: their text, by the ids of either list. Nothing is marked as read.
//! - `find_contact {query, fields}`: people of the address book to a name, few, from what was read last.
//! - `compose {subject, body, to, reply}`: a mail with this text to go on writing, not sent; `reply` is
//!   the id of a listed mail it answers.
//! - `trash_mail {id}`: one listed mail into the trash, never out of it. Spex asks the user before each
//!   one; `maillet mcp` does not offer it.
//!
//! Login codes and links are left out of everything that goes out here. Nothing can send a mail or
//! delete it for good.

use std::sync::Mutex;
use std::time::Duration;

use bespex_dav::find;
use bespex_spexlet::{instance, place, Failure as Refusal};
use serde::Deserialize;
use serde_json::{json, Value};
use tauri::{async_runtime, AppHandle, Manager};

use super::{ai, compose, contacts::Contacts, links, locate, windows, AppState};
use crate::features::otp::hide;
use crate::mail::model::MailSummary;

const MOST_FOUND: usize = 50;
const MOST_READ: usize = 20;
/// Longest text of a mail, in characters.
pub const LONGEST: usize = 20_000;
/// How long an answer may take: at once, or with a look at the mail servers.
const QUICK: Duration = Duration::from_secs(5);
const PATIENT: Duration = Duration::from_secs(90);

#[derive(Debug, Deserialize)]
#[serde(rename_all = "snake_case", tag = "cmd")]
enum Request {
    Show,
    OpenMail {
        message_id: String,
    },
    FindMails {
        #[serde(default)]
        words: Vec<String>,
    },
    Tools,
    Call {
        name: String,
        #[serde(default)]
        arguments: Value,
    },
    ListMails(ai::Filter),
    ReadMails {
        ids: Vec<String>,
    },
    FindContact(find::Ask),
    Compose(compose::Given),
    TrashMail {
        id: String,
    },
}

/// A code for the asking program and a message for the curious.
pub type Failure = (&'static str, String);

/// The lock of the running Maillet; let go before an update starts the new version.
#[derive(Default)]
pub struct Lock(Mutex<Option<instance::Instance>>);

impl Lock {
    pub fn release(&self) {
        self.0.lock().unwrap().take();
    }
}

pub enum Start {
    /// The first one; without a lock if there is no place for it, which is no reason not to start.
    First(Option<instance::Instance>),
    Running,
}

/// Be the running Maillet, or show the one that is; with a Message-ID or a `mailto:` link, open it there.
pub fn claim(wanted: Option<&str>, mailto: Option<&compose::Given>) -> Start {
    let path = place::socket("maillet", None);
    match instance::claim(&path) {
        Ok(instance::Start::First(first)) => Start::First(Some(first)),
        Ok(instance::Start::Running) => {
            let show = json!({ "cmd": "show" });
            let request = if let Some(id) = wanted {
                json!({ "cmd": "open_mail", "message_id": id })
            } else if let Some(g) = mailto {
                json!({ "cmd": "compose", "to": g.to, "cc": g.cc, "bcc": g.bcc, "subject": g.subject, "body": g.body, "ai": false })
            } else {
                show.clone()
            };
            // It may still be starting.
            let starting = Duration::from_secs(3);
            match instance::ask(&path, &request, starting, QUICK) {
                // Still the version from before an update: at least its window.
                Ok(Err(e)) if (wanted.is_some() || mailto.is_some()) && e.message.starts_with("unknown variant") => {
                    let _ = instance::ask(&path, &show, starting, QUICK);
                }
                Ok(_) => {}
                Err(e) => eprintln!("maillet: already running, but it does not answer: {e}"),
            }
            Start::Running
        }
        Err(e) => {
            eprintln!("maillet: cannot tell whether it runs already: {e}");
            Start::First(None)
        }
    }
}

/// Whether a Maillet runs that answers.
pub fn runs() -> bool {
    std::os::unix::net::UnixStream::connect(place::socket("maillet", None)).is_ok()
}

/// A question to the running Maillet: its result, or its message.
pub fn ask(request: &Value) -> Result<Value, String> {
    let path = place::socket("maillet", None);
    let reply = instance::ask(&path, request, Duration::ZERO, PATIENT).map_err(|e| format!("Maillet does not answer: {e}"))?;
    reply.map_err(|e| match e.code.as_str() {
        "gone" => format!("there is no mail {} (any more)", e.message),
        _ if e.message.starts_with("unknown variant") => "the running Maillet is an older version; ask the user to restart it".into(),
        _ => e.message,
    })
}

/// Keep the lock and answer from now on.
pub fn listen(app: &AppHandle, first: Option<instance::Instance>) {
    let Some(first) = first else { return };
    let answering = app.clone();
    let answer = move |request, _: &_| {
        let (request, called) = unfold(request).map_err(refusal)?;
        let mut answer = async_runtime::block_on(handle(&answering, request)).map_err(refusal)?;
        if let (true, Some(fields)) = (called, answer.as_object_mut()) {
            // The same as `items`, for a Spex that knows only the older name.
            fields.remove("mails");
        }
        Ok(answer)
    };
    if let Err(e) = first.listen(answer) {
        tracing::error!("Cannot listen for a second start and for Spex: {e}");
    }
    *app.state::<Lock>().0.lock().unwrap() = Some(first);
}

fn refusal((code, message): Failure) -> Refusal {
    Refusal::new(code, message)
}

/// The request behind a call of a tool, and whether it was one.
fn unfold(request: Request) -> Result<(Request, bool), Failure> {
    let Request::Call { name, arguments } = request else { return Ok((request, false)) };
    let mut fields = match arguments {
        Value::Object(fields) => fields,
        Value::Null => serde_json::Map::new(),
        _ => return Err(("bad_request", "the arguments must be an object".into())),
    };
    if !ai::TOOLS.iter().any(|t| t.name == name) {
        return Err(("bad_request", format!("there is no tool {name}")));
    }
    fields.insert("cmd".into(), name.into());
    let request = serde_json::from_value(Value::Object(fields)).map_err(|e| ("bad_request", e.to_string()))?;
    Ok((request, true))
}

async fn handle(app: &AppHandle, request: Request) -> Result<Value, Failure> {
    match request {
        Request::Show => {
            on_main(app, |app| windows::show_main(app, None))?;
            Ok(Value::Null)
        }
        Request::OpenMail { message_id } => {
            if !links::is_id(&message_id) {
                return Err(("bad_request", "no Message-ID".into()));
            }
            on_main(app, |app| links::open(app, message_id))?;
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
        Request::Tools => Ok(bespex_spexlet::tools::list(&ai::TOOLS)),
        // Unfolded before.
        Request::Call { name, .. } => Err(("bad_request", name)),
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
                let (account, at) = locate(&state, id).await.map_err(|e| ("offline", e))?;
                let content = state.commands.content(&account, at).await.map_err(|e| ("offline", format!("{e:#}")))?;
                let mut mail = outline(&summary);
                let text: String = hide::hide(&content.text, &secrets(&summary)).chars().take(LONGEST).collect();
                mail["text"] = text.into();
                mails.push(mail);
            }
            Ok(json!({ "items": mails, "mails": mails }))
        }
        Request::FindContact(ask) => app.state::<Contacts>().find(&ask),
        Request::TrashMail { id } => {
            ai::trash(app, &id).await?;
            Ok(Value::Null)
        }
        Request::Compose(mut given) => {
            let can_send = app.state::<AppState>().config.lock().await.accounts.iter().any(|a| !a.disabled && !a.is_retired() && a.smtp.is_set());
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
            why: None,
            unsubscribe: None,
            invite: None,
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
    fn a_call_is_the_request_of_that_name() {
        let call = |name: &str, arguments: Value| unfold(serde_json::from_value(json!({ "cmd": "call", "name": name, "arguments": arguments })).unwrap());
        let (request, called) = call("read_mails", json!({ "ids": ["a"] })).unwrap();
        assert!(called && matches!(request, Request::ReadMails { ids } if ids == ["a"]));
        assert!(matches!(call("list_mails", Value::Null), Ok((Request::ListMails(_), true))));
        assert!(matches!(unfold(Request::Show), Ok((Request::Show, false))));
        // What is no tool cannot be called, and nothing goes into the trash by mistake.
        for (name, arguments) in [("show", Value::Null), ("call", json!({ "name": "x" })), ("send_mail", Value::Null), ("trash_mail", Value::Null), ("read_mails", json!([]))] {
            assert_eq!(call(name, arguments).unwrap_err().0, "bad_request", "{name}");
        }
        // Every tool is a request.
        for tool in ai::TOOLS.iter() {
            let why = call(tool.name, json!({ "odd": 1 })).err().map(|e| e.1).unwrap_or_default();
            assert!(!why.contains("unknown variant"), "{}: {why}", tool.name);
        }
    }

    #[test]
    fn requests_of_a_spex_from_before_still_work() {
        for request in [json!({ "cmd": "show" }), json!({ "cmd": "find_mails", "words": ["a"] }), json!({ "cmd": "read_mails", "ids": [] }), json!({ "cmd": "compose", "subject": "s", "body": "b" }), json!({ "cmd": "trash_mail", "id": "a" })] {
            assert!(serde_json::from_value::<Request>(request.clone()).is_ok(), "{request}");
        }
    }
}
