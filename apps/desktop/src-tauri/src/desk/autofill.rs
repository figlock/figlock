//! AutoFill in Safari and other apps (ADR-0057, FIG-429): the person turns it on in Settings, and from then on this
//! app keeps a copy of the vault and the Touch ID key where the sandboxed AutoFill extension can read them.
//!
//! The copy is made when AutoFill is turned on, at every full unlock, and after every save or sync (the sync round
//! runs after a save too), so a login added here is there the next time the extension opens. Turning it off, turning
//! Touch ID off, or anything that ends the quick unlock key removes the copy and the shared device keys. The
//! extension opens the copy only with Touch ID, never writes, and never sees the Secret Key or the password.

use std::fs;
use std::path::{Path, PathBuf};

use figlock_session::autofill::{self, Source};
use figlock_session::config;
use figlock_session::session::vault_id_of;
use serde::Serialize;

use super::{CmdError, CmdRes, Desk, VaultState};

/// What Settings shows for AutoFill.
#[derive(Serialize, Debug, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct AutofillView {
    /// This Mac can offer it: Touch ID is on through the Secure Enclave, which the extension unlocks with.
    pub available: bool,
    /// The person turned it on.
    pub on: bool,
    /// A copy is in place for the extension.
    pub published: bool,
}

fn flag_path(home: &Path) -> PathBuf {
    home.join("autofill.json")
}

fn wanted(home: &Path) -> bool {
    fs::read(flag_path(home))
        .ok()
        .and_then(|b| serde_json::from_slice::<serde_json::Value>(&b).ok())
        .is_some_and(|v| v["on"] == true)
}

fn set_wanted(home: &Path, on: bool) -> CmdRes<()> {
    config::private_dir(home)?;
    fs::write(flag_path(home), serde_json::json!({ "on": on }).to_string())
        .map_err(|e| CmdError::new("failed", e.to_string()))
}

fn not_available() -> CmdError {
    CmdError::new(
        "autofill_unavailable",
        "AutoFill needs Touch ID turned on for FigLock on this Mac. Turn it on in Settings first.",
    )
}

impl Desk {
    pub fn autofill_view(&self) -> AutofillView {
        let Ok(home) = config::home() else {
            return AutofillView {
                available: false,
                on: false,
                published: false,
            };
        };
        AutofillView {
            available: cfg!(target_os = "macos") && autofill::quick_unlock_ready(&home),
            on: wanted(&home),
            published: autofill::container().is_ok_and(|c| autofill::is_published(&c)),
        }
    }

    /// Turn AutoFill on: the copy is made now, so a failure (not signed for AutoFill, no Touch ID) is shown here and
    /// the switch stays off.
    pub fn turn_autofill_on(&self) -> CmdRes<VaultState> {
        if self.inner().session.is_none() {
            return Err(CmdError::new(
                "locked",
                "The vault is locked. Unlock it to continue.",
            ));
        }
        let home = config::home()?;
        if !autofill::quick_unlock_ready(&home) {
            return Err(not_available());
        }
        set_wanted(&home, true)?;
        if let Err(e) = self.autofill_publish(true) {
            let _ = set_wanted(&home, false);
            return Err(CmdError::new("autofill_failed", e));
        }
        self.state()
    }

    pub fn turn_autofill_off(&self) -> CmdRes<VaultState> {
        self.stop_autofill();
        self.state()
    }

    /// Remove what AutoFill shares and forget that it was on. Safe to repeat, and used by everything that ends the
    /// quick unlock key.
    pub(super) fn stop_autofill(&self) {
        let Ok(home) = config::home() else { return };
        let _ = set_wanted(&home, false);
        let vault_id = config::load()
            .ok()
            .and_then(|c| fs::read(c.place.local.join("vault.json")).ok())
            .and_then(|b| vault_id_of(&b).ok());
        if let Ok(container) = autofill::container() {
            let _ = autofill::unpublish(&container, vault_id.as_deref(), &*autofill::secrets());
        }
        let _ = figlock_biometric::identities::clear();
    }

    /// Keep the copy current when AutoFill is on; nothing when it is off. Never fails the caller: a copy that could
    /// not be made is tried again at the next save, sync or unlock. `fresh_unlock` is a full unlock here.
    pub(super) fn autofill_refresh(&self, fresh_unlock: bool) {
        let Ok(home) = config::home() else { return };
        if !wanted(&home) {
            return;
        }
        // Whatever ended the quick unlock key (new credentials, a removed device, Touch ID off) ends this too.
        if autofill::quick_unlock_ready(&home) {
            let _ = self.autofill_publish(fresh_unlock);
        } else {
            self.stop_autofill();
        }
    }

    fn autofill_publish(&self, fresh_unlock: bool) -> Result<(), String> {
        let cfg = config::load().map_err(|e| e.0)?;
        let home = config::home().map_err(|e| e.0)?;
        let vault_json = fs::read(cfg.place.local.join("vault.json"))
            .map_err(|_| "there is no vault on this Mac".to_owned())?;
        let vault_id = vault_id_of(&vault_json).map_err(|e| e.0)?;
        let device = config::load_device().map_err(|e| e.0)?;
        let container = autofill::container().map_err(|e| e.0)?;
        let changed = autofill::publish(
            &Source {
                home: &home,
                vault_dir: &cfg.place.local,
                vault_id: &vault_id,
                device: &device,
            },
            &container,
            &*autofill::secrets(),
            fresh_unlock,
        )
        .map_err(|e| e.0)?;
        if changed || fresh_unlock {
            self.update_identities();
        }
        Ok(())
    }

    /// Tell the system which sites FigLock has logins for, so Safari offers them. Off the calling thread: the system
    /// can take a while for a large vault. Needs the vault open; a locked vault keeps the list it last had.
    fn update_identities(&self) {
        let json = {
            let mut inner = self.inner();
            let Some(session) = inner.session.as_mut() else {
                return;
            };
            autofill::identities_json(&session.items(false))
        };
        std::thread::spawn(move || {
            let _ = figlock_biometric::identities::replace(&json);
        });
    }
}
