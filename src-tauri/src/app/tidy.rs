//! Tidying up the old inbox: a one-time, explicit step per account (docs/Review.md, M2).
//!
//! Mails without a star that arrived before a fixed day move to the archive, in chunks the window
//! can stop between, and can be brought back. Read and unread are left alone.

use serde::{Deserialize, Serialize};
use tauri::{async_runtime, AppHandle, Emitter, Manager, State};

use super::{account_by_id, err, AppState};
use crate::base::config::{self, AccountConfig};

/// Mails moved per call: small enough for a steady progress and a quick stop.
const CHUNK: usize = 200;
/// Microsoft Graph moves one mail per request.
const CHUNK_GRAPH: usize = 25;

/// Days since 1970-01-01 (UTC) of today.
fn today() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap_or_default().as_secs() as i64 / 86_400
}

#[derive(Serialize)]
pub struct OldScan {
    /// Mails in the inbox.
    total: usize,
    /// Of them: without a star and older than the cutoff.
    old: usize,
    /// The day the window asked about, fixed here and passed back by it for every step.
    cutoff: i64,
}

/// How much of the inbox is older than `days` days (and has no star).
#[tauri::command]
pub async fn old_scan(state: State<'_, AppState>, account_id: String, days: u32) -> Result<OldScan, String> {
    let account = account_by_id(&state, &account_id).await?;
    let cutoff = today() - days as i64;
    let (total, old) = state.commands.old_inbox(&account, cutoff).await.map_err(err)?;
    Ok(OldScan { total, old: old.len(), cutoff })
}

/// What one chunk moved: enough to bring it back.
#[derive(Serialize, Deserialize)]
pub struct OldMoved {
    account_id: String,
    folder: String,
    message_ids: Vec<String>,
}

#[derive(Serialize)]
pub struct OldChunk {
    moved: usize,
    /// Still to move after this chunk.
    left: usize,
    undo: OldMoved,
}

/// Moves the next chunk of the old inbox to the archive. The window calls it until `left` is 0 or
/// the user stops; what was moved stays moved. The same `cutoff` every time.
#[tauri::command]
pub async fn old_archive(state: State<'_, AppState>, account_id: String, cutoff: i64) -> Result<OldChunk, String> {
    let account = account_by_id(&state, &account_id).await?;
    let (_, old) = state.commands.old_inbox(&account, cutoff).await.map_err(err)?;
    let size = if account.is_graph() { CHUNK_GRAPH } else { CHUNK };
    let chunk = &old[..old.len().min(size)];
    if chunk.is_empty() {
        return Ok(OldChunk { moved: 0, left: 0, undo: OldMoved { account_id, folder: String::new(), message_ids: vec![] } });
    }
    let (folder, message_ids) = state.commands.archive_old(&account, chunk).await.map_err(err)?;
    state.store.remove_many(&account.id, chunk);
    Ok(OldChunk { moved: chunk.len(), left: old.len() - chunk.len(), undo: OldMoved { account_id, folder, message_ids } })
}

/// Brings moved chunks back to the inbox, as they were (read stays read). Returns how many.
#[tauri::command]
pub async fn old_restore(state: State<'_, AppState>, items: Vec<OldMoved>) -> Result<usize, String> {
    let accounts = config::accounts_with_passwords_in(&state.config).await.map_err(err)?;
    let mut moved = 0;
    for item in items.iter().filter(|i| !i.message_ids.is_empty()) {
        let Some(account) = accounts.iter().find(|a| a.id == item.account_id) else { continue };
        moved += state.commands.restore_old(account, &item.folder, &item.message_ids).await.map_err(err)?;
    }
    state.check_now.notify_waiters();
    Ok(moved)
}

/// The answer to the question: `before` = hide everything older than that day, `None` = show all.
/// (Moving to the archive needs no stored day: the mails are gone.) Returns the accounts.
#[tauri::command]
pub async fn old_choose(app: AppHandle, account_id: String, before: Option<i64>) -> Result<Vec<AccountConfig>, String> {
    let shared = app.state::<AppState>().config.clone();
    let accounts = async_runtime::spawn_blocking(move || config::set_old_choice(&shared, &account_id, before)).await.map_err(|e| e.to_string())?.map_err(err)?;
    let _ = app.emit("accounts-changed", ());
    super::shared_sync::poke(&app);
    Ok(accounts)
}

/// "Tidy up the old inbox" in the account settings: opens the window with the question.
#[tauri::command]
pub fn tidy_old_inbox(app: AppHandle, account_id: String) {
    super::windows::show_main(&app, None);
    let _ = app.emit("tidy-old", account_id);
}
