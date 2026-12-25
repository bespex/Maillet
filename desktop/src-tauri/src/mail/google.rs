//! What Gmail needs said when it refuses the sign-in: it only takes app passwords, and drops them all when the
//! Google password changes. Its own answer ("Invalid credentials") names neither.

/// Gmail, also with an address of one's own (Google Workspace).
fn is_google(server: &str) -> bool {
    let host = server.trim().to_ascii_lowercase();
    ["gmail.com", "googlemail.com"].iter().any(|d| host.strip_suffix(d).is_some_and(|rest| rest.is_empty() || rest.ends_with('.')))
}

/// The likely reason in place of the answer of the server, if it is Google's and about the password. `refused`: the
/// server said no, it was not the network.
pub fn refused(server: &str, refused: bool, answer: &str) -> Option<anyhow::Error> {
    let low = answer.to_lowercase();
    if !refused || !is_google(server) || !["credentials", "password", "authenticationfailed"].iter().any(|w| low.contains(w)) {
        return None;
    }
    tracing::warn!("{server} refused the sign-in: {answer}");
    Some(anyhow::anyhow!(crate::base::i18n::t("acc.google_refused", &[])))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_names_the_likely_reason_only_for_a_password_google_refused() {
        let no = "no response: [AUTHENTICATIONFAILED] Invalid credentials (Failure)";
        let said = refused("imap.gmail.com", true, no).unwrap().to_string();
        assert_eq!(said, crate::base::i18n::t("acc.google_refused", &[]));
        assert!(refused("smtp.gmail.com", true, "permanent error (535): 5.7.8 Username and Password not accepted").is_some());
        assert!(refused("imap.gmail.com", true, "[ALERT] Too many simultaneous connections").is_none());
        assert!(refused("imap.gmail.com", false, "password").is_none(), "the network");
        assert!(refused("imap.mailbox.example", true, no).is_none());
        assert!(refused("imap.notgmail.com", true, no).is_none());
    }
}
