//! Desktop notifications.
//!
//! Shown on a plain thread: notify-rust talks D-Bus via a blocking call that
//! starts its own async runtime, which panics inside a Tokio worker (zbus
//! uses Tokio here because ksni enables it). tauri-plugin-notification calls
//! it from a Tokio task, so it is not used for showing notifications.

pub fn show(title: impl Into<String>, body: impl Into<String>) {
    let (title, body) = (title.into(), body.into());
    std::thread::spawn(move || {
        if let Err(e) = notify_rust::Notification::new().appname("Maillet").summary(&title).body(&body).icon("mail-unread").show() {
            tracing::warn!("Notification failed: {e}");
        }
    });
}

/// Notification that runs `on_click` when it is clicked.
pub fn show_clickable(title: impl Into<String>, body: impl Into<String>, on_click: impl FnOnce() + Send + 'static) {
    clickable(title.into(), body.into(), false, on_click);
}

/// Like [`show_clickable`], but quiet: low urgency and no sound, for "Nebenbei".
pub fn show_quiet(title: impl Into<String>, body: impl Into<String>, on_click: impl FnOnce() + Send + 'static) {
    clickable(title.into(), body.into(), true, on_click);
}

fn clickable(title: String, body: String, quiet: bool, on_click: impl FnOnce() + Send + 'static) {
    std::thread::spawn(move || {
        let mut n = notify_rust::Notification::new();
        n.appname("Maillet").summary(&title).body(&escape(&body)).icon("mail-unread").action("default", &super::i18n::t("notify.open", &[]));
        if quiet {
            n.urgency(notify_rust::Urgency::Low).hint(notify_rust::Hint::SuppressSound(true));
        }
        let shown = n.show();
        match shown {
            // Blocks this thread until the notification is clicked or closed.
            Ok(handle) => handle.wait_for_action(|action| {
                if action == "default" {
                    on_click();
                }
            }),
            Err(e) => tracing::warn!("Notification failed: {e}"),
        }
    });
}

/// Notification servers interpret a little HTML in the body.
fn escape(text: &str) -> String {
    text.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;")
}
