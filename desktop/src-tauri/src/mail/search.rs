//! Searching on the server: what was typed becomes an IMAP SEARCH.

use serde::Deserialize;

/// Mails must contain all words (sender, recipients, subject; with `in_text` the text too).
#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default)]
pub struct Query {
    pub words: Vec<String>,
    /// Parts of the sender's name or address.
    pub from: Vec<String>,
    /// Only mails received before this day (days since 1970-01-01).
    pub before: Option<i64>,
    pub in_text: bool,
}

/// How a server takes text beyond ASCII.
#[derive(Clone, Copy, PartialEq)]
pub enum Text {
    /// As a literal sent without waiting (`LITERAL+`, `LITERAL-`), the correct form.
    Literal,
    /// Between quotes, for the servers that know nothing better.
    Quoted,
}

impl Query {
    /// Without control characters and blanks: nothing typed can end the command.
    fn clean(list: &[String]) -> Vec<String> {
        list.iter().map(|w| w.chars().filter(|c| !c.is_control()).take(100).collect::<String>().trim().to_string()).filter(|w| !w.is_empty()).take(10).collect()
    }

    pub fn is_empty(&self) -> bool {
        Self::clean(&self.words).is_empty() && Self::clean(&self.from).is_empty()
    }

    pub fn is_ascii(&self) -> bool {
        self.words.iter().chain(&self.from).all(|w| w.is_ascii())
    }

    /// The criteria for `UID SEARCH`.
    pub fn imap(&self, text: Text) -> String {
        let value = |w: &str| {
            if w.is_ascii() || text == Text::Quoted {
                format!("\"{}\"", w.replace('\\', "\\\\").replace('"', "\\\""))
            } else {
                format!("{{{}+}}\r\n{w}", w.len())
            }
        };
        let mut out = if self.is_ascii() { String::new() } else { "CHARSET UTF-8 ".to_string() };
        out.push_str("NOT DELETED");
        for w in Self::clean(&self.words) {
            let v = value(&w);
            out.push_str(&if self.in_text { format!(" TEXT {v}") } else { format!(" OR OR SUBJECT {v} FROM {v} OR TO {v} CC {v}") });
        }
        for w in Self::clean(&self.from) {
            out.push_str(&format!(" FROM {}", value(&w)));
        }
        if let Some(day) = self.before {
            out.push_str(&format!(" BEFORE {}", super::imap::imap_date(day)));
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn words(w: &[&str]) -> Query {
        Query { words: w.iter().map(|s| s.to_string()).collect(), ..Default::default() }
    }

    #[test]
    fn test_imap_criteria() {
        let q = Query { from: vec!["anna".into()], before: Some(20_000), ..words(&["a\"b\\"]) };
        assert_eq!(q.imap(Text::Quoted), r#"NOT DELETED OR OR SUBJECT "a\"b\\" FROM "a\"b\\" OR TO "a\"b\\" CC "a\"b\\" FROM "anna" BEFORE 04-Oct-2024"#);
        let q = Query { in_text: true, ..words(&["Grüße", "x"]) };
        assert_eq!(q.imap(Text::Literal), "CHARSET UTF-8 NOT DELETED TEXT {7+}\r\nGrüße TEXT \"x\"");
        assert_eq!(q.imap(Text::Quoted), "CHARSET UTF-8 NOT DELETED TEXT \"Grüße\" TEXT \"x\"");
        assert_eq!(Query { in_text: true, ..words(&["a\r\nA1 LOGOUT"]) }.imap(Text::Quoted), "NOT DELETED TEXT \"aA1 LOGOUT\"");
        assert!(words(&[" ", "\n"]).is_empty() && !words(&["a"]).is_empty());
    }
}
