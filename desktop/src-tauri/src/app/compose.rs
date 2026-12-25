//! Writing mails: sending with a wait, answers and forwards, drafts, and the mails of one's own that
//! wait for an answer (a star in Sent).

use tauri::{async_runtime, AppHandle, Emitter, Manager, State};

use super::{account_by_id, err, locate, AppState};
use crate::base::config::{self, AccountConfig};
use crate::base::i18n::t;
use crate::base::notify;
use crate::mail::model::MailSummary;
use crate::mail::parse::{self, Draft};
use crate::mail::send::{self, Enclosure, Outgoing, SendState};
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};
use tauri_plugin_dialog::DialogExt;

/// Drafts and waiting mails listed per account.
const LIMIT: usize = 100;

async fn sending_account(state: &AppState, id: &str) -> Result<AccountConfig, String> {
    let account = account_by_id(state, id).await?;
    if account.is_retired() || !account.smtp.is_set() {
        return Err(t("send.no_smtp", &[]));
    }
    Ok(account)
}

#[derive(serde::Serialize)]
pub struct Queued {
    /// Seconds left to undo.
    wait: u32,
    /// Message-ID of the draft on the server.
    draft: String,
}

/// Sends a mail: once this returns it lies on the server as a draft and leaves when the wait set by
/// the user is over; before that every mistake comes back as an error. `job` is chosen by the window,
/// which hears the rest as `send-state` events. `done` is the id of the inbox mail this answers: it is
/// archived once the mail has left.
#[tauri::command]
pub async fn send_mail(app: AppHandle, state: State<'_, AppState>, files: State<'_, ComposeFiles>, account_id: String, mut mail: Outgoing, job: String, done: Option<String>) -> Result<Queued, String> {
    let account = sending_account(&state, &account_id).await?;
    files.fill(&mut mail)?;
    let wait = state.config.lock().await.send_wait.unwrap_or(config::SEND_WAIT).min(config::MAX_SEND_WAIT);
    let (commands, outbox) = (state.commands.clone(), state.outbox.clone());
    let prepared = outbox.prepare(&commands, &account, &mail, &job).await.map_err(err)?;
    let queued = Queued { wait, draft: prepared.message_id().to_string() };
    async_runtime::spawn(async move {
        let emit = |st: SendState| {
            // The window may be closed by now: what went wrong is told on the desktop too.
            let notice = match &st {
                SendState::Failed { error, uncertain } => Some((if *uncertain { "send.uncertain" } else { "send.failed" }, error)),
                SendState::Incomplete { error } => Some(("send.incomplete", error)),
                _ => None,
            };
            if let Some((key, e)) = notice {
                notify::show(format!("Maillet – {}", mail.subject), t(key, &[("e", e)]));
            }
            let mut v = serde_json::to_value(&st).unwrap_or_default();
            v["job"] = job.clone().into();
            let _ = app.emit("send-state", v);
        };
        let left = outbox.finish(&commands, &account, &prepared, wait, &job, &emit).await;
        // Drafts and Sent look different now.
        let _ = app.emit("outgoing-changed", ());
        if !left {
            return;
        }
        let Some(mail_id) = done else { return };
        let state = app.state::<AppState>();
        let archived = match locate(&state, &mail_id).await {
            Ok((acc, at)) => commands.archive(&acc, at).await.map(|_| state.store.remove(&acc.id, at.uid)).map_err(err),
            Err(e) => Err(e),
        };
        if let Err(e) = archived {
            emit(SendState::Incomplete { error: t("send.not_archived", &[("e", &e)]) });
        }
    });
    Ok(queued)
}

/// Undo: stops a mail that is still waiting. False if it has gone already.
#[tauri::command]
pub async fn cancel_send(state: State<'_, AppState>, job: String) -> Result<bool, String> {
    let stopped = state.outbox.cancel(&job).await;
    if stopped {
        // Taken back while quitting waited for it: there is something to write on again.
        LEAVING.store(false, Ordering::SeqCst);
    }
    Ok(stopped)
}

/// Quitting waits for a mail under way.
static LEAVING: AtomicBool = AtomicBool::new(false);
/// It waits at most this long: the longest wait to undo, and the sending itself.
const LEAVE_AT_LAST: Duration = Duration::from_secs(config::MAX_SEND_WAIT as u64 + 60);

/// Called when Maillet is about to quit. True: not yet, a mail is still under way; Maillet then quits
/// by itself once it is out. Quitting a second time does not wait.
pub fn hold_exit(app: &AppHandle) -> bool {
    if !app.state::<AppState>().outbox.busy() || LEAVING.swap(true, Ordering::SeqCst) {
        return false;
    }
    notify::show("Maillet", t("send.quit_waits", &[]));
    let app = app.clone();
    async_runtime::spawn(async move {
        until_sent(&app).await;
        if LEAVING.load(Ordering::SeqCst) {
            app.exit(0);
        }
    });
    true
}

/// Until no mail is under way any more, the user took it back while quitting, or [`LEAVE_AT_LAST`] is over.
pub async fn until_sent(app: &AppHandle) {
    let started = Instant::now();
    let leaving = LEAVING.load(Ordering::SeqCst);
    while app.state::<AppState>().outbox.busy() && started.elapsed() < LEAVE_AT_LAST {
        if leaving && !LEAVING.load(Ordering::SeqCst) {
            return;
        }
        tokio::time::sleep(Duration::from_millis(200)).await;
    }
    // A message about a failed send is shown on a thread of its own: time for it to get out.
    tokio::time::sleep(Duration::from_millis(700)).await;
}

/// At the start: tells which mails the last run could not finish sending.
pub fn tell_left(app: &AppHandle) {
    for left in app.state::<AppState>().outbox.take_left() {
        let subject = if left.subject.trim().is_empty() { t("send.untitled", &[]) } else { left.subject };
        let handle = app.clone();
        notify::show_clickable(
            format!("Maillet – {subject}"),
            t(if left.sending { "send.left_maybe" } else { "send.left" }, &[]),
            move || super::windows::show_main(&handle, None),
        );
    }
}

/// "New mail" from the tray: shows the window with an empty page to write on.
pub fn open(app: &AppHandle) {
    super::windows::show_main(app, None);
    let _ = app.emit("compose", ());
}

/// A text from Spex to go on writing with.
#[derive(Debug, serde::Deserialize, serde::Serialize)]
pub struct Given {
    subject: String,
    body: String,
    /// Receivers the user has seen in Spex; can be changed here like any.
    #[serde(default)]
    to: Vec<String>,
    /// The id of a listed mail this answers; its subject, receiver and quote come from that mail then.
    #[serde(default)]
    pub reply: Option<String>,
    /// That mail, as the window knows mails.
    #[serde(skip_deserializing)]
    pub mail: Option<serde_json::Value>,
}

/// It waits here until the page takes it: right after the start the page is not there yet.
#[derive(Default)]
pub struct Waiting(std::sync::Mutex<Option<Given>>);

pub fn open_given(app: &AppHandle, given: Given) {
    *app.state::<Waiting>().0.lock().unwrap() = Some(given);
    super::windows::show_main(app, None);
    let _ = app.emit("compose-given", ());
}

#[tauri::command]
pub fn take_given(waiting: State<Waiting>) -> Option<Given> {
    waiting.0.lock().unwrap().take()
}

#[derive(serde::Serialize)]
pub struct Start {
    subject: String,
    body: String,
}

/// Subject and quoted text an answer or a forward starts with. `date` comes formatted from the window.
#[tauri::command]
pub fn start_answer(subject: String, who: String, date: String, text: String, forward: bool) -> Start {
    Start {
        subject: if forward { send::forward_subject(&subject) } else { send::reply_subject(&subject) },
        body: send::quote(&crate::base::i18n::language(), &date, &who, &text),
    }
}

/// Saves an unfinished mail in Drafts (in place of `mail.draft`). Returns its Message-ID.
#[tauri::command]
pub async fn save_draft(app: AppHandle, state: State<'_, AppState>, files: State<'_, ComposeFiles>, account_id: String, mut mail: Outgoing) -> Result<String, String> {
    let account = sending_account(&state, &account_id).await?;
    files.fill(&mut mail)?;
    let id = send::save_draft(&state.commands, &account, &mail).await.map_err(err)?;
    let _ = app.emit("outgoing-changed", ());
    Ok(id)
}

/// A draft to write on, with its files put into the compose store.
#[derive(serde::Serialize)]
pub struct DraftView {
    #[serde(flatten)]
    draft: Draft,
    attachments: Vec<FileInfo>,
}

#[tauri::command]
pub async fn read_draft(state: State<'_, AppState>, files: State<'_, ComposeFiles>, account_id: String, message_id: String) -> Result<DraftView, String> {
    let account = account_by_id(&state, &account_id).await?;
    let folder = state.commands.role_folder(&account, "drafts").await.map_err(err)?;
    let content = state.commands.content_by_message_id(&account, vec![folder], &message_id).await.map_err(err)?;
    let mut draft = parse::parse_draft(&content.raw);
    let attachments = std::mem::take(&mut draft.files).into_iter().map(|f| files.put(f)).collect();
    Ok(DraftView { draft, attachments })
}

/// The files of the mails being written, by id, until the window lets go of them (A51 of the Android app). Only in
/// memory: a draft on the server holds them for good.
#[derive(Default)]
pub struct ComposeFiles(std::sync::Mutex<HashMap<String, Enclosure>>);

/// What the window knows of a file sent along.
#[derive(serde::Serialize)]
pub struct FileInfo {
    id: String,
    name: String,
    size: usize,
}

impl ComposeFiles {
    fn put(&self, f: Enclosure) -> FileInfo {
        let id = uuid::Uuid::new_v4().to_string();
        let info = FileInfo { id: id.clone(), name: f.name.clone(), size: f.data.len() };
        self.0.lock().unwrap().insert(id, f);
        info
    }

    /// Puts the content of the files named in `mail.attachments` into `mail.files`.
    fn fill(&self, mail: &mut Outgoing) -> Result<(), String> {
        let store = self.0.lock().unwrap();
        mail.files = mail.attachments.iter().map(|id| store.get(id).cloned().ok_or_else(|| t("compose.file_gone", &[]))).collect::<Result<_, _>>()?;
        if mail.files.iter().map(|f| f.data.len()).sum::<usize>() > send::MAX_ATTACHMENTS {
            return Err(t("compose.files_too_big", &[("n", &(send::MAX_ATTACHMENTS / 1024 / 1024).to_string())]));
        }
        Ok(())
    }
}

/// Reads files from disk into the store (dropped from the file manager, or picked).
fn read_files(files: &ComposeFiles, paths: Vec<std::path::PathBuf>) -> Result<Vec<FileInfo>, String> {
    let mut out = vec![];
    for p in paths {
        if p.is_dir() {
            return Err(t("compose.no_folders", &[]));
        }
        let size = std::fs::metadata(&p).map_err(|e| format!("{}: {e}", p.display()))?.len() as usize;
        if size > send::MAX_ATTACHMENTS {
            return Err(t("compose.files_too_big", &[("n", &(send::MAX_ATTACHMENTS / 1024 / 1024).to_string())]));
        }
        let data = std::fs::read(&p).map_err(|e| format!("{}: {e}", p.display()))?;
        let name = p.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_else(|| "file".into());
        out.push(files.put(Enclosure { mime: send::mime_for(&name).to_string(), name, data }));
    }
    Ok(out)
}

/// Files dropped on the window, by their paths.
#[tauri::command]
pub async fn add_attachments(app: AppHandle, paths: Vec<String>) -> Result<Vec<FileInfo>, String> {
    async_runtime::spawn_blocking(move || read_files(&app.state::<ComposeFiles>(), paths.into_iter().map(Into::into).collect())).await.map_err(|e| e.to_string())?
}

/// The file dialog, several files at once. Nothing picked: an empty list.
#[tauri::command]
pub async fn pick_attachments(app: AppHandle) -> Result<Vec<FileInfo>, String> {
    async_runtime::spawn_blocking(move || {
        let picked = app.dialog().file().set_title(t("compose.attach", &[])).blocking_pick_files().unwrap_or_default();
        let paths = picked.into_iter().filter_map(|f| f.into_path().ok()).collect();
        read_files(&app.state::<ComposeFiles>(), paths)
    })
    .await
    .map_err(|e| e.to_string())?
}

/// The attachments of the mail open in the reader, for a forward.
#[tauri::command]
pub fn forward_attachments(files: State<'_, ComposeFiles>, cache: State<'_, super::attachments::AttachmentCache>, key: String) -> Result<Vec<FileInfo>, String> {
    let raw = cache.raw(&key).ok_or_else(|| t("att.expired", &[]))?;
    Ok(parse::enclosures(&raw).into_iter().map(|f| files.put(f)).collect())
}

/// The window is done with these files (sent, discarded, removed from the mail).
#[tauri::command]
pub fn forget_attachments(files: State<'_, ComposeFiles>, ids: Vec<String>) {
    let mut store = files.0.lock().unwrap();
    for id in ids {
        store.remove(&id);
    }
}

#[tauri::command]
pub async fn discard_draft(app: AppHandle, state: State<'_, AppState>, account_id: String, message_id: String) -> Result<(), String> {
    let account = account_by_id(&state, &account_id).await?;
    let folder = state.commands.role_folder(&account, "drafts").await.map_err(err)?;
    state.commands.remove_message_id(&account, &folder, &message_id).await.map_err(err)?;
    let _ = app.emit("outgoing-changed", ());
    Ok(())
}

/// What an account has under way.
#[derive(Default, serde::Serialize)]
pub struct Outgoings {
    account_id: String,
    /// Folder paths, if the account has them.
    sent: Option<String>,
    drafts_folder: Option<String>,
    drafts: Vec<MailSummary>,
    /// Sent mails with a star: an answer is expected.
    waiting: Vec<MailSummary>,
    /// Message-IDs of waiting mails that answer an earlier mail of one's own (a nudge).
    followups: Vec<String>,
}

/// Drafts and waiting mails of all accounts that can send. An account that does not answer is left out.
#[tauri::command]
pub async fn list_outgoing(state: State<'_, AppState>) -> Result<Vec<Outgoings>, String> {
    let accounts = config::accounts_with_passwords_in(&state.config).await.map_err(err)?;
    let commands = &state.commands;
    let all = accounts.iter().filter(|a| !a.is_retired() && !a.server.is_empty() && !a.pass.is_empty()).map(|a| async move {
        let read = async {
            let [sent, drafts_folder] = commands.find_roles(a, ["sent", "drafts"]).await?;
            let waiting = match &sent {
                Some(f) => commands.flagged_mails(a, f, LIMIT).await?,
                None => vec![],
            };
            let drafts = match &drafts_folder {
                Some(f) => commands.folder_mails(a, f, LIMIT).await?,
                None => vec![],
            };
            // "Nudged": the mail answers one that is in the sent folder too. Needs no state of its own.
            let mut followups = vec![];
            if let Some(f) = &sent {
                for parent in waiting.iter().filter_map(|w| w.in_reply_to.as_deref().zip(w.message_id.as_deref())) {
                    if commands.has_message_id(a, f, parent.0).await.unwrap_or(false) {
                        followups.push(parent.1.to_string());
                    }
                }
            }
            anyhow::Ok(Outgoings { account_id: a.id.clone(), sent, drafts_folder, drafts, waiting, followups })
        };
        read.await.inspect_err(|e| tracing::warn!("[{}] drafts and sent mails: {e:#}", a.label)).ok()
    });
    Ok(futures_util::future::join_all(all).await.into_iter().flatten().collect())
}

/// An address one has written to, and how often: suggestions when writing, without an address book (A52).
#[derive(serde::Serialize)]
pub struct Known {
    address: String,
    count: u32,
}

/// The recipients of the last mails in "Sent" of every account that can send, most written to first. Read from the
/// server each time it is asked, so nothing is kept on the computer.
#[tauri::command]
pub async fn known_addresses(state: State<'_, AppState>) -> Result<Vec<Known>, String> {
    let accounts = config::accounts_with_passwords_in(&state.config).await.map_err(err)?;
    let commands = &state.commands;
    let own: Vec<String> = accounts.iter().filter_map(|a| a.sender_address().ok()).map(|a| a.to_lowercase()).collect();
    let all = accounts.iter().filter(|a| !a.is_retired() && !a.server.is_empty() && !a.pass.is_empty()).map(|a| async move {
        let read = async {
            let [sent] = commands.find_roles(a, ["sent"]).await?;
            match sent {
                Some(f) => commands.folder_mails(a, &f, 300).await,
                None => Ok(vec![]),
            }
        };
        read.await.inspect_err(|e| tracing::warn!("[{}] addresses from sent mails: {e:#}", a.label)).unwrap_or_default()
    });
    let mut counts: HashMap<String, u32> = HashMap::new();
    for m in futures_util::future::join_all(all).await.into_iter().flatten() {
        for to in m.to {
            let to = to.trim().to_lowercase();
            if to.contains('@') && !own.contains(&to) {
                *counts.entry(to).or_default() += 1;
            }
        }
    }
    let mut list: Vec<Known> = counts.into_iter().map(|(address, count)| Known { address, count }).collect();
    list.sort_by(|a, b| b.count.cmp(&a.count).then_with(|| a.address.cmp(&b.address)));
    Ok(list)
}

/// "Expect an answer" (`on`) or not any more, for a mail in Sent.
#[tauri::command]
pub async fn set_expected(app: AppHandle, state: State<'_, AppState>, account_id: String, message_id: String, on: bool) -> Result<(), String> {
    let account = account_by_id(&state, &account_id).await?;
    let [Some(sent)] = state.commands.find_roles(&account, ["sent"]).await.map_err(err)? else { return Err("No sent folder found".into()) };
    state.commands.flag_message_id(&account, &sent, &message_id, on).await.map_err(err)?;
    let _ = app.emit("outgoing-changed", ());
    Ok(())
}

#[tauri::command]
pub async fn set_send_wait(app: AppHandle, seconds: u32) -> Result<(), String> {
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_send_wait(&shared, seconds)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}
