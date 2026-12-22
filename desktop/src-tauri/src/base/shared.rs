//! Settings that every device of the user shares, kept as a mail in the folder "Maillet" of the accounts (T133, A61 of the
//! Android app; its `docs/EINSTELLUNGEN-AUF-DEM-SERVER.md` is the description). The Android app has the same rules in
//! `mailcore/.../SharedSettings.kt`; both are checked against `settings-merge-cases.json`.
//!
//! Pure apart from the [`SettingsStore`]s: no config, no IMAP here.

use serde_json::{Map, Value};
use std::collections::BTreeMap;

pub const FORMAT: &str = "maillet-settings";
pub const VERSION: i64 = 1;
pub const FOLDER: &str = "Maillet";
pub const HEADER: &str = "X-Maillet-Settings";
pub const FILE: &str = "maillet-settings.json";
/// The time of values that were there before the first exchange: anything already on the server wins over them.
pub const EPOCH: &str = "1970-01-01T00:00:00.000Z";
/// The id of the settings account's mailbox, in the shared settings.
pub const HOME: &str = "home";
/// Its address, for people; set with "home".
pub const HOME_LABEL: &str = "home.label";
/// The id of a mailbox, in its own account settings.
pub const ID: &str = "id";
/// The mail taken into focus by hand.
pub const FOCUS: &str = "focus";

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Scope {
    Global,
    Account,
}

impl Scope {
    pub fn id(self) -> &'static str {
        match self {
            Scope::Global => "global",
            Scope::Account => "account",
        }
    }
}

/// One setting with the time of its last change; `v` null means deleted.
#[derive(Debug, Clone, PartialEq)]
pub struct Entry {
    pub v: Value,
    pub t: String,
}

pub type Entries = BTreeMap<String, Entry>;

/// One settings mail as read. A newer version is not readable: its entries are left out, and nothing is written where it is.
#[derive(Debug, Clone)]
pub struct Doc {
    pub version: i64,
    pub scope: String,
    pub entries: Entries,
}

impl Doc {
    pub fn readable(&self) -> bool {
        self.version <= VERSION
    }
}

/// Whether a folder name is the settings folder (also as `Folders/Maillet` on Proton or `INBOX.Maillet`).
pub fn is_settings_folder(name: &str) -> bool {
    name.rsplit(['/', '.']).next().is_some_and(|last| last.eq_ignore_ascii_case(FOLDER))
}

// ---------------------------------------------------------------- time

pub fn now() -> String {
    let d = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default();
    stamp(d.as_millis() as i64)
}

/// `YYYY-MM-DDTHH:MM:SS.mmmZ` of milliseconds since 1970.
pub fn stamp(ms: i64) -> String {
    let (days, rest) = (ms.div_euclid(86_400_000), ms.rem_euclid(86_400_000));
    let (y, m, d) = civil(days);
    let s = rest / 1000;
    format!("{y:04}-{m:02}-{d:02}T{:02}:{:02}:{:02}.{:03}Z", s / 3600, s / 60 % 60, s % 60, rest % 1000)
}

/// The date of a day since 1970-01-01 (Howard Hinnant's algorithm).
pub fn civil(days: i64) -> (i64, u32, u32) {
    let z = days + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z.rem_euclid(146_097);
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    (yoe + era * 400 + i64::from(m <= 2), m, d)
}

// ---------------------------------------------------------------- values

/// The value in canonical form: no spaces, object keys sorted by UTF-16 units, only `"`, `\` and control characters
/// escaped. Written here and not by serde_json, whose key order depends on its features.
pub fn canonical(v: &Value) -> String {
    let mut out = String::new();
    write(&mut out, v);
    out
}

fn utf16_cmp(a: &str, b: &str) -> std::cmp::Ordering {
    a.encode_utf16().cmp(b.encode_utf16())
}

fn write(out: &mut String, v: &Value) {
    match v {
        Value::Null => out.push_str("null"),
        Value::Bool(b) => out.push_str(if *b { "true" } else { "false" }),
        Value::Number(n) => match (n.as_i64(), n.as_u64(), n.as_f64()) {
            (Some(i), _, _) => out.push_str(&i.to_string()),
            (_, Some(u), _) => out.push_str(&u.to_string()),
            (_, _, Some(f)) if f.fract() == 0.0 && f.abs() < 9.0e15 => out.push_str(&(f as i64).to_string()),
            _ => out.push_str(&n.to_string()),
        },
        Value::String(s) => quote(out, s),
        Value::Array(a) => {
            out.push('[');
            for (i, x) in a.iter().enumerate() {
                if i > 0 {
                    out.push(',');
                }
                write(out, x);
            }
            out.push(']');
        }
        Value::Object(o) => {
            let mut keys: Vec<&String> = o.keys().collect();
            keys.sort_by(|a, b| utf16_cmp(a, b));
            out.push('{');
            for (i, k) in keys.into_iter().enumerate() {
                if i > 0 {
                    out.push(',');
                }
                quote(out, k);
                out.push(':');
                write(out, &o[k]);
            }
            out.push('}');
        }
    }
}

fn quote(out: &mut String, s: &str) {
    out.push('"');
    for c in s.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out.push('"');
}

pub fn same_value(a: &Value, b: &Value) -> bool {
    canonical(a) == canonical(b)
}

// ---------------------------------------------------------------- merging

/// The entry that wins: the later time, on a tie the larger value in canonical form.
pub fn winner<'a>(a: &'a Entry, b: &'a Entry) -> &'a Entry {
    if a.t != b.t {
        return if a.t > b.t { a } else { b };
    }
    if utf16_cmp(&canonical(&a.v), &canonical(&b.v)) != std::cmp::Ordering::Less { a } else { b }
}

pub fn merge<'a>(states: impl IntoIterator<Item = &'a Entries>) -> Entries {
    let mut out = Entries::new();
    for s in states {
        for (k, e) in s {
            let w = match out.get(k) {
                Some(old) => winner(old, e).clone(),
                None => e.clone(),
            };
            out.insert(k.clone(), w);
        }
    }
    out
}

pub fn same_entries(a: &Entries, b: &Entries) -> bool {
    a.len() == b.len() && a.iter().all(|(k, e)| b.get(k).is_some_and(|x| x.t == e.t && same_value(&x.v, &e.v)))
}

/// The known entries with the device's changes: a `current` value that differs from what is known gets the time `now`, a
/// key that the device `manages` and no longer has becomes null. Without `known` (the first exchange of this scope) the
/// present values get [`EPOCH`], so that what is on the server already wins.
pub fn track(known: Option<&Entries>, current: &BTreeMap<String, Value>, manages: impl Fn(&str) -> bool, now: &str) -> Entries {
    let mut out = known.cloned().unwrap_or_default();
    let stamp = if known.is_none() { EPOCH } else { now };
    for (k, v) in current {
        if v.is_null() {
            continue;
        }
        if out.get(k).is_none_or(|e| !same_value(&e.v, v)) {
            out.insert(k.clone(), Entry { v: v.clone(), t: stamp.to_string() });
        }
    }
    if let Some(known) = known {
        for (k, e) in known {
            if manages(k) && !e.v.is_null() && current.get(k).is_none_or(Value::is_null) {
                out.insert(k.clone(), Entry { v: Value::Null, t: now.to_string() });
            }
        }
    }
    out
}

// ---------------------------------------------------------------- the focus

/// The mail taken into focus by hand, as all devices share it: `{"id": Message-ID without <>, "from": sender}`; none when
/// its sender was put under "Nebenbei" after it was chosen: the later decision wins (A61).
pub fn focus(global: &Entries) -> Option<Value> {
    let e = global.get(FOCUS)?;
    let from = e.v.get("id")?.as_str().and(e.v.get("from").and_then(Value::as_str)).unwrap_or_default().to_lowercase();
    if let Some(s) = global.get(&format!("sender/addr:{from}")) {
        if s.v.get("box").and_then(Value::as_str) == Some("aside") && s.t >= e.t {
            return None;
        }
    }
    e.v.get("id").is_some().then(|| e.v.clone())
}

// ---------------------------------------------------------------- JSON

pub fn entries_to_json(entries: &Entries) -> Value {
    let mut o = Map::new();
    for (k, e) in entries {
        o.insert(k.clone(), serde_json::json!({ "v": e.v, "t": e.t }));
    }
    Value::Object(o)
}

pub fn entries_from_json(v: Option<&Value>) -> Entries {
    let mut out = Entries::new();
    if let Some(Value::Object(o)) = v {
        for (k, e) in o {
            let Some(t) = e.get("t").and_then(Value::as_str).filter(|t| !t.is_empty()) else { continue };
            out.insert(k.clone(), Entry { v: e.get("v").cloned().unwrap_or(Value::Null), t: t.to_string() });
        }
    }
    out
}

pub fn to_text(scope: Scope, entries: &Entries) -> String {
    let doc = serde_json::json!({ "format": FORMAT, "version": VERSION, "scope": scope.id(), "entries": entries_to_json(entries) });
    serde_json::to_string_pretty(&doc).unwrap_or_default()
}

/// A settings document, or `None` when the text is not one.
pub fn parse(text: &str) -> Option<Doc> {
    let o: Value = serde_json::from_str(text).ok()?;
    if o.get("format").and_then(Value::as_str) != Some(FORMAT) {
        return None;
    }
    let version = o.get("version").and_then(Value::as_i64).filter(|v| *v > 0)?;
    let entries = if version <= VERSION { entries_from_json(o.get("entries")) } else { Entries::new() };
    Some(Doc { version, scope: o.get("scope").and_then(Value::as_str).unwrap_or_default().to_string(), entries })
}

// ---------------------------------------------------------------- exchange

/// Where one account keeps its settings mails.
pub trait SettingsStore {
    /// The device's own id of the account: the key of what the device knows about it.
    fn local(&self) -> &str;
    /// The address of the account, for people: shown where the settings account is named.
    fn label(&self) -> &str;
    /// The settings mails of `scope` in the folder "Maillet", by an id that `delete` understands.
    async fn read(&self, scope: Scope) -> anyhow::Result<Vec<(u32, Doc)>>;
    /// A short mark of the folder "Maillet" that changes with every settings mail written or deleted there.
    async fn mark(&self) -> anyhow::Result<String>;
    async fn write(&self, scope: Scope, entries: &Entries) -> anyhow::Result<()>;
    async fn delete(&self, scope: Scope, ids: &[u32]) -> anyhow::Result<()>;
}

#[derive(Debug, Clone, Default)]
pub struct Known {
    pub global: Option<Entries>,
    /// By the device's own account id.
    pub accounts: BTreeMap<String, Entries>,
    /// The mailbox where the device last saw the shared settings.
    pub seen: Option<String>,
    /// The [`SettingsStore::mark`] of each account after the last exchange, by the device's own account id.
    pub marks: BTreeMap<String, String>,
}

impl Known {
    pub fn to_json(&self) -> Value {
        let mut o = Map::new();
        if let Some(g) = &self.global {
            o.insert("global".into(), entries_to_json(g));
        }
        o.insert("accounts".into(), Value::Object(self.accounts.iter().map(|(k, e)| (k.clone(), entries_to_json(e))).collect()));
        if let Some(s) = &self.seen {
            o.insert("seen".into(), Value::String(s.clone()));
        }
        o.insert("marks".into(), Value::Object(self.marks.iter().map(|(k, v)| (k.clone(), Value::String(v.clone()))).collect()));
        Value::Object(o)
    }

    pub fn from_json(v: &Value) -> Self {
        let accounts = match v.get("accounts") {
            Some(Value::Object(o)) => o.iter().map(|(k, e)| (k.clone(), entries_from_json(Some(e)))).collect(),
            _ => BTreeMap::new(),
        };
        let seen = v.get("seen").and_then(Value::as_str).map(str::to_string);
        let marks = match v.get("marks") {
            Some(Value::Object(o)) => o.iter().filter_map(|(k, v)| v.as_str().map(|s| (k.clone(), s.to_string()))).collect(),
            _ => BTreeMap::new(),
        };
        Known { global: v.get("global").map(|g| entries_from_json(Some(g))), accounts, seen, marks }
    }
}

/// The device's values; `accounts` by its own account id, "home" in `global` as the id of a mailbox.
#[derive(Debug, Clone, Default)]
pub struct Current {
    pub global: BTreeMap<String, Value>,
    pub accounts: BTreeMap<String, BTreeMap<String, Value>>,
    /// "home" was chosen by hand just now: it wins, also when it names the account the device had before.
    pub chosen: bool,
}

#[derive(Debug, Clone)]
pub struct Outcome {
    pub global: Entries,
    pub accounts: BTreeMap<String, Entries>,
    /// The mailbox id of the settings account.
    pub home: Option<String>,
    /// The device's account that is the settings account.
    pub home_account: Option<String>,
    /// The address of the settings account, for people.
    pub home_label: Option<String>,
    /// The settings account is not set up on this device: nothing shared was written.
    pub home_missing: bool,
    /// The mailbox id of each account, by the device's own account id.
    pub ids: BTreeMap<String, String>,
    pub errors: BTreeMap<String, String>,
    /// The mailbox where the shared settings were seen or written now; keep it in [`Known::seen`].
    pub seen: Option<String>,
}

impl Outcome {
    pub fn known(&self, before: &Known) -> Known {
        let mut accounts = before.accounts.clone();
        accounts.extend(self.accounts.clone());
        Known { global: Some(self.global.clone()), accounts, seen: self.seen.clone(), marks: before.marks.clone() }
    }
}

/// Whether the device has changes of its own that the last exchange did not carry: then an exchange is due even when no
/// folder "Maillet" changed. Without a known state it always is.
pub fn pending(known: &Known, current: &Current, manages_global: impl Fn(&str) -> bool, manages_account: impl Fn(&str) -> bool) -> bool {
    let Some(g) = &known.global else { return true };
    if current.chosen {
        return true;
    }
    let stamp = "9999-12-31T23:59:59.999Z";
    if !same_entries(g, &track(Some(g), &current.global, |k| manages_global(k) && k != HOME && k != HOME_LABEL, stamp)) {
        return true;
    }
    current.accounts.iter().any(|(id, values)| match known.accounts.get(id) {
        None => true,
        Some(k) => !same_entries(k, &track(Some(k), values, |x| manages_account(x) && x != ID, stamp)),
    })
}

fn str_of(e: Option<&Entry>) -> Option<String> {
    e.and_then(|e| e.v.as_str()).map(str::to_string)
}

/// Merges the device's entries with those read. At a device's first exchange of a scope what is on the server wins for
/// every key it has, whatever the times say: two devices that start with their own values should not end up with a mix.
fn combine(tracked: &Entries, read: &[&Entries], first: bool) -> Entries {
    if !first || read.is_empty() {
        return merge(std::iter::once(tracked).chain(read.iter().copied()));
    }
    let server = merge(read.iter().copied());
    let own: Entries = tracked.iter().filter(|(k, _)| !server.contains_key(*k)).map(|(k, e)| (k.clone(), e.clone())).collect();
    merge([&server, &own])
}

/// Reads, merges and writes back one scope of one account. The account settings always get the mailbox id: made here with
/// the time [`EPOCH`], so that two devices that make one at once agree on the same one at their next exchange.
async fn exchange<S: SettingsStore>(s: &S, scope: Scope, tracked: &Entries, first: bool, new_id: &impl Fn() -> String) -> anyhow::Result<Entries> {
    let docs = s.read(scope).await?;
    if docs.iter().any(|(_, d)| !d.readable()) {
        return Ok(tracked.clone());
    }
    let read: Vec<&Entries> = docs.iter().map(|(_, d)| &d.entries).collect();
    let mut merged = combine(tracked, &read, first);
    if scope == Scope::Account && !merged.get(ID).is_some_and(|e| e.v.is_string()) {
        merged.insert(ID.into(), Entry { v: Value::String(new_id()), t: EPOCH.into() });
    }
    if docs.is_empty() && merged.is_empty() {
        return Ok(merged);
    }
    if docs.len() != 1 || !same_entries(&docs[0].1.entries, &merged) {
        s.write(scope, &merged).await?;
        if !docs.is_empty() {
            s.delete(scope, &docs.iter().map(|(id, _)| *id).collect::<Vec<_>>()).await?;
        }
    }
    Ok(merged)
}

/// One exchange of the settings of all accounts, in the order of "Abgleich" and "Das Einstellungs-Konto" of the
/// description. Errors of one account leave that account's known state.
///
/// A mailbox is known by the id in its own account settings ([`ID`]), made once by the first device: the same on every
/// device whatever address, server or login it is set up with. "home" names the settings account by that id.
pub async fn run<S: SettingsStore>(
    known: &Known,
    current: &Current,
    stores: &[S],
    manages_global: impl Fn(&str) -> bool,
    manages_account: impl Fn(&str) -> bool,
    now: &str,
    new_id: impl Fn() -> String,
) -> Outcome {
    let mut errors = BTreeMap::new();
    let mut accounts = BTreeMap::new();
    let mut ids = BTreeMap::new();
    let empty = BTreeMap::new();
    for s in stores {
        let a = s.local().to_string();
        let tracked = track(known.accounts.get(&a), current.accounts.get(&a).unwrap_or(&empty), |k| manages_account(k) && k != ID, now);
        let merged = match exchange(s, Scope::Account, &tracked, !known.accounts.contains_key(&a), &new_id).await {
            Ok(m) => m,
            Err(e) => {
                errors.insert(a.clone(), format!("{e:#}"));
                tracked
            }
        };
        if let Some(id) = str_of(merged.get(ID)) {
            ids.insert(a.clone(), id);
        }
        accounts.insert(a, merged);
    }
    // "home" changes only by a new choice, never by its absence; its label goes with it.
    let mut global = track(known.global.as_ref(), &current.global, |k| manages_global(k) && k != HOME && k != HOME_LABEL, now);
    if current.chosen {
        if let Some(h) = current.global.get(HOME) {
            global.insert(HOME.into(), Entry { v: h.clone(), t: now.into() });
        }
    }
    let chosen = global.get(HOME).is_some_and(|e| e.t == now);
    let mut found: Vec<(usize, Vec<(u32, Doc)>)> = vec![];
    for (i, s) in stores.iter().enumerate() {
        match s.read(Scope::Global).await {
            Ok(docs) if !docs.is_empty() => found.push((i, docs)),
            Ok(_) => {}
            Err(e) => {
                errors.insert(s.local().to_string(), format!("{e:#}"));
            }
        }
    }
    let out = |global: Entries, home: Option<String>, home_account: Option<String>, home_label: Option<String>, home_missing: bool, errors: BTreeMap<String, String>, seen: Option<String>| Outcome {
        global,
        accounts: accounts.clone(),
        home,
        home_account,
        home_label,
        home_missing,
        ids: ids.clone(),
        errors,
        seen,
    };
    if found.iter().any(|(_, docs)| docs.iter().any(|(_, d)| !d.readable())) {
        let (home, label) = (str_of(global.get(HOME)), str_of(global.get(HOME_LABEL)));
        return out(global, home, None, label, false, errors, known.seen.clone());
    }
    let read: Vec<&Entries> = found.iter().flat_map(|(_, docs)| docs.iter().map(|(_, d)| &d.entries)).collect();
    global = combine(&global, &read, known.global.is_none());
    let named = str_of(global.get(HOME));
    // Before mailbox ids, "home" held the address of the account.
    let names = |s: &S, n: &str| ids.get(s.local()).is_some_and(|id| id == n) || (n.contains('@') && s.label().eq_ignore_ascii_case(n));
    let target = match &named {
        // An address the device does not know: the account where the mail lies is meant.
        Some(n) => stores.iter().position(|s| names(s, n)).or_else(|| if n.contains('@') { found.first().map(|(i, _)| *i) } else { None }),
        None => found.first().map(|(i, _)| *i).or_else(|| stores.iter().position(|s| ids.contains_key(s.local()))),
    };
    let Some(target) = target else {
        let label = str_of(global.get(HOME_LABEL)).or_else(|| named.clone());
        return out(global, named.clone(), None, label, named.is_some(), errors, known.seen.clone());
    };
    let t = &stores[target];
    let id = ids.get(t.local()).cloned();
    let Some(id) = id.filter(|_| !errors.contains_key(t.local())) else {
        return out(global, named, Some(t.local().into()), Some(t.label().into()), false, errors, known.seen.clone());
    };
    // The mail was here and is gone: another device moved it to an account this one does not have. Making it anew would
    // undo that again and again; only a choice made here does (A61).
    if found.is_empty() && !chosen && known.seen.as_deref() == Some(id.as_str()) {
        return out(global, named, None, None, true, errors, known.seen.clone());
    }
    if named.as_deref() != Some(id.as_str()) {
        // A choice made by itself (no settings account yet) is as old as can be, so that any choice made by hand wins.
        let at = if named.is_none() { EPOCH } else { now };
        global.insert(HOME.into(), Entry { v: Value::String(id.clone()), t: at.into() });
    }
    if named.as_deref() != Some(id.as_str()) || chosen || !global.contains_key(HOME_LABEL) {
        global.insert(HOME_LABEL.into(), Entry { v: Value::String(t.label().into()), t: now.into() });
    }
    let only = match found.as_slice() {
        [(i, docs)] if *i == target && docs.len() == 1 => Some(&docs[0].1.entries),
        _ => None,
    };
    let mut seen = if only.is_some() { Some(id.clone()) } else { known.seen.clone() };
    if only.is_none_or(|e| !same_entries(e, &global)) {
        match t.write(Scope::Global, &global).await {
            Ok(()) => {
                seen = Some(id.clone());
                for (i, docs) in &found {
                    let gone: Vec<u32> = docs.iter().map(|(n, _)| *n).collect();
                    if let Err(e) = stores[*i].delete(Scope::Global, &gone).await {
                        tracing::warn!("shared settings: could not delete old mails: {e:#}");
                    }
                }
            }
            Err(e) => {
                errors.insert(t.local().to_string(), format!("{e:#}"));
            }
        }
    }
    let label = str_of(global.get(HOME_LABEL));
    out(global, Some(id), Some(t.local().into()), label, false, errors, seen)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Mutex;

    const CASES: &str = include_str!("settings-merge-cases.json");

    #[test]
    fn canonical_form_matches_the_shared_cases() {
        let cases: Value = serde_json::from_str(CASES).unwrap();
        for (i, c) in cases["canonical"].as_array().unwrap().iter().enumerate() {
            assert_eq!(canonical(&c["value"]), c["text"].as_str().unwrap(), "case {i}");
        }
    }

    #[test]
    fn merge_matches_the_shared_cases_in_both_orders() {
        let cases: Value = serde_json::from_str(CASES).unwrap();
        for c in cases["merge"].as_array().unwrap() {
            let (a, b) = (entries_from_json(Some(&c["a"])), entries_from_json(Some(&c["b"])));
            let want = entries_from_json(Some(&c["merged"]));
            let name = c["name"].as_str().unwrap();
            assert!(same_entries(&want, &merge([&a, &b])), "{name}");
            assert!(same_entries(&want, &merge([&b, &a])), "{name} (reversed)");
        }
    }

    #[test]
    fn stamps_and_documents() {
        assert_eq!(stamp(0), EPOCH);
        assert_eq!(stamp(1_797_321_600_123), "2026-12-15T08:00:00.123Z");
        let e: Entries = [("send.wait".to_string(), Entry { v: 5.into(), t: "2026-12-16T08:00:00.000Z".into() })].into();
        let doc = parse(&to_text(Scope::Global, &e)).unwrap();
        assert!(doc.readable() && same_entries(&doc.entries, &e));
        assert!(!parse(r#"{"format":"maillet-settings","version":2}"#).unwrap().readable());
        assert!(parse(r#"{"format":"other","version":1}"#).is_none());
        assert!(is_settings_folder("Folders/Maillet") && is_settings_folder("INBOX.maillet") && !is_settings_folder("Mailletter"));
    }

    #[test]
    fn a_later_aside_for_the_sender_ends_the_focus() {
        let at = |t: &str| t.to_string();
        let mut g: Entries = [(FOCUS.to_string(), Entry { v: serde_json::json!({ "id": "m1@x", "from": "a@x" }), t: at("2026-12-16T08:00:00.000Z") })].into();
        assert!(focus(&g).is_some());
        g.insert("sender/addr:a@x".into(), Entry { v: serde_json::json!({ "box": "aside" }), t: at("2026-12-16T07:00:00.000Z") });
        assert!(focus(&g).is_some(), "chosen after the sender went aside");
        g.insert("sender/addr:a@x".into(), Entry { v: serde_json::json!({ "box": "aside" }), t: at("2026-12-16T09:00:00.000Z") });
        assert!(focus(&g).is_none());
        g.insert("sender/addr:a@x".into(), Entry { v: serde_json::json!({ "box": "view" }), t: at("2026-12-16T09:00:00.000Z") });
        assert!(focus(&g).is_some());
    }

    #[test]
    fn tracking_stamps_changes_and_deletions() {
        let now = "2026-12-16T10:00:00.000Z";
        let cur = |v: i64| BTreeMap::from([("send.wait".to_string(), Value::from(v))]);
        let first = track(None, &cur(5), |_| true, now);
        assert_eq!(first["send.wait"].t, EPOCH);
        assert_eq!(track(Some(&first), &cur(5), |_| true, now)["send.wait"].t, EPOCH);
        assert_eq!(track(Some(&first), &cur(20), |_| true, now)["send.wait"], Entry { v: 20.into(), t: now.into() });
        let gone = track(Some(&first), &BTreeMap::new(), |_| true, now);
        assert_eq!(gone["send.wait"], Entry { v: Value::Null, t: now.into() });
    }

    /// A mailbox in memory, as an account of a test server would be.
    #[derive(Default)]
    struct Mailbox {
        mails: Mutex<BTreeMap<u32, (Scope, Entries)>>,
        next: Mutex<u32>,
    }

    impl Mailbox {
        fn count(&self, scope: Scope) -> usize {
            self.mails.lock().unwrap().values().filter(|(s, _)| *s == scope).count()
        }
    }

    struct Box<'a> {
        local: String,
        label: String,
        mailbox: &'a Mailbox,
    }

    fn b<'a>(local: &str, label: &str, mailbox: &'a Mailbox) -> Box<'a> {
        Box { local: local.into(), label: label.into(), mailbox }
    }

    impl SettingsStore for Box<'_> {
        fn local(&self) -> &str {
            &self.local
        }
        fn label(&self) -> &str {
            &self.label
        }
        async fn read(&self, scope: Scope) -> anyhow::Result<Vec<(u32, Doc)>> {
            let m = self.mailbox.mails.lock().unwrap();
            Ok(m.iter().filter(|(_, (s, _))| *s == scope).map(|(id, (_, e))| (*id, Doc { version: 1, scope: scope.id().into(), entries: e.clone() })).collect())
        }
        async fn mark(&self) -> anyhow::Result<String> {
            Ok(format!("{}:{}", self.mailbox.next.lock().unwrap(), self.mailbox.mails.lock().unwrap().len()))
        }
        async fn write(&self, scope: Scope, entries: &Entries) -> anyhow::Result<()> {
            let mut n = self.mailbox.next.lock().unwrap();
            *n += 1;
            self.mailbox.mails.lock().unwrap().insert(*n, (scope, entries.clone()));
            Ok(())
        }
        async fn delete(&self, _: Scope, ids: &[u32]) -> anyhow::Result<()> {
            let mut m = self.mailbox.mails.lock().unwrap();
            ids.iter().for_each(|id| {
                m.remove(id);
            });
            Ok(())
        }
    }

    fn current(wait: i64, home: Option<&str>) -> Current {
        let mut global = BTreeMap::from([("send.wait".to_string(), Value::from(wait))]);
        if let Some(h) = home {
            global.insert(HOME.into(), h.into());
        }
        Current { global, accounts: BTreeMap::new(), chosen: false }
    }

    static MADE: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);

    async fn sync(k: &Known, c: &Current, stores: &[Box<'_>], now: &str) -> Outcome {
        run(k, c, stores, |k| k == "send.wait", |k| k == "archive.folder", now, || format!("id-{}", MADE.fetch_add(1, std::sync::atomic::Ordering::Relaxed))).await
    }

    #[tokio::test]
    async fn two_devices_share_and_move_their_settings() {
        let (work, private) = (Mailbox::default(), Mailbox::default());
        let desk = [b("d1", "work@example.org", &work), b("d2", "me@example.org", &private)];
        let a = sync(&Known::default(), &current(20, None), &desk, "2026-12-16T08:00:00.000Z").await;
        assert_eq!(a.home_account.as_deref(), Some("d1"));
        assert_eq!(a.home, a.ids.get("d1").cloned());
        assert_eq!(work.count(Scope::Global), 1);
        // The phone has its own ids and another address for the work mailbox: it finds it all the same.
        let phone = [b("p1", "me@example.org", &private), b("p2", "w@alias.example", &work)];
        let p = sync(&Known::default(), &current(30, None), &phone, "2026-12-16T08:05:00.000Z").await;
        assert_eq!(p.home_account.as_deref(), Some("p2"));
        assert_eq!(p.global["send.wait"].v, 20);
        let p2 = sync(&p.known(&Known::default()), &current(0, p.home.as_deref()), &phone, "2026-12-16T09:00:00.000Z").await;
        let d2 = sync(&a.known(&Known::default()), &current(20, a.home.as_deref()), &desk, "2026-12-16T09:30:00.000Z").await;
        assert_eq!(d2.global["send.wait"].v, 0);
        // The phone moves the settings to the private mailbox; the desktop follows.
        let p3 = sync(&p2.known(&Known::default()), &current(0, p2.ids.get("p1").map(String::as_str)), &phone, "2026-12-16T10:00:00.000Z").await;
        assert_eq!(p3.home_account.as_deref(), Some("p1"));
        assert_eq!((work.count(Scope::Global), private.count(Scope::Global)), (0, 1));
        let d3 = sync(&d2.known(&Known::default()), &current(0, d2.home.as_deref()), &desk, "2026-12-16T10:30:00.000Z").await;
        assert_eq!(d3.home_account.as_deref(), Some("d2"));
        // Nothing changed: nothing is written.
        let before = *private.next.lock().unwrap();
        sync(&d3.known(&Known::default()), &current(0, d3.home.as_deref()), &desk, "2026-12-16T10:31:00.000Z").await;
        assert_eq!(before, *private.next.lock().unwrap());
    }

    #[tokio::test]
    async fn only_own_changes_are_pending() {
        let work = Mailbox::default();
        let stores = [b("w", "work@example.org", &work)];
        let with = |wait: i64, home: Option<&str>, folder: &str| {
            let mut c = current(wait, home);
            c.accounts.insert("w".into(), BTreeMap::from([("archive.folder".to_string(), Value::from(folder))]));
            c
        };
        let (g, a) = (|k: &str| k == "send.wait", |k: &str| k == "archive.folder");
        assert!(pending(&Known::default(), &current(20, None), g, a));
        let r = sync(&Known::default(), &with(20, None, "Done"), &stores, "2026-12-16T08:00:00.000Z").await;
        let k = r.known(&Known::default());
        assert!(!pending(&k, &with(20, r.home.as_deref(), "Done"), g, a));
        assert!(pending(&k, &with(25, r.home.as_deref(), "Done"), g, a));
        assert!(pending(&k, &with(20, r.home.as_deref(), "Old"), g, a));
    }

    #[tokio::test]
    async fn two_accounts_with_one_address_are_two_mailboxes() {
        let (old, new) = (Mailbox::default(), Mailbox::default());
        let stores = [b("a", "me@example.org", &old), b("b", "me@example.org", &new)];
        let r = sync(&Known::default(), &current(20, None), &stores, "2026-12-16T08:00:00.000Z").await;
        assert_eq!(r.home_account.as_deref(), Some("a"));
        let m = sync(&r.known(&Known::default()), &current(20, r.ids.get("b").map(String::as_str)), &stores, "2026-12-16T08:10:00.000Z").await;
        assert_eq!(m.home_account.as_deref(), Some("b"));
        assert_eq!((old.count(Scope::Global), new.count(Scope::Global)), (0, 1));
    }

    #[tokio::test]
    async fn a_home_by_address_from_before_mailbox_ids_is_taken_over() {
        let (other, mine) = (Mailbox::default(), Mailbox::default());
        let e: Entries = [(HOME.to_string(), Entry { v: "me@example.org".into(), t: "2026-12-16T07:00:00.000Z".into() })].into();
        mine.mails.lock().unwrap().insert(100, (Scope::Global, e));
        let stores = [b("x", "other@example.org", &other), b("y", "Me@Example.org", &mine)];
        let r = sync(&Known::default(), &current(10, Some("me@example.org")), &stores, "2026-12-16T08:00:00.000Z").await;
        assert_eq!(r.home_account.as_deref(), Some("y"));
        assert_eq!(str_of(r.global.get(HOME)), r.ids.get("y").cloned());
        assert_eq!(mine.count(Scope::Global), 1);
    }

    #[tokio::test]
    async fn a_device_that_lost_the_shared_mail_does_not_make_it_again() {
        let (work, private) = (Mailbox::default(), Mailbox::default());
        let phone = [b("p1", "me@example.org", &private)];
        let p = sync(&Known::default(), &current(5, None), &phone, "2026-12-16T08:00:00.000Z").await;
        assert_eq!(private.count(Scope::Global), 1);
        // The desktop chose work by hand before; it keeps work and takes the phone's mail away.
        let desk = [b("d1", "work@example.org", &work), b("d2", "me@example.org", &private)];
        let first = sync(&Known::default(), &current(20, None), &desk, "2026-12-16T07:00:00.000Z").await;
        let chose = sync(&first.known(&Known::default()), &current(20, first.ids.get("d1").map(String::as_str)), &desk, "2026-12-16T07:30:00.000Z").await;
        let d = sync(&chose.known(&Known::default()), &current(20, chose.home.as_deref()), &desk, "2026-12-16T08:10:00.000Z").await;
        assert_eq!(d.home_account.as_deref(), Some("d1"));
        assert_eq!(private.count(Scope::Global), 0);
        // The phone does not make it again ...
        let pk = p.known(&Known::default());
        let p2 = sync(&pk, &current(5, p.home.as_deref()), &phone, "2026-12-16T08:20:00.000Z").await;
        assert!(p2.home_missing);
        assert_eq!(private.count(Scope::Global), 0);
        // ... until it is chosen there by hand.
        let mut c = current(5, p.home.as_deref());
        c.chosen = true;
        let p3 = sync(&p2.known(&pk), &c, &phone, "2026-12-16T08:30:00.000Z").await;
        assert_eq!(p3.home_account.as_deref(), Some("p1"));
        assert_eq!(private.count(Scope::Global), 1);
    }
}
