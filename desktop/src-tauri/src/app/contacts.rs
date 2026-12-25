//! The address book over CardDAV (T147), only read: suggestions while writing, mails of contacts
//! come into view, a warning when a stranger uses the name of a contact (as on the phone, A49).
//! One account of its own, apart from the mail accounts, with `bespex-dav` of the kit.
//!
//! What was read is kept in `contacts.json` in the data folder, so that the next start knows it at
//! once and asks only for what changed. Accounts another app has set up are offered (T179): their
//! password is read only after the click, and Maillet keeps a copy of its own. The other way round
//! [`publish`] writes down the accounts of Maillet, without their passwords.

use std::collections::HashSet;
use std::path::PathBuf;
use std::sync::{Condvar, Mutex, MutexGuard};
use std::time::{Duration, Instant};

use bespex_dav::providers::{Provider, ProviderList, Providers};
use bespex_dav::{find, Account, Cards, Contact, Error, Kind};
use bespex_spexlet::{accounts, place};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tauri::{async_runtime, AppHandle, Emitter, Manager, State};

use super::AppState;
use crate::base::config::{self, AppConfig, ContactsLogin};
use crate::base::log;

/// How often the address book is read again, how soon after a failure, and while the keyring is locked.
const REREAD: Duration = Duration::from_secs(60 * 60);
const RETRY: Duration = Duration::from_secs(5 * 60);
const LOCKED: Duration = Duration::from_secs(10);
const FILE: &str = "contacts.json";
const PROVIDERS: &str = "dav-providers-v1.json";

/// A mail address of a contact.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct Person {
    name: String,
    /// Lower case.
    address: String,
}

/// What is kept in [`FILE`]; of another account it is ignored.
#[derive(Serialize, Deserialize)]
struct Saved {
    address: String,
    user: String,
    read_at: i64,
    cards: Cards,
}

#[derive(Default)]
struct Inner {
    login: Option<ContactsLogin>,
    cards: Cards,
    /// What stands on them.
    contacts: Vec<Contact>,
    people: Vec<Person>,
    read_at: Option<i64>,
    /// Address books that did not answer the last time.
    missed: Vec<String>,
    /// Why the last read failed; the windows have a sentence for each (`set.contacts.problem_…`).
    problem: Option<&'static str>,
    reading: bool,
    /// The keyring is locked.
    waiting: bool,
    /// When to read next; `None`: now.
    next: Option<Instant>,
    /// Counts the changes of the account: a read begun before one no longer matters.
    version: u64,
}

pub struct Contacts {
    inner: Mutex<Inner>,
    wake: Condvar,
    providers: Providers,
}

impl Contacts {
    fn lock(&self) -> MutexGuard<'_, Inner> {
        self.inner.lock().unwrap_or_else(|e| e.into_inner())
    }

    /// What the last run knew, without network and keyring.
    pub fn load(config: &AppConfig) -> Self {
        let mut inner = Inner { login: config.contacts.clone(), ..Inner::default() };
        if let Some((login, saved)) = inner.login.as_ref().zip(read_saved()) {
            if saved.address == login.access.address && saved.user == login.access.user {
                inner.contacts = saved.cards.contacts();
                inner.people = people(&inner.contacts);
                inner.cards = saved.cards;
                inner.read_at = Some(saved.read_at);
            }
        }
        let kept = config::config_dir().ok().map(|d| d.join(PROVIDERS));
        Self { inner: Mutex::new(inner), wake: Condvar::new(), providers: Providers::load(kept) }
    }

    pub fn addresses(&self) -> HashSet<String> {
        self.lock().people.iter().map(|p| p.address.clone()).collect()
    }

    /// The tool `find_contact`: from what was read last, so also without a connection.
    pub fn find(&self, ask: &find::Ask) -> Result<Value, (&'static str, String)> {
        let st = self.lock();
        if st.login.is_none() {
            return Err(("no_contacts", "no address book is connected in Maillet".into()));
        }
        if st.read_at.is_none() {
            return Err(("offline", "the address book could not be read yet".into()));
        }
        find::answer(&st.contacts, ask).map_err(|e| ("bad_request", e))
    }
}

/// Every mail address once, by the name of its contact.
fn people(contacts: &[Contact]) -> Vec<Person> {
    let mut seen = HashSet::new();
    let mut all = vec![];
    for c in contacts {
        for address in &c.emails {
            let address = address.trim().to_lowercase();
            if address.contains('@') && seen.insert(address.clone()) {
                // One without a name is called by its address.
                let name = if c.name.contains('@') { String::new() } else { c.name.clone() };
                all.push(Person { name, address });
            }
        }
    }
    all
}

// ---------------------------------------------------------------- The file

fn file() -> Option<PathBuf> {
    Some(dirs::data_dir()?.join("maillet").join(FILE))
}

fn read_saved() -> Option<Saved> {
    let text = std::fs::read(file()?).ok()?;
    serde_json::from_slice(&text).map_err(|e| tracing::warn!("{FILE} is not readable: {e}")).ok()
}

fn save(saved: &Saved) -> anyhow::Result<()> {
    use std::io::Write;
    use std::os::unix::fs::{DirBuilderExt, OpenOptionsExt};
    let Some(path) = file() else { return Ok(()) };
    if let Some(dir) = path.parent() {
        std::fs::DirBuilder::new().recursive(true).mode(0o700).create(dir)?;
    }
    let new = path.with_extension("json.new");
    let _ = std::fs::remove_file(&new);
    let mut out = std::fs::OpenOptions::new().write(true).create_new(true).mode(0o600).open(&new)?;
    out.write_all(&serde_json::to_vec(saved)?)?;
    out.sync_all()?;
    std::fs::rename(new, path)?;
    Ok(())
}

fn forget_saved() {
    if let Some(path) = file() {
        let _ = std::fs::remove_file(path);
    }
}

// ---------------------------------------------------------------- Reading

fn word(e: &Error) -> &'static str {
    match e {
        Error::Address(_) => "address",
        Error::Network(_) => "network",
        Error::Unauthorized => "unauthorized",
        Error::NotFound(_) => "not_found",
        Error::Status { .. } | Error::Answer(_) => "server",
    }
}

fn note(app: &AppHandle, level: &'static str, text: String) {
    tracing::info!("address book: {text}");
    log::event(app, "contacts", "CardDAV", level, text);
}

/// Let the mail list and the windows know the contacts.
fn apply(app: &AppHandle) {
    let state = app.state::<AppState>();
    state.kinds.set_contacts(app.state::<Contacts>().addresses());
    state.store.reclassify_all(&state.kinds);
    let _ = app.emit("contacts-changed", ());
}

fn status_changed(app: &AppHandle) {
    let _ = app.emit("contacts-status", ());
}

/// Reads the address book on a thread of its own: at the start, from time to time and when asked to.
pub fn follow(app: AppHandle) {
    std::thread::spawn(move || {
        let state = app.state::<Contacts>();
        if let Err(e) = state.providers.refresh() {
            tracing::info!("dav providers: {e}");
        }
        loop {
            let (login, mut cards, version) = {
                let mut st = state.lock();
                loop {
                    let wait = match (&st.login, st.next) {
                        (None, _) => REREAD,
                        (_, Some(next)) => next.saturating_duration_since(Instant::now()),
                        (_, None) => Duration::ZERO,
                    };
                    if wait.is_zero() {
                        break;
                    }
                    st = state.wake.wait_timeout(st, wait).unwrap_or_else(|e| e.into_inner()).0;
                }
                let Some(login) = st.login.clone() else { continue };
                (login, st.cards.clone(), st.version)
            };
            // A locked keyring would ask for its password out of nowhere.
            if config::keyring_locked() {
                let mut st = state.lock();
                st.waiting = true;
                st.next = Some(Instant::now() + LOCKED);
                drop(st);
                status_changed(&app);
                continue;
            }
            {
                let mut st = state.lock();
                (st.waiting, st.reading) = (false, true);
            }
            status_changed(&app);
            let read = match config::contacts_password() {
                Ok(password) => {
                    let account = Account { password, ..login.access.clone() };
                    cards.refresh(&account).map_err(|e| (word(&e), e.to_string()))
                }
                Err(e) => Err(("keyring", format!("{e:#}"))),
            };
            let mut st = state.lock();
            if st.version != version {
                // Another account by now.
                continue;
            }
            st.reading = false;
            st.next = Some(Instant::now() + if read.is_ok() { REREAD } else { RETRY });
            match read {
                Ok(missed) => {
                    let now = chrono::Utc::now().timestamp();
                    for m in &missed {
                        note(&app, "error", format!("{}: {}", m.name, m.error));
                    }
                    st.missed = missed.into_iter().map(|m| m.name).collect();
                    st.problem = None;
                    st.read_at = Some(now);
                    st.contacts = cards.contacts();
                    let people = people(&st.contacts);
                    let changed = st.people != people;
                    st.people = people;
                    st.cards = cards.clone();
                    let saved = Saved { address: login.access.address, user: login.access.user, read_at: now, cards };
                    // Under the lock: an account removed meanwhile takes its file along.
                    if let Err(e) = save(&saved) {
                        tracing::error!("{FILE} not written: {e:#}");
                    }
                    drop(st);
                    if changed {
                        apply(&app);
                    }
                }
                Err((problem, text)) => {
                    if st.problem != Some(problem) {
                        note(&app, "error", text);
                    }
                    st.problem = Some(problem);
                    drop(st);
                }
            }
            status_changed(&app);
        }
    });
}

// ---------------------------------------------------------------- The account

/// Sign in and see whether there is an address book: quick, the contacts follow in the background.
fn check(account: &Account) -> Result<(), Error> {
    let (client, home) = account.address_books()?;
    let none = || Error::NotFound("address book".into());
    let books = client.collections(&home.ok_or_else(none)?)?;
    books.iter().any(|c| c.kind == Kind::AddressBook).then_some(()).ok_or_else(none)
}

fn host(address: &str) -> String {
    let rest = address.split("://").last().unwrap_or(address);
    rest.split('/').next().unwrap_or(rest).to_string()
}

/// Keeps an account that was checked, in place of the one before.
fn keep(app: &AppHandle, account: Account, provider: Option<&Provider>) -> Result<(), String> {
    let login = ContactsLogin {
        name: provider.map_or_else(|| host(&account.address), |p| p.name.clone()),
        provider: provider.map(|p| p.id.clone()),
        access: account,
    };
    let state = app.state::<Contacts>();
    let mut st = state.lock();
    config::set_contacts(&app.state::<AppState>().config, Some(login.clone())).map_err(|e| failed(app, "keyring", format!("{e:#}")))?;
    let same = st.login.as_ref().is_some_and(|l| l.access.address == login.access.address && l.access.user == login.access.user);
    let version = st.version + 1;
    if same {
        *st = Inner { login: Some(login), version, problem: None, next: None, reading: true, waiting: false, ..std::mem::take(&mut *st) };
    } else {
        forget_saved();
        *st = Inner { login: Some(login), version, reading: true, ..Inner::default() };
    }
    drop(st);
    state.wake.notify_all();
    apply(app);
    publish(app);
    Ok(())
}

fn failed(app: &AppHandle, word: &str, text: String) -> String {
    note(app, "error", text);
    word.into()
}

async fn aside(app: AppHandle, work: impl FnOnce(&AppHandle) -> Result<(), String> + Send + 'static) -> Result<Value, String> {
    let run = move || {
        work(&app)?;
        Ok(status(&app))
    };
    async_runtime::spawn_blocking(run).await.map_err(|e| e.to_string())?
}

/// `provider` as chosen in the form; without one `server`, else the domain of the address is tried.
#[tauri::command]
pub async fn contacts_connect(app: AppHandle, address: String, provider: Option<String>, server: String, user: String, password: String) -> Result<Value, String> {
    aside(app, move |app| {
        let list = app.state::<Contacts>().providers.current();
        let provider = provider.and_then(|id| list.by_id(&id).cloned());
        let (typed, user) = sign_in(&address, provider.as_ref(), &server, &user);
        let found = Account::find(&typed, provider.as_ref(), &user, &password, check);
        let (account, ()) = found.map_err(|e| failed(app, word(&e), e.to_string()))?;
        keep(app, account, provider.as_ref())
    })
    .await
}

/// Where to look, and the login name.
fn sign_in(address: &str, provider: Option<&Provider>, server: &str, user: &str) -> (String, String) {
    let or = |a: &str, b: &str| if a.trim().is_empty() { b.trim().to_string() } else { a.trim().to_string() };
    match provider {
        Some(p) => (address.trim().into(), p.user_for(address).unwrap_or_else(|| address.trim().into())),
        None => (or(server, address), or(user, address)),
    }
}

#[tauri::command]
pub async fn contacts_password(app: AppHandle, password: String) -> Result<Value, String> {
    aside(app, move |app| {
        let contacts = app.state::<Contacts>();
        let login = contacts.lock().login.clone().ok_or("gone")?;
        let account = Account { password, ..login.access };
        check(&account).map_err(|e| failed(app, word(&e), e.to_string()))?;
        let list = contacts.providers.current();
        keep(app, account, login.provider.as_deref().and_then(|id| list.by_id(id)))
    })
    .await
}

/// Use the account another app has set up: only now its password is read.
#[tauri::command]
pub async fn contacts_take(app: AppHandle, from: String, id: String) -> Result<Value, String> {
    aside(app, move |app| {
        let list = app.state::<Contacts>().providers.current();
        let offer = offered().into_iter().find(|a| a.app == from && a.id == id).ok_or("gone")?;
        let secret = || keyring::Entry::new(&offer.secret.service, &offer.secret.user)?.get_password();
        let password = secret().map_err(|e| match e {
            keyring::Error::NoEntry => "gone".to_string(),
            e => failed(app, "keyring", e.to_string()),
        })?;
        let provider = offer.provider.as_deref().and_then(|id| list.by_id(id));
        let account = access(&offer, provider, password).ok_or("gone")?;
        check(&account).map_err(|e| failed(app, word(&e), e.to_string()))?;
        keep(app, account, provider)
    })
    .await
}

#[tauri::command]
pub async fn contacts_remove(app: AppHandle) -> Result<Value, String> {
    aside(app, |app| {
        let state = app.state::<Contacts>();
        let mut st = state.lock();
        config::set_contacts(&app.state::<AppState>().config, None).map_err(|e| failed(app, "keyring", format!("{e:#}")))?;
        forget_saved();
        *st = Inner { version: st.version + 1, ..Inner::default() };
        drop(st);
        apply(app);
        publish(app);
        Ok(())
    })
    .await
}

#[tauri::command]
pub async fn contacts_read(app: AppHandle) -> Result<Value, String> {
    aside(app, |app| {
        let state = app.state::<Contacts>();
        let mut st = state.lock();
        st.next = None;
        st.reading = st.login.is_some();
        drop(st);
        state.wake.notify_all();
        Ok(())
    })
    .await
}

#[tauri::command]
pub fn contacts_people(contacts: State<Contacts>) -> Vec<Person> {
    contacts.lock().people.clone()
}

#[tauri::command]
pub fn contacts_providers(contacts: State<Contacts>) -> Vec<Value> {
    let list = contacts.providers.current();
    let row = |p: &Provider| {
        json!({ "id": p.id, "name": p.name, "domains": p.domains, "note": p.note.as_ref().map(|n| json!({ "de": n.de, "en": n.en })),
            "app_password_link": p.links.app_password, "docs_link": p.links.docs })
    };
    list.by_name().into_iter().map(row).collect()
}

#[tauri::command]
pub async fn contacts_status(app: AppHandle) -> Result<Value, String> {
    aside(app, |_| Ok(())).await
}

fn status(app: &AppHandle) -> Value {
    let contacts = app.state::<Contacts>();
    let list = contacts.providers.current();
    let offers = offers(&offered(), &list);
    let st = contacts.lock();
    let state = match () {
        _ if st.waiting => "waiting",
        _ if st.reading => "reading",
        _ if st.problem.is_some() => "error",
        _ => "ok",
    };
    let newer = st.login.as_ref().filter(|_| st.problem == Some("unauthorized")).and_then(|l| offers.iter().find(|o| o.user == l.access.user));
    json!({
        "account": st.login.as_ref().map(|l| json!({ "name": l.name, "provider": l.provider, "user": l.access.user,
            "server": host(l.access.contacts.as_ref().unwrap_or(&l.access.address)) })),
        "state": state, "problem": st.problem, "people": st.people.len(), "read_at": st.read_at, "missed": st.missed,
        "newer": newer, "offers": offers,
    })
}

// ---------------------------------------------------------------- Shared accounts

fn offered() -> Vec<accounts::Account> {
    place::config_dir().map(|dir| accounts::offered(&dir, "maillet", "carddav")).unwrap_or_default()
}

/// An account of another app, as the window shows it.
#[derive(Debug, Clone, PartialEq, Serialize)]
struct Offer {
    app: String,
    id: String,
    name: String,
    user: String,
}

/// Those with an address book, as far as their description tells.
fn offers(all: &[accounts::Account], list: &ProviderList) -> Vec<Offer> {
    let row = |a: &accounts::Account| {
        let provider = a.provider.as_deref().and_then(|id| list.by_id(id));
        let account = access(a, provider, String::new())?;
        let name = provider.map_or_else(|| host(&account.address), |p| p.name.clone());
        Some(Offer { app: a.app.clone(), id: a.id.clone(), name, user: account.user })
    };
    all.iter().filter_map(row).collect()
}

fn access(a: &accounts::Account, provider: Option<&Provider>, password: String) -> Option<Account> {
    let (address, user) = match a.services.iter().find(|s| s.kind == "carddav") {
        Some(s) => (s.at.clone(), a.user.clone()),
        // Set up there for something else: the provider says the rest.
        None => {
            let p = provider?;
            let user = a.addresses.first().and_then(|m| p.user_for(m)).unwrap_or_else(|| a.user.clone());
            (p.contacts().unwrap_or(&p.caldav.url).to_string(), user)
        }
    };
    Some(Account { address, contacts: None, user, password })
}

/// Writes down the accounts of Maillet for the other apps, on the side.
pub fn publish(app: &AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || {
        let list = own_accounts(&app.state::<AppState>().config.blocking_lock());
        let Some(dir) = place::config_dir() else { return };
        if let Err(e) = accounts::publish(&dir, "maillet", &list) {
            tracing::warn!("accounts.json not written: {e}");
        }
    });
}

fn own_accounts(config: &AppConfig) -> Vec<accounts::Account> {
    use accounts::{Secret, Service};
    let entry = |id: &str, provider: Option<String>, user: &str, addresses: Vec<String>, services: Vec<Service>| accounts::Account {
        app: "maillet".into(),
        id: id.into(),
        provider,
        user: user.into(),
        addresses,
        services,
        secret: Secret { service: config::KEYRING_SERVICE.into(), user: id.into() },
        more: Default::default(),
    };
    let service = |kind: &str, at: String| Service { kind: kind.into(), at };
    let providers = crate::mail::providers::current();
    // Signing in to Microsoft leaves no password that another app could use.
    let mails = config.accounts.iter().filter(|a| !a.disabled && !a.is_retired()).map(|a| {
        let address = a.sender_address().ok();
        let provider = address.as_deref().and_then(|m| providers.find(m)).filter(|p| p.imap.host == a.server).map(|p| p.id.clone());
        let mut services = vec![service("imap", format!("{}:{}", a.server, a.port))];
        if a.smtp.is_set() {
            services.push(service("smtp", format!("{}:{}", a.smtp.server, a.smtp.port)));
        }
        entry(&a.id, provider, &a.user, address.into_iter().collect(), services)
    });
    let contacts = config.contacts.iter().map(|l| {
        let at = l.access.contacts.as_ref().unwrap_or(&l.access.address).clone();
        let addresses = Some(l.access.user.clone()).filter(|u| u.contains('@'));
        entry(config::CONTACTS_KEY, l.provider.clone(), &l.access.user, addresses.into_iter().collect(), vec![service("carddav", at)])
    });
    mails.chain(contacts).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::base::config::AccountConfig;

    fn list() -> std::sync::Arc<ProviderList> {
        Providers::load(None).current()
    }

    fn account(v: Value) -> accounts::Account {
        let mut all = json!({ "app": "daylet", "id": "d", "user": "anna@mailbox.org", "secret": { "service": "s", "user": "u" } });
        all.as_object_mut().unwrap().extend(v.as_object().unwrap().clone());
        serde_json::from_value(all).unwrap()
    }

    #[test]
    fn every_address_counts_once_by_the_name_of_its_contact() {
        let card = |lines: &str| json!(["1", format!("BEGIN:VCARD\r\nVERSION:3.0\r\n{lines}END:VCARD\r\n")]);
        let cards: Cards = serde_json::from_value(json!({ "read": true, "books": { "b": { "tag": null, "cards": {
            "1": card("FN:Lea Meier\r\nEMAIL:Lea@Example.org\r\nEMAIL:lea@work.example\r\n"),
            "2": card("FN:Zoe\r\nEMAIL:lea@example.org\r\n"),
            "3": card("EMAIL:shop@example.org\r\n"),
            "4": card("FN:Tom\r\nTEL:1\r\n"),
        } } } })).unwrap();
        let person = |name: &str, address: &str| Person { name: name.into(), address: address.into() };
        assert_eq!(people(&cards.contacts()), [person("Lea Meier", "lea@example.org"), person("Lea Meier", "lea@work.example"), person("", "shop@example.org")]);
    }

    #[test]
    fn people_are_found_as_soon_as_the_address_book_was_read() {
        let contacts = Contacts::load(&AppConfig::default());
        let ask: find::Ask = serde_json::from_value(json!({ "query": "lea", "fields": ["emails"] })).unwrap();
        assert_eq!(contacts.find(&ask).unwrap_err().0, "no_contacts");
        let access = Account { address: "https://dav.example.org/".into(), contacts: None, user: "anna".into(), password: String::new() };
        contacts.lock().login = Some(ContactsLogin { name: "x".into(), provider: None, access });
        assert_eq!(contacts.find(&ask).unwrap_err().0, "offline");
        let lea = Contact { uid: Some("1".into()), name: "Lea".into(), emails: vec!["lea@example.org".into()], phones: vec!["1".into()], ..Default::default() };
        {
            let mut st = contacts.lock();
            (st.contacts, st.read_at) = (vec![lea], Some(1));
        }
        assert_eq!(contacts.find(&ask).unwrap(), json!({ "total": 1, "items": [{ "id": "1", "name": "Lea", "emails": ["lea@example.org"] }] }));
    }

    #[test]
    fn the_form_says_where_to_look() {
        let list = list();
        let of = |a: &str, p: Option<&str>, s: &str, u: &str| sign_in(a, p.and_then(|id| list.by_id(id)), s, u);
        let pair = |a: &str, b: &str| (a.to_string(), b.to_string());
        // What stood in hidden fields does not count.
        assert_eq!(of(" anna@mailbox.org", Some("mailbox-org"), "x", "y"), pair("anna@mailbox.org", "anna@mailbox.org"));
        assert_eq!(of("a@example.org", None, "", " "), pair("a@example.org", "a@example.org"));
        assert_eq!(of("a@example.org", None, "https://dav.example.org/", "anna"), pair("https://dav.example.org/", "anna"));
    }

    #[test]
    fn accounts_of_other_apps_are_offered_if_they_have_an_address_book() {
        let list = list();
        let with = account(json!({ "provider": "mailbox-org", "services": [{ "kind": "carddav", "at": "https://dav.example.org/x" }] }));
        let mail = account(json!({ "id": "m", "provider": "mailbox-org", "addresses": ["anna@mailbox.org"], "user": "anna", "services": [{ "kind": "imap", "at": "imap.example.org:993" }] }));
        let own = account(json!({ "id": "o", "services": [{ "kind": "carddav", "at": "https://cloud.example.org/dav" }] }));
        let unknown = account(json!({ "id": "u", "provider": "gmail" }));
        let found = offers(&[with.clone(), mail.clone(), own, unknown], &list);
        let seen: Vec<_> = found.iter().map(|o| (o.id.as_str(), o.name.as_str(), o.user.as_str())).collect();
        assert_eq!(seen, [("d", "mailbox.org", "anna@mailbox.org"), ("m", "mailbox.org", "anna@mailbox.org"), ("o", "cloud.example.org", "anna@mailbox.org")]);
        let provider = list.by_id("mailbox-org");
        assert_eq!(access(&with, provider, "x".into()).unwrap().address, "https://dav.example.org/x");
        assert_eq!(access(&mail, provider, "x".into()).unwrap().address, provider.unwrap().caldav.url);
    }

    #[test]
    fn maillet_names_its_accounts_but_never_a_password() {
        let mail = AccountConfig { id: "m1".into(), user: "anna@mailbox.org".into(), server: "imap.mailbox.org".into(), pass: "geheim".into(), ..Default::default() };
        let off = AccountConfig { id: "m2".into(), disabled: true, ..mail.clone() };
        let access = Account { address: "https://dav.mailbox.org/".into(), contacts: None, user: "anna@mailbox.org".into(), password: "geheim".into() };
        let contacts = Some(ContactsLogin { name: "mailbox.org".into(), provider: Some("mailbox-org".into()), access });
        let config = AppConfig { accounts: vec![mail, off], contacts, ..Default::default() };
        let own = own_accounts(&config);
        assert_eq!(own.iter().map(|a| a.id.as_str()).collect::<Vec<_>>(), ["m1", "contacts"]);
        assert_eq!(own[1].services[0].at, "https://dav.mailbox.org/");
        assert!(!serde_json::to_string(&own).unwrap().contains("geheim"));
        assert!(!serde_json::to_string(&config.contacts).unwrap().contains("geheim"));
    }
}
