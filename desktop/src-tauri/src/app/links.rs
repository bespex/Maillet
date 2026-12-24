//! Mails and Tasqlet: a mail becomes a task there, with a link that leads back. The link is the address
//! of the mail by its Message-ID (`mid:`, RFC 2392), so it holds wherever the mail is moved.
//!
//! `maillet mid:…` opens a mail; the desktop knows Maillet as a program for such addresses. They may
//! come from anywhere, also from a website: all one can do is show a mail the user has.

use std::process::Command;
use std::sync::Mutex;

use futures_util::stream::{FuturesUnordered, StreamExt};
use tauri::{async_runtime, AppHandle, Emitter, Manager, State};

use super::{ai, err, windows, AppState};
use crate::base::i18n::t;
use crate::mail::imap::FoundMail;

/// Longer ones do not fit into a header line (RFC 5322).
const LONGEST_ID: usize = 990;

/// Whether this can be the Message-ID of a mail and be searched for: no blanks, quotes or controls.
pub fn is_id(id: &str) -> bool {
    !id.is_empty() && id.len() <= LONGEST_ID && id.bytes().all(|b| b.is_ascii_graphic() && !matches!(b, b'"' | b'\\' | b'<' | b'>'))
}

/// The address of a mail; none if its Message-ID is missing or unusable.
fn address(message_id: &str) -> Option<String> {
    let id = message_id.trim().trim_matches(['<', '>']);
    is_id(id).then(|| {
        let mut out = String::from("mid:");
        for b in id.bytes() {
            match b {
                b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'.' | b'_' | b'~' | b'@' => out.push(b as char),
                _ => out.push_str(&format!("%{b:02X}")),
            }
        }
        out
    })
}

/// The Message-ID in a `mid:` address.
pub fn message_id(address: &str) -> Option<String> {
    let scheme = address.get(..4)?;
    if !scheme.eq_ignore_ascii_case("mid:") {
        return None;
    }
    // Behind a slash follows a part of the mail; the whole one is opened.
    let id = crate::base::percent_decode(address[4..].split('/').next()?);
    let id = id.trim().trim_matches(['<', '>']);
    is_id(id).then(|| id.to_string())
}

// ---------------------------------------------------------------- To Tasqlet

/// Whether there is a Tasqlet for tasks and ideas; Spex looks for it the same way.
#[tauri::command]
pub fn has_tasqlet() -> bool {
    std::env::split_paths(&std::env::var_os("PATH").unwrap_or_default()).any(|d| d.join("tasqlet").is_file())
}

/// What `tasqlet` is called with. The words of a mail are foreign: `--plain` takes them as they stand,
/// and behind `--` nothing is an option. `plain` is false for a Tasqlet that does not know it yet.
fn arguments(title: &str, link: Option<&str>, name: &str, plain: bool) -> Vec<String> {
    let mut args = vec!["add".to_string()];
    if plain {
        args.push("--plain".into());
    }
    if let Some(link) = link {
        args.extend(["--link".into(), link.into()]);
        if plain && !name.is_empty() {
            args.extend(["--name".into(), name.into()]);
        }
    }
    args.extend(["--".into(), title.into()]);
    args
}

fn one_line(text: &str) -> String {
    text.split(|c: char| c.is_whitespace() || c.is_control()).filter(|w| !w.is_empty()).collect::<Vec<_>>().join(" ")
}

/// Puts a mail as a task at the end of the focus list of Tasqlet; `name` is what its link is called.
#[tauri::command]
pub async fn mail_to_task(title: String, name: String, message_id: Option<String>) -> Result<(), String> {
    let (title, name) = (one_line(&title), one_line(&name));
    let link = message_id.as_deref().and_then(address);
    async_runtime::spawn_blocking(move || {
        let add = |plain| Command::new("tasqlet").args(arguments(&title, link.as_deref(), &name, plain)).output();
        let mut out = add(true).map_err(|e| t("task.failed", &[("e", &e.to_string())]))?;
        if !out.status.success() && String::from_utf8_lossy(&out.stderr).contains("unknown option") {
            out = add(false).map_err(|e| t("task.failed", &[("e", &e.to_string())]))?;
        }
        if out.status.success() {
            return Ok(());
        }
        let why = String::from_utf8_lossy(&out.stderr);
        tracing::warn!("tasqlet add: {}", why.trim());
        Err(t("task.failed", &[("e", why.lines().next().unwrap_or_default())]))
    })
    .await
    .map_err(|e| e.to_string())?
}

// ---------------------------------------------------------------- Back to the mail

/// The Message-ID to show; it waits here until the page takes it: right after the start the page is not
/// there yet.
#[derive(Default)]
pub struct Wanted(Mutex<Option<String>>);

impl Wanted {
    pub fn new(id: Option<String>) -> Self {
        Self(Mutex::new(id))
    }

    pub fn is_some(&self) -> bool {
        self.0.lock().unwrap().is_some()
    }
}

pub fn open(app: &AppHandle, id: String) {
    *app.state::<Wanted>().0.lock().unwrap() = Some(id);
    windows::show_main(app, None);
    let _ = app.emit("mail-wanted", ());
}

#[tauri::command]
pub fn take_wanted(wanted: State<Wanted>) -> Option<String> {
    wanted.0.lock().unwrap().take()
}

/// Looks for a mail in all folders of all accounts; the first account that has it wins. None if no
/// account has it, an error if one could not be asked.
#[tauri::command]
pub async fn find_by_address(state: State<'_, AppState>, id: String) -> Result<Option<FoundMail>, String> {
    if !is_id(&id) {
        return Ok(None);
    }
    let accounts = ai::accounts(&state).await.map_err(|(_, e)| e)?;
    let (commands, id) = (&state.commands, &id);
    let mut searches: FuturesUnordered<_> = accounts.iter().map(|a| async move { (a, commands.find_mail(a, id).await) }).collect();
    let mut failed = None;
    while let Some((account, result)) = searches.next().await {
        match result {
            Ok(Some(found)) => return Ok(Some(found)),
            Ok(None) => {}
            Err(e) => failed = Some(format!("{}: {}", account.label, err(e))),
        }
    }
    failed.map_or(Ok(None), Err)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_address_leads_back_to_its_mail() {
        for id in ["abc.1@mail.example.org", "a/b+c=d%e&f#g@example.org", "CAF$x!y{z}@[10.0.0.1]"] {
            let address = address(&format!("<{id}>")).unwrap();
            assert!(address[4..].bytes().all(|b| b.is_ascii_alphanumeric() || b"-._~@%".contains(&b)), "{address}");
            assert_eq!(message_id(&address).as_deref(), Some(id));
        }
        assert_eq!(address("a/b@example.org").as_deref(), Some("mid:a%2Fb@example.org"));
        assert_eq!(address(""), None);
        assert_eq!(address("a b@example.org"), None);
        assert_eq!(message_id("MID:%3Ca@example.org%3E/part1@example.org").as_deref(), Some("a@example.org"));
    }

    #[test]
    fn foreign_addresses_cannot_carry_commands() {
        for bad in ["mid:", "mid:a%22%20OR%20ALL", "mid:a%0D%0AA1%20LOGOUT", "mid:a%5C@b", "mid:a%00@b", "mid:%C3%A4@b", "http://example.org", "--version", "mi", "ämid:"] {
            assert_eq!(message_id(bad), None, "{bad}");
        }
        assert_eq!(message_id(&format!("mid:{}", "a".repeat(LONGEST_ID + 1))), None);
    }

    #[test]
    fn the_words_of_a_mail_are_never_an_option() {
        let args = arguments("--idea !morgen", Some("mid:a@example.org"), "Anna", true);
        assert_eq!(args, ["add", "--plain", "--link", "mid:a@example.org", "--name", "Anna", "--", "--idea !morgen"]);
        assert_eq!(arguments("x", Some("mid:a@b"), "Anna", false), ["add", "--link", "mid:a@b", "--", "x"]);
        assert_eq!(arguments("x", None, "Anna", true), ["add", "--plain", "--", "x"]);
        assert_eq!(one_line(" a\r\n\tb \u{0}c "), "a b c");
    }
}
