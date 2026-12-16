//! What the window shows when the inbox is empty: a saying with its motif, on festivals and in the
//! core of summer and winter one from somewhere in the world. The list lives in `bespex/Data`
//! (`empty-moments/v1/moments.json`, shared with Maillet Android). The choice depends on the date
//! alone; nothing about the user is asked or sent.

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, LazyLock, RwLock};

use anyhow::{bail, Context, Result};
use serde::{Deserialize, Serialize};

use crate::base::data::{self, Dataset, Source};

pub const SOURCE: Source = Source {
    path: "empty-moments/v1/moments.json",
    cache: "empty-moments-v1.json",
    bundled: include_str!("../../data/empty-moments-v1.json"),
};

#[derive(Debug, Clone, Deserialize)]
struct Local<T> {
    de: T,
    en: T,
}

impl<T> Local<T> {
    fn get(&self, lang: &str) -> &T {
        if lang == "de" { &self.de } else { &self.en }
    }
}

#[derive(Debug, Clone, Deserialize)]
struct Moment {
    id: String,
    icon: String,
    text: Local<Vec<String>>,
    place: Option<Local<String>>,
    fact: Option<Local<String>>,
}

#[derive(Debug, Clone, Deserialize)]
struct Range<T> {
    from: T,
    to: T,
}

#[derive(Debug, Clone, Deserialize)]
struct Period {
    id: String,
    /// `MM-DD`, every year, also across the new year.
    yearly: Option<Range<String>>,
    /// Days from Easter Sunday.
    easter: Option<Range<i64>>,
    /// `YYYY-MM-DD`, for festivals that move.
    #[serde(default)]
    dates: Vec<Range<String>>,
    /// `only` replaces the general moments, `mix` joins them.
    #[serde(rename = "use")]
    usage: String,
    moments: Vec<Moment>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct MomentList {
    schema: u32,
    updated: String,
    icons: HashMap<String, Vec<String>>,
    always: Vec<Moment>,
    periods: Vec<Period>,
}

/// A moment as the window shows it, in the language of the app.
#[derive(Debug, Clone, Serialize, PartialEq)]
pub struct Shown {
    pub id: String,
    /// Stroked paths on a 24 x 24 grid.
    pub icon: Vec<String>,
    /// One or two sentences.
    pub text: Vec<String>,
    pub place: Option<String>,
    pub fact: Option<String>,
}

fn is_path(d: &str) -> bool {
    d.starts_with(['M', 'm']) && d.chars().all(|c| c.is_ascii_digit() || "MmLlHhVvCcSsQqTtAaZz ,.+-".contains(c))
}

impl Dataset for MomentList {
    /// Rejects the whole file when it breaks a rule the window relies on.
    fn parse(json: &str) -> Result<Self> {
        let list: MomentList = serde_json::from_str(json)?;
        if list.schema != 1 {
            bail!("schema must be 1, is {}", list.schema);
        }
        if list.always.is_empty() {
            bail!("there are no general moments");
        }
        if let Some((name, _)) = list.icons.iter().find(|(_, paths)| paths.is_empty() || !paths.iter().all(|d| is_path(d))) {
            bail!("icon {name}: not a list of paths");
        }
        let mut ids = HashSet::new();
        for m in list.always.iter().chain(list.periods.iter().flat_map(|p| &p.moments)) {
            if !ids.insert(&m.id) {
                bail!("moment {}: twice", m.id);
            }
            if !list.icons.contains_key(&m.icon) {
                bail!("moment {}: icon {} is missing", m.id, m.icon);
            }
            if [&m.text.de, &m.text.en].iter().any(|t| t.is_empty() || t.len() > 2) {
                bail!("moment {}: one or two sentences", m.id);
            }
        }
        for p in &list.periods {
            if p.moments.is_empty() || !["only", "mix"].contains(&p.usage.as_str()) {
                bail!("period {}: moments and use (only, mix) are required", p.id);
            }
        }
        Ok(list)
    }

    fn updated(&self) -> &str {
        &self.updated
    }
}

/// Number of a day, counted from 1970-01-01 (Gregorian calendar).
fn day_number(y: i64, m: i64, d: i64) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = y.div_euclid(400);
    let yoe = y.rem_euclid(400);
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + d - 1;
    era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
}

/// Easter Sunday (western) as month and day.
fn easter(y: i64) -> (i64, i64) {
    let (a, b, c) = (y % 19, y / 100, y % 100);
    let h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30;
    let l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7;
    let m = (a + 11 * h + 22 * l) / 451;
    let n = h + l - 7 * m + 114;
    (n / 31, n % 31 + 1)
}

impl Period {
    /// Whether the day `today` (`YYYY-MM-DD`) belongs to the period; both ends are included.
    fn covers(&self, today: &str, (y, m, d): (i64, i64, i64)) -> bool {
        let md = &today[5..];
        self.yearly.as_ref().is_some_and(|r| {
            let (after, before) = (md >= r.from.as_str(), md <= r.to.as_str());
            if r.from <= r.to { after && before } else { after || before }
        }) || self.easter.as_ref().is_some_and(|r| {
            let (em, ed) = easter(y);
            (r.from..=r.to).contains(&(day_number(y, m, d) - day_number(y, em, ed)))
        }) || self.dates.iter().any(|r| today >= r.from.as_str() && today <= r.to.as_str())
    }
}

fn parse_day(s: &str) -> Result<(i64, i64, i64)> {
    let parts: Vec<&str> = s.split('-').collect();
    if s.len() != 10 || parts.len() != 3 || !s.is_ascii() || parts[0].len() != 4 || parts[1].len() != 2 {
        bail!("not a day: {s}");
    }
    let n = |i: usize| parts[i].parse::<i64>().context("not a day");
    Ok((n(0)?, n(1)?, n(2)?))
}

impl MomentList {
    /// The moments that may appear on a day: on a festival only its own, in the core of summer and
    /// winter those and the general ones, else the general ones.
    pub fn on(&self, today: &str, lang: &str) -> Result<Vec<Shown>> {
        let day = parse_day(today)?;
        let now: Vec<&Period> = self.periods.iter().filter(|p| p.covers(today, day)).collect();
        let festival = now.iter().any(|p| p.usage == "only");
        let general = self.always.iter().filter(|_| !festival);
        let special = now.iter().filter(|p| !festival || p.usage == "only").flat_map(|p| &p.moments);
        Ok(general
            .chain(special)
            .map(|m| Shown {
                id: m.id.clone(),
                icon: self.icons.get(&m.icon).cloned().unwrap_or_default(),
                text: m.text.get(lang).clone(),
                place: m.place.as_ref().map(|p| p.get(lang).clone()),
                fact: m.fact.as_ref().map(|f| f.get(lang).clone()),
            })
            .collect())
    }
}

static CURRENT: LazyLock<RwLock<Arc<MomentList>>> = LazyLock::new(|| RwLock::new(Arc::new(data::load_local(&SOURCE))));

/// The list in use: the shipped copy or the cache at the start, a fresh one after [`refresh`].
pub fn current() -> Arc<MomentList> {
    CURRENT.read().unwrap().clone()
}

/// Fetches the list from `Data` (in the background at the start); keeps the one in use on failure.
pub async fn refresh() {
    let fresh: MomentList = data::load(&SOURCE).await;
    *CURRENT.write().unwrap() = Arc::new(fresh);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn list() -> MomentList {
        MomentList::parse(SOURCE.bundled).unwrap()
    }
    fn ids(day: &str) -> Vec<String> {
        list().on(day, "de").unwrap().into_iter().map(|m| m.id).collect()
    }
    fn has(day: &str, prefix: &str) -> bool {
        ids(day).iter().any(|i| i.starts_with(prefix))
    }

    #[test]
    fn test_easter_and_day_numbers() {
        for (y, e) in [(2024, (3, 31)), (2026, (4, 5)), (2027, (3, 28)), (2028, (4, 16)), (2029, (4, 1)), (2030, (4, 21))] {
            assert_eq!(easter(y), e, "{y}");
        }
        assert_eq!(day_number(1970, 1, 1), 0);
        assert_eq!(day_number(2028, 3, 1) - day_number(2028, 2, 28), 2);
    }

    #[test]
    fn test_a_festival_shows_only_its_own() {
        for (day, prefix) in [("2026-12-24", "xm-"), ("2026-12-31", "ny-"), ("2027-01-01", "ny-"), ("2027-02-06", "ln-"), ("2027-03-28", "ea-"), ("2027-03-29", "ea-"), ("2027-02-08", "ln-")] {
            let got = ids(day);
            assert!(!got.is_empty() && got.iter().any(|i| i.starts_with(prefix)), "{day}");
            assert!(!got.contains(&"quiet".to_string()), "{day}");
        }
        assert!(has("2027-02-08", "ca-"), "carnival and lunar new year meet on this day");
        assert!(!has("2027-03-30", "ea-"));
    }

    #[test]
    fn test_seasons_mix_and_other_days_are_general() {
        assert!(has("2027-01-20", "jan-") && has("2027-01-20", "quiet"));
        assert!(has("2027-07-20", "jul-") && has("2027-07-20", "quiet"));
        assert_eq!(ids("2026-12-14").len(), list().always.len());
        assert!(list().on("14.12.2026", "de").is_err());
    }

    #[test]
    fn test_the_language_of_the_app_counts() {
        let day = "2026-12-25";
        let find = |lang: &str| list().on(day, lang).unwrap().into_iter().find(|m| m.id == "xm-sydney").unwrap();
        assert_eq!(find("de").place.as_deref(), Some("Sydney, 25. Dezember"));
        assert_eq!(find("en").place.as_deref(), Some("Sydney, 25 December"));
        assert!(!find("en").icon.is_empty() && find("en").fact.is_some());
    }

    #[test]
    fn test_a_broken_list_is_rejected() {
        let good = SOURCE.bundled;
        assert!(MomentList::parse(&good.replace("\"schema\": 1", "\"schema\": 2")).is_err());
        assert!(MomentList::parse(&good.replace("\"icon\": \"palmtree\"", "\"icon\": \"nothing\"")).is_err());
        assert!(MomentList::parse(&good.replacen("[\"M", "[\"<M", 1)).is_err());
        assert!(MomentList::parse("{").is_err());
    }
}
