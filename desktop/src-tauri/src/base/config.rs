use anyhow::{Context, Result};
use keyring::Entry;
use serde::{Deserialize, Serialize};
use std::sync::Arc;
use tokio::sync::Mutex;

use crate::features::otp::rule_store;
use crate::features::otp::rules::{CompiledRule, DetectionRule};

pub const KEYRING_SERVICE: &str = "maillet";
const CONFIG_DIR: &str = "maillet";
/// Names used before the rename to Maillet; migrated on first access.
const LEGACY_KEYRING_SERVICE: &str = "authscout";
const LEGACY_CONFIG_DIR: &str = "authscout";
const CONFIG_FILE: &str = "config.json";
const RULES_FILE: &str = "rules.json";

/// How the IMAP connection is encrypted.
#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "snake_case")]
pub enum Security {
    /// Implicit TLS from the first byte (usually port 993).
    #[default]
    Ssl,
    /// Plain connection upgraded via STARTTLS (usually port 143; Proton Mail Bridge: 1143).
    Starttls,
}

/// Where the mails come from.
#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "snake_case")]
pub enum AccountKind {
    #[default]
    Imap,
    /// Microsoft 365 / Outlook.com via Microsoft Graph. `pass` holds the
    /// OAuth refresh token, `server` is `graph.microsoft.com`.
    Graph,
}

/// Outgoing mail of an account. The password is the account's (keyring); never unencrypted.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
pub struct SmtpConfig {
    pub server: String,
    pub port: u16,
    #[serde(default)]
    pub security: Security,
    /// Login name when it differs from the account's; empty = the same.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub user: String,
}

impl SmtpConfig {
    pub fn is_set(&self) -> bool {
        !self.server.trim().is_empty() && self.port != 0
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AccountConfig {
    pub id: String,
    pub label: String,
    pub server: String,
    pub port: u16,
    #[serde(default)]
    pub security: Security,
    /// Accept self-signed/invalid certificates (e.g. a local Proton Mail Bridge).
    #[serde(default)]
    pub allow_invalid_certs: bool,
    pub user: String,
    /// Accepted from the UI, never written to config.json (lives in the keyring).
    #[serde(default, skip_serializing)]
    pub pass: String,
    pub mailbox: String,
    /// Switched off: stays set up, but is not watched and not used.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub disabled: bool,
    /// Target of "done"; empty = the folder the server marks as archive.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub archive_folder: String,
    #[serde(default, skip_serializing_if = "is_imap")]
    pub kind: AccountKind,
    /// Graph only: the app registration (client ID) used to sign in.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub client_id: String,
    /// Graph only: `organizations`, `common`, `consumers` or a tenant ID.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub tenant: String,
    /// Sender address when the login name is not one (e.g. iCloud). Empty = the login name.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub address: String,
    /// The user's name as recipients see it. Empty = the address alone.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub display_name: String,
    /// Outgoing server; not set for Graph accounts (they only read and decide).
    #[serde(default, skip_serializing_if = "is_unset")]
    pub smtp: SmtpConfig,
    /// Fixed on creation, kept on rename; assigns rules to this account.
    #[serde(default)]
    pub tag: String,
    /// The old inbox was dealt with once (moved to the archive, hidden, or left alone); the question
    /// about it is not asked again.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub old_asked: bool,
    /// "Leave and hide": inbox mails received before this day (days since 1970-01-01, UTC) are the
    /// old inbox, listed only as a number at the foot. The day is fixed and never moves.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub old_before: Option<i64>,
    /// Rules of versions up to 0.2.0, only read to move them to `rules.json`.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub rules: Vec<DetectionRule>,
}

fn is_unset(s: &SmtpConfig) -> bool {
    !s.is_set()
}

impl AccountConfig {
    /// The address mails are sent from.
    pub fn sender_address(&self) -> anyhow::Result<String> {
        let a = if self.address.trim().is_empty() { self.user.trim() } else { self.address.trim() };
        if !a.contains('@') {
            anyhow::bail!("Enter the sender address in the account settings");
        }
        Ok(a.to_string())
    }

    /// The login name for SMTP.
    pub fn smtp_login(&self) -> &str {
        if self.smtp.user.trim().is_empty() { &self.user } else { &self.smtp.user }
    }
}

impl Default for AccountConfig {
    fn default() -> Self {
        Self {
            id: uuid::Uuid::new_v4().to_string(),
            label: String::new(),
            server: String::new(),
            port: 993,
            security: Security::Ssl,
            allow_invalid_certs: false,
            user: String::new(),
            pass: String::new(),
            mailbox: "INBOX".to_string(),
            disabled: false,
            archive_folder: String::new(),
            kind: AccountKind::Imap,
            client_id: String::new(),
            tenant: String::new(),
            address: String::new(),
            display_name: String::new(),
            smtp: SmtpConfig::default(),
            tag: String::new(),
            old_asked: false,
            old_before: None,
            rules: vec![],
        }
    }
}

/// The account of the address book; its password is in the keyring under [`CONTACTS_KEY`].
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ContactsLogin {
    /// The provider's name or the server, to show.
    pub name: String,
    /// Its id in the list of providers, if it is one of them.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub provider: Option<String>,
    /// Written without the password.
    pub access: bespex_dav::Account,
}

pub const CONTACTS_KEY: &str = "contacts";

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct AppConfig {
    pub accounts: Vec<AccountConfig>,
    #[serde(default)]
    pub api: ApiConfig,
    /// Global shortcut that opens the window, e.g. `Ctrl+Alt+M`.
    /// Missing: the default; empty: no shortcut.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub shortcut: Option<String>,
    /// Desktop notifications for new mails; missing means on.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub notifications: Option<bool>,
    /// Announce bulk mail ("Nebenbei") too, quietly; missing means off.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub notify_aside: Option<bool>,
    /// UI language code (`en`, `de`); missing means English.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub language: Option<String>,
    /// Colour theme and style of the windows, `{"theme": "dusk", "style": "calm"}`, from the be spex
    /// kit (`dist/kit`). Kept as it comes: what the values mean is the kit's business in the windows,
    /// which also replaces unknown ones. Missing: the windows follow light/dark of the system.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub appearance: Option<serde_json::Value>,
    /// Folders in the mailboxes view show the mails of the last N days first; missing means 7.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub inbox_days: Option<u32>,
    /// Actions offered on mails, in the user's order (see [`ALL_ACTIONS`]);
    /// missing means [`DEFAULT_ACTIONS`].
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub actions: Option<Vec<String>>,
    /// How the Maillet window opens, by tray click and shortcut alike: `popup` (missing) or `sidebar`.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub window_form: Option<String>,
    /// Edge of the sidebar: `auto` (missing: the half of the screen with the tray icon), `left`, `right`.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sidebar_side: Option<String>,
    /// Seconds a written mail waits before it leaves, to undo sending; missing means [`SEND_WAIT`].
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub send_wait: Option<u32>,
    /// Opening a mail marks it as read; missing means on.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub mark_read_on_open: Option<bool>,
    /// How much a list shows of a mail: `compact`, `normal` or `full`; missing means `normal`.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub density: Option<String>,
    /// Filing targets for the "File" action; missing means [`default_categories`].
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub categories: Option<Vec<Category>>,
    /// The user's corrections of the person/bulk detection: address → `person` or `bulk`.
    #[serde(default, skip_serializing_if = "std::collections::BTreeMap::is_empty")]
    pub senders: std::collections::BTreeMap<String, String>,
    /// The mail taken into focus by hand, `{"id": Message-ID, "from": sender}`; shared with the other devices (A61).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub focus: Option<serde_json::Value>,
    /// The mailbox id of the account that holds the settings all devices share (A61), as this computer last knew it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub settings_account: Option<String>,
    /// Where the address book is read from; missing: none.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub contacts: Option<ContactsLogin>,
    /// Contents of `rules.json`.
    #[serde(skip)]
    pub rules: Vec<DetectionRule>,
}

/// Seconds to undo sending, and the longest wait to choose.
pub const SEND_WAIT: u32 = 10;
pub const MAX_SEND_WAIT: u32 = 60;

pub const DEFAULT_API_PORT: u16 = 6870;

/// Local HTTP API (127.0.0.1 only). The token lives in the keyring.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ApiConfig {
    #[serde(default)]
    pub enabled: bool,
    #[serde(default = "default_api_port")]
    pub port: u16,
    /// Allowed link prefixes for /api/otp/link. Empty = any https link.
    #[serde(default)]
    pub allowed_links: Vec<String>,
}

fn default_api_port() -> u16 {
    DEFAULT_API_PORT
}

impl Default for ApiConfig {
    fn default() -> Self {
        Self { enabled: false, port: DEFAULT_API_PORT, allowed_links: vec![] }
    }
}

pub type SharedConfig = Arc<Mutex<AppConfig>>;

/// `~/.config/maillet`, created if missing.
pub fn config_dir() -> Result<std::path::PathBuf> {
    let dir = dirs::config_dir().context("No config dir")?.join(CONFIG_DIR);
    std::fs::create_dir_all(&dir)?;
    Ok(dir)
}

fn config_path() -> Result<std::path::PathBuf> {
    let base = dirs::config_dir().context("No config dir")?;
    let path = config_dir()?.join(CONFIG_FILE);
    let legacy = base.join(LEGACY_CONFIG_DIR).join(CONFIG_FILE);
    if !path.exists() && legacy.exists() {
        std::fs::copy(&legacy, &path).context("Failed to migrate legacy config")?;
        tracing::info!("Migrated config from {}", legacy.display());
    }
    Ok(path)
}

/// Loads config.json and rules.json; moves rules out of config.json first if
/// needed (old config kept as config.json.bak).
pub fn load_config() -> Result<AppConfig> {
    let path = config_path()?;
    let mut config: AppConfig = if path.exists() { read_config(&path)? } else { AppConfig::default() };

    let rules_path = config_dir()?.join(RULES_FILE);
    if rules_path.exists() {
        config.rules = rule_store::load(&rules_path).or_else(|e| {
            // Keep the file for repair instead of overwriting it on the next save.
            let broken = rules_path.with_extension("json.broken");
            std::fs::rename(&rules_path, &broken)?;
            tracing::error!("{e:#} – moved to {}, starting without rules", broken.display());
            anyhow::Ok(vec![])
        })?;
    }

    readable_folders(&mut config);

    if rule_store::needs_migration(&config.accounts) {
        std::fs::copy(&path, path.with_extension("json.bak")).context("Failed to back up config.json")?;
        rule_store::migrate(&mut config.accounts, &mut config.rules);
        save_rules(&config)?;
        save_config(&config)?;
        tracing::info!("Moved rules to {} ({} rules)", rules_path.display(), config.rules.len());
    }
    Ok(config)
}

/// Folder names stored as the server writes them (`Entw&APw-rfe`, up to 0.7.3) become plain text.
fn readable_folders(config: &mut AppConfig) {
    use crate::mail::utf7::decode;
    for a in config.accounts.iter_mut().filter(|a| !a.is_graph()) {
        a.mailbox = decode(&a.mailbox);
        a.archive_folder = decode(&a.archive_folder);
    }
    for c in config.categories.iter_mut().flatten() {
        c.folder = decode(&c.folder);
    }
}

/// Reads config.json. An unreadable file is never overwritten: it is kept as `config.json.broken`
/// and the previous version (`config.json.prev`, written by every save) takes its place; without
/// one Maillet starts empty.
fn read_config(path: &std::path::Path) -> Result<AppConfig> {
    let parse = |p: &std::path::Path| -> Result<AppConfig> { Ok(serde_json::from_str(&std::fs::read_to_string(p)?)?) };
    match parse(path) {
        Ok(config) => Ok(config),
        Err(e) => {
            let broken = path.with_extension("json.broken");
            std::fs::rename(path, &broken).context("Failed to set the unreadable config.json aside")?;
            let prev = prev_path(path);
            match parse(&prev) {
                Ok(config) => {
                    tracing::error!("config.json unreadable ({e:#}) – kept as {}, using the previous version", broken.display());
                    write_atomic(path, serde_json::to_string_pretty(&config)?.as_bytes())?;
                    Ok(config)
                }
                Err(_) => {
                    tracing::error!("config.json unreadable ({e:#}) – kept as {}, starting without accounts", broken.display());
                    Ok(AppConfig::default())
                }
            }
        }
    }
}

fn prev_path(path: &std::path::Path) -> std::path::PathBuf {
    let mut name = path.file_name().unwrap_or_default().to_os_string();
    name.push(".prev");
    path.with_file_name(name)
}

/// Writes a file so that it is always either the old or the new content: into a temporary file,
/// flushed to disk, then renamed over the old one. The old content stays as `<name>.prev`.
pub(crate) fn write_atomic(path: &std::path::Path, data: &[u8]) -> Result<()> {
    use std::io::Write;
    let mut tmp_name = path.file_name().unwrap_or_default().to_os_string();
    tmp_name.push(".tmp");
    let tmp = path.with_file_name(tmp_name);
    {
        let mut f = std::fs::File::create(&tmp)?;
        f.write_all(data)?;
        f.sync_all()?;
    }
    if path.exists() {
        std::fs::copy(path, prev_path(path)).context("Failed to keep the previous version")?;
    }
    std::fs::rename(&tmp, path)?;
    Ok(())
}

pub(crate) fn save_config(config: &AppConfig) -> Result<()> {
    write_atomic(&config_path()?, serde_json::to_string_pretty(config)?.as_bytes())
}

fn save_rules(config: &AppConfig) -> Result<()> {
    rule_store::save(&config_dir()?.join(RULES_FILE), &config.rules)
}

fn is_imap(kind: &AccountKind) -> bool {
    *kind == AccountKind::Imap
}

impl AccountConfig {
    pub fn is_graph(&self) -> bool {
        self.kind == AccountKind::Graph
    }
}

/// Saves a renewed secret (Graph: the rotated refresh token) of an account.
pub fn store_secret(account_id: &str, secret: &str) -> Result<()> {
    store_password(account_id, secret)
}

fn keyring_entry(account_id: &str) -> Result<Entry> {
    Entry::new(KEYRING_SERVICE, account_id)
        .context("Failed to create keyring entry")
}

/// Secrets read from or written to the keyring in this run. The keyring is a
/// blocking D-Bus call that may never return (e.g. while the secret service
/// restarts), so it is asked once per account, not for every mail action.
static SECRETS: std::sync::LazyLock<std::sync::Mutex<std::collections::HashMap<String, String>>> = std::sync::LazyLock::new(Default::default);

fn cached(account_id: &str) -> Option<String> {
    SECRETS.lock().unwrap().get(account_id).cloned()
}

fn remember(account_id: &str, secret: &str) {
    SECRETS.lock().unwrap().insert(account_id.to_string(), secret.to_string());
}

/// Runs blocking keyring work off the async workers and gives up after a
/// while: a call that hangs then costs one blocking thread, not a worker of
/// the runtime that serves the window and the tray.
pub async fn off_thread<T: Send + 'static>(f: impl FnOnce() -> Result<T> + Send + 'static) -> Result<T> {
    match tokio::time::timeout(std::time::Duration::from_secs(30), tokio::task::spawn_blocking(f)).await {
        Ok(joined) => joined.context("Keyring access failed")?,
        Err(_) => anyhow::bail!("The keyring (secret service) does not answer"),
    }
}

/// Whether the keyring is locked. Reading a secret from a locked keyring makes
/// the secret service ask for its password, so Maillet does not read then: it
/// waits until the login or the screen unlock opens the keyring again.
#[cfg(target_os = "linux")]
pub fn keyring_locked() -> bool {
    use dbus_secret_service::{EncryptionType, SecretService};
    let locked = || SecretService::connect(EncryptionType::Plain)?.get_default_collection()?.is_locked();
    locked().unwrap_or(false)
}

#[cfg(not(target_os = "linux"))]
pub fn keyring_locked() -> bool {
    false
}

/// Accounts whose secret could not be read, with the time of the attempt:
/// asked again only after [`RETRY_AFTER`], so a missing entry or a keyring
/// that does not answer does not cost a slow call on every mail action.
static FAILED: std::sync::LazyLock<std::sync::Mutex<std::collections::HashMap<String, std::time::Instant>>> = std::sync::LazyLock::new(Default::default);
const RETRY_AFTER: std::time::Duration = std::time::Duration::from_secs(60);

/// Reads a secret without ever making the keyring ask for its password.
/// `Ok(None)`: no such entry.
fn read_secret(key: &str) -> Result<Option<String>> {
    if let Some(secret) = cached(key) {
        return Ok(Some(secret));
    }
    if FAILED.lock().unwrap().get(key).is_some_and(|t| t.elapsed() < RETRY_AFTER) {
        anyhow::bail!("The keyring did not answer – trying again shortly");
    }
    if keyring_locked() {
        anyhow::bail!("The keyring is locked – unlock it (e.g. by unlocking the screen)");
    }
    match keyring_entry(key)?.get_password() {
        Ok(secret) => {
            FAILED.lock().unwrap().remove(key);
            remember(key, &secret);
            Ok(Some(secret))
        }
        Err(keyring::Error::NoEntry) => Ok(None),
        Err(e) => {
            FAILED.lock().unwrap().insert(key.to_string(), std::time::Instant::now());
            Err(e).context("Failed to read from keyring")
        }
    }
}

fn load_password(account_id: &str) -> Result<String> {
    if let Some(pass) = read_secret(account_id)? {
        return Ok(pass);
    }
    // Copy from the legacy service; the old entry is kept as a fallback.
    let pass = Entry::new(LEGACY_KEYRING_SERVICE, account_id)?
        .get_password()
        .context("Password not found in keyring")?;
    store_password(account_id, &pass)?;
    tracing::info!("Migrated keyring password for account {account_id}");
    Ok(pass)
}

fn store_password(account_id: &str, password: &str) -> Result<()> {
    keyring_entry(account_id)?
        .set_password(password)
        .context("Failed to store password in keyring")?;
    remember(account_id, password);
    FAILED.lock().unwrap().remove(account_id);
    Ok(())
}

fn delete_password(account_id: &str) -> Result<()> {
    SECRETS.lock().unwrap().remove(account_id);
    keyring_entry(account_id)?
        .delete_credential()
        .context("Failed to delete password from keyring")
}

/// The password of the address book.
pub fn contacts_password() -> Result<String> {
    read_secret(CONTACTS_KEY)?.context("Password not found in keyring")
}

/// Keeps the account of the address book with its password, or forgets both.
pub fn set_contacts(config: &SharedConfig, login: Option<ContactsLogin>) -> Result<()> {
    let mut cfg = config.blocking_lock();
    match &login {
        Some(login) => store_password(CONTACTS_KEY, &login.access.password)?,
        None => {
            SECRETS.lock().unwrap().remove(CONTACTS_KEY);
            match keyring_entry(CONTACTS_KEY)?.delete_credential() {
                Ok(()) | Err(keyring::Error::NoEntry) => {}
                Err(e) => return Err(e).context("Failed to delete password from keyring"),
            }
        }
    }
    cfg.contacts = login.map(|mut l| {
        l.access.password.clear();
        l
    });
    save_config(&cfg)
}

// -- Tauri command helpers --

pub fn add_account(config: &SharedConfig, mut account: AccountConfig) -> Result<Vec<AccountConfig>> {
    let password = std::mem::take(&mut account.pass);
    if password.is_empty() {
        anyhow::bail!("Password is required");
    }
    account.rules.clear();
    let mut cfg = config.blocking_lock();
    store_password(&account.id, &password)?;
    account.tag = rule_store::unique_tag(&account.label, cfg.accounts.iter().map(|a| a.tag.as_str()));
    cfg.accounts.push(account);
    save_config(&cfg)?;
    Ok(cfg.accounts.clone())
}

/// What the settings window may change of an account; everything else (tag, the answer about the
/// old inbox) stays as it is.
fn apply_edit(existing: &mut AccountConfig, mut account: AccountConfig) {
    existing.label = std::mem::take(&mut account.label);
    existing.server = std::mem::take(&mut account.server);
    existing.port = account.port;
    existing.security = account.security;
    existing.allow_invalid_certs = account.allow_invalid_certs;
    existing.user = std::mem::take(&mut account.user);
    existing.mailbox = std::mem::take(&mut account.mailbox);
    existing.disabled = account.disabled;
    existing.archive_folder = account.archive_folder.trim().to_string();
    existing.smtp = account.smtp.clone();
    existing.address = account.address.trim().to_string();
    existing.display_name = account.display_name.trim().to_string();
}

pub fn update_account(
    config: &SharedConfig,
    account: AccountConfig,
) -> Result<Vec<AccountConfig>> {
    let mut cfg = config.blocking_lock();
    if let Some(existing) = cfg.accounts.iter_mut().find(|a| a.id == account.id) {
        if !account.pass.is_empty() {
            store_password(&account.id, &account.pass)?;
        }
        apply_edit(existing, account);
    }
    save_config(&cfg)?;
    Ok(cfg.accounts.clone())
}

/// The answer to "what about the old inbox": `before` is the fixed day to hide everything older
/// than, or `None` to show everything.
pub fn set_old_choice(config: &SharedConfig, account_id: &str, before: Option<i64>) -> Result<Vec<AccountConfig>> {
    let mut cfg = config.blocking_lock();
    let account = cfg.accounts.iter_mut().find(|a| a.id == account_id).context("Account not found")?;
    account.old_asked = true;
    account.old_before = before;
    save_config(&cfg)?;
    Ok(cfg.accounts.clone())
}

/// Renames an account's tag and moves all its rules along.
pub fn rename_tag(config: &SharedConfig, account_id: &str, tag: &str) -> Result<Vec<AccountConfig>> {
    let tag = tag.trim();
    rule_store::validate_tag(tag)?;
    let mut cfg = config.blocking_lock();
    if cfg.accounts.iter().any(|a| a.tag == tag && a.id != account_id) {
        anyhow::bail!("Tag '{tag}' is already used by another account");
    }
    let account = cfg.accounts.iter_mut().find(|a| a.id == account_id).context("Account not found")?;
    let old = std::mem::replace(&mut account.tag, tag.to_string());
    rule_store::rename_tag(&mut cfg.rules, &old, tag);
    save_rules(&cfg)?;
    save_config(&cfg)?;
    Ok(cfg.accounts.clone())
}

pub fn get_rules(config: &SharedConfig) -> Vec<DetectionRule> {
    config.blocking_lock().rules.clone()
}

/// Adds a rule (empty id) or replaces the one with the same id.
pub fn save_rule(config: &SharedConfig, rule: DetectionRule) -> Result<Vec<DetectionRule>> {
    CompiledRule::compile(&rule)?;
    let mut cfg = config.blocking_lock();
    rule_store::check_unique_label(&cfg.rules, &rule)?;
    rule_store::upsert(&mut cfg.rules, rule);
    save_rules(&cfg)?;
    Ok(cfg.rules.clone())
}

pub fn preview_import(config: &SharedConfig, json: &str) -> Result<Vec<rule_store::ImportItem>> {
    let incoming = rule_store::parse_import(json)?;
    Ok(rule_store::preview_import(&config.blocking_lock().rules, incoming))
}

/// Imports the rules named in `labels`; new ones are checked by `tags`.
pub fn apply_import(config: &SharedConfig, json: &str, labels: &[String], tags: &[String]) -> Result<Vec<DetectionRule>> {
    let mut incoming = rule_store::parse_import(json)?;
    incoming.retain(|r| labels.contains(&r.label));
    let mut cfg = config.blocking_lock();
    rule_store::apply_import(&mut cfg.rules, incoming, tags);
    save_rules(&cfg)?;
    Ok(cfg.rules.clone())
}

pub fn delete_rule(config: &SharedConfig, id: &str) -> Result<Vec<DetectionRule>> {
    let mut cfg = config.blocking_lock();
    cfg.rules.retain(|r| r.id != id);
    save_rules(&cfg)?;
    Ok(cfg.rules.clone())
}

/// Every rule of the account `from` checks the account `to` too.
pub fn assign_rules(config: &SharedConfig, from: &str, to: &str) -> Result<Vec<DetectionRule>> {
    let mut cfg = config.blocking_lock();
    if !cfg.accounts.iter().any(|a| a.tag == to) {
        anyhow::bail!("No account has the tag '{to}'");
    }
    rule_store::add_tag(&mut cfg.rules, from, to);
    save_rules(&cfg)?;
    Ok(cfg.rules.clone())
}

/// No rule names the account `tag` any longer.
pub fn unassign_rules(config: &SharedConfig, tag: &str) -> Result<Vec<DetectionRule>> {
    let mut cfg = config.blocking_lock();
    rule_store::remove_tag(&mut cfg.rules, tag);
    save_rules(&cfg)?;
    Ok(cfg.rules.clone())
}

/// Moves a rule up (`-1`) or down (`1`); the first matching rule wins.
pub fn move_rule(config: &SharedConfig, id: &str, delta: i32) -> Result<Vec<DetectionRule>> {
    let mut cfg = config.blocking_lock();
    let from = cfg.rules.iter().position(|r| r.id == id).context("Rule not found")?;
    let to = (from as i64 + delta as i64).clamp(0, cfg.rules.len() as i64 - 1) as usize;
    let rule = cfg.rules.remove(from);
    cfg.rules.insert(to, rule);
    save_rules(&cfg)?;
    Ok(cfg.rules.clone())
}

pub fn remove_account(config: &SharedConfig, id: &str) -> Result<Vec<AccountConfig>> {
    let mut cfg = config.blocking_lock();
    if let Some(tag) = cfg.accounts.iter().find(|a| a.id == id).map(|a| a.tag.clone()) {
        rule_store::remove_tag(&mut cfg.rules, &tag);
        save_rules(&cfg)?;
    }
    cfg.accounts.retain(|a| a.id != id);
    let _ = delete_password(id);
    save_config(&cfg)?;
    Ok(cfg.accounts.clone())
}

pub fn get_api_config(config: &SharedConfig) -> ApiConfig {
    config.blocking_lock().api.clone()
}

pub async fn get_api_config_async(config: &SharedConfig) -> ApiConfig {
    config.lock().await.api.clone()
}

pub fn set_api_config(config: &SharedConfig, api: ApiConfig) -> Result<()> {
    if api.port < 1024 {
        anyhow::bail!("Port must be between 1024 and 65535");
    }
    if let Some(bad) = api.allowed_links.iter().find(|p| !p.trim().starts_with("https://")) {
        anyhow::bail!("Allowed link must start with https:// – '{bad}'");
    }
    let mut cfg = config.blocking_lock();
    cfg.api = api;
    save_config(&cfg)
}

/// `""` switches the shortcut off; the default is stored explicitly too.
pub fn set_shortcut(config: &SharedConfig, keys: &str) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.shortcut = Some(keys.trim().to_string());
    save_config(&cfg)
}

pub fn set_inbox_days(config: &SharedConfig, days: u32) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.inbox_days = Some(days);
    save_config(&cfg)
}

/// Every action a mail can offer. Exits (the mail leaves the inbox):
/// archive, file, delete. Marks (it stays): keep, read, noise.
pub const ALL_ACTIONS: [&str; 6] = ["archive", "keep", "file", "delete", "read", "noise"];
/// Offered when nothing is configured: all but delete and read.
/// No "read" by default: the inbox is a transit station, a mail leaves it instead of being
/// marked read ("read" can still be switched on in the settings).
pub const DEFAULT_ACTIONS: [&str; 4] = ["archive", "keep", "file", "noise"];

/// Keeps the user's order, drops unknown names and duplicates. Older settings are carried over:
/// keeping replaces both "task" (made a task) and "pin".
pub fn clean_actions(actions: Vec<String>) -> Vec<String> {
    let mut clean: Vec<String> = vec![];
    for a in actions {
        let a = if a == "task" || a == "pin" { "keep".to_string() } else { a };
        if ALL_ACTIONS.contains(&a.as_str()) && !clean.contains(&a) {
            clean.push(a);
        }
    }
    clean
}

pub fn set_actions(config: &SharedConfig, actions: Vec<String>) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.actions = Some(clean_actions(actions));
    save_config(&cfg)
}

/// A filing target: mails go to `folder` (a name, or a full path such as
/// `Folders/Receipts`); the folder is created on first use.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct Category {
    pub id: String,
    pub name: String,
    pub folder: String,
    /// CSS colour, e.g. `#3b82f6`.
    pub color: String,
}

pub fn default_categories() -> Vec<Category> {
    vec![Category { id: "info".into(), name: "Info".into(), folder: "Info".into(), color: "#3b82f6".into() }]
}

pub fn set_categories(config: &SharedConfig, categories: Vec<Category>) -> Result<()> {
    let mut cfg = config.blocking_lock();
    let mut clean: Vec<Category> = vec![];
    for mut c in categories {
        c.name = c.name.trim().to_string();
        c.folder = c.folder.trim().trim_matches('/').to_string();
        if c.folder.is_empty() {
            c.folder = c.name.clone();
        }
        if c.name.is_empty() || c.id.is_empty() || clean.iter().any(|x| x.id == c.id) {
            continue;
        }
        clean.push(c);
    }
    cfg.categories = Some(clean);
    save_config(&cfg)
}

pub fn set_window_form(config: &SharedConfig, form: &str, side: &str) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.window_form = (form != "popup").then(|| form.to_string());
    cfg.sidebar_side = (side != "auto").then(|| side.to_string());
    save_config(&cfg)
}

pub fn set_send_wait(config: &SharedConfig, seconds: u32) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.send_wait = Some(seconds.min(MAX_SEND_WAIT));
    save_config(&cfg)
}

pub fn set_mark_read_on_open(config: &SharedConfig, on: bool) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.mark_read_on_open = Some(on);
    save_config(&cfg)
}

pub fn set_density(config: &SharedConfig, density: &str) -> Result<()> {
    anyhow::ensure!(["compact", "normal", "full"].contains(&density), "Unknown density: {density}");
    let mut cfg = config.blocking_lock();
    cfg.density = Some(density.to_string());
    save_config(&cfg)
}

pub fn set_language(config: &SharedConfig, code: &str) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.language = Some(code.to_string());
    save_config(&cfg)
}

pub fn set_appearance(config: &SharedConfig, appearance: serde_json::Value) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.appearance = Some(appearance);
    save_config(&cfg)
}

/// `None` removes the correction for this sender.
pub fn set_sender_kind(config: &SharedConfig, addr: &str, bulk: Option<bool>) -> Result<()> {
    let mut cfg = config.blocking_lock();
    match bulk {
        Some(b) => cfg.senders.insert(addr.to_lowercase(), if b { "bulk" } else { "person" }.into()),
        None => cfg.senders.remove(&addr.to_lowercase()),
    };
    save_config(&cfg)
}

/// The corrections as `address → is bulk`.
pub fn sender_kinds(config: &AppConfig) -> std::collections::HashMap<String, bool> {
    config.senders.iter().map(|(a, k)| (a.clone(), k == "bulk")).collect()
}

pub fn set_notifications(config: &SharedConfig, on: bool) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.notifications = Some(on);
    save_config(&cfg)
}

pub fn set_notify_aside(config: &SharedConfig, on: bool) -> Result<()> {
    let mut cfg = config.blocking_lock();
    cfg.notify_aside = Some(on);
    save_config(&cfg)
}

const API_TOKEN_KEY: &str = "api-token";

fn new_token() -> String {
    format!("{}{}", uuid::Uuid::new_v4().simple(), uuid::Uuid::new_v4().simple())
}

/// Returns the API token, creating one on first use.
pub fn api_token() -> Result<String> {
    if let Some(token) = cached(API_TOKEN_KEY) {
        return Ok(token);
    }
    // Only a missing token is created anew; a locked keyring must not replace
    // the token that scripts use.
    match read_secret(API_TOKEN_KEY)? {
        Some(token) => Ok(token),
        None => regenerate_api_token(),
    }
}

pub fn regenerate_api_token() -> Result<String> {
    let token = new_token();
    store_password(API_TOKEN_KEY, &token)?;
    Ok(token)
}

pub fn get_accounts(config: &SharedConfig) -> Vec<AccountConfig> {
    config.blocking_lock().accounts.clone()
}

/// Load all accounts from config, injecting passwords from keyring.
/// Blocking, at start; the running app uses [`accounts_with_passwords_in`].
pub fn load_accounts_with_passwords() -> Result<Vec<AccountConfig>> {
    let mut accounts = load_config()?.accounts;
    accounts.retain(|a| !a.disabled);
    for account in &mut accounts {
        account.pass = load_password(&account.id).unwrap_or_default();
    }
    Ok(accounts)
}

/// The accounts of the running app (kept in memory) with their passwords – without reading
/// config.json and rules.json again on every mail action. Secrets come from the in-memory cache
/// after the first read.
pub async fn accounts_with_passwords_in(config: &SharedConfig) -> Result<Vec<AccountConfig>> {
    let mut accounts = config.lock().await.accounts.clone();
    accounts.retain(|a| !a.disabled);
    off_thread(move || {
        for account in &mut accounts {
            account.pass = load_password(&account.id).unwrap_or_default();
        }
        Ok(accounts)
    })
    .await
}


/// Fills in the stored password if the dialog left it blank (existing account).
pub fn with_stored_password(mut account: AccountConfig) -> Result<AccountConfig> {
    if account.pass.is_empty() {
        account.pass = load_password(&account.id).context("Enter the password")?;
    }
    Ok(account)
}

#[cfg(test)]
mod tests {
    #[test]
    fn test_old_actions_are_carried_over() {
        let old = ["archive", "task", "file", "pin", "noise", "read"].map(String::from).to_vec();
        assert_eq!(clean_actions(old), ["archive", "keep", "file", "noise", "read"]);
        assert_eq!(clean_actions(vec!["keep".into(), "task".into(), "x".into()]), ["keep"]);
        assert_eq!(clean_actions(vec!["archive".into(), "pin".into()]), ["archive", "keep"]);
    }

    use super::*;

    #[test]
    fn test_stored_folder_names_become_readable() {
        let mut cfg = AppConfig { accounts: vec![AccountConfig { archive_folder: "B&APw-ro".into(), ..Default::default() }], ..Default::default() };
        readable_folders(&mut cfg);
        assert_eq!((cfg.accounts[0].archive_folder.as_str(), cfg.accounts[0].mailbox.as_str()), ("Büro", "INBOX"));
    }

    fn temp_dir(name: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("maillet-test-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn test_writes_atomically_and_keeps_the_previous_version() {
        let dir = temp_dir("atomic");
        let path = dir.join("config.json");
        write_atomic(&path, br#"{"accounts":[{"id":"a","label":"Eins","server":"s","port":993,"user":"u","mailbox":"INBOX"}]}"#).unwrap();
        write_atomic(&path, br#"{"accounts":[]}"#).unwrap();
        assert!(read_config(&path).unwrap().accounts.is_empty());
        assert_eq!(read_config(&prev_path(&path)).unwrap().accounts[0].label, "Eins");
        assert!(!dir.join("config.json.tmp").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_an_unreadable_config_is_kept_and_the_previous_one_used() {
        let dir = temp_dir("broken");
        let path = dir.join("config.json");
        write_atomic(&path, br#"{"accounts":[{"id":"a","label":"Eins","server":"s","port":993,"user":"u","mailbox":"INBOX"}]}"#).unwrap();
        write_atomic(&path, br#"{"accounts":[{"id":"a","label":"Zwei","server":"s","port":993,"user":"u","mailbox":"INBOX"}]}"#).unwrap();
        std::fs::write(&path, "{ kaputt").unwrap();
        assert_eq!(read_config(&path).unwrap().accounts[0].label, "Eins", "the previous version");
        assert_eq!(std::fs::read_to_string(dir.join("config.json.broken")).unwrap(), "{ kaputt");
        assert_eq!(read_config(&path).unwrap().accounts[0].label, "Eins", "and in place again");

        // Without a previous version: empty, but the broken file stays for repair.
        let lone = temp_dir("lone").join("config.json");
        std::fs::write(&lone, "{ kaputt").unwrap();
        assert!(read_config(&lone).unwrap().accounts.is_empty());
        assert!(lone.with_extension("json.broken").exists());
        let _ = std::fs::remove_dir_all(&dir);
        let _ = std::fs::remove_dir_all(lone.parent().unwrap());
    }

    #[test]
    fn test_old_inbox_choice_is_kept_when_the_account_is_edited() {
        let mut existing = AccountConfig { id: "a".into(), label: "Eins".into(), old_asked: true, old_before: Some(20_000), ..Default::default() };
        // The settings window sends the account without the choice; it stays.
        apply_edit(&mut existing, AccountConfig { id: "a".into(), label: "Zwei".into(), ..Default::default() });
        assert_eq!((existing.label.as_str(), existing.old_asked, existing.old_before), ("Zwei", true, Some(20_000)));
    }

    #[test]
    fn test_drops_removed_tray_people_only() {
        // Until 0.7 the tray could count only people; now it counts what "In view" shows.
        let cfg: AppConfig = serde_json::from_str(r#"{"accounts":[],"tray_people_only":true,"language":"de"}"#).unwrap();
        assert_eq!(cfg.language.as_deref(), Some("de"));
        assert!(!serde_json::to_string(&cfg).unwrap().contains("tray_people_only"), "the next save removes it");
    }

    #[test]
    fn test_ignores_removed_sender_filter() {
        let cfg: AppConfig = serde_json::from_str(
            r#"{"accounts":[{"id":"a","label":"A","server":"s","port":993,"user":"u","mailbox":"INBOX","sender_filter":["*@x.de"]}]}"#,
        )
        .unwrap();
        assert_eq!(cfg.accounts[0].label, "A");
        assert!(!serde_json::to_string(&cfg).unwrap().contains("sender_filter"));
    }
}
