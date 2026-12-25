//! Start at login: delegated to [`bespex_desktop::autostart`].

use std::path::PathBuf;

use bespex_desktop::autostart::AutostartConfig;

const CONFIG: AutostartConfig<'static> = AutostartConfig::new(
    "maillet.desktop",
    "Maillet",
    "Mail in the system tray",
    "maillet",
);

pub fn program() -> Option<PathBuf> {
    bespex_desktop::autostart::program()
}

pub fn enabled() -> bool {
    CONFIG.enabled()
}

pub fn set(on: bool) -> std::io::Result<()> {
    CONFIG.set(on)
}

pub fn refresh() {
    CONFIG.refresh();
}
