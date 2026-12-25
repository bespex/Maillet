//! One-time codes and login links: the original OTP Scout function, now one
//! feature among others. Codes are found without any setup (`detect.rs`); the user's
//! rules go first. Rules, catalog, local API and the code popup.

pub mod api;
pub mod catalog;
pub mod detect;
pub mod hide;
pub mod popup;
pub mod rule_store;
pub mod rules;
pub mod suggest;

use async_trait::async_trait;
use tauri::AppHandle;
use tokio::sync::watch;

use super::Feature;
use crate::base::config::AccountConfig;
use crate::base::i18n::t;
use crate::base::log;
use crate::mail::model::{Finding, MailBody, MailSummary};
use rules::{CompiledRules, DetectionRule, HeaderMatch, MatchTrace, RuleKind, Stage, StageResult};

pub struct OtpFeature {
    app: AppHandle,
    rules: watch::Receiver<Vec<DetectionRule>>,
}

impl OtpFeature {
    pub fn new(app: AppHandle, rules: watch::Receiver<Vec<DetectionRule>>) -> Self {
        Self { app, rules }
    }

    /// The rules this account checks; often none.
    fn rules_for(&self, account: &AccountConfig) -> CompiledRules {
        CompiledRules::compile(&rule_store::rules_for(&self.rules.borrow(), &account.tag))
    }

    /// What was found: into the popup, the log and the list.
    fn show(&self, account: &AccountConfig, mail: &MailSummary, entry: &mut log::MailEntry, kind: RuleKind, label: &str, value: String) -> Finding {
        popup::show(&self.app, payload(&value, kind, label, account, mail));
        entry.outcome = log::Outcome::Found;
        entry.kind = Some(kind);
        entry.value = Some(value.clone());
        let name = if kind == RuleKind::Link { "link" } else { "code" };
        Finding { feature: "otp".into(), kind: name.into(), value, label: label.to_string() }
    }
}

#[async_trait]
impl Feature for OtpFeature {
    fn id(&self) -> &'static str {
        "otp"
    }

    fn wants_body(&self, account: &AccountConfig, mail: &MailSummary) -> bool {
        let from = mail.from_addr.as_deref().unwrap_or("");
        self.rules_for(account).rules.iter().any(|r| r.match_headers(from, &mail.subject) == Some(HeaderMatch::NeedsBody))
            || (waited_for(mail) && detect::worth_reading(&mail.subject, &mail.preview))
    }

    async fn analyse(&self, account: &AccountConfig, mail: &MailSummary, body: Option<&MailBody>) -> Vec<Finding> {
        let from = mail.from_addr.as_deref().unwrap_or("");
        let mut entry = log::MailEntry {
            uid: mail.uid,
            from: mail.from_addr.clone(),
            subject: Some(mail.subject.clone()),
            outcome: log::Outcome::NoMatch,
            kind: None,
            value: None,
            traces: vec![],
            timings: log::Timings::default(),
        };
        let mut found = vec![];
        for rule in &self.rules_for(account).rules {
            let trace = rule.trace(from, &mail.subject, body);
            let value = trace.value.clone();
            let headers_ok = trace.stages.iter().any(|s| s.stage == Stage::Subject && s.ok);
            entry.traces.push(trace);
            if let Some(code) = value {
                tracing::info!("[{}] OTP {:?} found (rule: {})", account.label, rule.kind, rule.label);
                found.push(self.show(account, mail, &mut entry, rule.kind, &rule.label, code));
                break;
            }
            if headers_ok {
                entry.outcome = log::Outcome::Partial;
            }
        }
        if found.is_empty() {
            let code = body.filter(|_| waited_for(mail)).and_then(|b| detect::find_in(&mail.subject, b));
            entry.traces.push(automatic_trace(mail, body.is_some(), code.as_deref()));
            if let Some(code) = code {
                tracing::info!("[{}] OTP found without a rule", account.label);
                let sender = mail.from_name.clone().or_else(|| mail.from_addr.clone()).unwrap_or_default();
                found.push(self.show(account, mail, &mut entry, RuleKind::Code, &sender, code));
            }
        }
        log::mail(&self.app, &account.id, &account.label, entry);
        found
    }

    fn glance(&self, mail: &MailSummary) -> Vec<Finding> {
        let code = detect::find_in_preview(&mail.subject, &mail.preview);
        code.map(|value| Finding { feature: "otp".into(), kind: "code".into(), value, label: String::new() }).into_iter().collect()
    }
}

/// Whether somebody may still wait for a code of this mail: not after the computer slept for a night.
fn waited_for(mail: &MailSummary) -> bool {
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_secs() as i64;
    mail.date.is_none_or(|sent| now - sent <= detect::FRESH_SECS)
}

/// The search without a rule, as the log shows it.
fn automatic_trace(mail: &MailSummary, read: bool, code: Option<&str>) -> MatchTrace {
    let detail = match (code, read) {
        (Some(_), _) => "a number next to a word like \"code\"",
        _ if !waited_for(mail) => "the mail is too old for a code",
        (None, true) => "no number next to a word like \"code\"",
        (None, false) => "nothing in it speaks of a code",
    };
    let stages = vec![
        StageResult { stage: Stage::Sender, ok: true, detail: "any sender".into() },
        StageResult { stage: Stage::Body, ok: code.is_some(), detail: detail.into() },
    ];
    MatchTrace { rule: t("otp.automatic", &[]), rule_id: String::new(), stages, value: code.map(str::to_string), spot: None }
}

/// What the code popup and the main window receive.
fn payload(code: &str, kind: RuleKind, rule: &str, account: &AccountConfig, mail: &MailSummary) -> String {
    serde_json::json!({
        "code": code,
        "kind": kind,
        "account": account.label,
        "account_id": account.id,
        "uid": mail.uid,
        "mail_id": mail.id,
        "rule": rule,
        "from": mail.from_addr,
        "subject": mail.subject,
        "timestamp": std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_secs(),
    })
    .to_string()
}
