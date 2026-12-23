//! Start at login: an entry in the desktop's autostart folder (`$XDG_CONFIG_HOME/autostart/maillet.desktop`).
//! The file itself is the setting, so removing it by hand or in the desktop's own settings is seen here too.

use std::path::{Path, PathBuf};

const FILE: &str = "maillet.desktop";

fn entry_path() -> Option<PathBuf> {
    dirs::config_dir().map(|d| d.join("autostart").join(FILE))
}

/// What to start: the AppImage itself when running from one (the mounted binary is gone after quitting),
/// otherwise this binary.
pub fn program() -> Option<PathBuf> {
    std::env::var_os("APPIMAGE").map(PathBuf::from).filter(|p| p.is_file()).or_else(|| std::env::current_exe().ok())
}

/// `Exec` wants spaces and a few other characters quoted.
fn quoted(path: &Path) -> String {
    let s = path.to_string_lossy();
    let mut out = String::with_capacity(s.len() + 2);
    out.push('"');
    for c in s.chars() {
        if matches!(c, '"' | '`' | '$' | '\\') {
            out.push('\\');
        }
        out.push(c);
    }
    out.push('"');
    out
}

fn entry(program: &Path) -> String {
    format!("[Desktop Entry]\nType=Application\nName=Maillet\nComment=Mail in the system tray\nIcon=maillet\nExec={}\nTerminal=false\nX-GNOME-Autostart-enabled=true\n", quoted(program))
}

pub fn enabled() -> bool {
    entry_path().is_some_and(|p| p.is_file())
}

pub fn set(on: bool) -> std::io::Result<()> {
    let path = entry_path().ok_or_else(|| std::io::Error::other("no config directory"))?;
    if !on {
        return match std::fs::remove_file(&path) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e),
            _ => Ok(()),
        };
    }
    let program = program().ok_or_else(|| std::io::Error::other("program path unknown"))?;
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir)?;
    }
    std::fs::write(&path, entry(&program))
}

/// The program may have moved since the entry was written (a new AppImage file): point the entry at
/// the one running now.
pub fn refresh() {
    let (Some(path), Some(program)) = (entry_path(), program()) else { return };
    let want = entry(&program);
    if path.is_file() && std::fs::read_to_string(&path).is_ok_and(|have| have != want) {
        let _ = std::fs::write(&path, want);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn exec_is_quoted() {
        let e = entry(Path::new("/home/me/My Apps/Maillet $1.AppImage"));
        assert!(e.contains("Exec=\"/home/me/My Apps/Maillet \\$1.AppImage\"\n"));
        assert!(e.starts_with("[Desktop Entry]\n"));
    }
}
