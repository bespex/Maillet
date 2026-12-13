//! Writing mails: sending with a wait, answers and forwards, drafts, and the mails of one's own that
//! wait for an answer (a star in Sent).

use tauri::{async_runtime, AppHandle, Emitter, Manager, State};

use super::{account_by_id, err, locate, AppState};
use crate::base::config::{self, AccountConfig};
use crate::base::i18n::t;
use crate::base::notify;
use crate::mail::model::MailSummary;
use crate::mail::parse::{self, Draft};
use crate::mail::send::{self, Outgoing, SendState};

/// Drafts and waiting mails listed per account.
const LIMIT: usize = 100;

async fn sending_account(state: &AppState, id: &str) -> Result<AccountConfig, String> {
    let account = account_by_id(state, id).await?;
    if account.is_graph() || !account.smtp.is_set() {
        return Err(t("send.no_smtp", &[]));
    }
    Ok(account)
}

#[derive(serde::Serialize)]
pub struct Queued {
    /// Seconds left to undo.
    wait: u32,
    /// Message-ID of the draft on the server.
    draft: String,
}

/// Sends a mail: once this returns it lies on the server as a draft and leaves when the wait set by
/// the user is over; before that every mistake comes back as an error. `job` is chosen by the window,
/// which hears the rest as `send-state` events. `done` is the id of the inbox mail this answers: it is
/// archived once the mail has left.
#[tauri::command]
pub async fn send_mail(app: AppHandle, state: State<'_, AppState>, account_id: String, mail: Outgoing, job: String, done: Option<String>) -> Result<Queued, String> {
    let account = sending_account(&state, &account_id).await?;
    let wait = state.config.lock().await.send_wait.unwrap_or(config::SEND_WAIT).min(config::MAX_SEND_WAIT);
    let (commands, outbox) = (state.commands.clone(), state.outbox.clone());
    let prepared = outbox.prepare(&commands, &account, &mail, &job).await.map_err(err)?;
    let queued = Queued { wait, draft: prepared.message_id().to_string() };
    async_runtime::spawn(async move {
        let emit = |st: SendState| {
            // The window may be closed by now: what went wrong is told on the desktop too.
            let notice = match &st {
                SendState::Failed { error, uncertain } => Some((if *uncertain { "send.uncertain" } else { "send.failed" }, error)),
                SendState::Incomplete { error } => Some(("send.incomplete", error)),
                _ => None,
            };
            if let Some((key, e)) = notice {
                notify::show(format!("Maillet – {}", mail.subject), t(key, &[("e", e)]));
            }
            let mut v = serde_json::to_value(&st).unwrap_or_default();
            v["job"] = job.clone().into();
            let _ = app.emit("send-state", v);
        };
        let left = outbox.finish(&commands, &account, &prepared, wait, &job, &emit).await;
        // Drafts and Sent look different now.
        let _ = app.emit("outgoing-changed", ());
        if !left {
            return;
        }
        let Some(mail_id) = done else { return };
        let state = app.state::<AppState>();
        let archived = match locate(&state, &mail_id).await {
            Ok((acc, uid)) => commands.archive(&acc, uid).await.map(|_| state.store.remove(&acc.id, uid)).map_err(err),
            Err(e) => Err(e),
        };
        if let Err(e) = archived {
            emit(SendState::Incomplete { error: t("send.not_archived", &[("e", &e)]) });
        }
    });
    Ok(queued)
}

/// Undo: stops a mail that is still waiting. False if it has gone already.
#[tauri::command]
pub async fn cancel_send(state: State<'_, AppState>, job: String) -> Result<bool, String> {
    Ok(state.outbox.cancel(&job).await)
}

/// "New mail" from the tray: shows the window with an empty page to write on.
pub fn open(app: &AppHandle) {
    super::windows::show_main(app, None);
    let _ = app.emit("compose", ());
}

#[derive(serde::Serialize)]
pub struct Start {
    subject: String,
    body: String,
}

/// Subject and quoted text an answer or a forward starts with. `date` comes formatted from the window.
#[tauri::command]
pub fn start_answer(subject: String, who: String, date: String, text: String, forward: bool) -> Start {
    Start {
        subject: if forward { send::forward_subject(&subject) } else { send::reply_subject(&subject) },
        body: send::quote(&crate::base::i18n::language(), &date, &who, &text),
    }
}

/// Saves an unfinished mail in Drafts (in place of `mail.draft`). Returns its Message-ID.
#[tauri::command]
pub async fn save_draft(app: AppHandle, state: State<'_, AppState>, account_id: String, mail: Outgoing) -> Result<String, String> {
    let account = sending_account(&state, &account_id).await?;
    let id = send::save_draft(&state.commands, &account, &mail).await.map_err(err)?;
    let _ = app.emit("outgoing-changed", ());
    Ok(id)
}

#[tauri::command]
pub async fn read_draft(state: State<'_, AppState>, account_id: String, message_id: String) -> Result<Draft, String> {
    let account = account_by_id(&state, &account_id).await?;
    let folder = state.commands.role_folder(&account, "drafts").await.map_err(err)?;
    let content = state.commands.content_by_message_id(&account, vec![folder], &message_id).await.map_err(err)?;
    Ok(parse::parse_draft(&content.raw))
}

#[tauri::command]
pub async fn discard_draft(app: AppHandle, state: State<'_, AppState>, account_id: String, message_id: String) -> Result<(), String> {
    let account = account_by_id(&state, &account_id).await?;
    let folder = state.commands.role_folder(&account, "drafts").await.map_err(err)?;
    state.commands.remove_message_id(&account, &folder, &message_id).await.map_err(err)?;
    let _ = app.emit("outgoing-changed", ());
    Ok(())
}

/// What an account has under way.
#[derive(Default, serde::Serialize)]
pub struct Outgoings {
    account_id: String,
    /// Folder paths, if the account has them.
    sent: Option<String>,
    drafts_folder: Option<String>,
    drafts: Vec<MailSummary>,
    /// Sent mails with a star: an answer is expected.
    waiting: Vec<MailSummary>,
    /// Message-IDs of waiting mails that answer an earlier mail of one's own (a nudge).
    followups: Vec<String>,
}

/// Drafts and waiting mails of all accounts that can send. An account that does not answer is left out.
#[tauri::command]
pub async fn list_outgoing(state: State<'_, AppState>) -> Result<Vec<Outgoings>, String> {
    let accounts = config::accounts_with_passwords_in(&state.config).await.map_err(err)?;
    let commands = &state.commands;
    let all = accounts.iter().filter(|a| !a.is_graph() && !a.server.is_empty() && !a.pass.is_empty()).map(|a| async move {
        let read = async {
            let [sent, drafts_folder] = commands.find_roles(a, ["sent", "drafts"]).await?;
            let waiting = match &sent {
                Some(f) => commands.flagged_mails(a, f, LIMIT).await?,
                None => vec![],
            };
            let drafts = match &drafts_folder {
                Some(f) => commands.folder_mails(a, f, LIMIT).await?,
                None => vec![],
            };
            // "Nudged": the mail answers one that is in the sent folder too. Needs no state of its own.
            let mut followups = vec![];
            if let Some(f) = &sent {
                for parent in waiting.iter().filter_map(|w| w.in_reply_to.as_deref().zip(w.message_id.as_deref())) {
                    if commands.has_message_id(a, f, parent.0).await.unwrap_or(false) {
                        followups.push(parent.1.to_string());
                    }
                }
            }
            anyhow::Ok(Outgoings { account_id: a.id.clone(), sent, drafts_folder, drafts, waiting, followups })
        };
        read.await.inspect_err(|e| tracing::warn!("[{}] drafts and sent mails: {e:#}", a.label)).ok()
    });
    Ok(futures_util::future::join_all(all).await.into_iter().flatten().collect())
}

/// "Expect an answer" (`on`) or not any more, for a mail in Sent.
#[tauri::command]
pub async fn set_expected(app: AppHandle, state: State<'_, AppState>, account_id: String, message_id: String, on: bool) -> Result<(), String> {
    let account = account_by_id(&state, &account_id).await?;
    let [Some(sent)] = state.commands.find_roles(&account, ["sent"]).await.map_err(err)? else { return Err("No sent folder found".into()) };
    state.commands.flag_message_id(&account, &sent, &message_id, on).await.map_err(err)?;
    let _ = app.emit("outgoing-changed", ());
    Ok(())
}

#[tauri::command]
pub async fn set_send_wait(app: AppHandle, seconds: u32) -> Result<(), String> {
    let shared = app.state::<AppState>().config.clone();
    async_runtime::spawn_blocking(move || config::set_send_wait(&shared, seconds)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("settings-changed", ());
    Ok(())
}
