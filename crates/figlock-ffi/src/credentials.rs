//! Changing the master password from the phone (ADR-0022, FIG-346): the same `Vault::change_credentials` the CLI
//! and the desktop call, with no Secret Key rotation and no Vault Key rotation.

use figlock_core::{CredentialChange, SecretKey};
use zeroize::Zeroizing;

use crate::error::{FigLockError, Result};
use crate::session::VaultSession;

/// The shortest password FigLock accepts, the same typo guard as the CLI, desktop and onboarding.
const MIN_PASSWORD_CHARS: usize = 8;

#[uniffi::export]
impl VaultSession {
    /// Set a new master password. `password` and `secret_key` are the current credentials and are checked by
    /// opening the Vault Key: a wrong pair is `Failed`, a malformed Secret Key or a new password under 8
    /// characters is `InvalidInput`, and nothing changes. The Secret Key stays the same. Returns the new
    /// `vault.json` for the caller to store; other devices fail their next quick unlock and ask for the new
    /// password.
    pub fn change_password(
        &self,
        password: String,
        secret_key: String,
        new_password: String,
    ) -> Result<Vec<u8>> {
        let password = Zeroizing::new(password);
        let secret_key = Zeroizing::new(secret_key);
        let new_password = Zeroizing::new(new_password);
        if new_password.chars().count() < MIN_PASSWORD_CHARS {
            return Err(FigLockError::InvalidInput);
        }
        let secret = SecretKey::parse(&secret_key).map_err(|_| FigLockError::InvalidInput)?;
        self.write(|v| {
            Ok(v.change_credentials(
                &password,
                &secret,
                CredentialChange {
                    new_password: Some(&new_password),
                    ..CredentialChange::default()
                },
            )?
            .vault_json)
        })
    }
}
