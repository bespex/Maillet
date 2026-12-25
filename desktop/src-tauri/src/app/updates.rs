//! Updates for the AppImage (startup + daily interval + manual check), delegated to
//! [`bespex_desktop::updates`].

use bespex_desktop::updates::{CheckOutcome, DEFAULT_INTERVAL, UpdateHooks};
use tauri::{AppHandle, Manager};

fn hooks() -> UpdateHooks {
    UpdateHooks::default().with_before_restart(|handle| async move {
        super::compose::until_sent(&handle).await;
        // Else the new version would find this one running and leave.
        handle.state::<super::instance::Lock>().release();
    })
}

fn is_german() -> bool {
    crate::base::i18n::language() == "de"
}

pub fn check_in_background(app: &AppHandle) {
    bespex_desktop::updates::start_periodic(app, is_german(), DEFAULT_INTERVAL, hooks());
}

#[allow(dead_code)]
pub async fn check_manually(app: &AppHandle) -> CheckOutcome {
    bespex_desktop::updates::check_now(app, is_german(), true, hooks()).await
}
