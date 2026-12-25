//! Reads the appointment of an invitation: the calendar file (iCalendar, RFC 5545) that comes with the mail. Only what the
//! reader shows; the calendar program gets the file itself. The test cases are shared with the Android app
//! (`Invite.kt`, `tools/check-shared.sh`); the steps are the same there.

use chrono::{Datelike, Days, Duration, NaiveDate, NaiveDateTime, NaiveTime, Weekday};
use mail_parser::{Message, MessagePart, MimeHeaders};
use serde::Serialize;

/// So much of a calendar file is looked at.
const LONGEST: usize = 512 * 1024;

/// A point in time as the file gives it.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "lowercase", untagged)]
pub enum Moment {
    /// A whole day, `2027-01-12`.
    Day { day: NaiveDate },
    /// A fixed point in time, Unix seconds.
    At { at: i64 },
    /// The time on the clock there, in a zone the file does not explain (or in none).
    Local { local: NaiveDateTime, zone: Option<String> },
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Invite {
    /// `request` (somebody invites), `publish` (an appointment to take over) or `cancel`.
    pub method: String,
    pub title: String,
    pub place: Option<String>,
    pub organizer: Option<String>,
    pub start: Moment,
    /// For whole days the last day itself, not the one after it.
    pub end: Option<Moment>,
    /// The rule of a repeated appointment (`FREQ=WEEKLY`).
    pub repeats: Option<String>,
    /// How many other appointments the file holds.
    pub more: usize,
}

/// `METHOD` of a calendar file as [`Invite::method`]; `None` for answers to one's own invitations.
fn method_of(raw: Option<&str>) -> Option<&'static str> {
    match raw.map(|m| m.trim().to_ascii_lowercase()).as_deref() {
        None | Some("" | "publish") => Some("publish"),
        Some("request" | "add") => Some("request"),
        Some("cancel") => Some("cancel"),
        Some(_) => None,
    }
}

fn is_calendar(part: &MessagePart) -> bool {
    let mime = part.content_type().is_some_and(|c| {
        let sub = c.subtype().unwrap_or("").to_ascii_lowercase();
        (c.ctype().eq_ignore_ascii_case("text") && sub == "calendar") || (c.ctype().eq_ignore_ascii_case("application") && sub == "ics")
    });
    mime || part.attachment_name().is_some_and(|n| n.to_ascii_lowercase().ends_with(".ics"))
}

/// What kind of appointment comes with the mail, by the heads of its parts alone.
pub fn kind(msg: &Message) -> Option<&'static str> {
    let part = msg.parts.iter().find(|p| is_calendar(p))?;
    method_of(part.content_type().and_then(|c| c.attribute("method")))
}

/// The calendar file of the mail.
pub fn file(msg: &Message) -> Option<Vec<u8>> {
    msg.parts.iter().find(|p| is_calendar(p)).map(|p| p.contents().to_vec())
}

struct Line {
    name: String,
    params: Vec<(String, String)>,
    value: String,
}

impl Line {
    fn param(&self, name: &str) -> Option<&str> {
        self.params.iter().find(|(n, _)| n == name).map(|(_, v)| v.as_str())
    }
}

/// `NAME;PARAM="a:b":value`
fn line(raw: &str) -> Option<Line> {
    let mut quoted = false;
    let mut pieces = vec![String::new()];
    let mut value = None;
    for (i, c) in raw.char_indices() {
        match c {
            '"' => quoted = !quoted,
            ':' if !quoted => {
                value = Some(raw[i + 1..].to_string());
                break;
            }
            ';' if !quoted => pieces.push(String::new()),
            _ => pieces.last_mut()?.push(c),
        }
    }
    let params = pieces[1..].iter().filter_map(|p| p.split_once('=')).map(|(k, v)| (k.trim().to_ascii_uppercase(), v.trim().to_string())).collect();
    Some(Line { name: pieces[0].trim().to_ascii_uppercase(), params, value: value? })
}

fn unescape(text: &str) -> String {
    let mut out = String::new();
    let mut chars = text.chars();
    while let Some(c) = chars.next() {
        match c {
            '\\' => match chars.next() {
                Some('n' | 'N') => out.push(' '),
                Some(x) => out.push(x),
                None => {}
            },
            c if c.is_control() => out.push(' '),
            c => out.push(c),
        }
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Begin of summer or winter time in a zone.
struct Onset {
    from: NaiveDateTime,
    offset: i64,
    /// Month, which weekday of it (negative: from the end), weekday.
    rule: Option<(u32, i32, Weekday)>,
    until: Option<i32>,
    standard: bool,
}

#[derive(Default)]
struct Zone {
    id: String,
    onsets: Vec<Onset>,
}

impl Zone {
    /// Seconds east of Greenwich at this time on the clock.
    fn offset(&self, local: NaiveDateTime) -> Option<i64> {
        let mut best: Option<(NaiveDateTime, i64)> = None;
        for o in &self.onsets {
            let days: Vec<NaiveDateTime> = match o.rule {
                None => vec![o.from],
                Some((month, nth, weekday)) => [local.year() - 1, local.year()]
                    .into_iter()
                    .filter(|y| o.until.is_none_or(|u| *y <= u))
                    .filter_map(|y| nth_weekday(y, month, nth, weekday))
                    .map(|d| d.and_time(o.from.time()))
                    .collect(),
            };
            for at in days.into_iter().filter(|at| *at <= local && *at >= o.from) {
                if best.is_none_or(|(b, _)| at > b) {
                    best = Some((at, o.offset));
                }
            }
        }
        best.map(|(_, o)| o).or_else(|| self.onsets.iter().find(|o| o.standard).or(self.onsets.first()).map(|o| o.offset))
    }
}

fn nth_weekday(year: i32, month: u32, nth: i32, weekday: Weekday) -> Option<NaiveDate> {
    if nth > 0 {
        return NaiveDate::from_weekday_of_month_opt(year, month, weekday, u8::try_from(nth).ok()?);
    }
    let next = if month == 12 { NaiveDate::from_ymd_opt(year + 1, 1, 1)? } else { NaiveDate::from_ymd_opt(year, month + 1, 1)? };
    let last = next.pred_opt()?;
    let back = (7 + last.weekday().num_days_from_monday() - weekday.num_days_from_monday()) % 7;
    last.checked_sub_days(Days::new(u64::from(back) + 7 * u64::try_from(-nth - 1).ok()?))
}

fn rule_of(value: &str) -> (Option<(u32, i32, Weekday)>, Option<i32>) {
    let part = |name: &str| value.split(';').filter_map(|p| p.split_once('=')).find(|(k, _)| k.eq_ignore_ascii_case(name)).map(|(_, v)| v);
    let until = part("UNTIL").and_then(|u| u.get(..4)).and_then(|y| y.parse().ok());
    let rule = (|| {
        let month = part("BYMONTH")?.parse().ok()?;
        let day = part("BYDAY")?;
        let (nth, name) = day.split_at_checked(day.len().checked_sub(2)?)?;
        let weekday = match name {
            "MO" => Weekday::Mon,
            "TU" => Weekday::Tue,
            "WE" => Weekday::Wed,
            "TH" => Weekday::Thu,
            "FR" => Weekday::Fri,
            "SA" => Weekday::Sat,
            "SU" => Weekday::Sun,
            _ => return None,
        };
        let nth: i32 = nth.trim_start_matches('+').parse().ok()?;
        (nth != 0 && nth.abs() <= 5).then_some((month, nth, weekday))
    })();
    (rule, until)
}

/// `+0100`, `-053000`
fn offset_of(value: &str) -> Option<i64> {
    let v = value.trim();
    let (sign, digits) = if let Some(d) = v.strip_prefix('-') { (-1, d) } else { (1, v.trim_start_matches('+')) };
    let two = |at: usize| digits.get(at..at + 2).and_then(|x| x.parse::<i64>().ok());
    Some(sign * (two(0)? * 3600 + two(2)? * 60 + two(4).unwrap_or(0)))
}

fn date_of(v: &str) -> Option<NaiveDate> {
    NaiveDate::parse_from_str(v.get(..8)?, "%Y%m%d").ok()
}

fn clock_of(v: &str) -> Option<NaiveDateTime> {
    let time = v.get(8..15)?.strip_prefix('T')?;
    let n = |at: usize| time.get(at..at + 2)?.parse::<u32>().ok();
    Some(date_of(v)?.and_time(NaiveTime::from_hms_opt(n(0)?, n(2)?, n(4)?.min(59))?))
}

fn moment(l: &Line, zones: &[Zone]) -> Option<Moment> {
    let v = l.value.trim();
    if v.len() == 8 {
        return Some(Moment::Day { day: date_of(v)? });
    }
    let local = clock_of(v)?;
    if v.ends_with('Z') {
        return Some(Moment::At { at: local.and_utc().timestamp() });
    }
    let zone = l.param("TZID").map(str::to_string);
    match zone.as_ref().and_then(|id| zones.iter().find(|z| &z.id == id)).and_then(|z| z.offset(local)) {
        Some(offset) => Some(Moment::At { at: local.and_utc().timestamp() - offset }),
        None => Some(Moment::Local { local, zone }),
    }
}

/// Seconds of `P1W`, `P2D`, `PT1H30M`.
fn duration_of(value: &str) -> Option<i64> {
    let v = value.trim().trim_start_matches('+').strip_prefix('P')?;
    let (mut total, mut n) = (0i64, 0i64);
    for c in v.chars() {
        match c {
            '0'..='9' => n = n.checked_mul(10)?.checked_add(i64::from(c.to_digit(10)?)).filter(|n| *n < 10_000_000)?,
            'T' => {}
            'W' | 'D' | 'H' | 'M' | 'S' => {
                total += std::mem::take(&mut n) * match c { 'W' => 604_800, 'D' => 86_400, 'H' => 3600, 'M' => 60, _ => 1 };
            }
            _ => return None,
        }
    }
    Some(total)
}

fn plus(start: &Moment, seconds: i64) -> Option<Moment> {
    Some(match start {
        // The day before the one it ends at.
        Moment::Day { day } => Moment::Day { day: day.checked_add_signed(Duration::days((seconds / 86_400 - 1).max(0)))? },
        Moment::At { at } => Moment::At { at: at + seconds },
        Moment::Local { local, zone } => Moment::Local { local: local.checked_add_signed(Duration::seconds(seconds))?, zone: zone.clone() },
    })
}

/// The first appointment of the file; `None` when there is nothing to take over: an answer, a task, no time.
pub fn parse(data: &[u8]) -> Option<Invite> {
    let text = String::from_utf8_lossy(&data[..data.len().min(LONGEST)]);
    // Long lines go on in the next one, behind a blank.
    let whole = text.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "");
    let (mut method, mut zones, mut events) = (None, Vec::<Zone>::new(), Vec::<Vec<Line>>::new());
    let mut stack: Vec<String> = vec![];
    for l in whole.lines().filter_map(line) {
        if l.name == "BEGIN" {
            let what = l.value.trim().to_ascii_uppercase();
            match what.as_str() {
                "VTIMEZONE" => zones.push(Zone::default()),
                "VEVENT" => events.push(vec![]),
                "STANDARD" | "DAYLIGHT" => {
                    if let Some(z) = zones.last_mut() {
                        z.onsets.push(Onset { from: NaiveDateTime::default(), offset: 0, rule: None, until: None, standard: what == "STANDARD" });
                    }
                }
                _ => {}
            }
            stack.push(what);
            continue;
        }
        if l.name == "END" {
            stack.pop();
            continue;
        }
        match stack.last().map(String::as_str) {
            Some("VCALENDAR") if l.name == "METHOD" => method = Some(l.value),
            Some("VTIMEZONE") if l.name == "TZID" => {
                if let Some(z) = zones.last_mut() {
                    z.id = l.value.trim().to_string();
                }
            }
            Some("STANDARD" | "DAYLIGHT") => {
                let Some(o) = zones.last_mut().and_then(|z| z.onsets.last_mut()) else { continue };
                match l.name.as_str() {
                    "DTSTART" => o.from = clock_of(l.value.trim()).unwrap_or_default(),
                    "TZOFFSETTO" => o.offset = offset_of(&l.value).unwrap_or(0),
                    "RRULE" => (o.rule, o.until) = rule_of(&l.value),
                    _ => {}
                }
            }
            Some("VEVENT") => {
                if let Some(e) = events.last_mut() {
                    e.push(l);
                }
            }
            _ => {}
        }
    }
    let get = |e: &[Line], name: &str| e.iter().find(|l| l.name == name).map(|l| l.value.clone());
    // A repeated appointment with exceptions: the whole, not one of the exceptions.
    let main = events.iter().find(|e| get(e, "RECURRENCE-ID").is_none()).or(events.first())?;
    let find = |name: &str| main.iter().find(|l| l.name == name);
    let words = |name: &str| find(name).map(|l| unescape(&l.value)).filter(|v| !v.is_empty());
    let cancelled = words("STATUS").is_some_and(|s| s.eq_ignore_ascii_case("CANCELLED"));
    let method = if cancelled { "cancel" } else { method_of(method.as_deref())? };
    let start = moment(find("DTSTART")?, &zones)?;
    let end = match find("DTEND") {
        Some(l) => match moment(l, &zones) {
            Some(Moment::Day { day }) => Some(Moment::Day { day: match start { Moment::Day { day: first } => day.pred_opt()?.max(first), _ => day } }),
            other => other,
        },
        None => find("DURATION").and_then(|l| duration_of(&l.value)).and_then(|s| plus(&start, s)),
    };
    let mut ids: Vec<_> = events.iter().filter_map(|e| get(e, "UID")).collect();
    ids.sort_unstable();
    ids.dedup();
    Some(Invite {
        method: method.into(),
        title: words("SUMMARY").unwrap_or_default(),
        place: words("LOCATION"),
        organizer: find("ORGANIZER").and_then(|l| {
            let address = l.value.trim();
            let address = address.get(..7).filter(|p| p.eq_ignore_ascii_case("mailto:")).map_or(address, |_| &address[7..]);
            l.param("CN").map(unescape).filter(|n| !n.is_empty()).or_else(|| Some(address.to_string()).filter(|a| !a.is_empty()))
        }),
        start,
        end,
        repeats: find("RRULE").map(|l| l.value.trim().to_string()),
        more: ids.len().saturating_sub(1),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_shared_cases() {
        let cases: Vec<serde_json::Value> = serde_json::from_str(include_str!("invite-cases.json")).unwrap();
        for c in cases {
            let lines: Vec<&str> = c["file"].as_array().unwrap().iter().map(|l| l.as_str().unwrap()).collect();
            let found = serde_json::to_value(parse(lines.join("\r\n").as_bytes())).unwrap();
            assert_eq!(found, c["found"], "{}", c["name"]);
        }
    }

    #[test]
    fn test_kind_by_the_heads() {
        let mail = |ty: &str| format!("Subject: x\r\nMIME-Version: 1.0\r\nContent-Type: multipart/alternative; boundary=b\r\n\r\n--b\r\nContent-Type: text/plain\r\n\r\nHi\r\n--b\r\nContent-Type: {ty}\r\n\r\nBEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n--b--\r\n");
        let kind_of = |ty: &str| kind(&mail_parser::MessageParser::default().parse(mail(ty).as_bytes()).unwrap());
        assert_eq!(kind_of("text/calendar; charset=utf-8; method=REQUEST"), Some("request"));
        assert_eq!(kind_of("text/calendar; method=\"CANCEL\""), Some("cancel"));
        assert_eq!(kind_of("text/calendar; method=REPLY"), None);
        assert_eq!(kind_of("application/octet-stream; name=\"termin.ICS\""), Some("publish"));
        assert_eq!(kind_of("text/html"), None);
    }

    #[test]
    fn test_garbage_does_not_panic() {
        for raw in ["", ":", "BEGIN:VEVENT", "BEGIN:VEVENT\nDTSTART:2027", "BEGIN:VCALENDAR\nBEGIN:VEVENT\nDTSTART:20270112T1830ÄÖ\nDTEND:x", "END:VEVENT\nEND:X", "BEGIN:STANDARD\nRRULE:BYDAY=Ü"] {
            assert_eq!(parse(raw.as_bytes()), None, "{raw}");
        }
    }
}
