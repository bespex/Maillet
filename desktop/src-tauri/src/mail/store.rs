//! The mails in the inbox of all accounts, read or not – single source for tray and window.
//!
//! The inbox is a transit station: a mail stays listed until it leaves the inbox (done, task,
//! filed, deleted). Being read only changes how it looks.

use serde::Serialize;
use std::collections::HashMap;
use std::sync::Mutex;
use tokio::sync::watch;

use super::model::MailSummary;

#[derive(Debug, Clone, Default, PartialEq, Serialize)]
pub struct AccountMails {
    pub account_id: String,
    pub account: String,
    /// All unread mails in the inbox on the server.
    pub unread_total: usize,
    /// All mails in the inbox on the server; `mails` holds at most the newest ones.
    pub inbox_total: usize,
    /// The newest mails in the inbox, read or not, newest first.
    pub mails: Vec<MailSummary>,
    /// Kept (flagged) mails, read or not, newest first.
    pub kept: Vec<MailSummary>,
}

impl AccountMails {
    /// Mails in the inbox without a star and not from bulk senders, plus the ones not loaded
    /// (older than the newest ones): all of them still wait for a decision.
    fn undecided(&self) -> usize {
        let loaded: std::collections::HashSet<&str> = self.mails.iter().chain(self.kept.iter()).map(|m| m.id.as_str()).collect();
        let listed = self.mails.iter().filter(|m| !m.flagged && !m.bulk).count();
        listed + self.inbox_total.saturating_sub(loaded.len())
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct AccountInfo {
    pub account_id: String,
    pub account: String,
    pub unread_total: usize,
    pub inbox_total: usize,
}

/// What the window shows: per-account counts and all mails, newest first.
#[derive(Debug, Clone, Serialize)]
pub struct Snapshot {
    pub accounts: Vec<AccountInfo>,
    pub mails: Vec<MailSummary>,
    pub kept: Vec<MailSummary>,
}

pub struct MailStore {
    accounts: Mutex<HashMap<String, AccountMails>>,
    /// What "In view" in the window shows per account, as the window last reported it.
    blick: Mutex<Option<HashMap<String, usize>>>,
    /// How many mails "Nebenbei" shows, as the window last reported it.
    aside: Mutex<Option<usize>>,
    /// Bumped on every change; tray and window listen to it.
    version: watch::Sender<u64>,
}

impl Default for MailStore {
    fn default() -> Self {
        Self { accounts: Mutex::default(), blick: Mutex::default(), aside: Mutex::default(), version: watch::channel(0).0 }
    }
}

impl MailStore {
    pub fn subscribe(&self) -> watch::Receiver<u64> {
        self.version.subscribe()
    }

    fn changed(&self) {
        self.version.send_modify(|v| *v += 1);
    }

    /// Replaces the inbox list of an account after a mailbox check. Tells tray and window only if
    /// something changed: most checks (IDLE timeout every few minutes) find the same mails.
    pub fn set_account(&self, account_id: &str, account: &str, unread_total: usize, inbox_total: usize, mut mails: Vec<MailSummary>, mut kept: Vec<MailSummary>) {
        mails.sort_by_key(|m| std::cmp::Reverse(m.uid));
        kept.sort_by_key(|m| std::cmp::Reverse(m.uid));
        let entry = AccountMails { account_id: account_id.into(), account: account.into(), unread_total, inbox_total, mails, kept };
        let before = self.accounts.lock().unwrap().insert(account_id.into(), entry.clone());
        if before.as_ref() != Some(&entry) {
            self.changed();
        }
    }

    /// Mails already known for an account, by UID – kept across checks with their findings.
    pub fn known(&self, account_id: &str) -> HashMap<u32, MailSummary> {
        self.accounts
            .lock()
            .unwrap()
            .get(account_id)
            .map(|a| a.mails.iter().chain(a.kept.iter()).map(|m| (m.uid, m.clone())).collect())
            .unwrap_or_default()
    }

    /// Removes a mail that left the inbox (archived, task, filed, deleted) right away – the next
    /// check confirms it. Also from the kept ones: they live in the inbox too.
    pub fn remove(&self, account_id: &str, uid: u32) {
        let mut accounts = self.accounts.lock().unwrap();
        let Some(acc) = accounts.get_mut(account_id) else { return };
        let listed = acc.mails.iter().chain(acc.kept.iter()).find(|m| m.uid == uid).map(|m| m.seen);
        let Some(seen) = listed else { return };
        acc.mails.retain(|m| m.uid != uid);
        acc.kept.retain(|m| m.uid != uid);
        acc.inbox_total = acc.inbox_total.saturating_sub(1);
        if !seen {
            acc.unread_total = acc.unread_total.saturating_sub(1);
        }
        drop(accounts);
        self.changed();
    }

    /// Like [`Self::remove`] for many mails of one account, with a single notification.
    pub fn remove_many(&self, account_id: &str, uids: &[u32]) {
        let mut accounts = self.accounts.lock().unwrap();
        let Some(acc) = accounts.get_mut(account_id) else { return };
        let gone: std::collections::HashSet<u32> = uids.iter().copied().collect();
        let listed: Vec<&MailSummary> = acc.mails.iter().chain(acc.kept.iter()).filter(|m| gone.contains(&m.uid)).collect();
        let distinct: std::collections::HashMap<u32, bool> = listed.iter().map(|m| (m.uid, m.seen)).collect();
        // The inbox holds more mails than are listed: all of them left, listed or not.
        acc.inbox_total = acc.inbox_total.saturating_sub(uids.len());
        acc.unread_total = acc.unread_total.saturating_sub(distinct.values().filter(|seen| !**seen).count());
        acc.mails.retain(|m| !gone.contains(&m.uid));
        acc.kept.retain(|m| !gone.contains(&m.uid));
        drop(accounts);
        self.changed();
    }

    /// Keeps or unkeeps a mail right away (the star); the next check confirms it.
    pub fn set_kept(&self, account_id: &str, uid: u32, kept: bool) {
        let mut accounts = self.accounts.lock().unwrap();
        let Some(acc) = accounts.get_mut(account_id) else { return };
        let Some(mut mail) = acc.mails.iter().chain(acc.kept.iter()).find(|m| m.uid == uid).cloned() else { return };
        mail.flagged = kept;
        for m in acc.mails.iter_mut().filter(|m| m.uid == uid) {
            m.flagged = kept;
        }
        acc.kept.retain(|m| m.uid != uid);
        if kept {
            acc.kept.push(mail);
            acc.kept.sort_by_key(|m| std::cmp::Reverse(m.uid));
        }
        drop(accounts);
        self.changed();
    }

    /// Marks a mail read or unread right away; it stays in the list.
    pub fn set_seen(&self, account_id: &str, uid: u32, seen: bool) {
        let mut accounts = self.accounts.lock().unwrap();
        let Some(acc) = accounts.get_mut(account_id) else { return };
        // A kept mail may be listed twice; it counts once.
        let mut changed = false;
        for m in acc.mails.iter_mut().chain(acc.kept.iter_mut()).filter(|m| m.uid == uid && m.seen != seen) {
            m.seen = seen;
            changed = true;
        }
        if changed {
            acc.unread_total = if seen { acc.unread_total.saturating_sub(1) } else { acc.unread_total + 1 };
        }
        drop(accounts);
        if changed {
            self.changed();
        }
    }

    /// A sender was marked as person or bulk: re-flag the mails already shown.
    pub fn reclassify(&self, addr: &str, bulk: bool) {
        self.reflag(|a| a.eq_ignore_ascii_case(addr).then_some(bulk));
    }

    /// The address book changed: re-flag the mails already shown. Those of a contact that is gone
    /// stay as they are until they are read anew.
    pub fn reclassify_all(&self, kinds: &super::classify::SenderKinds) {
        self.reflag(|a| kinds.get(a));
    }

    fn reflag(&self, kind: impl Fn(&str) -> Option<bool>) {
        let mut accounts = self.accounts.lock().unwrap();
        let mut changed = false;
        for m in accounts.values_mut().flat_map(|a| a.mails.iter_mut().chain(a.kept.iter_mut())) {
            if let Some(bulk) = m.from_addr.as_deref().and_then(&kind).filter(|b| *b != m.bulk) {
                m.bulk = bulk;
                changed = true;
            }
        }
        drop(accounts);
        if changed {
            self.changed();
        }
    }

    /// Notify listeners without a data change (e.g. the tray counting mode changed).
    pub fn touch(&self) {
        self.changed();
    }

    /// The window reports how many mails "In view" shows per account. Only the window knows it
    /// exactly (answers to one's own mails and the mail in focus count there even from bulk senders).
    /// With it, how many mails "Nebenbei" shows: the tray marks them when nothing else is left.
    pub fn report_blick(&self, counts: HashMap<String, usize>, aside: usize) {
        let changed = self.blick.lock().unwrap().replace(counts.clone()) != Some(counts);
        let aside_changed = self.aside.lock().unwrap().replace(aside) != Some(aside);
        if changed || aside_changed {
            self.changed();
        }
    }

    /// Mails per account that await a decision: the number on the tray icon. As reported by the
    /// window; until it has reported, the same rule applied to the loaded mails.
    pub fn blick_counts(&self) -> HashMap<String, usize> {
        let accounts = self.accounts.lock().unwrap();
        let reported = self.blick.lock().unwrap();
        match reported.as_ref() {
            Some(counts) => accounts.keys().map(|id| (id.clone(), counts.get(id).copied().unwrap_or_else(|| accounts[id].undecided()))).collect(),
            None => accounts.iter().map(|(id, a)| (id.clone(), a.undecided())).collect(),
        }
    }

    pub fn blick_total(&self) -> usize {
        self.blick_counts().values().sum()
    }

    /// Mails under "Nebenbei": as reported by the window, until then the loaded bulk mails without a star.
    pub fn aside_total(&self) -> usize {
        if let Some(n) = *self.aside.lock().unwrap() {
            return n;
        }
        self.accounts.lock().unwrap().values().map(|a| a.mails.iter().filter(|m| m.bulk && !m.flagged).count()).sum()
    }

    pub fn clear(&self) {
        self.accounts.lock().unwrap().clear();
        self.changed();
    }

    pub fn find(&self, id: &str) -> Option<MailSummary> {
        self.accounts.lock().unwrap().values().flat_map(|a| a.mails.iter().chain(a.kept.iter())).find(|m| m.id == id).cloned()
    }

    /// Counts per account, sorted by name – without copying the mails.
    pub fn account_infos(&self) -> Vec<AccountInfo> {
        let accounts = self.accounts.lock().unwrap();
        let mut infos: Vec<AccountInfo> = accounts
            .values()
            .map(|a| AccountInfo { account_id: a.account_id.clone(), account: a.account.clone(), unread_total: a.unread_total, inbox_total: a.inbox_total })
            .collect();
        infos.sort_by(|a, b| a.account.cmp(&b.account));
        infos
    }

    pub fn snapshot(&self) -> Snapshot {
        let accounts = self.accounts.lock().unwrap();
        let mut infos: Vec<AccountInfo> = accounts
            .values()
            .map(|a| AccountInfo { account_id: a.account_id.clone(), account: a.account.clone(), unread_total: a.unread_total, inbox_total: a.inbox_total })
            .collect();
        infos.sort_by(|a, b| a.account.cmp(&b.account));
        let mut mails: Vec<MailSummary> = accounts.values().flat_map(|a| a.mails.iter().cloned()).collect();
        mails.sort_by_key(|m| std::cmp::Reverse(m.date.unwrap_or(0)));
        let mut kept: Vec<MailSummary> = accounts.values().flat_map(|a| a.kept.iter().cloned()).collect();
        kept.sort_by_key(|m| std::cmp::Reverse(m.date.unwrap_or(0)));
        Snapshot { accounts: infos, mails, kept }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mail(account: &str, uid: u32, date: i64) -> MailSummary {
        MailSummary {
            id: format!("{account}:1:{uid}"),
            account_id: account.into(),
            account: account.into(),
            uid,
            from_name: None,
            from_addr: None,
            subject: format!("Mail {uid}"),
            date: Some(date),
            preview: String::new(),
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

    fn unread_total(store: &MailStore) -> usize {
        store.account_infos().iter().map(|a| a.unread_total).sum()
    }

    #[test]
    fn test_counts_snapshot_and_remove() {
        let store = MailStore::default();
        let mut rx = store.subscribe();
        store.set_account("a", "Arbeit", 5, 8, vec![mail("a", 1, 100), mail("a", 3, 300)], vec![]);
        assert!(rx.has_changed().unwrap());
        rx.mark_unchanged();
        // The same mails again (a check without news): no event.
        store.set_account("a", "Arbeit", 5, 8, vec![mail("a", 1, 100), mail("a", 3, 300)], vec![]);
        assert!(!rx.has_changed().unwrap());
        store.set_account("p", "Privat", 1, 2, vec![mail("p", 9, 200)], vec![mail("p", 4, 50)]);
        assert_eq!(store.snapshot().kept.len(), 1);
        assert!(store.find("p:1:4").is_some());
        assert!(rx.has_changed().unwrap());
        rx.mark_unchanged();

        assert_eq!(unread_total(&store), 6);
        let snap = store.snapshot();
        assert_eq!(snap.mails.iter().map(|m| m.uid).collect::<Vec<_>>(), vec![3, 9, 1]);
        assert_eq!(snap.accounts[0].account, "Arbeit");
        assert_eq!(snap.accounts[0].inbox_total, 8);

        store.remove("a", 3);
        assert_eq!(unread_total(&store), 5);
        assert_eq!(store.snapshot().accounts[0].inbox_total, 7);
        assert!(store.find("a:1:3").is_none());
        assert!(rx.has_changed().unwrap());
        rx.mark_unchanged();

        // Unknown UID: no change, no event.
        store.remove("a", 42);
        assert!(!rx.has_changed().unwrap());
        assert_eq!(store.known("a").len(), 1);

        // A kept mail that leaves the inbox leaves the kept list too.
        store.remove("p", 4);
        assert!(store.snapshot().kept.is_empty());
    }

    #[test]
    fn test_read_mails_stay_listed() {
        let store = MailStore::default();
        store.set_account("a", "Arbeit", 2, 2, vec![mail("a", 1, 100), mail("a", 2, 200)], vec![]);
        assert_eq!(store.blick_total(), 2);

        store.set_seen("a", 1, true);
        let snap = store.snapshot();
        assert_eq!(snap.mails.len(), 2, "read, but still in the inbox");
        assert!(snap.mails.iter().find(|m| m.uid == 1).unwrap().seen);
        assert_eq!(unread_total(&store), 1);
        assert_eq!(store.blick_total(), 2, "a read mail still awaits its decision");

        // Twice is no change; back to unread counts again.
        store.set_seen("a", 1, true);
        assert_eq!(unread_total(&store), 1);
        store.set_seen("a", 1, false);
        assert_eq!(unread_total(&store), 2);

        // Leaving the inbox as a read mail does not touch the unread count.
        store.set_seen("a", 2, true);
        store.remove("a", 2);
        assert_eq!(unread_total(&store), 1);
        assert_eq!(store.snapshot().accounts[0].inbox_total, 1);
    }

    #[test]
    fn a_newsletter_of_a_contact_comes_into_view() {
        let store = MailStore::default();
        let from = |uid, address: &str| {
            let mut m = mail("a", uid, 100);
            (m.bulk, m.from_addr) = (true, Some(address.into()));
            m
        };
        store.set_account("a", "Arbeit", 2, 2, vec![from(1, "Lea@example.org"), from(2, "shop@example.org")], vec![]);
        assert_eq!(store.blick_total(), 0);
        let kinds = crate::mail::classify::SenderKinds::default();
        kinds.set_contacts(["lea@example.org".to_string()].into());
        store.reclassify_all(&kinds);
        assert_eq!(store.blick_total(), 1);
        assert!(!store.find("a:1:1").unwrap().bulk);
    }

    #[test]
    fn test_blick_counts_what_awaits_a_decision() {
        let store = MailStore::default();
        let mut bulk = mail("a", 2, 200);
        bulk.bulk = true;
        let mut starred = mail("a", 3, 300);
        starred.flagged = true;
        let mut read = mail("a", 4, 400);
        read.seen = true;
        // 4 loaded + 1 kept-only + 6 older ones not loaded: inbox_total 11.
        let kept_only = mail("a", 9, 90);
        store.set_account("a", "Arbeit", 3, 11, vec![mail("a", 1, 100), bulk, starred.clone(), read], vec![starred, kept_only]);
        // 1 (unread person) + 1 (read person) + 11 - 5 distinct loaded = 7 not loaded... the bulk mail is loaded, so not counted.
        assert_eq!(store.blick_total(), 2 + (11 - 5));
        assert_eq!(store.aside_total(), 1, "the loaded bulk mail, until the window reports");
        let mut rx = store.subscribe();
        rx.mark_unchanged();
        // The window knows better (an answer from a bulk sender counts there).
        store.report_blick(HashMap::from([("a".to_string(), 9)]), 0);
        assert_eq!(store.blick_total(), 9);
        assert_eq!(store.aside_total(), 0);
        assert!(rx.has_changed().unwrap());
        rx.mark_unchanged();
        store.report_blick(HashMap::from([("a".to_string(), 9)]), 0);
        assert!(!rx.has_changed().unwrap(), "the same report is no change");
        store.report_blick(HashMap::from([("a".to_string(), 0)]), 3);
        assert_eq!(store.blick_total(), 0);
        assert_eq!(store.aside_total(), 3);
        assert!(rx.has_changed().unwrap());
    }
}
