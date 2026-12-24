//! Whose mails are from a person whatever their headers say: the user's corrections of the
//! person/bulk detection, per sender address, and the contacts of the address book.

use std::collections::{HashMap, HashSet};
use std::sync::RwLock;

use super::parse::is_noreply;

/// `true` = bulk ("Nebenbei"), `false` = person. Keys are lowercase addresses.
#[derive(Default)]
pub struct SenderKinds {
    corrected: RwLock<HashMap<String, bool>>,
    contacts: RwLock<HashSet<String>>,
}

impl SenderKinds {
    pub fn new(map: HashMap<String, bool>) -> Self {
        let corrected = map.into_iter().map(|(k, v)| (k.to_lowercase(), v)).collect();
        Self { corrected: RwLock::new(corrected), contacts: RwLock::default() }
    }

    /// The user's own word comes first. A contact who writes through a mailing list or a newsletter
    /// tool (club, landlord, school) is a person; a noreply address of a contact is not (A49).
    pub fn get(&self, addr: &str) -> Option<bool> {
        let addr = addr.trim().to_lowercase();
        let corrected = self.corrected.read().unwrap().get(&addr).copied();
        corrected.or_else(|| (self.contacts.read().unwrap().contains(&addr) && !is_noreply(&addr)).then_some(false))
    }

    /// `None` removes the correction.
    pub fn set(&self, addr: &str, bulk: Option<bool>) {
        let mut map = self.corrected.write().unwrap();
        match bulk {
            Some(b) => map.insert(addr.to_lowercase(), b),
            None => map.remove(&addr.to_lowercase()),
        };
    }

    /// The addresses of all contacts, lower case.
    pub fn set_contacts(&self, addresses: HashSet<String>) {
        *self.contacts.write().unwrap() = addresses;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn contacts_are_people_unless_the_user_says_otherwise() {
        let kinds = SenderKinds::new(HashMap::from([("Shop@example.org".to_string(), true)]));
        assert_eq!(kinds.get("club@example.org"), None);
        kinds.set_contacts(["club@example.org", "shop@example.org", "noreply@club.example"].map(String::from).into());
        assert_eq!(kinds.get("Club@Example.org"), Some(false));
        assert_eq!(kinds.get("shop@example.org"), Some(true));
        assert_eq!(kinds.get("noreply@club.example"), None);
        kinds.set("shop@example.org", None);
        assert_eq!(kinds.get("shop@example.org"), Some(false));
    }
}
