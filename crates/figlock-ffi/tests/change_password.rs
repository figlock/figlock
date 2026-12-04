//! Changing the master password from the phone through the exported API (FIG-346). Values are generated.

use std::sync::Arc;

use figlock_core::{DeviceKeys, KdfParams, Vault};
use figlock_ffi::{DeviceKeysHandle, FigLockError, VaultSession, unlock_vault};

const T0: u64 = 1_800_000_000_000;
const OLD_PASSWORD: &str = "generated-old-password-1";
const NEW_PASSWORD: &str = "generated-new-password-2";

struct World {
    vault_json: Vec<u8>,
    secret: String,
    device: Arc<DeviceKeysHandle>,
    record: Vec<u8>,
}

fn keys_bytes(k: &DeviceKeys) -> Vec<u8> {
    let mut out = k.device_id.to_vec();
    out.extend_from_slice(k.sign_seed.expose());
    out.extend_from_slice(k.agree_priv.expose());
    out
}

fn world() -> World {
    let (vault, created) = Vault::create(OLD_PASSWORD, "phone", KdfParams::FLOOR, T0).unwrap();
    World {
        vault_json: created.vault_json,
        secret: created.secret_key.format().to_string(),
        device: Arc::new(DeviceKeysHandle::from_bytes(keys_bytes(vault.device_keys())).unwrap()),
        record: created.device_record,
    }
}

fn open(w: &World, vault_json: Vec<u8>, password: &str) -> Result<Arc<VaultSession>, FigLockError> {
    unlock_vault(
        vault_json,
        password.to_owned(),
        w.secret.clone(),
        w.device.clone(),
        "phone".to_owned(),
        vec![w.record.clone()],
        T0 + 1,
    )
    .map(|o| o.session)
}

#[test]
fn the_new_password_opens_the_vault_and_the_old_one_does_not() {
    let w = world();
    let session = open(&w, w.vault_json.clone(), OLD_PASSWORD).unwrap();
    let stored = session
        .change_password(
            OLD_PASSWORD.to_owned(),
            w.secret.clone(),
            NEW_PASSWORD.to_owned(),
        )
        .unwrap();
    assert_ne!(stored, w.vault_json);
    // The Secret Key is unchanged: the same text opens the vault with the new password.
    assert!(open(&w, stored.clone(), NEW_PASSWORD).is_ok());
    assert!(matches!(
        open(&w, stored, OLD_PASSWORD),
        Err(FigLockError::Failed)
    ));
}

#[test]
fn a_wrong_current_password_or_secret_key_changes_nothing() {
    let w = world();
    let session = open(&w, w.vault_json.clone(), OLD_PASSWORD).unwrap();
    assert!(matches!(
        session.change_password(
            "generated-wrong-password".to_owned(),
            w.secret.clone(),
            NEW_PASSWORD.to_owned()
        ),
        Err(FigLockError::Failed)
    ));
    let other = Vault::create(OLD_PASSWORD, "x", KdfParams::FLOOR, T0)
        .unwrap()
        .1
        .secret_key
        .format()
        .to_string();
    assert!(matches!(
        session.change_password(OLD_PASSWORD.to_owned(), other, NEW_PASSWORD.to_owned()),
        Err(FigLockError::Failed)
    ));
    // The session still changes with the right pair afterwards: the failed tries left it untouched.
    assert!(
        session
            .change_password(
                OLD_PASSWORD.to_owned(),
                w.secret.clone(),
                NEW_PASSWORD.to_owned()
            )
            .is_ok()
    );
}

#[test]
fn a_malformed_secret_key_or_short_new_password_is_invalid_input() {
    let w = world();
    let session = open(&w, w.vault_json.clone(), OLD_PASSWORD).unwrap();
    assert!(matches!(
        session.change_password(
            OLD_PASSWORD.to_owned(),
            "not a secret key".to_owned(),
            NEW_PASSWORD.to_owned()
        ),
        Err(FigLockError::InvalidInput)
    ));
    assert!(matches!(
        session.change_password(
            OLD_PASSWORD.to_owned(),
            w.secret.clone(),
            "short".to_owned()
        ),
        Err(FigLockError::InvalidInput)
    ));
}

#[test]
fn a_locked_session_cannot_change_the_password() {
    let w = world();
    let session = open(&w, w.vault_json.clone(), OLD_PASSWORD).unwrap();
    session.lock();
    assert!(matches!(
        session.change_password(
            OLD_PASSWORD.to_owned(),
            w.secret.clone(),
            NEW_PASSWORD.to_owned()
        ),
        Err(FigLockError::Locked)
    ));
}
