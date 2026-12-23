//! Leaving login codes and links out of a text that another program gets to read. When in doubt a
//! number goes: a summary without it is still a summary.

use regex::{Captures, Regex};
use std::sync::LazyLock;

const CODE: &str = "[code]";

static LINK_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r#"(?i)\b(https?://)([^\s/?#<>"']+)([^\s<>"']*)"#).unwrap());
/// Digits, also in groups ("123 456", "123-456"), or capitals and digits mixed ("QX7RT2").
static TOKEN_RE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"\b(?:[0-9]{2,4}(?:[ \x{00A0}-][0-9]{2,4}){1,3}|[0-9]{4,10}|[A-Z0-9]{2,6}(?:-[A-Z0-9]{2,6})+|[A-Z0-9]{4,12})\b").unwrap());
/// Words that say a code comes next to them.
static SURE_RE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)codes?\b|\botp\b|\bpin\b|\bm?tan\b|token\b|one-time|einmal(?:ig|passwort|kennwort)|passwor[dt]\b|kennwort\b").unwrap());
/// Words that also stand in ordinary mails: there only six digits count.
static MAYBE_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)verif|security|log-?in|sign.?in|bestätig|sicherheit|anmeld").unwrap());

/// `text` without the codes `known` from the rules, without what looks like a code, and with links
/// cut down to their host.
pub fn hide(text: &str, known: &[&str]) -> String {
    let mut text = LINK_RE.replace_all(text, |c: &Captures| if c[3].len() > 1 { format!("{}{}/…", &c[1], &c[2]) } else { c[0].to_string() }).into_owned();
    for value in known.iter().filter(|v| !v.contains("://")) {
        // The rules store a code without the spaces it is written with.
        let letters: Vec<String> = value.chars().filter(|c| !c.is_whitespace()).map(|c| regex::escape(&c.to_string())).collect();
        if letters.is_empty() {
            continue;
        }
        if let Ok(re) = Regex::new(&letters.join(r"\s?")) {
            text = re.replace_all(&text, CODE).into_owned();
        }
    }
    TOKEN_RE.replace_all(&text, |c: &Captures| {
        let m = c.get(0).unwrap();
        if is_code(m.as_str(), around(&text, m.start(), m.end())) { CODE.to_string() } else { m.as_str().to_string() }
    })
    .into_owned()
}

/// 60 characters before and 40 after, without what stands there.
fn around(text: &str, start: usize, end: usize) -> (&str, &str) {
    let from = text[..start].char_indices().rev().nth(59).map_or(0, |(i, _)| i);
    let to = text[end..].char_indices().nth(40).map_or(text.len(), |(i, _)| end + i);
    (&text[from..start], &text[end..to])
}

fn is_code(token: &str, (before, after): (&str, &str)) -> bool {
    let digits = token.chars().filter(char::is_ascii_digit).count();
    let near = |re: &Regex| re.is_match(before) || re.is_match(after);
    if digits == 0 {
        return false;
    }
    let year = token.len() == 4 && (token.starts_with("19") || token.starts_with("20"));
    // "24.12.2026" is no code, "PIN: 2026" is.
    if year {
        return SURE_RE.find_iter(before).last().is_some_and(|m| before[m.end()..].chars().count() < 12) && !before.ends_with(['.', '/', '-']);
    }
    near(&SURE_RE) || (digits == 6 && near(&MAYBE_RE))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn codes_and_links_go() {
        for text in [
            "Dein Code: 123456",
            "Ihr Sicherheitscode lautet 4821",
            "123 456 is your verification code",
            "G-583920 is your code",
            "Bestätigung Ihrer Anmeldung: 583920",
            "Your PIN: 2026",
            "Use token QX7RT2 to continue",
            "mTAN 48 12 93",
        ] {
            let hidden = hide(text, &[]);
            assert!(hidden.contains(CODE) && !hidden.contains(|c: char| c.is_ascii_digit()), "{hidden}");
        }
        assert_eq!(hide("Hier: https://shop.example/login?token=abc.", &[]), "Hier: https://shop.example/…");
        assert_eq!(hide("Gib ab 12 x ein", &["ab12x"]), "Gib [code] ein");
    }

    #[test]
    fn ordinary_numbers_stay() {
        for text in [
            "Rechnung 48213 über 1200 Euro",
            "Bestätigung Ihrer Buchung am 24.12.2026, Nr. 48213",
            "Treffen am 09.01.2026 um 15:00, Tel. 0170 1234567",
            "Siehe https://example.org",
            "Die Sicherheit 2026 im Blick",
        ] {
            assert_eq!(hide(text, &[]), text);
        }
    }
}
