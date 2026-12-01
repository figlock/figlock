//! The two ways to stop having a vault on this Mac, from Settings (FIG-310, ADR-0051): remove it from this Mac
//! only, or delete it everywhere.

use figlock_session::config;
use figlock_session::session::peek_vault_id;
use figlock_session::sync::{self, SyncError};
use figlock_session::{quick, secret_key_store};

use super::{CmdError, CmdRes, Desk};

impl Desk {
    /// Remove the vault from this Mac only: lock, forget this Mac's config and keys and the Secret Key and Touch ID
    /// entries kept for it. The vault folder is left as it is and so is every synced copy (Google Drive, iCloud
    /// Drive, other folders), so the vault can be opened here again with the Secret Key and password. `confirmed`
    /// is the person's explicit yes, asked for in the window.
    pub fn remove_from_this_mac(&self, confirmed: bool) -> CmdRes<()> {
        if !confirmed {
            return Err(CmdError::new(
                "not_confirmed",
                "Confirm that this Mac should stop using this vault.",
            ));
        }
        let vault = peek_vault_id().ok();
        self.inner().drop_session();
        if let Some(vault) = vault.as_deref() {
            config::remember_earlier_device(vault);
        }
        forget_keys(vault.as_deref());
        config::forget();
        Ok(())
    }

    /// Delete the vault everywhere (ADR-0051): Google Drive, every sync folder and this Mac's folder, then this
    /// Mac's keys, the Secret Key and Touch ID entries and the Google sign-in. Needs the typed phrase, checked here
    /// and not only by the window. Nothing is deleted unless every place can be reached and holds this vault; a
    /// run that fails half way can be repeated. The vault stays open until the deletion has worked.
    pub fn delete_vault_everywhere(&self, confirmation: &str) -> CmdRes<()> {
        let cfg = config::load()?;
        match sync::delete_everywhere(&cfg, confirmation) {
            Ok(_) => {
                self.inner().drop_session();
                *self.sync_state() = super::sync::SyncState::new();
                Ok(())
            }
            Err(SyncError::NotConfirmed) => Err(CmdError::new(
                "not_confirmed",
                format!(
                    "Type \"{}\" exactly to delete the vault everywhere. Nothing was deleted.",
                    sync::DELETE_VAULT_PHRASE
                ),
            )),
            Err(SyncError::ForeignVault) => Err(CmdError::new(
                "foreign_vault",
                "A place this vault is synced to holds a different vault, so nothing was deleted.",
            )),
            Err(SyncError::SignIn) => Err(CmdError::new(
                "drive_sign_in",
                "Sign in to Google first, or turn Google Drive sync off. Nothing was deleted.",
            )),
            Err(SyncError::Busy) => Err(CmdError::new(
                "sync_failed",
                "A sync is running right now. Wait a moment and try again. Nothing was deleted.",
            )),
            Err(SyncError::Offline) => Err(CmdError::new(
                "storage_unreachable",
                "FigLock could not reach where the vault is stored. Check your connection and try again. Nothing was deleted.",
            )),
            Err(e) => Err(CmdError::new(
                "sync_failed",
                format!(
                    "Could not finish deleting the vault; some files may already be gone. Try again. {e}"
                ),
            )),
        }
    }
}

fn forget_keys(vault: Option<&str>) {
    let Some(vault) = vault else { return };
    if let Ok(keys) = secret_key_store::system() {
        let _ = keys.forget(vault);
    }
    if let Ok(q) = quick::system() {
        let _ = q.forget(vault);
    }
}
