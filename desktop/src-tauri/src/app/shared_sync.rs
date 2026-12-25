//! The desktop's side of the shared settings (T133, A61): what this computer knows of them lives in `shared.json` in the
//! config folder; [`sync_now`] exchanges them with the accounts and applies the result to the config.
//!
//! The values are derived from the config at each exchange, so no setter needs to know about sharing; a change only
//! wakes the exchange ([`poke`]), which runs at the start, a few seconds after a change and every 15 minutes.

use super::AppState;
use crate::mail::imap::Commands;
use crate::base::config::{self, AccountConfig, AppConfig, Category};
use crate::base::shared::{self, Doc, Entries, Scope, SettingsStore};
use anyhow::{Context, Result};
use serde_json::{json, Value};
use std::collections::BTreeMap;
use std::time::Duration;
use tauri::{AppHandle, Emitter, Listener, Manager};

/// Mostly only one STATUS per account (see [`sync_now`]), so it may come often: changes made on the phone show soon.
const EVERY: Duration = Duration::from_secs(2 * 60);
const AFTER_CHANGE: Duration = Duration::from_secs(3);
const SENDER: &str = "sender/addr:";
const CATEGORY: &str = "category/";

#[derive(Debug, Clone, Default, serde::Serialize, PartialEq)]
pub struct SharedStatus {
    /// The id of this computer's account that holds the shared settings.
    pub account: Option<String>,
    /// The address of the settings account, for people.
    pub label: Option<String>,
    /// The settings account is not set up here: changes stay on this computer.
    pub missing: bool,
    /// The mailbox id of each account, by account id.
    pub ids: BTreeMap<String, String>,
}

#[derive(Default)]
pub struct SharedSync {
    wake: tokio::sync::Notify,
    running: tokio::sync::Mutex<()>,
    status: std::sync::Mutex<SharedStatus>,
}

/// Asks for an exchange soon, after a change of a shared setting.
pub fn poke(app: &AppHandle) {
    app.state::<SharedSync>().wake.notify_one();
}

pub fn status(app: &AppHandle) -> SharedStatus {
    app.state::<SharedSync>().status.lock().unwrap().clone()
}

/// The address of an account, for people.
fn label(a: &AccountConfig) -> String {
    a.sender_address().unwrap_or_else(|_| a.label.clone()).to_lowercase()
}

fn usable(a: &AccountConfig) -> bool {
    !a.disabled && !a.is_retired() && !a.server.is_empty() && !a.pass.is_empty()
}

/// The exchange in the background: once at the start, then on [`poke`] and every 2 minutes, read only when a folder
/// "Maillet" changed or this computer changed something.
pub fn spawn(app: AppHandle) {
    let h = app.clone();
    app.listen("settings-changed", move |_| poke(&h));
    tauri::async_runtime::spawn(async move {
        tokio::time::sleep(Duration::from_secs(5)).await;
        loop {
            if let Err(e) = sync_now_if_changed(&app).await {
                tracing::warn!("shared settings: {e:#}");
            }
            let sync = app.state::<SharedSync>();
            if tokio::time::timeout(EVERY, sync.wake.notified()).await.is_ok() {
                // Several changes in a row make one exchange.
                tokio::time::sleep(AFTER_CHANGE).await;
            }
        }
    });
}

fn manages_global(k: &str) -> bool {
    k == "delete.inbox" || k == "send.wait" || k == shared::FOCUS || k.starts_with(SENDER) || k.starts_with(CATEGORY)
}

fn manages_account(k: &str) -> bool {
    k == "archive.folder" || k == "old"
}

struct ImapStore<'a> {
    commands: &'a Commands,
    account: AccountConfig,
    label: String,
}

impl SettingsStore for ImapStore<'_> {
    fn local(&self) -> &str {
        &self.account.id
    }

    fn label(&self) -> &str {
        &self.label
    }

    async fn read(&self, scope: Scope) -> Result<Vec<(u32, Doc)>> {
        let Some(folder) = self.commands.resolve_folder(&self.account, shared::FOLDER, false).await? else { return Ok(vec![]) };
        let mails = self.commands.read_settings(&self.account, &folder, scope.id()).await?;
        Ok(mails.into_iter().filter_map(|(uid, text)| shared::parse(&text).filter(|d| d.scope == scope.id()).map(|d| (uid, d))).collect())
    }

    async fn mark(&self) -> Result<String> {
        match self.commands.resolve_folder(&self.account, shared::FOLDER, false).await? {
            Some(folder) => self.commands.folder_mark(&self.account, &folder).await,
            None => Ok("none".into()),
        }
    }

    async fn write(&self, scope: Scope, entries: &Entries) -> Result<()> {
        let folder = self.commands.resolve_folder(&self.account, shared::FOLDER, true).await?.context("The folder 'Maillet' could not be created")?;
        let raw = settings_mail(&self.label, scope, &shared::to_text(scope, entries));
        self.commands.append(&self.account, &folder, "(\\Seen)", &raw).await
    }

    async fn delete(&self, _: Scope, ids: &[u32]) -> Result<()> {
        let Some(folder) = self.commands.resolve_folder(&self.account, shared::FOLDER, false).await? else { return Ok(()) };
        self.commands.delete_uids(&self.account, &folder, ids).await
    }
}

/// One exchange of the shared settings; one at a time.
pub async fn sync_now(app: &AppHandle, chosen: bool) -> Result<SharedStatus> {
    exchange(app, chosen, false).await
}

/// An exchange only when a folder "Maillet" changed (one STATUS per account) or this computer has changes of its own.
pub async fn sync_now_if_changed(app: &AppHandle) -> Result<SharedStatus> {
    exchange(app, false, true).await
}

async fn exchange(app: &AppHandle, chosen: bool, only_if_changed: bool) -> Result<SharedStatus> {
    let sync = app.state::<SharedSync>();
    let _running = sync.running.lock().await;
    let state = app.state::<AppState>();
    let accounts: Vec<AccountConfig> = config::accounts_with_passwords_in(&state.config).await?.into_iter().filter(usable).collect();
    if accounts.is_empty() {
        return Ok(status(app));
    }
    let mut current = current(&*state.config.lock().await);
    current.chosen = chosen;
    let known = load();
    let stores: Vec<ImapStore> = accounts.iter().map(|a| ImapStore { commands: &state.commands, account: a.clone(), label: label(a) }).collect();
    if only_if_changed && !shared::pending(&known, &current, manages_global, manages_account) {
        let mut same = true;
        for s in &stores {
            if s.mark().await.ok().as_deref() != known.marks.get(&s.account.id).map(String::as_str) {
                same = false;
                break;
            }
        }
        if same {
            return Ok(status(app));
        }
    }
    let outcome = shared::run(&known, &current, &stores, manages_global, manages_account, &shared::now(), || uuid::Uuid::new_v4().to_string()).await;
    for (a, e) in &outcome.errors {
        tracing::warn!("shared settings of {a}: {e}");
    }
    let changed = apply(app, &outcome).await?;
    // The marks after the exchange, with what it wrote itself: the next check compares with them.
    let mut after = outcome.known(&known);
    after.marks.clear();
    for s in &stores {
        if let Ok(m) = s.mark().await {
            after.marks.insert(s.account.id.clone(), m);
        }
    }
    save(&after)?;
    let now = SharedStatus { account: outcome.home_account.clone(), label: outcome.home_label.clone(), missing: outcome.home_missing, ids: outcome.ids.clone() };
    let moved = *sync.status.lock().unwrap() != now;
    *sync.status.lock().unwrap() = now.clone();
    if changed {
        let _ = app.emit("accounts-changed", ());
    }
    if changed || moved {
        let _ = app.emit("settings-changed", ());
    }
    Ok(now)
}

/// The shared values as the config holds them now; only values that were set count.
fn current(cfg: &AppConfig) -> shared::Current {
    let mut global = BTreeMap::new();
    if let Some(actions) = &cfg.actions {
        global.insert("delete.inbox".into(), Value::Bool(actions.iter().any(|a| a == "delete")));
    }
    if let Some(w) = cfg.send_wait {
        global.insert("send.wait".into(), json!(w));
    }
    for (a, kind) in &cfg.senders {
        global.insert(format!("{SENDER}{a}"), json!({ "box": if kind == "bulk" { "aside" } else { "view" } }));
    }
    if let Some(cats) = &cfg.categories {
        for (i, c) in cats.iter().enumerate() {
            global.insert(format!("{CATEGORY}{}", c.id), json!({ "name": c.name, "folder": c.folder, "color": c.color, "pos": i }));
        }
    }
    if let Some(f) = &cfg.focus {
        global.insert(shared::FOCUS.into(), f.clone());
    }
    if let Some(h) = &cfg.settings_account {
        global.insert(shared::HOME.into(), json!(h));
    }
    let mut accounts = BTreeMap::new();
    for a in &cfg.accounts {
        let k = a.id.clone();
        let mut m = BTreeMap::new();
        if !a.archive_folder.trim().is_empty() {
            m.insert("archive.folder".into(), json!(a.archive_folder));
        }
        if a.old_asked {
            m.insert("old".into(), json!({ "before": a.old_before }));
        }
        accounts.insert(k, m);
    }
    shared::Current { global, accounts, chosen: false }
}

/// Puts the merged values into the config; true when anything changed.
async fn apply(app: &AppHandle, o: &shared::Outcome) -> Result<bool> {
    let state = app.state::<AppState>();
    let g = &o.global;
    let mut cfg = state.config.lock().await;
    let before = serde_json::to_string(&*cfg)?;
    match g.get("delete.inbox").map(|e| &e.v) {
        Some(Value::Bool(on)) => {
            let mut list: Vec<String> = ["archive", "keep", "file"].map(String::from).to_vec();
            if *on {
                list.push("delete".into());
            }
            if cfg.actions.as_ref() != Some(&list) {
                cfg.actions = Some(list);
            }
        }
        Some(Value::Null) => cfg.actions = None,
        _ => {}
    }
    match g.get("send.wait").map(|e| &e.v) {
        Some(Value::Number(n)) => cfg.send_wait = n.as_u64().map(|n| (n as u32).min(config::MAX_SEND_WAIT)),
        Some(Value::Null) => cfg.send_wait = None,
        _ => {}
    }
    // Senders: what the server says replaces this computer's list; the open mails are sorted again at once.
    let senders: BTreeMap<String, String> = g
        .iter()
        .filter_map(|(k, e)| {
            let a = k.strip_prefix(SENDER)?;
            let kind = match e.v.get("box")?.as_str()? {
                "aside" => "bulk",
                "view" => "person",
                _ => return None,
            };
            Some((a.to_string(), kind.to_string()))
        })
        .collect();
    if senders != cfg.senders {
        let mut wake = false;
        for a in cfg.senders.keys().chain(senders.keys()).cloned().collect::<std::collections::BTreeSet<_>>() {
            let bulk = senders.get(&a).map(|k| k == "bulk");
            if cfg.senders.get(&a).map(|k| k == "bulk") == bulk {
                continue;
            }
            state.kinds.set(&a, bulk);
            match bulk {
                Some(b) => state.store.reclassify(&a, b),
                None => wake = true,
            }
        }
        cfg.senders = senders;
        if wake {
            state.check_now.notify_waiters();
        }
    }
    if g.keys().any(|k| k.starts_with(CATEGORY)) {
        let mut cats: Vec<(i64, Category)> = g
            .iter()
            .filter_map(|(k, e)| {
                let id = k.strip_prefix(CATEGORY)?;
                let v = e.v.as_object()?;
                let s = |f: &str| v.get(f).and_then(Value::as_str).unwrap_or_default().to_string();
                let name = s("name");
                (!name.is_empty()).then(|| (v.get("pos").and_then(Value::as_i64).unwrap_or(i64::MAX), Category { id: id.to_string(), folder: Some(s("folder")).filter(|f| !f.is_empty()).unwrap_or_else(|| name.clone()), name, color: s("color") }))
            })
            .collect();
        cats.sort_by(|a, b| a.0.cmp(&b.0).then_with(|| a.1.id.cmp(&b.1.id)));
        let cats: Vec<Category> = cats.into_iter().map(|(_, c)| c).collect();
        if cfg.categories.as_ref() != Some(&cats) {
            cfg.categories = Some(cats);
        }
    }
    if g.contains_key(shared::FOCUS) {
        cfg.focus = shared::focus(g);
    }
    if !o.home_missing && o.home.is_some() && cfg.settings_account != o.home {
        cfg.settings_account = o.home.clone();
    }
    for a in cfg.accounts.iter_mut() {
        let Some(e) = o.accounts.get(&a.id) else { continue };
        match e.get("archive.folder").map(|x| &x.v) {
            Some(Value::String(f)) => a.archive_folder = f.clone(),
            Some(Value::Null) => a.archive_folder.clear(),
            _ => {}
        }
        match e.get("old").map(|x| &x.v) {
            Some(Value::Object(old)) => {
                a.old_asked = true;
                a.old_before = old.get("before").and_then(Value::as_i64);
            }
            Some(Value::Null) => {
                a.old_asked = false;
                a.old_before = None;
            }
            _ => {}
        }
    }
    let changed = serde_json::to_string(&*cfg)? != before;
    if changed {
        config::save_config(&cfg)?;
    }
    Ok(changed)
}

fn path() -> Result<std::path::PathBuf> {
    Ok(config::config_dir()?.join("shared.json"))
}

fn load() -> shared::Known {
    path().ok().and_then(|p| std::fs::read_to_string(p).ok()).and_then(|t| serde_json::from_str::<Value>(&t).ok()).map(|v| shared::Known::from_json(&v)).unwrap_or_default()
}

fn save(k: &shared::Known) -> Result<()> {
    config::write_atomic(&path()?, serde_json::to_string(&k.to_json())?.as_bytes())
}

/// A settings mail: an explaining text and the settings as a JSON attachment, from and to the account itself.
fn settings_mail(address: &str, scope: Scope, json: &str) -> Vec<u8> {
    use base64::Engine;
    let b64 = |s: &[u8]| {
        let e = base64::engine::general_purpose::STANDARD.encode(s);
        e.as_bytes().chunks(76).map(|c| String::from_utf8_lossy(c).to_string()).collect::<Vec<_>>().join("\r\n")
    };
    let t = crate::base::i18n::t;
    let subject = t(if scope == Scope::Global { "shared.mail_global" } else { "shared.mail_account" }, &[]);
    let note = t("shared.mail_note", &[]);
    let ms = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_secs() as i64;
    let (days, secs) = (ms.div_euclid(86_400), ms.rem_euclid(86_400));
    let (y, m, d) = shared::civil(days);
    const WD: [&str; 7] = ["Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed"];
    const MON: [&str; 12] = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    let date = format!("{}, {d} {} {y} {:02}:{:02}:{:02} +0000", WD[days.rem_euclid(7) as usize], MON[m as usize - 1], secs / 3600, secs / 60 % 60, secs % 60);
    let domain = address.rsplit('@').next().unwrap_or("maillet.invalid");
    let boundary = format!("maillet-{}", uuid::Uuid::new_v4().simple());
    let lines = [
        format!("From: Maillet <{address}>"),
        format!("To: <{address}>"),
        format!("Subject: =?UTF-8?B?{}?=", base64::engine::general_purpose::STANDARD.encode(subject.as_bytes())),
        format!("Date: {date}"),
        format!("Message-ID: <{}@{domain}>", uuid::Uuid::new_v4()),
        "MIME-Version: 1.0".into(),
        format!("{}: {}", shared::HEADER, scope.id()),
        format!("Content-Type: multipart/mixed; boundary=\"{boundary}\""),
        String::new(),
        format!("--{boundary}"),
        "Content-Type: text/plain; charset=utf-8".into(),
        "Content-Transfer-Encoding: base64".into(),
        String::new(),
        b64(note.as_bytes()),
        format!("--{boundary}"),
        format!("Content-Type: application/json; charset=utf-8; name=\"{}\"", shared::FILE),
        format!("Content-Disposition: attachment; filename=\"{}\"", shared::FILE),
        "Content-Transfer-Encoding: base64".into(),
        String::new(),
        b64(json.as_bytes()),
        format!("--{boundary}--"),
        String::new(),
    ];
    lines.join("\r\n").into_bytes()
}

/// Makes the account the settings account: the shared settings move there.
#[tauri::command]
pub async fn set_settings_account(app: AppHandle, id: String) -> Result<SharedStatus, String> {
    let state = app.state::<AppState>();
    let mailbox = status(&app).ids.get(&id).cloned().ok_or("The account has not been read yet")?;
    {
        let mut cfg = state.config.lock().await;
        cfg.settings_account = Some(mailbox);
        config::save_config(&cfg).map_err(|e| format!("{e:#}"))?;
    }
    sync_now(&app, true).await.map_err(|e| format!("{e:#}"))
}

/// The mail taken into focus by hand (`null` when none).
#[tauri::command]
pub async fn get_focus(app: AppHandle) -> Value {
    app.state::<AppState>().config.lock().await.focus.clone().unwrap_or(Value::Null)
}

/// Takes a mail into focus by its Message-ID, or ends the wish (`id` none); the other devices follow at the next exchange.
#[tauri::command]
pub async fn set_focus(app: AppHandle, id: Option<String>, from: Option<String>) -> Result<(), String> {
    {
        let state = app.state::<AppState>();
        let mut cfg = state.config.lock().await;
        cfg.focus = id.map(|id| json!({ "id": id.trim_matches(['<', '>']), "from": from.unwrap_or_default().to_lowercase() }));
        config::save_config(&cfg).map_err(|e| format!("{e:#}"))?;
    }
    poke(&app);
    Ok(())
}

#[tauri::command]
pub fn get_shared_status(app: AppHandle) -> SharedStatus {
    status(&app)
}

/// The account that takes over the shared settings when `id` goes: the next one after it with a known, other mailbox.
fn successor(cfg: &AppConfig, ids: &BTreeMap<String, String>, id: &str) -> Option<String> {
    let i = cfg.accounts.iter().position(|a| a.id == id)?;
    let n = cfg.accounts.len();
    (1..n).map(|d| &cfg.accounts[(i + d) % n]).filter(|a| !a.disabled).find_map(|a| ids.get(&a.id).filter(|m| Some(*m) != ids.get(id)).cloned())
}

/// Before the settings account is removed, the shared settings move to the next account, while it can still be reached.
pub async fn before_remove(app: &AppHandle, id: &str) {
    let st = status(app);
    if st.account.as_deref() != Some(id) {
        return;
    }
    let state = app.state::<AppState>();
    {
        let mut cfg = state.config.lock().await;
        let Some(next) = successor(&cfg, &st.ids, id) else { return };
        cfg.settings_account = Some(next);
        let _ = config::save_config(&cfg);
    }
    match sync_now(app, true).await {
        Ok(s) => tracing::info!("shared settings moved to {:?}", s.label),
        Err(e) => tracing::warn!("shared settings could not be moved: {e:#}"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_settings_mail_reads_back() {
        let e: Entries = [("category/c1".to_string(), shared::Entry { v: json!({ "name": "Belege äöü" }), t: "2026-12-16T08:00:00.000Z".into() })].into();
        let raw = settings_mail("me@example.org", Scope::Global, &shared::to_text(Scope::Global, &e));
        let text = crate::mail::imap::settings_text(&raw).expect("attachment");
        let doc = shared::parse(&text).unwrap();
        assert_eq!(doc.scope, "global");
        assert!(shared::same_entries(&doc.entries, &e));
        let head = String::from_utf8_lossy(&raw);
        assert!(head.contains("X-Maillet-Settings: global\r\n"));
        assert!(head.contains("Date: ") && head.contains(" +0000\r\n"));
    }
}
