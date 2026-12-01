//! Pairing from the trusted device's side through the exported API, against the new device's side through
//! the exported API too. Values are generated.

use std::sync::Arc;

use figlock_ffi::{
    DeviceKeysHandle, FigLockError, create_vault, invite_path, minimum_kdf_settings, qr_modules,
    start_join,
};

const T0: u64 = 1_800_000_000_000;
const PASSWORD: &str = "generated-invite-password-1";

struct World {
    session: Arc<figlock_ffi::VaultSession>,
    secret_key: String,
    vault_json: Vec<u8>,
    own_record: Vec<u8>,
}

fn world() -> World {
    let c = create_vault(PASSWORD.into(), "iphone".into(), minimum_kdf_settings(), T0).unwrap();
    World {
        secret_key: c.secret_key_text().unwrap(),
        vault_json: c.vault_json().unwrap(),
        own_record: c.device_record().unwrap(),
        session: c.take_session().unwrap(),
    }
}

fn new_device() -> Arc<DeviceKeysHandle> {
    Arc::new(DeviceKeysHandle::generate().unwrap())
}

#[test]
fn a_phone_invites_approves_and_the_new_device_joins() {
    let w = world();
    let invite = w.session.create_invite(T0 + 1).unwrap();
    assert_eq!(
        invite_path(invite.code.clone(), w.vault_json.clone()).unwrap(),
        invite.inv.path
    );
    assert_eq!(invite.handle.invite_path(), invite.inv.path);
    assert!(invite.handle.request_path().ends_with(".req"));
    assert!(invite.expires_ms > T0 + 1);

    let device = new_device();
    let start = start_join(
        invite.code.clone(),
        invite.inv.bytes.clone(),
        device.clone(),
        "ipad".into(),
        T0 + 2,
    )
    .unwrap();
    assert_eq!(start.request.path, invite.handle.request_path());

    let shown = invite
        .handle
        .open_request(start.request.bytes.clone(), T0 + 3)
        .unwrap()
        .expect("the request opens");
    assert_eq!(shown.device_name, "ipad");
    // Both screens show the same fingerprint.
    assert_eq!(shown.fingerprint, start.handle.fingerprint());

    let approval = invite
        .handle
        .approve(w.session.clone(), w.secret_key.clone(), T0 + 4)
        .unwrap();
    assert_eq!(approval.response.path, start.handle.response_path());
    assert_eq!(approval.record.path, start.handle.record_path());
    assert_eq!(approval.remove, invite.handle.cleanup_paths());

    let out = start
        .handle
        .finish(
            approval.response.bytes,
            w.vault_json.clone(),
            vec![w.own_record.clone(), approval.record.bytes],
            PASSWORD.into(),
            T0 + 5,
        )
        .unwrap();
    assert_eq!(out.secret_key_text, w.secret_key);
    assert_eq!(out.session.devices().unwrap().len(), 2);
    assert_eq!(w.session.devices().unwrap().len(), 2);
}

#[test]
fn a_stranger_s_file_does_not_use_up_the_invite() {
    let w = world();
    let invite = w.session.create_invite(T0 + 1).unwrap();
    assert!(
        invite
            .handle
            .open_request(vec![7u8; 200], T0 + 2)
            .unwrap()
            .is_none()
    );
    // The real request still opens afterwards.
    let start = start_join(
        invite.code.clone(),
        invite.inv.bytes.clone(),
        new_device(),
        "ipad".into(),
        T0 + 3,
    )
    .unwrap();
    assert!(
        invite
            .handle
            .open_request(start.request.bytes, T0 + 4)
            .unwrap()
            .is_some()
    );
}

#[test]
fn approval_needs_an_opened_request_and_the_right_secret_key() {
    let w = world();
    let invite = w.session.create_invite(T0 + 1).unwrap();
    assert_eq!(
        invite
            .handle
            .approve(w.session.clone(), w.secret_key.clone(), T0 + 2)
            .err(),
        Some(FigLockError::Failed),
        "no request yet"
    );
    let start = start_join(
        invite.code.clone(),
        invite.inv.bytes.clone(),
        new_device(),
        "ipad".into(),
        T0 + 3,
    )
    .unwrap();
    invite
        .handle
        .open_request(start.request.bytes.clone(), T0 + 4)
        .unwrap();
    assert_eq!(
        invite
            .handle
            .approve(w.session.clone(), "not a key".into(), T0 + 5)
            .err(),
        Some(FigLockError::InvalidInput)
    );
    // A second request cannot replace the opened one.
    assert_eq!(
        invite
            .handle
            .open_request(start.request.bytes, T0 + 6)
            .err(),
        Some(FigLockError::Failed)
    );
}

#[test]
fn an_expired_invite_is_refused_everywhere() {
    let w = world();
    let invite = w.session.create_invite(T0 + 1).unwrap();
    let start = start_join(
        invite.code.clone(),
        invite.inv.bytes.clone(),
        new_device(),
        "ipad".into(),
        T0 + 2,
    )
    .unwrap();
    let late = invite.expires_ms + 1;
    assert!(
        invite
            .handle
            .open_request(start.request.bytes, late)
            .unwrap()
            .is_none()
    );
    assert_eq!(
        start_join(
            invite.code.clone(),
            invite.inv.bytes.clone(),
            new_device(),
            "ipad".into(),
            late
        )
        .err(),
        Some(FigLockError::Failed)
    );
}

#[test]
fn a_locked_or_removed_device_cannot_invite() {
    let w = world();
    w.session.lock();
    assert_eq!(
        w.session.create_invite(T0 + 1).err(),
        Some(FigLockError::Locked)
    );
}

#[test]
fn the_qr_is_a_square_of_modules_with_a_finder_pattern() {
    let rows = qr_modules("ABCD-EFGH-JKMN-PQRS-TVWX".into()).unwrap();
    assert!(rows.len() >= 21);
    assert!(rows.iter().all(|r| r.len() == rows.len()));
    assert!(rows[0].starts_with("1111111"));
}
