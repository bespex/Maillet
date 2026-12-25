//! Application layer: state, Tauri commands, watcher tasks, tray and windows.

mod ai;
mod attachments;
mod autostart;
mod compose;
mod contacts;
mod instance;
mod links;
mod shared_sync;
mod shortcut;
mod spex;
mod tidy;
mod tray;
mod updates;
pub mod windows;

use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, OnceLock};
use std::time::{Duration, Instant};
use tauri::{async_runtime, AppHandle, Emitter, Manager, RunEvent, State};
use tauri_plugin_dialog::DialogExt;
use tokio::sync::{watch, Mutex, Notify};

use crate::base::config::{self, AccountConfig, SharedConfig};
use crate::base::{log, status};
use crate::features::otp::{self, api, catalog, popup, rule_store, rules, suggest};
use crate::features::Pipeline;
use crate::mail::imap::{self, Commands, FoundMail, MailHook, Watch};
use crate::mail::roles;
use crate::mail::model::{Glance, MailAt, MailContent, MailSummary};
use crate::mail::store::{MailStore, Snapshot};

struct WatchTask {
    stop_tx: tokio::sync::oneshot::Sender<()>,
}

pub struct AppState {
    pub config: SharedConfig,
    tasks: Mutex<Vec<WatchTask>>,
    /// Wakes all watchers for an immediate mailbox check.
    check_now: Arc<Notify>,
    /// Current OTP rules; the feature picks up changes without reconnecting.
    rules: watch::Sender<Vec<rules::DetectionRule>>,
    store: Arc<MailStore>,
    commands: Arc<Commands>,
    /// Set in `setup`, as features need the app handle.
    pipeline: OnceLock<Arc<Pipeline>>,
    /// Desktop notifications for new mails on/off.
    notifications: Arc<std::sync::atomic::AtomicBool>,
    /// Notifications for "Nebenbei" too (quiet), on/off.
    notify_aside: Arc<std::sync::atomic::AtomicBool>,
    /// The user's person/bulk corrections per sender.
    kinds: Arc<crate::mail::classify::SenderKinds>,
    /// Mails waiting to be sent (undoable).
    outbox: Arc<crate::mail::send::Outbox>,
}

impl AppState {
    fn publish_rules(&self, rules: Vec<rules::DetectionRule>) -> Vec<rules::DetectionRule> {
        self.rules.send_replace(rules.clone());
        rules
    }
}

fn err(e: anyhow::Error) -> String {
    let raw = format!("{e:#}");
    tracing::warn!("operation failed: {raw}");
    friendly_error(&raw)
}

/// Maps common technical mail/network/keyring errors to actionable localized messages (T160).
fn friendly_error(raw: &str) -> String {
    let lower = raw.to_ascii_lowercase();
    let has = |words: &[&str]| words.iter().any(|w| lower.contains(w));

    if has(&["keyring", "secret service", "prompt dismissed", "collection is locked"]) {
        return crate::base::i18n::t("err.keyring", &[]);
    }
    if has(&["authenticationfailed", "invalid credentials", "login failed", "auth failed", "bad credentials", "username and password not accepted"]) {
        let key = if has(&["gmail", "googlemail", "google"]) { "err.auth_google" } else { "err.auth" };
        return crate::base::i18n::t(key, &[]);
    }
    if has(&["certificate", "tls", "ssl", "handshake"]) {
        return crate::base::i18n::t("err.tls", &[]);
    }
    if has(&["timed out", "timeout", "deadline has elapsed"]) {
        return crate::base::i18n::t("err.timeout", &[]);
    }
    if has(&["failed to lookup", "connection refused", "network is unreachable", "no route to host", "connection reset", "broken pipe", "unexpected eof"]) {
        return crate::base::i18n::t("err.no_network", &[]);
    }
    if has(&["nonexistent", "mailbox doesn't exist", "no such mailbox", "folder not found", "trycreate"]) {
        return crate::base::i18n::t("err.no_folder", &[]);
    }
    raw.to_string()
}

// ---------------------------------------------------------------- Mails

#[tauri::command]
fn list_mails(state: State<AppState>, statuses: State<status::StatusStore>) -> serde_json::Value {
    let Snapshot { accounts, mails, kept } = state.store.snapshot();
    serde_json::json!({ "accounts": accounts, "mails": mails, "kept": kept, "status": statuses.all() })
}

/// Account and place of a mail by its id.
async fn locate(state: &AppState, id: &str) -> Result<(AccountConfig, MailAt), String> {
    let (account_id, at) = MailAt::of_id(id).ok_or("Invalid mail id")?;
    let account = config::accounts_with_passwords_in(&state.config).await
        .map_err(err)?
        .into_iter()
        .find(|a| a.id == account_id)
        .ok_or("Account not found")?;
    Ok((account, at))
}

#[tauri::command]
async fn get_mail(state: State<'_, AppState>, cache: State<'_, attachments::AttachmentCache>, id: String) -> Result<MailContent, String> {
    let (account, at) = locate(&state, &id).await?;
    state.commands.content(&account, at).await.map(|c| cache.keep(c)).map_err(err)
}

#[tauri::command]
async fn set_seen(state: State<'_, AppState>, id: String, seen: bool) -> Result<(), String> {
    let (account, at) = locate(&state, &id).await?;
    state.commands.set_seen(&account, at, seen).await.map_err(err)?;
    // Read or not, the mail stays in the inbox and in the list until it leaves.
    state.store.set_seen(&account.id, at.uid, seen);
    Ok(())
}

#[tauri::command]
async fn archive_mail(state: State<'_, AppState>, id: String) -> Result<String, String> {
    let (account, at) = locate(&state, &id).await?;
    let folder = state.commands.archive(&account, at).await.map_err(err)?;
    state.store.remove(&account.id, at.uid);
    Ok(folder)
}

// ---------------------------------------------------------------- Pinned & tasks

/// Server folder holding mails that still need something done. The full name
/// depends on the server, e.g. "Folders/Tasks" on Proton. Folder names are
/// English whatever the UI language, so they read the same in every mail client.
const TASK_FOLDER: &str = "Tasks";


async fn account_by_id(state: &AppState, id: &str) -> Result<AccountConfig, String> {
    config::accounts_with_passwords_in(&state.config).await.map_err(err)?.into_iter().find(|a| a.id == id).ok_or_else(|| "Account not found".into())
}

/// Task states and their folders: open = the task folder itself, the others
/// are subfolders (custom IMAP keywords are not supported by every server).
/// Only open and in progress are shown (under "Kept"); the old "Done" folder is no longer read.
const STATES: [(&str, Option<&str>, usize); 2] = [("open", None, 200), ("progress", Some("In Progress"), 200)];

/// Folder of a task state; `None` if it does not exist and `create` is off.
async fn state_folder(state: &AppState, account: &AccountConfig, status: &str, create: bool) -> Result<Option<String>, String> {
    let (_, child, _) = STATES.iter().find(|(s, _, _)| *s == status).ok_or("Unknown task state")?;
    let Some(base) = state.commands.resolve_folder(account, TASK_FOLDER, create).await.map_err(err)? else { return Ok(None) };
    match child {
        None => Ok(Some(base)),
        Some(c) => state.commands.resolve_child(account, &base, c, create).await.map_err(err),
    }
}

/// Keeps (star on the server, `\Flagged`) or unkeeps a mail. The mail stays in the inbox.
#[tauri::command]
async fn set_kept(state: State<'_, AppState>, id: String, kept: bool) -> Result<(), String> {
    let (account, at) = locate(&state, &id).await?;
    state.commands.set_flagged(&account, at, kept).await.map_err(err)?;
    state.store.set_kept(&account.id, at.uid, kept);
    state.check_now.notify_waiters();
    Ok(())
}

fn categories(cfg: &config::AppConfig) -> Vec<config::Category> {
    cfg.categories.clone().unwrap_or_else(config::default_categories)
}

#[derive(serde::Serialize)]
struct Filed {
    account_id: String,
    message_id: Option<String>,
    folder: String,
    /// The mail was kept (starred): undo gives the star back.
    kept: bool,
}

/// Files a mail in the folder of a category (created on first use).
#[tauri::command]
async fn file_mail(state: State<'_, AppState>, id: String, category: String) -> Result<Filed, String> {
    let cat = categories(&*state.config.lock().await).into_iter().find(|c| c.id == category).ok_or("Unknown category")?;
    let found = state.store.find(&id);
    let (message_id, kept) = (found.as_ref().and_then(|m| m.message_id.clone()), found.is_some_and(|m| m.flagged));
    let (account, at) = locate(&state, &id).await?;
    let folder = state.commands.resolve_folder(&account, &cat.folder, true).await.map_err(err)?.ok_or("Folder could not be created")?;
    state.commands.move_to_folder(&account, at, &folder).await.map_err(err)?;
    state.store.remove(&account.id, at.uid);
    Ok(Filed { account_id: account.id, message_id, folder, kept })
}

/// Deletes a mail of another folder (archive, spam, an own folder, drafts): into the trash. Unlike
/// deleting from "In view", this is always allowed (A47 of the Android app). Returns the trash folder.
#[tauri::command]
async fn trash_folder_mail(state: State<'_, AppState>, account_id: String, folder: String, message_id: String) -> Result<String, String> {
    let account = account_by_id(&state, &account_id).await?;
    state.commands.trash_found(&account, &folder, &message_id).await.map_err(err)
}

/// Undo of [`trash_folder_mail`]: from the trash back into the folder it came from.
#[tauri::command]
async fn move_folder_mail(state: State<'_, AppState>, account_id: String, from: String, message_id: String, to: String) -> Result<String, String> {
    let account = account_by_id(&state, &account_id).await?;
    state.commands.move_found(&account, &[from], &message_id, Some(&to), false).await.map_err(err)
}

/// Undo of [`file_mail`], and bringing a mail back from the archive, spam, the trash or an own folder:
/// into the inbox. Returns the inbox folder, for the undo of the latter.
#[tauri::command]
async fn unfile_mail(state: State<'_, AppState>, account_id: String, message_id: String, folder: String, kept: Option<bool>) -> Result<String, String> {
    let account = account_by_id(&state, &account_id).await?;
    state.commands.move_found(&account, &[folder], &message_id, Some(&account.mailbox), kept.unwrap_or(false)).await.map_err(err)?;
    state.check_now.notify_waiters();
    Ok(account.mailbox)
}

#[tauri::command]
async fn set_categories(app: AppHandle, categories: Vec<config::Category>) -> Result<(), String> {
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_categories(&shared, categories)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}

/// A folder of an account for the mailbox tiles: named by its role, with the counts that matter.
#[derive(serde::Serialize)]
struct FolderTile {
    #[serde(flatten)]
    folder: roles::Folder,
    /// Mails in the folder (only asked for drafts).
    count: Option<u32>,
    /// Unread mails (only asked for the inbox).
    unread: Option<u32>,
    /// Colour of the category that files into this folder.
    color: Option<String>,
}

#[derive(serde::Serialize)]
struct Mailbox {
    account_id: String,
    account: String,
    /// The watched folder, shown as the inbox.
    mailbox: String,
    folders: Vec<FolderTile>,
    error: Option<String>,
}

/// The folders of all accounts, with roles and display names from `Data` (`folder-roles`).
#[tauri::command]
async fn list_mailboxes(state: State<'_, AppState>) -> Result<Vec<Mailbox>, String> {
    let accounts: Vec<_> = config::accounts_with_passwords_in(&state.config).await.map_err(err)?.into_iter().filter(|a| !a.server.is_empty() && !a.pass.is_empty() && !a.disabled).collect();
    let cats = categories(&*state.config.lock().await);
    let list = roles::current();
    let lang = crate::base::i18n::language();
    let commands = &state.commands;
    let (list, lang, cats) = (&list, &lang, &cats);
    Ok(futures_util::future::join_all(accounts.iter().map(|a| async move {
        let mut out = Mailbox { account_id: a.id.clone(), account: a.label.clone(), mailbox: a.mailbox.clone(), folders: vec![], error: None };
        match commands.list_folder_infos(a).await {
            Ok(raw) => {
                for folder in roles::classify(list, &raw, &a.mailbox, lang) {
                    let (mut count, mut unread) = (None, None);
                    match folder.role.as_deref() {
                        Some("inbox") => unread = commands.folder_count(a, &folder.path).await.ok().map(|(_, u)| u),
                        Some("drafts") => count = commands.folder_count(a, &folder.path).await.ok().map(|(n, _)| n),
                        _ => {}
                    }
                    let leaf = folder.path.rsplit(['/', '.']).next().unwrap_or("").to_lowercase();
                    let color = cats.iter().find(|c| c.folder.eq_ignore_ascii_case(&folder.path) || c.folder.to_lowercase() == leaf).map(|c| c.color.clone());
                    out.folders.push(FolderTile { folder, count, unread, color });
                }
            }
            Err(e) => out.error = Some(err(e)),
        }
        out
    }))
    .await)
}

/// A standard folder (drafts, sent, spam, trash, archive) of an account at a glance.
#[derive(serde::Serialize)]
struct FolderGlance {
    account_id: String,
    path: String,
    #[serde(flatten)]
    glance: Glance,
}

/// Days "recently" means on the cards of the mailboxes.
const GLANCE_DAYS: u32 = 7;

/// Counts and the newest mails of every account's standard folders, for the cards of the mailboxes.
/// A folder that cannot be read is left out; its card then shows its name only.
#[tauri::command]
async fn glance_folders(state: State<'_, AppState>) -> Result<Vec<FolderGlance>, String> {
    let accounts: Vec<_> = config::accounts_with_passwords_in(&state.config).await.map_err(err)?.into_iter().filter(|a| !a.server.is_empty() && !a.pass.is_empty()).collect();
    let (list, commands) = (&roles::current(), &state.commands);
    let all = futures_util::future::join_all(accounts.iter().map(|a| async move {
        let raw = commands.list_folder_infos(a).await.unwrap_or_default();
        let mut out = vec![];
        for f in roles::classify(list, &raw, &a.mailbox, "en").into_iter().filter(|f| f.selectable && f.role.as_deref().is_some_and(|r| r != "inbox")) {
            match commands.glance(a, &f.path, GLANCE_DAYS, 2).await {
                Ok(glance) => out.push(FolderGlance { account_id: a.id.clone(), path: f.path, glance }),
                Err(e) => tracing::warn!("[{}] folder '{}': {e:#}", a.label, f.path),
            }
        }
        out
    }))
    .await;
    Ok(all.into_iter().flatten().collect())
}

/// Creates a folder of the user's own, at the top or below `parent`; returns its path.
#[tauri::command]
async fn create_folder(state: State<'_, AppState>, account_id: String, parent: Option<String>, name: String) -> Result<String, String> {
    let account = account_by_id(&state, &account_id).await?;
    let name = name.trim().to_string();
    if name.is_empty() || name.contains(['/', '\\']) {
        return Err("Folder names must not be empty or contain slashes".into());
    }
    let made = match parent.filter(|p| !p.is_empty()) {
        Some(p) => state.commands.resolve_child(&account, &p, &name, true).await,
        None => state.commands.resolve_folder(&account, &name, true).await,
    };
    made.map_err(err)?.ok_or_else(|| "Folder could not be created".into())
}

/// A mail from another folder, found by its Message-ID (its uid belongs to
/// that folder, not to the watched inbox).
#[tauri::command]
async fn get_folder_mail(state: State<'_, AppState>, cache: State<'_, attachments::AttachmentCache>, account_id: String, folder: String, message_id: String) -> Result<MailContent, String> {
    let account = account_by_id(&state, &account_id).await?;
    state.commands.content_by_message_id(&account, vec![folder], &message_id).await.map(|c| cache.keep(c)).map_err(err)
}

/// Folder names of all accounts, for choosing an existing folder as target.
#[tauri::command]
async fn list_folders(state: State<'_, AppState>) -> Result<Vec<String>, String> {
    let accounts: Vec<_> = config::accounts_with_passwords_in(&state.config).await.map_err(err)?.into_iter().filter(|a| !a.server.is_empty() && !a.pass.is_empty()).collect();
    let commands = &state.commands;
    let lists = futures_util::future::join_all(accounts.iter().map(|a| commands.list_folders(a))).await;
    let mut all: Vec<String> = lists.into_iter().filter_map(Result::ok).flatten().filter(|f| !crate::base::shared::is_settings_folder(f)).collect();
    all.sort();
    all.dedup();
    Ok(all)
}

/// Moves a mail to the trash (by its window id).
#[tauri::command]
async fn trash_mail(state: State<'_, AppState>, id: String) -> Result<Archived, String> {
    let found = state.store.find(&id);
    let (message_id, kept) = (found.as_ref().and_then(|m| m.message_id.clone()), found.is_some_and(|m| m.flagged));
    let (account, at) = locate(&state, &id).await?;
    let folder = state.commands.delete(&account, at).await.map_err(err)?;
    state.store.remove(&account.id, at.uid);
    // Undone like an archived mail: found in the trash by its Message-ID.
    Ok(Archived { account_id: account.id, folder, message_id, kept })
}

#[tauri::command]
async fn set_window_form(app: AppHandle, form: String, side: String) -> Result<(), String> {
    if !["popup", "sidebar"].contains(&form.as_str()) || !["auto", "left", "right"].contains(&side.as_str()) {
        return Err(format!("unknown window form {form} / side {side}"));
    }
    let shared = app.state::<AppState>().config.clone();
    let (f, s) = (form.clone(), side.clone());
    async_runtime::spawn_blocking(move || config::set_window_form(&shared, &f, &s)).await.map_err(|e| e.to_string())?.map_err(err)?;
    windows::set_pref(&app, windows::Form::parse(Some(&form)), windows::Side::parse(Some(&side)));
    let _ = app.emit("settings-changed", ());
    Ok(())
}

#[tauri::command]
async fn set_mark_read_on_open(app: AppHandle, on: bool) -> Result<(), String> {
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_mark_read_on_open(&shared, on)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}

#[tauri::command]
async fn set_density(app: AppHandle, density: String) -> Result<(), String> {
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_density(&shared, &density)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}

#[tauri::command]
async fn set_actions(app: AppHandle, actions: Vec<String>) -> Result<(), String> {
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_actions(&shared, actions)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}

#[derive(serde::Serialize)]
struct TaskItem {
    status: &'static str,
    mail: MailSummary,
}

/// All tasks of all accounts with their state, newest first.
#[tauri::command]
async fn list_tasks(state: State<'_, AppState>) -> Result<Vec<TaskItem>, String> {
    let mut all = vec![];
    for account in config::accounts_with_passwords_in(&state.config).await.map_err(err)? {
        if account.server.is_empty() || account.pass.is_empty() {
            continue;
        }
        for (status, _, limit) in STATES {
            let folder = match state_folder(&state, &account, status, false).await {
                Ok(Some(f)) => f,
                Ok(None) => continue,
                Err(e) => {
                    tracing::warn!("[{}] task folder: {e}", account.label);
                    continue;
                }
            };
            match state.commands.folder_mails(&account, &folder, limit).await {
                Ok(mails) => all.extend(mails.into_iter().map(|mail| TaskItem { status, mail })),
                Err(e) => tracing::warn!("[{}] task folder {folder}: {e:#}", account.label),
            }
        }
    }
    all.sort_by_key(|t| std::cmp::Reverse(t.mail.date.unwrap_or(0)));
    Ok(all)
}

/// Moves a task between states. `from`/`to`: `open`, `progress`, `done`, plus
/// `to` = `archive` (out of the tasks) or `inbox` (no longer a task).
/// `from_folder` overrides the source folder (undo after archiving).
/// Returns the target folder, so the move can be undone.
#[tauri::command]
async fn move_task(app: AppHandle, state: State<'_, AppState>, account_id: String, message_id: String, from: String, to: String, from_folder: Option<String>) -> Result<String, String> {
    let account = account_by_id(&state, &account_id).await?;
    let source = match from_folder {
        Some(f) => f,
        None => state_folder(&state, &account, &from, false).await?.ok_or("Task folder not found")?,
    };
    let target = match to.as_str() {
        "archive" => None,
        "inbox" => Some(account.mailbox.clone()),
        status => Some(state_folder(&state, &account, status, true).await?.ok_or("Task folder not found")?),
    };
    // Where the window saw the mail first, then the other task folders and the inbox.
    let mut sources = vec![source];
    for (status, _, _) in STATES {
        if let Some(f) = state_folder(&state, &account, status, false).await?
            && !sources.contains(&f) {
                sources.push(f);
            }
    }
    if !sources.contains(&account.mailbox) {
        sources.push(account.mailbox.clone());
    }
    let moved = state.commands.move_found(&account, &sources, &message_id, target.as_deref(), false).await.map_err(err)?;
    if to == "inbox" {
        state.check_now.notify_waiters();
    }
    let _ = app.emit("tasks-changed", ());
    Ok(moved)
}

/// Days the inbox view shows by default.
const INBOX_DAYS: u32 = 7;
/// At most this many mails per account and load, whatever the period.
const INBOX_CAP: usize = 500;

#[derive(serde::Serialize)]
struct InboxPage {
    mails: Vec<MailSummary>,
    /// Older mails exist on at least one account.
    has_older: bool,
    /// Accounts that could not be read (`label: reason`); the others are listed all the same.
    errors: Vec<String>,
    /// For a folder role: the folder each account's mails come from.
    folders: std::collections::HashMap<String, String>,
}

/// The whole inbox (read and unread) of the last `days` days, newest first; or another `folder`
/// of an account, or the folder with a `role` (`sent`, …) of all accounts together.
#[tauri::command]
async fn list_inbox(state: State<'_, AppState>, days: u32, account_id: Option<String>, folder: Option<String>, role: Option<String>) -> Result<InboxPage, String> {
    let days = days.clamp(1, 3650);
    let started = Instant::now();
    let accounts: Vec<_> = config::accounts_with_passwords_in(&state.config).await
        .map_err(err)?
        .into_iter()
        .filter(|a| !a.server.is_empty() && !a.pass.is_empty() && account_id.as_ref().is_none_or(|id| *id == a.id))
        .collect();
    let folder = folder.filter(|f| !f.is_empty());
    let (folder, role) = (&folder, &role);
    // All accounts at once: the slowest one sets the waiting time, not the sum.
    let commands = &state.commands;
    let pages = futures_util::future::join_all(accounts.iter().map(|a| async move {
        let t = Instant::now();
        let by_role = match role {
            // An account without such a folder has nothing to show.
            Some(r) => match commands.find_roles(a, [r.as_str()]).await {
                Ok([Some(path)]) => Some(path),
                Ok([None]) => return Ok((vec![], false, None)),
                Err(e) => return Err(e),
            },
            None => None,
        };
        let path = by_role.as_deref().or(folder.as_deref()).unwrap_or(&a.mailbox);
        let page = commands.folder_mails_since(a, path, Some(days), INBOX_CAP).await;
        tracing::info!("[{}] inbox ({days} days) loaded in {} ms", a.label, t.elapsed().as_millis());
        page.map(|(mails, older)| (mails, older, by_role))
    }))
    .await;
    let (mut all, mut has_older, mut errors, mut folders) = (vec![], false, vec![], std::collections::HashMap::new());
    for (account, page) in accounts.iter().zip(pages) {
        let (mut mails, older, path) = match page {
            Ok(p) => p,
            Err(e) if accounts.len() == 1 => return Err(err(e)),
            Err(e) => {
                errors.push(format!("{}: {}", account.label, err(e)));
                continue;
            }
        };
        has_older |= older;
        if let Some(path) = path {
            folders.insert(account.id.clone(), path);
        }
        for m in &mut mails {
            if let Some(bulk) = m.from_addr.as_deref().and_then(|a| state.kinds.get(a)) {
                m.bulk = bulk;
            }
        }
        all.extend(mails);
    }
    all.sort_by_key(|m| std::cmp::Reverse(m.date.unwrap_or(0)));
    tracing::info!("inbox: {} mails in {} ms", all.len(), started.elapsed().as_millis());
    Ok(InboxPage { mails: all, has_older, errors, folders })
}

#[derive(serde::Serialize)]
struct Hits {
    mails: Vec<FoundMail>,
    /// The servers may hold more than is listed.
    more: bool,
    /// Accounts that could not be searched (`label: reason`).
    errors: Vec<String>,
}

/// Searches the folders of the accounts on their servers. A later search ends an earlier one.
#[tauri::command]
async fn search_mails(state: State<'_, AppState>, query: crate::mail::search::Query, account_ids: Vec<String>) -> Result<Hits, String> {
    static LATEST: AtomicU64 = AtomicU64::new(0);
    let mine = LATEST.fetch_add(1, Ordering::SeqCst) + 1;
    let mut hits = Hits { mails: vec![], more: false, errors: vec![] };
    if query.is_empty() {
        return Ok(hits);
    }
    let accounts: Vec<_> = config::accounts_with_passwords_in(&state.config).await.map_err(err)?.into_iter()
        .filter(|a| !a.server.is_empty() && !a.pass.is_empty() && !a.disabled && account_ids.contains(&a.id)).collect();
    let found = futures_util::future::join_all(accounts.iter().map(|a| state.commands.search(a, &query, || LATEST.load(Ordering::SeqCst) == mine))).await;
    for (account, result) in accounts.iter().zip(found) {
        match result {
            Ok((mails, more)) => {
                hits.mails.extend(mails);
                hits.more |= more;
            }
            Err(e) => hits.errors.push(format!("{}: {}", account.label, err(e))),
        }
    }
    for f in &mut hits.mails {
        if let Some(bulk) = f.mail.from_addr.as_deref().and_then(|a| state.kinds.get(a)) {
            f.mail.bulk = bulk;
        }
    }
    hits.mails.sort_by_key(|f| std::cmp::Reverse(f.mail.date.unwrap_or(0)));
    Ok(hits)
}

#[tauri::command]
async fn set_inbox_days(app: AppHandle, days: u32) -> Result<(), String> {
    let days = days.clamp(1, 365);
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_inbox_days(&shared, days)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}

/// Text of a task mail (it lives in one of the task folders).
#[tauri::command]
async fn get_task_mail(state: State<'_, AppState>, cache: State<'_, attachments::AttachmentCache>, account_id: String, message_id: String) -> Result<MailContent, String> {
    let account = account_by_id(&state, &account_id).await?;
    let mut folders = vec![];
    for (status, _, _) in STATES {
        if let Some(f) = state_folder(&state, &account, status, false).await? {
            folders.push(f);
        }
    }
    folders.push(account.mailbox.clone());
    state.commands.content_by_message_id(&account, folders, &message_id).await.map(|c| cache.keep(c)).map_err(err)
}

/// Deletes the mail a code/link came from (code popup).
#[tauri::command]
async fn delete_mail(state: State<'_, AppState>, id: String) -> Result<(), String> {
    let (account, at) = locate(&state, &id).await?;
    state.commands.delete(&account, at).await.map_err(err)?;
    state.store.remove(&account.id, at.uid);
    Ok(())
}

/// Version, accounts with connection status and the local API, for the status panel.
#[tauri::command]
fn get_app_status(app: AppHandle, state: State<AppState>, statuses: State<status::StatusStore>, api: State<api::ApiServer>) -> serde_json::Value {
    let all = statuses.all();
    let unread = state.store.account_infos();
    // One lock for everything read here: never fall back to defaults while a save holds it.
    let cfg = state.config.blocking_lock();
    let accounts: Vec<_> = cfg
        .accounts
        .iter()
        .map(|a| {
            // An account switched off has no watcher; what is stored is from before.
            let st = all.iter().find(|s| s.account_id == a.id && !a.disabled);
            serde_json::json!({
                "id": a.id,
                "label": a.label,
                "server": format!("{}:{}", a.server, a.port),
                "mailbox": a.mailbox,
                "state": if a.disabled { "off" } else { st.map_or("connecting", |s| s.state) },
                "message": st.map(|s| s.message.clone()).unwrap_or_default(),
                "timestamp": st.map(|s| s.timestamp),
                "unread": unread.iter().find(|u| u.account_id == a.id).map(|u| u.unread_total),
            })
        })
        .collect();
    serde_json::json!({
        "version": app.package_info().version.to_string(),
        "accounts": accounts,
        "api": api.status(),
        "shortcut": app.state::<shortcut::ShortcutStatus>().get(),
        "notifications": state.notifications.load(std::sync::atomic::Ordering::Relaxed),
        "notify_aside": state.notify_aside.load(std::sync::atomic::Ordering::Relaxed),
        "inbox_days": cfg.inbox_days.unwrap_or(INBOX_DAYS),
        "actions": cfg.actions.clone().map(config::clean_actions).unwrap_or_else(|| config::DEFAULT_ACTIONS.map(String::from).to_vec()),
        "all_actions": config::ALL_ACTIONS,
        "categories": categories(&cfg),
        "send_wait": cfg.send_wait.unwrap_or(config::SEND_WAIT),
        "mark_read_on_open": cfg.mark_read_on_open.unwrap_or(true),
        "density": cfg.density,
        "window_form": cfg.window_form.clone().unwrap_or_else(|| "popup".into()),
        "sidebar_side": cfg.sidebar_side.clone().unwrap_or_else(|| "auto".into()),
    })
}

#[tauri::command]
fn check_now(state: State<AppState>) {
    state.check_now.notify_waiters();
}

pub(crate) fn check_now_sync(app: &AppHandle) {
    app.state::<AppState>().check_now.notify_waiters();
}

/// Async: building a window in a synchronous command can block the main thread.
#[tauri::command]
async fn open_window(app: AppHandle, label: String, page: Option<String>) {
    windows::show(&app, &label);
    // The settings window jumps to a page, e.g. `accounts` or `account:<id>` / `account:new` for the account form.
    if let Some(page) = page {
        let _ = app.emit_to(label.as_str(), "settings-go", page);
    }
}

/// Strings of the current language for the window, plus the available languages.
#[tauri::command]
fn get_i18n() -> serde_json::Value {
    use crate::base::i18n;
    serde_json::json!({
        "language": i18n::language(),
        "languages": i18n::languages().into_iter().map(|(code, name)| serde_json::json!({ "code": code, "name": name })).collect::<Vec<_>>(),
        "strings": i18n::table(),
    })
}

/// Switches the UI language at once (window, tray, notifications).
#[tauri::command]
async fn set_language(app: AppHandle, code: String) -> Result<(), String> {
    crate::base::i18n::set_language(&code);
    let state = app.state::<AppState>();
    state.store.touch(); // re-renders tray menu and tooltip
    let shared = state.config.clone();
    let lang = crate::base::i18n::language();
    async_runtime::spawn_blocking(move || config::set_language(&shared, &lang)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}

/// Colour theme and style of the windows as stored (`null` until chosen).
#[tauri::command]
async fn get_appearance(app: AppHandle) -> serde_json::Value {
    let shared = app.state::<AppState>().config.clone();
    let cfg = shared.lock().await;
    cfg.appearance.clone().unwrap_or(serde_json::Value::Null)
}

/// Stores colour theme and style as the settings window hands them over (the kit checks them there);
/// every window puts them on at once.
#[tauri::command]
async fn set_appearance(app: AppHandle, appearance: serde_json::Value) -> Result<(), String> {
    if !appearance.is_object() {
        return Err("appearance must be an object".into());
    }
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_appearance(&shared, appearance)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}

/// Sets the global shortcut; it takes effect at once. Returns the new status.
#[tauri::command]
async fn set_shortcut(app: AppHandle, keys: String) -> Result<shortcut::Status, String> {
    let status = shortcut::change(&app, &keys)?;
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_shortcut(&shared, &keys)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(status)
}

/// The window tells how many mails "In view" shows per account; the tray counts the same.
#[tauri::command]
fn report_blick(app: AppHandle, counts: std::collections::HashMap<String, usize>, aside: Option<usize>) {
    app.state::<AppState>().store.report_blick(counts, aside.unwrap_or(0));
}

/// Marks a sender as person (`bulk = false`), bulk mail (`true`) or back to automatic (`None`).
#[tauri::command]
async fn set_sender_kind(app: AppHandle, addr: String, bulk: Option<bool>) -> Result<(), String> {
    let state = app.state::<AppState>();
    state.kinds.set(&addr, bulk);
    if let Some(b) = bulk {
        state.store.reclassify(&addr, b);
    } else {
        state.check_now.notify_waiters();
    }
    let shared = state.config.clone();
    let done = async_runtime::spawn_blocking(move || config::set_sender_kind(&shared, &addr, bulk)).await.map_err(|e| e.to_string())?.map_err(err);
    shared_sync::poke(&app);
    done
}

/// Leaves a newsletter, on the user's click, by one of the ways its mail offers.
#[tauri::command]
async fn unsubscribe(state: State<'_, AppState>, account_id: String, offer: crate::mail::unsubscribe::Offer) -> Result<crate::mail::unsubscribe::Outcome, String> {
    let account = account_by_id(&state, &account_id).await?;
    crate::mail::unsubscribe::leave(&account, &offer).await.map_err(err)
}

/// Where an archived mail went – enough to bring it back.
#[derive(serde::Serialize, serde::Deserialize)]
struct Archived {
    account_id: String,
    folder: String,
    message_id: Option<String>,
    /// The mail was kept (starred): undo gives the star back.
    #[serde(default)]
    kept: bool,
}

/// Archives several mails (e.g. all bulk mail). Returns what can be undone.
#[tauri::command]
async fn archive_mails(state: State<'_, AppState>, ids: Vec<String>) -> Result<Vec<Archived>, String> {
    let mut done = vec![];
    let mut first_error = None;
    for id in ids {
        let found = state.store.find(&id);
        let (message_id, kept) = (found.as_ref().and_then(|m| m.message_id.clone()), found.is_some_and(|m| m.flagged));
        // One that cannot be moved must not hide the ones that were: they can still be taken back.
        let (account, at) = match locate(&state, &id).await {
            Ok(found) => found,
            Err(e) => {
                first_error = first_error.or(Some(e));
                continue;
            }
        };
        match state.commands.archive(&account, at).await {
            Ok(folder) => {
                state.store.remove(&account.id, at.uid);
                done.push(Archived { account_id: account.id, folder, message_id, kept });
            }
            Err(e) => first_error = first_error.or(Some(err(e))),
        }
    }
    match (done.is_empty(), first_error) {
        (true, Some(e)) => Err(e),
        _ => Ok(done),
    }
}

/// Brings archived mails back as unread.
#[tauri::command]
async fn unarchive_mails(state: State<'_, AppState>, items: Vec<Archived>) -> Result<usize, String> {
    let accounts = config::accounts_with_passwords_in(&state.config).await.map_err(err)?;
    let mut groups: std::collections::BTreeMap<(String, String, bool), Vec<String>> = Default::default();
    for item in items {
        if let Some(mid) = item.message_id {
            groups.entry((item.account_id, item.folder, item.kept)).or_default().push(mid);
        }
    }
    let mut moved = 0;
    for ((account_id, folder, kept), ids) in groups {
        let Some(account) = accounts.iter().find(|a| a.id == account_id) else { continue };
        moved += state.commands.unarchive(account, &folder, &ids, kept).await.map_err(err)?;
    }
    state.check_now.notify_waiters();
    Ok(moved)
}

#[tauri::command]
fn get_autostart() -> bool {
    autostart::enabled()
}

#[tauri::command]
async fn set_autostart(enabled: bool) -> Result<(), String> {
    async_runtime::spawn_blocking(move || autostart::set(enabled)).await.map_err(|e| e.to_string())?.map_err(|e| e.to_string())
}

#[tauri::command]
async fn set_notifications(app: AppHandle, enabled: bool) -> Result<(), String> {
    let state = app.state::<AppState>();
    state.notifications.store(enabled, std::sync::atomic::Ordering::Relaxed);
    let shared = state.config.clone();
    async_runtime::spawn_blocking(move || config::set_notifications(&shared, enabled)).await.map_err(|e| e.to_string())?.map_err(err)
}

#[tauri::command]
async fn set_notify_aside(app: AppHandle, enabled: bool) -> Result<(), String> {
    let state = app.state::<AppState>();
    state.notify_aside.store(enabled, std::sync::atomic::Ordering::Relaxed);
    let shared = state.config.clone();
    async_runtime::spawn_blocking(move || config::set_notify_aside(&shared, enabled)).await.map_err(|e| e.to_string())?.map_err(err)
}

#[tauri::command]
fn hide_main(app: AppHandle) {
    if let Some(w) = app.get_webview_window(windows::MAIN) {
        let _ = w.hide();
    }
}

// ---------------------------------------------------------------- Accounts

#[tauri::command]
fn get_accounts(state: State<AppState>) -> Vec<AccountConfig> {
    config::get_accounts(&state.config)
}

#[tauri::command]
fn add_account(app: AppHandle, state: State<AppState>, account: AccountConfig) -> Result<Vec<AccountConfig>, String> {
    let accounts = config::add_account(&state.config, account).map_err(err)?;
    contacts::publish(&app);
    Ok(accounts)
}

#[tauri::command]
fn update_account(app: AppHandle, state: State<AppState>, account: AccountConfig) -> Result<Vec<AccountConfig>, String> {
    let accounts = config::update_account(&state.config, account).map_err(err)?;
    contacts::publish(&app);
    shared_sync::poke(&app);
    Ok(accounts)
}

/// Removes an account; if it holds the shared settings, they move to the next account first (A61).
#[tauri::command]
async fn remove_account(app: AppHandle, id: String) -> Result<Vec<AccountConfig>, String> {
    shared_sync::before_remove(&app, &id).await;
    let state = app.state::<AppState>();
    let (shared, gone) = (state.config.clone(), id.clone());
    let accounts = async_runtime::spawn_blocking(move || config::remove_account(&shared, &gone)).await.map_err(|e| e.to_string())?.map_err(err)?;
    contacts::publish(&app);
    state.publish_rules(config::get_rules(&state.config));
    Ok(accounts)
}

#[tauri::command]
fn rename_tag(state: State<AppState>, account_id: String, tag: String) -> Result<Vec<AccountConfig>, String> {
    let accounts = config::rename_tag(&state.config, &account_id, &tag).map_err(err)?;
    state.publish_rules(config::get_rules(&state.config));
    Ok(accounts)
}

#[tauri::command]
async fn test_connection(account: AccountConfig) -> Result<String, String> {
    let account = config::off_thread(move || config::with_stored_password(account)).await.map_err(err)?;
    let mut msg = imap::test_connection(&account).await.map_err(err)?;
    if account.smtp.is_set() {
        msg = format!("{msg} · {}", crate::mail::smtp::test_connection(&account).await.map_err(err)?);
    }
    Ok(msg)
}

/// The service behind an address, for filling in the account form. Searched locally.
#[tauri::command]
fn find_provider(address: String) -> Option<crate::mail::providers::Provider> {
    crate::mail::providers::current().find(&address).cloned()
}

/// All services of the list, for the choice at the start of "Add account".
#[tauri::command]
fn list_providers() -> Vec<crate::mail::providers::Provider> {
    crate::mail::providers::current().offered().cloned().collect()
}

/// What may stand in the empty inbox on a day (`YYYY-MM-DD`, the local date of the window).
#[tauri::command]
fn empty_moments(day: String) -> Result<Vec<crate::mail::moments::Shown>, String> {
    crate::mail::moments::current().on(&day, &crate::base::i18n::language()).map_err(|e| e.to_string())
}

#[tauri::command]
async fn restart_imap(app: AppHandle) -> Result<(), String> {
    let accounts = config::accounts_with_passwords_in(&app.state::<AppState>().config).await.map_err(err)?;
    spawn_watchers(&app, accounts).await;
    Ok(())
}

#[tauri::command]
fn get_status(store: State<status::StatusStore>) -> Vec<status::ConnStatus> {
    store.all()
}

#[tauri::command]
fn get_log(buffer: State<log::LogBuffer>) -> Vec<log::LogEntry> {
    buffer.all()
}

#[tauri::command]
fn clear_log(buffer: State<log::LogBuffer>) {
    buffer.clear();
}

// ---------------------------------------------------------------- OTP rules (settings)

#[tauri::command]
fn get_rules(state: State<AppState>) -> Vec<rules::DetectionRule> {
    config::get_rules(&state.config)
}

#[tauri::command]
fn save_rule(state: State<AppState>, rule: rules::DetectionRule) -> Result<Vec<rules::DetectionRule>, String> {
    config::save_rule(&state.config, rule).map(|r| state.publish_rules(r)).map_err(err)
}

#[tauri::command]
fn delete_rule(state: State<AppState>, id: String) -> Result<Vec<rules::DetectionRule>, String> {
    config::delete_rule(&state.config, &id).map(|r| state.publish_rules(r)).map_err(err)
}

/// Every rule of the account `from` checks the account `to` too (by their tags).
#[tauri::command]
fn assign_rules(state: State<AppState>, from: String, to: String) -> Result<Vec<rules::DetectionRule>, String> {
    config::assign_rules(&state.config, &from, &to).map(|r| state.publish_rules(r)).map_err(err)
}

/// No rule checks the account with this tag any longer.
#[tauri::command]
fn unassign_rules(state: State<AppState>, tag: String) -> Result<Vec<rules::DetectionRule>, String> {
    config::unassign_rules(&state.config, &tag).map(|r| state.publish_rules(r)).map_err(err)
}

#[tauri::command]
fn move_rule(state: State<AppState>, id: String, delta: i32) -> Result<Vec<rules::DetectionRule>, String> {
    config::move_rule(&state.config, &id, delta).map(|r| state.publish_rules(r)).map_err(err)
}

#[tauri::command]
fn export_rules(rules: Vec<rules::DetectionRule>) -> Result<String, String> {
    rule_store::export(&rules).map_err(err)
}

#[tauri::command]
fn preview_import(state: State<AppState>, json: String) -> Result<Vec<rule_store::ImportItem>, String> {
    config::preview_import(&state.config, &json).map_err(err)
}

#[tauri::command]
fn apply_import(state: State<AppState>, json: String, labels: Vec<String>, tags: Vec<String>) -> Result<Vec<rules::DetectionRule>, String> {
    config::apply_import(&state.config, &json, &labels, &tags).map(|r| state.publish_rules(r)).map_err(err)
}

#[tauri::command]
fn test_rule(rule: rules::DetectionRule, from: String, subject: String, body: String) -> Result<rules::MatchTrace, String> {
    rules::test_rule(&rule, &from, &subject, &body).map_err(err)
}

/// The mail text as detection sees it: decoded from the raw mail kept under
/// `key`, else the text of the reader (if the mail already left the cache).
fn detection_body(cache: &attachments::AttachmentCache, key: &str, text: String) -> rules::MailBody {
    cache.body(key).unwrap_or(rules::MailBody { text, html: String::new() })
}

/// A code rule suggested from an open mail; `code` is the candidate the user chose.
/// The rule is checked by the account the mail came from and gets a name no other rule uses.
#[tauri::command]
#[allow(clippy::too_many_arguments)]
fn suggest_code_rule(
    state: State<AppState>,
    cache: State<attachments::AttachmentCache>,
    account_id: String,
    key: String,
    from: String,
    from_name: String,
    subject: String,
    text: String,
    code: Option<String>,
) -> Option<suggest::RuleSuggestion> {
    let body = detection_body(&cache, &key, text);
    let mut s = suggest::suggest_rule(&from, &from_name, &subject, &body.text, code.as_deref())?;
    let cfg = state.config.blocking_lock();
    let tag = cfg.accounts.iter().find(|a| a.id == account_id).map(|a| a.tag.clone());
    s.rule.tags = tag.into_iter().filter(|t| !t.is_empty()).collect();
    s.rule.label = rule_store::unique_label(&cfg.rules, &s.rule.label);
    Some(s)
}

/// Checks an unsaved rule against an open mail as detection would, and names
/// the account's rule that would find something first.
#[tauri::command]
#[allow(clippy::too_many_arguments)]
fn test_rule_on_mail(
    state: State<AppState>,
    cache: State<attachments::AttachmentCache>,
    rule: rules::DetectionRule,
    account_id: String,
    key: String,
    from: String,
    subject: String,
    text: String,
) -> Result<suggest::MailCheck, String> {
    let body = detection_body(&cache, &key, text);
    let existing = {
        let cfg = state.config.blocking_lock();
        let tag = cfg.accounts.iter().find(|a| a.id == account_id).map(|a| a.tag.clone()).unwrap_or_default();
        rule_store::rules_for(&cfg.rules, &tag)
    };
    suggest::check_on_mail(&rule, &existing, &from, &subject, &body).map_err(err)
}

#[tauri::command]
async fn get_catalog() -> Result<catalog::LoadedCatalog, String> {
    catalog::load().await.map_err(err)
}

#[derive(serde::Serialize)]
struct ApiSettings {
    config: config::ApiConfig,
    token: String,
    status: api::ApiStatus,
}

#[tauri::command]
fn get_api_settings(state: State<AppState>, server: State<api::ApiServer>) -> Result<ApiSettings, String> {
    Ok(ApiSettings { config: config::get_api_config(&state.config), token: config::api_token().map_err(err)?, status: server.status() })
}

#[tauri::command]
async fn set_api_settings(app: AppHandle, api: config::ApiConfig) -> Result<(), String> {
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_api_config(&shared, api)).await.map_err(|e| e.to_string())?.map_err(err)?;
    api::restart(app).await;
    Ok(())
}

#[tauri::command]
fn regenerate_api_token(server: State<api::ApiServer>) -> Result<String, String> {
    let token = config::regenerate_api_token().map_err(err)?;
    server.set_token(token.clone());
    Ok(token)
}

// ---------------------------------------------------------------- Files & misc

/// Asks for a target file and writes `content`. Returns the path, `None` if cancelled.
#[tauri::command]
async fn save_json_file(app: AppHandle, file_name: String, content: String) -> Result<Option<String>, String> {
    let picked = async_runtime::spawn_blocking(move || app.dialog().file().add_filter("JSON", &["json"]).set_file_name(file_name).blocking_save_file())
        .await
        .map_err(|e| e.to_string())?;
    let Some(path) = picked else { return Ok(None) };
    let path = path.into_path().map_err(|e| e.to_string())?;
    std::fs::write(&path, content).map_err(|e| format!("{}: {e}", path.display()))?;
    Ok(Some(path.display().to_string()))
}

/// Asks for a JSON file and returns its content, `None` if cancelled.
#[tauri::command]
async fn open_json_file(app: AppHandle) -> Result<Option<String>, String> {
    let picked = async_runtime::spawn_blocking(move || app.dialog().file().add_filter("JSON", &["json"]).blocking_pick_file())
        .await
        .map_err(|e| e.to_string())?;
    let Some(path) = picked else { return Ok(None) };
    let path = path.into_path().map_err(|e| e.to_string())?;
    std::fs::read_to_string(&path).map(Some).map_err(|e| format!("{}: {e}", path.display()))
}

#[tauri::command]
async fn show_about(app: AppHandle) {
    windows::show(&app, "about");
}

/// Settings and About are built hidden and call this once their first picture is complete.
#[tauri::command]
fn window_ready(window: tauri::WebviewWindow) {
    windows::reveal(&window);
}

/// Closes the calling window (Esc in About and Settings); it is built again when next opened.
#[tauri::command]
fn hide_window(window: tauri::WebviewWindow) {
    let _ = window.close();
}

struct LogPathsState(Option<bespex_desktop::logging::LogPaths>);
struct TrayAvailable(std::sync::atomic::AtomicBool);

#[tauri::command]
fn get_app_info(app: AppHandle, tray_avail: State<'_, TrayAvailable>) -> serde_json::Value {
    serde_json::json!({
        "name": "Maillet",
        "tagline": crate::base::i18n::t("status.tagline", &[]),
        "version": app.package_info().version.to_string(),
        "package": bespex_desktop::diagnostics::PackageKind::detect().label(),
        "tray_available": tray_avail.0.load(std::sync::atomic::Ordering::Relaxed),
    })
}

#[tauri::command]
async fn copy_diagnostics(
    app: AppHandle,
    state: State<'_, AppState>,
    statuses: State<'_, status::StatusStore>,
    log_paths: State<'_, LogPathsState>,
    tray_avail: State<'_, TrayAvailable>,
) -> Result<String, String> {
    use tauri_plugin_clipboard_manager::ClipboardExt;
    let total = state.config.lock().await.accounts.iter().filter(|a| !a.disabled && !a.is_retired()).count();
    let status_list = statuses.all();
    let errors = status_list.iter().filter(|s| s.state == "error").count();
    let extras = vec![("Accounts".into(), format!("{total} active ({errors} with error)"))];
    let config_dir = config::config_dir().ok();
    let report = bespex_desktop::diagnostics::format_report(
        &bespex_desktop::diagnostics::ReportInput {
            app_name: "Maillet".into(),
            version: app.package_info().version.to_string(),
            data_dir: config_dir,
            log_file: log_paths.0.as_ref().map(|p| p.log_file.clone()),
            crash_file: log_paths.0.as_ref().map(|p| p.crash_file.clone()),
            tray_host: Some(tray_avail.0.load(std::sync::atomic::Ordering::Relaxed)),
            extras,
        },
        None,
    );
    app.clipboard().write_text(report.clone()).map_err(|e| e.to_string())?;
    Ok(report)
}

#[tauri::command]
fn open_issue_tracker() -> Result<(), String> {
    crate::base::open::xdg_open("https://github.com/bespex/Maillet/issues/new?template=bug_report.yml")
        .map_err(|e| e.to_string())
}

// ---------------------------------------------------------------- Watchers

const RETRY_MIN: Duration = Duration::from_secs(5);
const RETRY_MAX: Duration = Duration::from_secs(5 * 60);
/// A connection that lived this long counts as healthy; the backoff restarts.
const HEALTHY_AFTER: Duration = Duration::from_secs(60);

/// (Re)starts one watcher per account.
async fn spawn_watchers(app: &AppHandle, accounts: Vec<AccountConfig>) {
    let state = app.state::<AppState>();
    let mut tasks = state.tasks.lock().await;
    while let Some(task) = tasks.pop() {
        let _ = task.stop_tx.send(());
    }
    state.store.clear();
    let Some(pipeline) = state.pipeline.get().cloned() else { return };

    for account in accounts {
        if account.is_retired() {
            status::set(app, &account.id, "error", crate::base::i18n::t("acc.retired", &[]));
            continue;
        }
        if account.server.is_empty() || account.user.is_empty() {
            status::set(app, &account.id, "error", crate::base::i18n::t("acc.missing_server", &[]));
            continue;
        }
        if account.pass.is_empty() {
            status::set(app, &account.id, "error", crate::base::i18n::t("acc.no_password", &[]));
            continue;
        }
        let label = account.label.clone();
        let (commands, warm_account) = (state.commands.clone(), account.clone());
        let watch = Watch {
            app: app.clone(),
            account,
            check: state.check_now.clone(),
            last_uid: Arc::new(std::sync::atomic::AtomicU32::new(0)),
            store: state.store.clone(),
            hook: pipeline.clone() as Arc<dyn MailHook>,
            kinds: state.kinds.clone(),
        };
        let (stop_tx, stop_rx) = tokio::sync::oneshot::channel::<()>();
        async_runtime::spawn(async move {
            tokio::select! {
                _ = run_with_reconnect(watch) => {}
                _ = keep_warm(commands, warm_account) => {}
                _ = stop_rx => tracing::info!("[{label}] watcher stopped"),
            }
        });
        tasks.push(WatchTask { stop_tx });
    }
}

/// A keyring locked at start (e.g. after the secret service restarted) is not
/// asked for its password – that would pop up a dialog out of nowhere. The
/// watchers and the API start once the login or the screen unlock opens it.
async fn wait_for_keyring(app: AppHandle) {
    let locked = || config::off_thread(|| Ok(config::keyring_locked()));
    if !locked().await.unwrap_or(false) {
        return;
    }
    let accounts = app.state::<AppState>().config.lock().await.accounts.clone();
    for account in accounts.iter().filter(|a| !a.disabled) {
        status::set(&app, &account.id, "connecting", crate::base::i18n::t("acc.keyring_wait", &[]));
    }
    tracing::info!("Keyring is locked – waiting for it to be unlocked");
    while locked().await.unwrap_or(false) {
        tokio::time::sleep(Duration::from_secs(10)).await;
    }
    tracing::info!("Keyring unlocked – starting the watchers");
    if let Ok(accounts) = config::accounts_with_passwords_in(&app.state::<AppState>().config).await {
        spawn_watchers(&app, accounts).await;
    }
    api::restart(app).await;
}

/// Runs the watcher forever, reconnecting with exponential backoff.
/// A manual check skips the remaining wait. Notifies only on the first
/// failure of a streak to avoid notification spam.
/// Keeps the command connection open (login right after start, then a NOOP
/// before the server or the idle limit drops it), so the window answers at once.
async fn keep_warm(commands: Arc<Commands>, account: config::AccountConfig) {
    tokio::time::sleep(Duration::from_secs(3)).await;
    loop {
        if let Err(e) = commands.keep_warm(&account).await {
            tracing::debug!("[{}] keep-warm failed: {e:#}", account.label);
        }
        tokio::time::sleep(Duration::from_secs(150)).await;
    }
}

async fn run_with_reconnect(watch: Watch) {
    let (app, label, id) = (watch.app.clone(), watch.account.label.clone(), watch.account.id.clone());
    let mut delay = RETRY_MIN;
    let mut failures = 0u32;
    loop {
        let started = Instant::now();
        let Err(e) = imap::run_watcher(&watch).await else { continue };
        if started.elapsed() > HEALTHY_AFTER {
            delay = RETRY_MIN;
            failures = 0;
        }
        failures += 1;
        tracing::error!("[{label}] connection failed (attempt {failures}): {e:#}");
        log::event(&app, &id, &label, "error", format!("{e:#} – retry {failures} in {}s", delay.as_secs()));
        if failures == 1 {
            crate::base::notify::show(format!("Maillet – {label}"), crate::base::i18n::t("notify.failed", &[("e", &format!("{e:#}"))]));
        }
        status::set(&app, &id, "error", crate::base::i18n::t("acc.retrying", &[("e", &format!("{e:#}")), ("s", &delay.as_secs().to_string())]));
        tokio::select! {
            _ = tokio::time::sleep(delay) => {}
            _ = watch.check.notified() => log::event(&app, &id, &label, "info", "Manual check – reconnecting now"),
        }
        delay = (delay * 2).min(RETRY_MAX);
    }
}

/// Tooltip: total and per account, plus connection problems.
fn tray_tooltip(app: &AppHandle) -> String {
    let snap = app.state::<AppState>().store.snapshot();
    let counts = app.state::<AppState>().store.blick_counts();
    let total: usize = counts.values().sum();
    let errors = app.state::<status::StatusStore>().all().into_iter().filter(|s| s.state == "error").count();
    use crate::base::i18n::t;
    let aside = app.state::<AppState>().store.aside_total();
    let mut text = match total {
        0 if aside > 0 => t("tip.aside", &[("n", &aside.to_string())]),
        0 => t("tip.none", &[]),
        1 => t("tip.one", &[]),
        n => t("tip.n", &[("n", &n.to_string())]),
    };
    if snap.accounts.len() > 1 && total > 0 {
        let parts: Vec<String> = snap.accounts.iter().filter_map(|a| counts.get(&a.account_id).filter(|&&n| n > 0).map(|n| format!("{} {n}", a.account))).collect();
        text += &format!(" ({})", parts.join(", "));
    }
    if errors > 0 {
        text += &t("tip.problems", &[("n", &errors.to_string())]);
    }
    text
}

/// Keeps tray and window in step with the mail store.
fn spawn_store_listener(app: AppHandle, tray: Option<tray::TrayHandle>) {
    let mut rx = app.state::<AppState>().store.subscribe();
    async_runtime::spawn(async move {
        loop {
            if rx.changed().await.is_err() {
                return;
            }
            let state = app.state::<AppState>();
            let count = state.store.blick_total();
            if let Some(tray) = &tray {
                tray::update(tray, count, state.store.aside_total(), tray_tooltip(&app)).await;
            }
            let _ = app.emit("mails-changed", count);
        }
    });
}

// ---------------------------------------------------------------- Start

pub fn run() {
    let argument = std::env::args().nth(1);
    match argument.as_deref() {
        Some("mcp") => {
            if let Err(e) = ai::serve() {
                eprintln!("maillet: {e}");
                std::process::exit(1);
            }
            return;
        }
        Some("--version") => return println!("maillet {}", env!("CARGO_PKG_VERSION")),
        _ => {}
    }
    // The address of a mail (e.g. from Tasqlet) or a `mailto:` link.
    let wanted = argument.as_deref().and_then(links::message_id);
    let mailto = argument.as_deref().and_then(compose::parse_mailto);
    let lock = match instance::claim(wanted.as_deref(), mailto.as_ref()) {
        instance::Start::First(lock) => lock,
        instance::Start::Running => return,
    };
    // Identifier until 0.6 was net.speckels.maillet (only the webview's data depends on it).
    #[cfg(target_os = "linux")]
    crate::base::migrate::from_old_identifiers("net.spex.maillet", &["net.speckels.maillet"]);
    // `RUST_LOG=maillet=debug` shows IDLE wake-ups; logs also rotate to `$XDG_STATE_HOME/maillet/maillet.log`.
    let log_paths = bespex_desktop::logging::init("maillet", "info", None);

    let accounts = config::load_accounts_with_passwords().unwrap_or_default();
    let config = config::load_config().unwrap_or_default();
    crate::base::i18n::set_language(config.language.as_deref().unwrap_or(crate::base::i18n::DEFAULT));
    let (rules, _) = watch::channel(config.rules.clone());
    let notifications = Arc::new(std::sync::atomic::AtomicBool::new(config.notifications.unwrap_or(true)));
    let notify_aside = Arc::new(std::sync::atomic::AtomicBool::new(config.notify_aside.unwrap_or(false)));
    let kinds = Arc::new(crate::mail::classify::SenderKinds::new(config::sender_kinds(&config)));
    let address_book = contacts::Contacts::load(&config);
    kinds.set_contacts(address_book.addresses());
    let wake = Arc::new(Notify::new());
    let state = AppState {
        config: Arc::new(Mutex::new(config)),
        tasks: Mutex::new(Vec::new()),
        check_now: wake.clone(),
        rules,
        store: Arc::new(MailStore::default()),
        commands: Arc::new(Commands::telling(wake)),
        pipeline: OnceLock::new(),
        notifications,
        notify_aside,
        kinds,
        outbox: Arc::new(crate::mail::send::Outbox::kept_in(dirs::data_dir().map(|d| d.join("maillet").join("sending.json")))),
    };

    tauri::Builder::default()
        .plugin(tauri_plugin_notification::init())
        .plugin(tauri_plugin_clipboard_manager::init())
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_updater::Builder::new().build())
        .plugin(shortcut::plugin())
        .manage(state)
        .manage(shortcut::ShortcutStatus::default())
        .manage(status::StatusStore::default())
        .manage(log::LogBuffer::default())
        .manage(popup::LastCode::default())
        .manage(api::ApiServer::default())
        .manage(windows::MainWindowState::default())
        .manage(attachments::AttachmentCache::default())
        .manage(compose::ComposeFiles::default())
        .manage(compose::OutboxState::new(dirs::data_dir().map(|d| d.join("maillet").join("outbox"))))
        .manage(compose::Waiting::new(mailto))
        .manage(links::Wanted::new(wanted))
        .manage(instance::Lock::default())
        .manage(shared_sync::SharedSync::default())
        .manage(address_book)
        .manage(spex::Running::default())
        .manage(LogPathsState(log_paths))
        .manage(TrayAvailable(std::sync::atomic::AtomicBool::new(true)))
        .invoke_handler(tauri::generate_handler![
            list_mails, get_app_status, get_mail, set_seen, archive_mail, delete_mail, check_now, open_window, hide_main, set_notifications, get_autostart, set_autostart, set_notify_aside, trash_folder_mail, move_folder_mail, report_blick, set_sender_kind, unsubscribe, search_mails, archive_mails, unarchive_mails, set_shortcut, get_i18n, set_language, get_appearance, set_appearance, set_kept, list_mailboxes, glance_folders, create_folder, list_tasks, list_inbox, set_inbox_days, move_task, file_mail, unfile_mail, set_categories, list_folders, get_folder_mail, set_mark_read_on_open, set_density, set_window_form, trash_mail, set_actions, get_task_mail,
            get_accounts, add_account, update_account, remove_account, rename_tag, test_connection, find_provider, list_providers, empty_moments, restart_imap,
            tidy::old_scan, tidy::old_archive, tidy::old_restore, tidy::old_choose, tidy::tidy_old_inbox, compose::send_mail, compose::take_given, compose::open_mailto, compose::cancel_send, compose::start_answer, compose::save_draft, compose::read_draft, compose::discard_draft, compose::add_attachments, compose::pick_attachments, compose::forward_attachments, compose::forget_attachments, compose::known_addresses, compose::list_outgoing, compose::set_expected, compose::set_send_wait, compose::list_outbox, compose::retry_outbox, compose::delete_outbox, compose::edit_outbox, shared_sync::set_settings_account, shared_sync::get_shared_status, shared_sync::get_focus, shared_sync::set_focus,
            contacts::contacts_status, contacts::contacts_providers, contacts::contacts_people, contacts::contacts_connect, contacts::contacts_password, contacts::contacts_take, contacts::contacts_remove, contacts::contacts_read,
            links::has_tasqlet, links::mail_to_task, links::take_wanted, links::find_by_address,
            spex::spex_status, spex::spex_ask, spex::spex_cards, spex::spex_inbox, spex::spex_cancel,
            get_status, get_log, clear_log,
            get_rules, save_rule, delete_rule, move_rule, assign_rules, unassign_rules, export_rules, preview_import, apply_import, test_rule, suggest_code_rule, test_rule_on_mail,
            get_catalog, get_api_settings, set_api_settings, regenerate_api_token,
            save_json_file, open_json_file, attachments::view_attachment, attachments::open_invite, attachments::save_attachment, show_about, hide_window, window_ready, get_app_info, copy_diagnostics, open_issue_tracker,
            windows::pin_main, popup::get_last_code, popup::copy_code, popup::open_link, popup::hide_code_popup, popup::resize_code_popup,
        ])
        .setup(move |app| {
            // Copies of viewed attachments from the last run.
            attachments::cleanup();
            windows::create(app)?;
            let handle = app.handle().clone();
            let (form, side) = {
                let state = handle.state::<AppState>();
                let cfg = state.config.blocking_lock();
                (windows::Form::parse(cfg.window_form.as_deref()), windows::Side::parse(cfg.sidebar_side.as_deref()))
            };
            windows::set_pref(&handle, form, side);
            let keys = handle.state::<AppState>().config.blocking_lock().shortcut.clone();
            shortcut::register(&handle, keys);
            autostart::refresh();
            instance::listen(&handle, lock);
            if handle.state::<links::Wanted>().is_some() || handle.state::<compose::Waiting>().is_some() {
                windows::show_main(&handle, None);
            }
            compose::tell_left(&handle);
            compose::spawn_outbox(handle.clone());
            updates::check_in_background(&handle);
            shared_sync::spawn(handle.clone());
            contacts::follow(handle.clone());
            contacts::publish(&handle);

            // Features: OTP is one of them.
            let state = handle.state::<AppState>();
            // Features in order; notifications last, so they see what OTP found.
            let otp = otp::OtpFeature::new(handle.clone(), state.rules.subscribe());
            let notify = crate::features::notify::NotifyFeature::new(handle.clone(), state.notifications.clone(), state.notify_aside.clone());
            let _ = state.pipeline.set(Arc::new(Pipeline::new(vec![Arc::new(otp), Arc::new(notify)])));

            async_runtime::spawn(api::restart(handle.clone()));
            async_runtime::spawn(roles::refresh());
            async_runtime::spawn(crate::mail::providers::refresh());
            async_runtime::spawn(crate::mail::moments::refresh());
            async_runtime::spawn(async move {
                let tray = tray::spawn(handle.clone()).await;
                if tray.is_none() {
                    handle.state::<TrayAvailable>().0.store(false, std::sync::atomic::Ordering::Relaxed);
                    let _ = handle.emit("tray-missing", ());
                    tray::no_tray_fallback(&handle);
                }
                spawn_store_listener(handle.clone(), tray);
                spawn_watchers(&handle, accounts).await;
                wait_for_keyring(handle).await;
            });
            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("error while building tauri application")
        .run(|app, event| match event {
            // A restart after an update has waited already, and cannot be held.
            RunEvent::ExitRequested { code, api, .. } if code != Some(tauri::RESTART_EXIT_CODE) && compose::hold_exit(app) => api.prevent_exit(),
            RunEvent::Exit => attachments::cleanup(),
            _ => {}
        });
}
