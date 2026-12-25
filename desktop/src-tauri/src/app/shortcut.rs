//! Global shortcut that opens and closes the window as a sidebar, using [`bespex_desktop::hotkey`].

use serde::Serialize;
use std::sync::Mutex;
use tauri::{AppHandle, Manager};
use tauri_plugin_global_shortcut::GlobalShortcutExt;

use super::windows;

pub const DEFAULT: &str = "Ctrl+Alt+M";

#[derive(Debug, Clone, Default, Serialize)]
pub struct Status {
    /// Configured keys; empty if switched off.
    pub keys: String,
    /// Why the shortcut could not be registered.
    pub error: Option<String>,
}

#[derive(Default)]
pub struct ShortcutStatus(Mutex<Status>);

impl ShortcutStatus {
    pub fn get(&self) -> Status {
        self.0.lock().unwrap().clone()
    }
}

pub fn plugin() -> tauri::plugin::TauriPlugin<tauri::Wry> {
    bespex_desktop::hotkey::plugin(windows::toggle_main_by_key)
}

/// Replaces the current shortcut (settings: "General"). Empty switches it off.
pub fn change(app: &AppHandle, keys: &str) -> Result<Status, String> {
    let keys = keys.trim();
    bespex_desktop::hotkey::parse(keys).map_err(|_| format!("Invalid shortcut: {keys}"))?;
    let _ = app.global_shortcut().unregister_all();
    register(app, Some(keys.to_string()));
    Ok(app.state::<ShortcutStatus>().get())
}

/// Registers the configured shortcut (or the default) and records the outcome.
pub fn register(app: &AppHandle, configured: Option<String>) {
    let keys = configured.unwrap_or_else(|| DEFAULT.to_string()).trim().to_string();
    let error = match bespex_desktop::hotkey::parse(&keys) {
        Err(_) => Some(format!("Invalid shortcut: {keys}")),
        Ok(None) => None,
        Ok(Some(shortcut)) => app.global_shortcut().register(shortcut).err().map(|e| e.to_string()),
    };
    match &error {
        None if !keys.is_empty() => tracing::info!("Global shortcut {keys} registered"),
        Some(e) => tracing::warn!("Global shortcut {keys} not available: {e}"),
        _ => {}
    }
    *app.state::<ShortcutStatus>().0.lock().unwrap() = Status { keys, error };
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_default_shortcut_parses() {
        assert!(bespex_desktop::hotkey::parse(DEFAULT).unwrap().is_some());
        assert!(bespex_desktop::hotkey::parse("Super+Shift+F12").unwrap().is_some());
        assert!(bespex_desktop::hotkey::parse("Ctrl+Alt+").is_err());
    }
}
