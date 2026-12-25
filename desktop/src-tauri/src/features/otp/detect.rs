//! Finds a one-time code in a mail without any rule: a number that stands next to words like
//! "Bestätigungscode" or "is your code". When in doubt it finds nothing. The words and the test cases
//! are shared with the Android app (`Codes.kt`, `tools/check-shared.sh`); the steps are the same there.

use regex::Regex;
use serde::Deserialize;
use std::sync::LazyLock;

use crate::mail::model::MailBody;

/// So much of the text is looked at; codes stand at the top.
const LONGEST: usize = 20_000;
/// So many characters may lie between the word and the code.
const FARTHEST: usize = 160;
/// An older code has expired, nobody waits for it any more.
pub const FRESH_SECS: i64 = 30 * 60;

#[derive(Deserialize)]
struct Words {
    sure: String,
    weak: String,
    other_code: String,
    context: String,
    hint: String,
    link: String,
    link_after: String,
    advert: String,
    meeting: String,
    number_before: String,
    number_after: String,
    entry: String,
}

struct Patterns {
    sure: Regex,
    weak: Regex,
    other_code: Regex,
    context: Regex,
    hint: Regex,
    link: Regex,
    link_after: Regex,
    advert: Regex,
    meeting: Regex,
    number_before: Regex,
    number_after: Regex,
    entry: Regex,
}

static P: LazyLock<Patterns> = LazyLock::new(|| {
    let w: Words = serde_json::from_str(include_str!("../../../data/code-words-v1.json")).expect("code words");
    let re = |p: &str| Regex::new(&format!("(?i){p}")).expect("code words");
    Patterns {
        sure: re(&w.sure),
        weak: re(&w.weak),
        other_code: re(&w.other_code),
        context: re(&w.context),
        hint: re(&w.hint),
        link: re(&w.link),
        link_after: re(&w.link_after),
        advert: re(&w.advert),
        meeting: re(&w.meeting),
        number_before: re(&w.number_before),
        number_after: re(&w.number_after),
        entry: re(&w.entry),
    }
});
static ADDRESS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)(?:https?://|www\.)\S+|\S+@\S+").unwrap());
static UNSEEN: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[\x{00AD}\x{034F}\x{200B}-\x{200F}\x{2060}\x{FEFF}]").unwrap());
static BLANK: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[ \t\r\x{00A0}\x{2007}\x{202F}]+").unwrap());
/// Digits in even groups ("123 456", "123-456", "12 34 56"), digits, or capitals and digits.
static TOKEN: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"[0-9]{2}(?:[ -][0-9]{2}){2,3}|[0-9]{3}(?:[ -][0-9]{3}){1,2}|[0-9]{4}[ -][0-9]{4}|[A-Z0-9]{3,4}-[A-Z0-9]{3,4}|[A-Z0-9]{4,10}").unwrap());

struct Token<'a> {
    start: usize,
    end: usize,
    raw: &'a str,
    /// Digits only, perhaps in groups.
    number: bool,
}

/// Whether subject and beginning of a mail give a reason to read all of it.
pub fn worth_reading(subject: &str, preview: &str) -> bool {
    P.hint.is_match(subject) || P.hint.is_match(preview)
}

/// The last characters of `text`, enough for the patterns that look back.
fn tail(text: &str) -> &str {
    let from = text.char_indices().rev().nth(39).map_or(0, |(i, _)| i);
    &text[from..]
}

fn clean(text: &str) -> String {
    let text: String = text.chars().take(LONGEST).collect();
    let text = UNSEEN.replace_all(&text, "");
    BLANK.replace_all(&ADDRESS.replace_all(&text, " "), " ").into_owned()
}

/// What could be a code by its form, without amounts, dates, phone and other numbers.
fn tokens(text: &str) -> Vec<Token<'_>> {
    let mut found = vec![];
    let mut at = 0;
    while let Some(m) = TOKEN.find_at(text, at) {
        at = m.end();
        let (before, after) = (&text[..m.start()], &text[m.end()..]);
        let inside = |c: Option<char>| c.is_some_and(|c| c.is_alphanumeric() || c == '_');
        if inside(before.chars().next_back()) || inside(after.chars().next()) {
            // Part of a longer word or number: on behind it.
            at += after.find(|c: char| !(c.is_alphanumeric() || c == '_')).unwrap_or(after.len());
            continue;
        }
        let raw = m.as_str();
        let digits = raw.chars().filter(char::is_ascii_digit).count();
        let number = !raw.contains(|c: char| c.is_ascii_uppercase());
        if digits == 0 || (number && digits > 9) || P.number_before.is_match(tail(before)) || P.number_after.is_match(after) {
            continue;
        }
        found.push(Token { start: m.start(), end: m.end(), raw, number });
    }
    found
}

/// The code of a mail whose text was read: some mails hold it in their HTML only.
pub fn find_in(subject: &str, body: &MailBody) -> Option<String> {
    find(subject, &body.text).or_else(|| if body.html.is_empty() { None } else { find(subject, &crate::base::html::strip_html(&body.html)) })
}

/// The code of a mail of which only the beginning was read. A long preview is cut off somewhere, perhaps within the
/// code: its end does not count.
pub fn find_in_preview(subject: &str, preview: &str) -> Option<String> {
    if !worth_reading(subject, preview) {
        return None;
    }
    let length = preview.chars().count();
    if length < 190 {
        return find(subject, preview);
    }
    let start: String = preview.chars().take(length - 12).collect();
    find(subject, start.rsplit_once(' ').map_or("", |(whole, _)| whole))
}

/// The code of a mail, as it is typed in: without the blanks and dashes between digits.
pub fn find(subject: &str, text: &str) -> Option<String> {
    let subject = clean(subject);
    let all = format!("{subject}\n{}", clean(text));
    if P.meeting.is_match(&all) {
        return None;
    }
    let anchors = |re: &Regex| -> Vec<(usize, usize)> {
        let (mut at, mut found) = (0, vec![]);
        // The character behind a word may be the one in front of the next: go on right behind the word.
        while let Some(m) = re.captures_at(&all, at).and_then(|c| c.get(1)) {
            found.push((m.start(), m.end()));
            at = m.end();
        }
        found
    };
    let (sure, mut weak) = (anchors(&P.sure), anchors(&P.weak));
    // "ZIP code", "error code"
    weak.retain(|&(_, to)| !P.other_code.is_match(tail(&all[..to])));
    let (context, advert) = (P.context.is_match(&all), P.advert.is_match(&all));
    let tokens = tokens(&all);
    // On a line of its own, behind a colon or "enter", not just anywhere in a sentence.
    let stands_out = |t: &Token| {
        let before = &all[..t.start];
        // Google writes "G-583920"; its form has the "G-" printed in front of the field.
        let before = before.strip_suffix("G-").unwrap_or(before);
        before.trim_end_matches(' ').ends_with([':', '\n']) || P.entry.is_match(tail(before))
    };
    let mut best: Option<(i32, &Token)> = None;
    for t in &tokens {
        let six = t.number && t.raw.chars().filter(char::is_ascii_digit).count() == 6;
        let year = t.raw.len() == 4 && (t.raw.starts_with("19") || t.raw.starts_with("20"));
        let stands_out = stands_out(t);
        for (list, is_sure) in [(&sure, true), (&weak, false)] {
            if !is_sure && advert {
                continue;
            }
            for &(from, to) in list {
                if t.start.saturating_sub(to).max(from.saturating_sub(t.end)) > 4 * FARTHEST {
                    continue;
                }
                let (gap, direct) = if to <= t.start {
                    let between = &all[to..t.start];
                    (between.chars().count(), P.link.is_match(between))
                } else if from >= t.end {
                    let between = &all[t.end..from];
                    if !P.link_after.is_match(between) {
                        continue;
                    }
                    (between.chars().count(), true)
                } else {
                    continue;
                };
                let fits = match (is_sure, t.number) {
                    _ if year => direct,
                    (true, true) => direct || (stands_out && gap <= if six { FARTHEST } else { 80 }) || (six && gap <= 30),
                    (true, false) => direct || gap <= 80,
                    (false, true) => (direct && (six || context || gap <= 12)) || (context && stands_out && gap <= if six { FARTHEST } else { 60 }),
                    (false, false) => context && (direct || (stands_out && gap <= 80)),
                };
                if !fits {
                    continue;
                }
                let score = if is_sure { 50 } else { 30 } + if direct { 20 } else { 0 } + if six { 10 } else { 0 } + if t.number { 5 } else { 0 } - gap as i32 / 8;
                if best.is_none_or(|(s, _)| score > s) {
                    best = Some((score, t));
                }
            }
        }
    }
    // The subject says it is about a code, and the text holds a single number.
    if best.is_none() && !advert && (P.sure.is_match(&subject) || (P.weak.is_match(&subject) && context)) {
        let mut numbers: Vec<&Token> = tokens.iter().filter(|t| t.number && stands_out(t) && !(t.raw.len() == 4 && t.raw.starts_with("20"))).collect();
        let mut seen = std::collections::HashSet::new();
        numbers.retain(|t| seen.insert(t.raw));
        if let [one] = numbers[..] {
            best = Some((0, one));
        }
    }
    best.map(|(_, t)| if t.number { t.raw.chars().filter(char::is_ascii_digit).collect() } else { t.raw.to_string() })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_preview_cut_within_the_code() {
        assert_eq!(find_in_preview("Dein Anmeldecode", "Dein Code lautet: 482913 Er gilt 10 Minuten.").as_deref(), Some("482913"));
        let filler = "Hallo, ".repeat(24);
        assert_eq!(find_in_preview("Anmeldung", &format!("{filler}Dein Code lautet: 4829")), None, "the rest of the number is missing");
        assert_eq!(find_in_preview("Anmeldung", &format!("Dein Code lautet: 482913. {filler}")).as_deref(), Some("482913"));
        assert_eq!(find_in_preview("Rechnung 482913", "Danke für deinen Einkauf."), None);
    }

    #[derive(Deserialize)]
    struct Case {
        name: String,
        subject: String,
        text: String,
        code: Option<String>,
    }

    #[test]
    fn test_the_cases_shared_with_android() {
        let cases: Vec<Case> = serde_json::from_str(include_str!("code-cases.json")).unwrap();
        let wrong: Vec<String> = cases
            .iter()
            .filter_map(|c| {
                let found = find(&c.subject, &c.text);
                (found != c.code).then(|| format!("{}: {:?} instead of {:?}", c.name, found, c.code))
            })
            .collect();
        assert!(wrong.is_empty(), "{} of {} wrong:\n{}", wrong.len(), cases.len(), wrong.join("\n"));
        for c in cases.iter().filter(|c| c.code.is_some()) {
            assert!(worth_reading(&c.subject, &c.text.chars().take(200).collect::<String>()), "{} would not be read", c.name);
        }
    }

    #[test]
    fn test_a_large_mail_stays_fast() {
        let text = "Ihr Code 4821 und 583920 Bestellung ".repeat(5000);
        let begun = std::time::Instant::now();
        find("Ihr Code", &text);
        assert!(begun.elapsed().as_secs() < 5, "{:?}", begun.elapsed());
    }
}
