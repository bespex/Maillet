//! A code rule suggested from an open mail: finds the likely code and derives
//! sender, subject and body patterns from where it stands.

use regex::Regex;
use serde::Serialize;
use std::collections::HashSet;
use std::sync::LazyLock;

use super::rules::{CompiledRules, DetectionRule, MailBody, MatchTrace, RuleKind, CODE_PLACEHOLDER};

/// Words that announce a code, in the languages of the catalog.
const CODE_WORDS: &[&str] = &[
    "code", "otp", "pin", "token", "passcode", "verification", "verify", "security", "login", "sign in",
    "one-time", "einmal", "bestätigung", "sicherheit", "anmelde", "kennwort", "passwort",
];
/// How many candidates the rule window offers.
const MAX_CANDIDATES: usize = 6;
/// Longest body context kept before `{code}`.
const MAX_CONTEXT: usize = 40;

static TOKEN_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\b[A-Za-z0-9][A-Za-z0-9-]{2,10}[A-Za-z0-9]\b").unwrap());
static SPACED_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\b[0-9]{2,4}(?:[ \x{00A0}][0-9]{2,4}){1,3}\b").unwrap());
static URL_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)(https?://|www\.)\S+|\S+@\S+").unwrap());
static DIGITS_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"[0-9]+([:./-][0-9]+)*").unwrap());
static STARS_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\*(\s*\*)+").unwrap());

#[derive(Debug, Clone, Serialize, PartialEq)]
pub struct RuleSuggestion {
    /// Possible codes, most likely first.
    pub candidates: Vec<String>,
    /// The code the rule was built for.
    pub code: String,
    pub rule: DetectionRule,
}

/// A new rule checked against a mail, together with the rule that would get
/// there first: the new rule is added at the end, and the first rule that finds
/// something wins.
#[derive(Debug, Clone, Serialize, PartialEq)]
pub struct MailCheck {
    pub trace: MatchTrace,
    /// The first of the account's rules that already finds a code or link in this mail.
    pub earlier: Option<MatchTrace>,
}

/// Checks `rule` against the mail and looks for an earlier hit among `existing`,
/// the rules the account checks, in their order.
pub fn check_on_mail(rule: &DetectionRule, existing: &[DetectionRule], from: &str, subject: &str, body: &MailBody) -> anyhow::Result<MailCheck> {
    let trace = super::rules::CompiledRule::compile(rule)?.trace(from, subject, Some(body));
    let earlier = CompiledRules::compile(existing)
        .rules
        .iter()
        .map(|r| r.trace(from, subject, Some(body)))
        .find(|t| t.value.is_some());
    Ok(MailCheck { trace, earlier })
}

/// Possible codes in subject and text, most likely first: tokens of 4–12
/// letters, digits and dashes with at least one digit, and digit groups of
/// equal length split by spaces ("123 456", "1234 5678"), outside links and
/// addresses. Codes near a word like "code", six digits and the subject
/// rank higher; years and long words rank lower.
pub fn code_candidates(subject: &str, text: &str) -> Vec<String> {
    let mut scored: Vec<(i32, usize, String)> = vec![];
    let mut seen: HashSet<&str> = HashSet::new();
    for (in_subject, source) in [(true, subject), (false, text)] {
        let urls: Vec<(usize, usize)> = URL_RE.find_iter(source).map(|m| (m.start(), m.end())).collect();
        let spaced: Vec<(usize, usize)> =
            SPACED_RE.find_iter(source).filter(|m| is_spaced_code(m.as_str())).map(|m| (m.start(), m.end())).collect();
        let mut found: Vec<(usize, &str)> = spaced.iter().map(|&(s, e)| (s, &source[s..e])).collect();
        found.extend(
            TOKEN_RE
                .find_iter(source)
                .filter(|m| !in_spans(&spaced, m.start()))
                .map(|m| (m.start(), m.as_str())),
        );
        found.sort_by_key(|&(start, _)| start);
        for (start, tok) in found {
            if !tok.chars().any(|c| c.is_ascii_digit()) || in_spans(&urls, start) || !seen.insert(tok) {
                continue;
            }
            let digits = tok.chars().all(|c| c.is_ascii_digit() || c.is_whitespace());
            let len = tok.chars().filter(|c| !c.is_whitespace()).count();
            let mut score = 0;
            if in_subject {
                score += 3;
            }
            if digits && len == 6 {
                score += 3;
            } else if digits && (4..=8).contains(&len) {
                score += 1;
            }
            if digits && tok.len() == 4 && (tok.starts_with("19") || tok.starts_with("20")) {
                score -= 3;
            }
            if !digits && !tok.chars().any(|c| c.is_ascii_uppercase()) {
                score -= 2;
            }
            let mut from = start.saturating_sub(60);
            while !source.is_char_boundary(from) {
                from += 1;
            }
            let before = source[from..start].to_lowercase();
            if CODE_WORDS.iter().any(|w| before.contains(w)) {
                score += 4;
            }
            scored.push((score, scored.len(), tok.to_string()));
        }
    }
    scored.sort_by(|a, b| b.0.cmp(&a.0).then(a.1.cmp(&b.1)));
    scored.into_iter().take(MAX_CANDIDATES).map(|(_, _, t)| t).collect()
}

/// Whether `pos` lies in one of `spans`, which are sorted and don't overlap
/// (as `find_iter` returns them).
fn in_spans(spans: &[(usize, usize)], pos: usize) -> bool {
    let i = spans.partition_point(|&(start, _)| start <= pos);
    i > 0 && pos < spans[i - 1].1
}

/// Digit groups of the same length with 6–9 digits in all, as services write
/// codes; phone numbers, dates and IBANs have groups of different length or more digits.
fn is_spaced_code(s: &str) -> bool {
    let groups: Vec<usize> = s.split_whitespace().map(str::len).collect();
    let total: usize = groups.iter().sum();
    groups.len() >= 2 && groups.iter().all(|&n| n == groups[0]) && (6..=9).contains(&total)
}

/// A code rule that finds `code` in this mail. Without `code`, the most
/// likely candidate is used. `None` if the mail contains no candidate.
pub fn suggest_rule(from: &str, from_name: &str, subject: &str, text: &str, code: Option<&str>) -> Option<RuleSuggestion> {
    let candidates = code_candidates(subject, text);
    let code = code.map(str::to_string).or_else(|| candidates.first().cloned())?;
    let in_subject = find_ci(subject, &code).is_some();
    let (subject_pat, body_pat) = if in_subject {
        (generalize(&replace_ci(subject, &code, CODE_PLACEHOLDER)), String::new())
    } else {
        (trim_stars(&generalize(subject)), body_context(text, &code))
    };
    let rule = DetectionRule {
        label: label(from, from_name),
        kind: RuleKind::Code,
        sender: sender_pattern(from),
        subject: subject_pat,
        body: body_pat,
        code_pattern: code_format(&code),
        ..DetectionRule::default()
    };
    Some(RuleSuggestion { candidates, code, rule })
}

/// `*@domain` for an address, empty without one.
fn sender_pattern(from: &str) -> String {
    match from.trim().rsplit_once('@') {
        Some((_, domain)) if !domain.is_empty() => format!("*@{}", domain.to_lowercase()),
        _ => String::new(),
    }
}

/// The sender's display name, else the main part of the domain ("GitHub" for
/// "noreply@github.com" without a name).
fn label(from: &str, from_name: &str) -> String {
    let name = from_name.trim().trim_matches('"').trim();
    if !name.is_empty() {
        return name.to_string();
    }
    let domain = from.rsplit_once('@').map_or(from, |(_, d)| d);
    let parts: Vec<&str> = domain.split('.').collect();
    let main = if parts.len() >= 2 { parts[parts.len() - 2] } else { domain };
    let mut c = main.chars();
    c.next().map_or_else(String::new, |f| f.to_uppercase().chain(c).collect())
}

/// What the code looks like: `[0-9]{6}` for six digits, otherwise letters,
/// digits and dash of that length. Groups split by spaces may also come
/// without them: `[0-9]{3}\s?[0-9]{3}` for "123 456".
fn code_format(code: &str) -> String {
    let group = |g: &str| {
        let n = g.chars().count();
        if g.chars().all(|c| c.is_ascii_digit()) {
            format!("[0-9]{{{n}}}")
        } else {
            format!("[A-Za-z0-9-]{{{n}}}")
        }
    };
    code.split_whitespace().map(group).collect::<Vec<_>>().join(r"\s?")
}

/// Numbers, dates and times become `*`, as they change from mail to mail. `{code}` is kept.
fn generalize(s: &str) -> String {
    let out = s
        .split(CODE_PLACEHOLDER)
        .map(|part| DIGITS_RE.replace_all(part, "*").into_owned())
        .collect::<Vec<_>>()
        .join(CODE_PLACEHOLDER);
    let out = STARS_RE.replace_all(&out, "*");
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// A pattern only has to appear somewhere, so `*` at the ends adds nothing.
fn trim_stars(s: &str) -> String {
    s.trim_matches(|c: char| c == '*' || c.is_whitespace()).to_string()
}

/// The text before the code on its line, up to `MAX_CONTEXT` characters and
/// starting at a word, followed by `{code}`. If the code starts its line, the
/// end of the previous non-empty line is used. Just `{code}` if there is none.
fn body_context(text: &str, code: &str) -> String {
    let Some(pos) = find_ci(text, code) else { return String::new() };
    let line_start = text[..pos].rfind('\n').map_or(0, |i| i + 1);
    let mut before = text[line_start..pos].to_string();
    if before.trim().is_empty() {
        before = text[..line_start].lines().rev().find(|l| !l.trim().is_empty()).unwrap_or("").to_string() + " ";
    }
    let gap = if before.ends_with(char::is_whitespace) { " " } else { "" };
    let words: Vec<&str> = before.split_whitespace().collect();
    let mut ctx = String::new();
    for w in words.iter().rev() {
        let next = if ctx.is_empty() { w.to_string() } else { format!("{w} {ctx}") };
        if next.chars().count() > MAX_CONTEXT && !ctx.is_empty() {
            break;
        }
        ctx = next;
    }
    let ctx = trim_stars(&generalize(&ctx));
    if ctx.is_empty() {
        CODE_PLACEHOLDER.to_string()
    } else {
        format!("{ctx}{gap}{CODE_PLACEHOLDER}")
    }
}

/// Byte position of `needle` in `hay`, ignoring ASCII case.
fn find_ci(hay: &str, needle: &str) -> Option<usize> {
    if needle.is_empty() {
        return None;
    }
    hay.to_ascii_lowercase().find(&needle.to_ascii_lowercase())
}

fn replace_ci(hay: &str, needle: &str, with: &str) -> String {
    match find_ci(hay, needle) {
        Some(i) => format!("{}{with}{}", &hay[..i], &hay[i + needle.len()..]),
        None => hay.to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::features::otp::rules::test_rule;

    const GITHUB: &str = "Hey bespecke!\n\nA sign in attempt requires further verification.\n\nDevice: Firefox on Linux\nVerification code: 482913\n\nVisit https://github.com/settings/security?id=99887766 to change it.\n\nThanks,\nThe GitHub Team 2026";

    #[test]
    fn candidates_prefer_code_near_keyword_over_year_and_url() {
        let c = code_candidates("[GitHub] Please verify your device", GITHUB);
        assert_eq!(c[0], "482913");
        assert!(c.contains(&"2026".to_string()));
        assert!(!c.contains(&"99887766".to_string()), "number inside a link: {c:?}");
    }

    #[test]
    fn candidates_prefer_subject() {
        let c = code_candidates("913088 is your login code", "Order 12345678 from 2025");
        assert_eq!(c[0], "913088");
    }

    #[test]
    fn candidates_mixed_code() {
        let c = code_candidates("Your sign-in code", "Use this code: A7F-21Q to sign in.");
        assert_eq!(c[0], "A7F-21Q");
    }

    #[test]
    fn suggest_code_in_body() {
        let s = suggest_rule("noreply@github.com", "GitHub", "[GitHub] Please verify your device", GITHUB, None).unwrap();
        assert_eq!(s.code, "482913");
        assert_eq!(s.rule.label, "GitHub");
        assert_eq!(s.rule.sender, "*@github.com");
        assert_eq!(s.rule.subject, "[GitHub] Please verify your device");
        assert_eq!(s.rule.body, "Verification code: {code}");
        assert_eq!(s.rule.code_pattern, "[0-9]{6}");
        let trace = test_rule(&s.rule, "noreply@github.com", "[GitHub] Please verify your device", GITHUB).unwrap();
        assert_eq!(trace.value.as_deref(), Some("482913"));
    }

    #[test]
    fn suggest_code_in_subject_generalizes_digits() {
        let subject = "913088 is your Spotify code (valid until 14:05)";
        let s = suggest_rule("no-reply@alerts.spotify.com", "", subject, "", None).unwrap();
        assert_eq!(s.rule.subject, "{code} is your Spotify code (valid until *)");
        assert_eq!(s.rule.body, "");
        assert_eq!(s.rule.label, "Spotify");
        let other = "120044 is your Spotify code (valid until 09:30)";
        let trace = test_rule(&s.rule, "no-reply@alerts.spotify.com", other, "").unwrap();
        assert_eq!(trace.value.as_deref(), Some("120044"));
    }

    #[test]
    fn suggest_code_on_its_own_line_uses_previous_line() {
        let text = "Your one-time password is:\n\n  70212\n\nIt expires in 10 minutes.";
        let s = suggest_rule("a@b.example", "", "Sign-in", text, None).unwrap();
        assert_eq!(s.rule.body, "Your one-time password is: {code}");
        assert_eq!(test_rule(&s.rule, "a@b.example", "Sign-in", text).unwrap().value.as_deref(), Some("70212"));
    }

    #[test]
    fn suggest_with_chosen_code_and_long_context() {
        let text = "We received a request to sign in to your account from a new device, here is the code 2026-AB";
        let s = suggest_rule("x@y.example", "", "Login", text, Some("2026-AB")).unwrap();
        assert_eq!(s.code, "2026-AB");
        assert_eq!(s.rule.code_pattern, "[A-Za-z0-9-]{7}");
        assert!(s.rule.body.chars().count() <= MAX_CONTEXT + CODE_PLACEHOLDER.len() + 1, "{}", s.rule.body);
        assert!(s.rule.body.ends_with("here is the code {code}"), "{}", s.rule.body);
    }

    #[test]
    fn candidates_spaced_digit_groups() {
        let c = code_candidates("Your sign-in code", "Your code: 1234 5678\nThanks");
        assert_eq!(c, vec!["1234 5678".to_string()], "parts of a spaced code are no candidates");
        let c = code_candidates("Invoice", "Call +49 521 1234 567 or pay to DE12 3456 7890 1234 5678 90.");
        assert!(!c.iter().any(|x| x.contains(' ')), "phone or IBAN as spaced code: {c:?}");
    }

    #[test]
    fn suggest_spaced_code_in_body_copies_without_spaces() {
        let text = "Use the following security code:\n\n123\u{00A0}456\n\nIt is valid for 10 minutes.";
        let s = suggest_rule("account-security-noreply@accountprotection.microsoft.com", "Microsoft account team", "Microsoft account security code", text, None).unwrap();
        assert_eq!(s.code, "123\u{00A0}456");
        assert_eq!(s.rule.code_pattern, r"[0-9]{3}\s?[0-9]{3}");
        assert_eq!(s.rule.body, "Use the following security code: {code}");
        let trace = test_rule(&s.rule, "account-security-noreply@accountprotection.microsoft.com", "Microsoft account security code", text).unwrap();
        assert_eq!(trace.value.as_deref(), Some("123456"));
        let without = "Use the following security code: 987654";
        let trace = test_rule(&s.rule, "x@accountprotection.microsoft.com", "Microsoft account security code", without).unwrap();
        assert_eq!(trace.value.as_deref(), Some("987654"));
    }

    #[test]
    fn suggest_code_in_pairs() {
        let text = "Dein Bestätigungscode lautet: 12 34 56. Er gilt 10 Minuten bis 14:30 Uhr.";
        let s = suggest_rule("a@b.example", "", "Anmeldung", text, None).unwrap();
        assert_eq!(s.code, "12 34 56");
        assert_eq!(s.rule.code_pattern, r"[0-9]{2}\s?[0-9]{2}\s?[0-9]{2}");
        assert_eq!(test_rule(&s.rule, "a@b.example", "Anmeldung", text).unwrap().value.as_deref(), Some("123456"));
        let later = "Dein Bestätigungscode lautet: 654321 12 Nov";
        assert_eq!(test_rule(&s.rule, "a@b.example", "Anmeldung", later).unwrap().value.as_deref(), Some("654321"));
    }

    #[test]
    fn suggest_spaced_code_in_subject() {
        let s = suggest_rule("a@b.example", "", "482 913 is your login code", "", None).unwrap();
        assert_eq!(s.rule.subject, "{code} is your login code");
        assert_eq!(test_rule(&s.rule, "a@b.example", "120 044 is your login code", "").unwrap().value.as_deref(), Some("120044"));
    }

    #[test]
    fn in_spans_bounds() {
        let spans = [(2, 5), (8, 9)];
        assert!(!in_spans(&spans, 1));
        assert!(in_spans(&spans, 2) && in_spans(&spans, 4) && in_spans(&spans, 8));
        assert!(!in_spans(&spans, 5) && !in_spans(&spans, 9));
        assert!(!in_spans(&[], 0));
    }

    #[test]
    fn candidates_large_mail_stay_fast() {
        let text = "Order 1234-AB5 see https://x.example/a1b2c3d4 \n".repeat(20_000) + "Your code: 482913";
        let t = std::time::Instant::now();
        let c = code_candidates("Sign in", &text);
        assert_eq!(c[0], "482913");
        assert!(t.elapsed() < std::time::Duration::from_secs(2), "{:?}", t.elapsed());
    }

    #[test]
    fn check_on_mail_reports_earlier_rule() {
        let body = MailBody { text: GITHUB.into(), html: String::new() };
        let s = suggest_rule("noreply@github.com", "GitHub", "[GitHub] Please verify your device", GITHUB, None).unwrap();
        let generic = DetectionRule { id: "g".into(), label: "Any 4 digits".into(), sender: "*@github.com".into(), subject: String::new(), code_pattern: "[0-9]{4}".into(), ..DetectionRule::default() };
        let off = DetectionRule { id: "o".into(), enabled: false, ..generic.clone() };
        let other = DetectionRule { id: "x".into(), sender: "*@gitlab.com".into(), ..generic.clone() };
        let c = check_on_mail(&s.rule, &[off.clone(), other.clone(), generic], "noreply@github.com", "[GitHub] Please verify your device", &body).unwrap();
        assert_eq!(c.trace.value.as_deref(), Some("482913"));
        let e = c.earlier.unwrap();
        assert_eq!((e.rule_id.as_str(), e.value.as_deref()), ("g", Some("2026")));
        let c = check_on_mail(&s.rule, &[off, other], "noreply@github.com", "[GitHub] Please verify your device", &body).unwrap();
        assert_eq!(c.earlier, None);
    }

    #[test]
    fn no_candidate_no_suggestion() {
        assert_eq!(suggest_rule("a@b.c", "", "Hello", "Nothing here", None), None);
    }
}
