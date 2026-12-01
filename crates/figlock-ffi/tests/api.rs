//! The exported API as the Swift and Kotlin apps call it: create, unlock, items, search, commit and apply,
//! kit, and the negative cases from `AGENTS.md` (wrong key, tampered file, locked use, bad handles).
//! Values are generated; nothing here is a real secret.

use std::sync::Arc;

use figlock_ffi::{
    CreatedVault, DeviceKeysHandle, FieldInput, FigLockError, VaultSession, create_vault,
    default_kdf_settings, minimum_kdf_settings, render_emergency_kit, secret_key_is_valid,
    unlock_vault,
};

const T0: u64 = 1_800_000_000_000;
const PASSWORD: &str = "generated-test-password-1";
const SECRET: &str = "generated-test-secret-value-7";

fn created() -> Arc<CreatedVault> {
    create_vault(
        PASSWORD.into(),
        "test phone".into(),
        minimum_kdf_settings(),
        T0,
    )
    .unwrap()
}

fn field(name: &str, value: &str) -> FieldInput {
    FieldInput {
        name: name.into(),
        value: value.into(),
    }
}

fn add_login(s: &VaultSession) -> String {
    s.add_item(
        "login".into(),
        "personal".into(),
        vec![
            field("title", "Cloudflare"),
            field("url/a1", "https://dash.cloudflare.com"),
            field("password", SECRET),
        ],
        T0 + 1,
    )
    .unwrap()
}

/// Unlock `c`'s vault again as the same device, from the stored files.
fn unlock_same_device(
    c: &CreatedVault,
    password: &str,
    secret_key: &str,
) -> Result<Arc<VaultSession>, FigLockError> {
    let device = Arc::new(DeviceKeysHandle::from_bytes(c.device_keys().to_bytes()).unwrap());
    unlock_vault(
        c.vault_json().unwrap(),
        password.into(),
        secret_key.into(),
        device,
        "test phone".into(),
        vec![c.device_record().unwrap()],
        T0 + 10,
    )
    .map(|o| o.session)
}

#[test]
fn create_edit_lock_unlock_roundtrip() {
    let c = created();
    let secret_key = c.secret_key_text().unwrap();
    let s = c.take_session().unwrap();
    let id = add_login(&s);
    let op = s.commit().unwrap().expect("pending edits give an op file");
    assert!(op.path.starts_with("log/"), "op path is under log/");
    assert!(
        s.commit().unwrap().is_none(),
        "nothing pending after commit"
    );

    s.lock();
    let again = unlock_same_device(&c, PASSWORD, &secret_key).unwrap();
    assert!(
        again.items(false).unwrap().items.is_empty(),
        "items come from op files, not vault.json"
    );
    again
        .apply_file(op.bytes, again.device_id().unwrap(), 1, T0 + 11)
        .unwrap();

    let listing = again.items(false).unwrap();
    assert_eq!(listing.items.len(), 1);
    assert!(listing.corrupt_ids.is_empty());
    let item = &listing.items[0];
    assert_eq!(item.id, id);
    assert_eq!(item.item_type, "login");
    assert_eq!(item.fields["title"], "Cloudflare");
    assert_eq!(item.secret_fields, vec!["password".to_string()]);
    assert_eq!(again.reveal_field(id, "password".into()).unwrap(), SECRET);
}

#[test]
fn listing_and_search_never_expose_secret_values() {
    let c = created();
    let s = c.take_session().unwrap();
    let id = add_login(&s);

    let listing = s.items(false).unwrap();
    for item in &listing.items {
        assert!(
            !item.fields.contains_key("password"),
            "secret field absent from fields"
        );
        assert!(
            item.fields.values().all(|v| v != SECRET),
            "secret value absent from fields"
        );
    }

    let hit = s.search("cldflr".into(), T0 + 2, 5).unwrap();
    assert_eq!(
        hit.first().map(|h| h.id.as_str()),
        Some(id.as_str()),
        "typo search finds the item"
    );
    for needle in [SECRET, &SECRET[..12], "generated-test-secret"] {
        assert!(
            s.search(needle.into(), T0 + 2, 5).unwrap().is_empty(),
            "secret text is not searchable"
        );
    }

    // A change is visible to the next search (the index is rebuilt after edits).
    s.set_field(id.clone(), "title".into(), Some("Zebra".into()), T0 + 3)
        .unwrap();
    assert_eq!(s.search("zebra".into(), T0 + 4, 5).unwrap().len(), 1);
    s.delete_item(id.clone(), T0 + 5).unwrap();
    assert!(
        s.search("zebra".into(), T0 + 6, 5).unwrap().is_empty(),
        "deleted items leave search"
    );
    s.restore_item(id, T0 + 7).unwrap();
    assert_eq!(s.search("zebra".into(), T0 + 8, 5).unwrap().len(), 1);
}

#[test]
fn second_device_gets_a_record_and_the_data() {
    let c = created();
    let secret_key = c.secret_key_text().unwrap();
    let a = c.take_session().unwrap();
    let id = add_login(&a);
    let op = a.commit().unwrap().unwrap();
    let a_id = a.device_id().unwrap();

    let b_keys = Arc::new(DeviceKeysHandle::generate().unwrap());
    let outcome = unlock_vault(
        c.vault_json().unwrap(),
        PASSWORD.into(),
        secret_key,
        b_keys,
        "tablet".into(),
        vec![c.device_record().unwrap()],
        T0 + 20,
    )
    .unwrap();
    assert!(
        outcome.new_device_record.is_some(),
        "a new device gets a signed record to store"
    );
    outcome
        .session
        .apply_file(op.bytes, a_id, 1, T0 + 21)
        .unwrap();
    assert_eq!(
        outcome.session.reveal_field(id, "password".into()).unwrap(),
        SECRET
    );
}

#[test]
fn unlock_failures_are_one_generic_error() {
    let c = created();
    let secret_key = c.secret_key_text().unwrap();

    let other_key = created().secret_key_text().unwrap();
    assert!(
        secret_key_is_valid(other_key.clone()),
        "a different key is well formed"
    );

    for (name, password, key) in [
        ("wrong password", "not-the-password", secret_key.as_str()),
        ("wrong secret key", PASSWORD, other_key.as_str()),
    ] {
        let err = unlock_same_device(&c, password, key).err().expect(name);
        assert_eq!(err, FigLockError::Failed, "{name}");
        let shown = format!("{err} {err:?}");
        assert!(
            !shown.contains(password) && !shown.contains(key),
            "{name}: error text holds no input"
        );
    }

    // A malformed Secret Key is reported as a typo, before any slow key derivation.
    assert_eq!(
        unlock_same_device(&c, PASSWORD, "FL1-not-a-key").err(),
        Some(FigLockError::InvalidInput)
    );
    assert!(!secret_key_is_valid("FL1-not-a-key".into()));
    assert!(secret_key_is_valid(secret_key));
}

#[test]
fn tampered_files_are_refused_and_change_nothing() {
    let c = created();
    let secret_key = c.secret_key_text().unwrap();
    let s = c.take_session().unwrap();
    add_login(&s);
    let op = s.commit().unwrap().unwrap();
    let a_id = s.device_id().unwrap();
    s.lock();

    let again = unlock_same_device(&c, PASSWORD, &secret_key).unwrap();
    let mut bad = op.bytes.clone();
    let mid = bad.len() / 2;
    bad[mid] ^= 0x01;
    assert_eq!(
        again.apply_file(bad, a_id.clone(), 1, T0 + 11).err(),
        Some(FigLockError::Failed)
    );
    assert!(
        again.items(false).unwrap().items.is_empty(),
        "a refused file changes nothing"
    );
    assert_eq!(
        again.apply_file(vec![], a_id.clone(), 1, T0 + 12).err(),
        Some(FigLockError::Failed)
    );
    // The untouched file still applies afterwards.
    again.apply_file(op.bytes, a_id, 1, T0 + 13).unwrap();
    assert_eq!(again.items(false).unwrap().items.len(), 1);

    // A tampered vault.json does not unlock.
    let mut vj = c.vault_json().unwrap();
    let n = vj.len() / 2;
    vj[n] ^= 0x01;
    let device = Arc::new(DeviceKeysHandle::from_bytes(c.device_keys().to_bytes()).unwrap());
    let r = unlock_vault(
        vj,
        PASSWORD.into(),
        secret_key,
        device,
        "x".into(),
        vec![c.device_record().unwrap()],
        T0 + 14,
    );
    assert_eq!(r.err(), Some(FigLockError::Failed));
}

#[test]
fn a_locked_session_refuses_everything() {
    let c = created();
    let s = c.take_session().unwrap();
    let id = add_login(&s);
    assert!(!s.is_locked());
    s.lock();
    s.lock(); // idempotent
    assert!(s.is_locked());

    let locked = Some(FigLockError::Locked);
    assert_eq!(s.items(false).err(), locked);
    assert_eq!(s.reveal_field(id.clone(), "password".into()).err(), locked);
    assert_eq!(s.search("a".into(), T0, 5).err(), locked);
    assert_eq!(
        s.add_item("note".into(), "v".into(), vec![], T0).err(),
        locked
    );
    assert_eq!(
        s.set_field(id.clone(), "title".into(), None, T0).err(),
        locked
    );
    assert_eq!(s.delete_item(id.clone(), T0).err(), locked);
    assert_eq!(s.restore_item(id.clone(), T0).err(), locked);
    assert_eq!(s.commit().err(), locked);
    assert_eq!(s.apply_file(vec![1], id.clone(), 1, T0).err(), locked);
    assert_eq!(s.add_device_record(vec![1]).err(), locked);
    assert_eq!(s.vault_id().err(), locked);
    assert_eq!(s.device_id().err(), locked);
    assert_eq!(s.epoch().err(), locked);
    assert_eq!(s.revision().err(), locked);
    assert_eq!(s.has_pending().err(), locked);
    assert_eq!(s.export_json(true, true, None).err(), locked);
}

#[test]
fn bad_handles_and_arguments() {
    let c = created();
    let s = c.take_session().unwrap();
    let id = add_login(&s);

    // Malformed ids are InvalidInput; well-formed but unknown ids are the generic Failed.
    for bad in [
        "",
        "nope",
        "zz".repeat(16).as_str(),
        &id[..30],
        &format!("{id}00"),
        "é".repeat(16).as_str(),
    ] {
        assert_eq!(
            s.reveal_field(bad.into(), "password".into()).err(),
            Some(FigLockError::InvalidInput),
            "id {bad:?}"
        );
        assert_eq!(
            s.delete_item(bad.into(), T0).err(),
            Some(FigLockError::InvalidInput)
        );
        assert_eq!(
            s.apply_file(vec![1], bad.into(), 1, T0).err(),
            Some(FigLockError::InvalidInput)
        );
    }
    let unknown = "00".repeat(16);
    assert_eq!(
        s.reveal_field(unknown.clone(), "password".into()).err(),
        Some(FigLockError::Failed)
    );
    assert_eq!(s.delete_item(unknown, T0).err(), Some(FigLockError::Failed));
    assert_eq!(
        s.reveal_field(id.clone(), "no_such_field".into()).err(),
        Some(FigLockError::Failed)
    );

    // Schema checks.
    assert_eq!(
        s.add_item("spaceship".into(), "v".into(), vec![], T0).err(),
        Some(FigLockError::InvalidInput)
    );
    assert_eq!(
        s.add_item(
            "login".into(),
            "v".into(),
            vec![field("not a field!", "x")],
            T0
        )
        .err(),
        Some(FigLockError::Failed)
    );
    assert_eq!(
        s.set_field(id, "private_key".into(), Some("x".into()), T0)
            .err(),
        Some(FigLockError::Failed),
        "a field outside the item type's schema is refused"
    );

    // Device keys: wrong lengths are refused, and a round trip keeps the id.
    for len in [0usize, 1, 79, 81, 200] {
        assert_eq!(
            DeviceKeysHandle::from_bytes(vec![7; len]).err(),
            Some(FigLockError::InvalidInput)
        );
    }
    let keys = DeviceKeysHandle::generate().unwrap();
    let back = DeviceKeysHandle::from_bytes(keys.to_bytes()).unwrap();
    assert_eq!(keys.device_id(), back.device_id());
    assert_eq!(keys.device_id().len(), 32);

    // KDF settings outside core's bounds are refused.
    let mut weak = minimum_kdf_settings();
    weak.m_kib = 1;
    assert_eq!(
        create_vault(PASSWORD.into(), "d".into(), weak, T0).err(),
        Some(FigLockError::Failed)
    );
    assert!(default_kdf_settings().m_kib > minimum_kdf_settings().m_kib);
}

#[test]
fn created_vault_hands_out_the_session_once() {
    let c = created();
    assert!(c.take_session().is_ok());
    assert_eq!(c.take_session().err(), Some(FigLockError::Locked));
    // The files and kit stay available after the session has been taken.
    assert!(!c.vault_json().unwrap().is_empty());
    assert!(!c.device_record().unwrap().is_empty());
}

#[test]
fn emergency_kit_and_its_verification() {
    let c = created();
    let key = c.secret_key_text().unwrap();
    assert!(key.starts_with("FL1-"));

    let pdf = c
        .render_kit(
            "Personal".into(),
            "Local folder".into(),
            "2026-11-05".into(),
        )
        .unwrap();
    assert!(pdf.starts_with(b"%PDF"));
    // The password is never on the kit.
    assert!(
        !pdf.windows(PASSWORD.len())
            .any(|w| w == PASSWORD.as_bytes())
    );

    let groups: Vec<&str> = key.split('-').collect();
    let last_two = format!("{}-{}", groups[groups.len() - 2], groups[groups.len() - 1]);
    assert!(c.verify_kit_groups(last_two.clone()).unwrap());
    assert!(
        c.verify_kit_groups(last_two.to_lowercase()).unwrap(),
        "case does not matter"
    );
    assert!(!c.verify_kit_groups("AAAA-AAAA".into()).unwrap());
    assert!(!c.verify_kit_groups(String::new()).unwrap());

    for bad_date in ["2026-13", "yesterday", ""] {
        assert_eq!(
            c.render_kit("v".into(), "s".into(), bad_date.into()).err(),
            Some(FigLockError::InvalidInput)
        );
    }
}

#[test]
fn errors_never_contain_text() {
    for e in [
        FigLockError::Failed,
        FigLockError::Locked,
        FigLockError::InvalidInput,
        FigLockError::DeviceRemoved,
    ] {
        let text = e.to_string();
        assert!(text.len() < 32 && !text.contains(PASSWORD) && !text.contains(SECRET));
    }
}

/// A vault with two devices, seen from the first one: its session, the password and Secret Key, and the id
/// of the second.
fn two_devices() -> (Arc<VaultSession>, String, Arc<VaultSession>, String) {
    let c = created();
    let secret_key = c.secret_key_text().unwrap();
    let a = c.take_session().unwrap();
    let b = unlock_vault(
        c.vault_json().unwrap(),
        PASSWORD.into(),
        secret_key.clone(),
        Arc::new(DeviceKeysHandle::generate().unwrap()),
        "tablet".into(),
        vec![c.device_record().unwrap()],
        T0 + 20,
    )
    .unwrap();
    a.add_device_record(b.new_device_record.clone().unwrap())
        .unwrap();
    let b_id = b.session.device_id().unwrap();
    (a, secret_key, b.session, b_id)
}

#[test]
fn revoking_a_device_returns_the_files_and_moves_to_the_next_epoch() {
    let (a, secret_key, _b, b_id) = two_devices();
    assert_eq!(a.epoch().unwrap(), 1);
    let r = a
        .revoke_device(b_id.clone(), PASSWORD.into(), secret_key, T0 + 30)
        .unwrap();
    assert_eq!(a.epoch().unwrap(), 2);
    assert!(r.snapshot.path.starts_with("snap/"));
    assert!(!r.vault_json.is_empty());
    assert!(
        r.remove.contains(&format!("devices/{b_id}.json")),
        "the revoked device's record goes"
    );
    let row = a
        .devices()
        .unwrap()
        .into_iter()
        .find(|d| d.id == b_id)
        .unwrap();
    assert!(row.revoked_ms.is_some());
    assert_eq!(
        row.name.as_deref(),
        Some("tablet"),
        "the name is kept (ADR-0036)"
    );
}

// FIG-318: a device that learns from a synced `vault.json` that it was removed stops writing, keeps reading.
#[test]
fn a_session_that_sees_its_own_revocation_refuses_writes_and_keeps_reading() {
    let (a, secret_key, b, b_id) = two_devices();
    let kept = add_login(&b);
    assert_eq!(b.removed_at_ms().unwrap(), None);
    let r = a
        .revoke_device(b_id, PASSWORD.into(), secret_key, T0 + 30)
        .unwrap();

    // Before it has seen the new file the removed device cannot know and still writes.
    b.add_item(
        "login".into(),
        "personal".into(),
        vec![field("title", "Early")],
        T0 + 31,
    )
    .unwrap();

    // The revoking device's own vault.json does not name it.
    a.note_vault_json(r.vault_json.clone()).unwrap();
    assert_eq!(a.removed_at_ms().unwrap(), None);
    add_login(&a);

    b.note_vault_json(r.vault_json).unwrap();
    assert!(b.removed_at_ms().unwrap().is_some());
    fn refused<T>(e: Result<T, FigLockError>) -> bool {
        e.err() == Some(FigLockError::DeviceRemoved)
    }
    assert!(refused(b.add_item(
        "login".into(),
        "personal".into(),
        vec![field("title", "Late")],
        T0 + 40
    )));
    assert!(refused(b.set_field(
        kept.clone(),
        "title".into(),
        Some("x".into()),
        T0 + 41
    )));
    assert!(refused(b.delete_item(kept.clone(), T0 + 42)));
    assert!(refused(b.restore_item(kept.clone(), T0 + 43)));
    // Reading keeps working.
    assert!(b.items(false).unwrap().items.iter().any(|i| i.id == kept));
    // Garbage is not a vault.json.
    assert_eq!(
        b.note_vault_json(b"not json".to_vec()).err(),
        Some(FigLockError::InvalidInput)
    );
}

#[test]
fn revoking_refuses_wrong_credentials_this_device_and_a_stranger() {
    let (a, secret_key, _b, b_id) = two_devices();
    let me = a.device_id().unwrap();
    let wrong = |pw: &str, sk: &str, id: &str| {
        a.revoke_device(id.into(), pw.into(), sk.into(), T0 + 30)
            .err()
    };
    assert_eq!(
        wrong("not-the-password", &secret_key, &b_id),
        Some(FigLockError::Failed)
    );
    assert_eq!(
        wrong(PASSWORD, &secret_key, &me),
        Some(FigLockError::Failed),
        "a device cannot revoke itself"
    );
    assert_eq!(
        wrong(PASSWORD, &secret_key, &"ab".repeat(16)),
        Some(FigLockError::Failed)
    );
    assert_eq!(
        wrong(PASSWORD, "not a key", &b_id),
        Some(FigLockError::InvalidInput)
    );
    assert_eq!(a.epoch().unwrap(), 1, "nothing changed");
    assert!(a.devices().unwrap().iter().all(|d| d.revoked_ms.is_none()));
}

#[test]
fn a_locked_session_cannot_revoke() {
    let (a, secret_key, _b, b_id) = two_devices();
    a.lock();
    assert_eq!(
        a.revoke_device(b_id, PASSWORD.into(), secret_key, T0 + 30)
            .err(),
        Some(FigLockError::Locked)
    );
}

#[test]
fn the_kit_can_be_rendered_again_from_a_secret_key() {
    let c = created();
    let key = c.secret_key_text().unwrap();
    let pdf = render_emergency_kit(
        key,
        "Personal".into(),
        "On this iPhone".into(),
        "2026-11-23".into(),
    )
    .unwrap();
    assert!(pdf.starts_with(b"%PDF"));
    assert_eq!(
        render_emergency_kit("nope".into(), "v".into(), "s".into(), "2026-11-23".into()).err(),
        Some(FigLockError::InvalidInput)
    );
}

#[test]
fn a_commit_whose_file_could_not_be_stored_can_be_taken_back_and_retried() {
    let c = created();
    let s = c.take_session().unwrap();
    s.add_item(
        "doc".into(),
        "personal".into(),
        vec![field("title", "Signing"), field("file/ab12/name", "key.p8")],
        1_800_000_000_000,
    )
    .unwrap();
    let first = s.commit().unwrap().unwrap();
    assert!(!s.has_pending().unwrap());
    s.rollback_commit().unwrap();
    assert!(s.has_pending().unwrap());
    let again = s.commit().unwrap().unwrap();
    assert_eq!(first.path, again.path);
    s.confirm_commit().unwrap();
    s.rollback_commit().unwrap();
    assert!(!s.has_pending().unwrap());

    // A save that failed half way can be thrown away.
    s.add_item(
        "note".into(),
        "personal".into(),
        vec![field("title", "Half")],
        1_800_000_000_001,
    )
    .unwrap();
    s.discard_pending().unwrap();
    assert!(!s.has_pending().unwrap());
    assert!(s.commit().unwrap().is_none());
}

#[test]
fn the_export_is_the_cli_document_and_holds_secrets_only_when_asked() {
    let c = created();
    let s = c.take_session().unwrap();
    let id = add_login(&s);
    let gone = s
        .add_item(
            "note".into(),
            "personal".into(),
            vec![field("title", "Old"), field("body", "old-note-body")],
            T0 + 2,
        )
        .unwrap();
    s.delete_item(gone, T0 + 3).unwrap();

    let plain: serde_json::Value =
        serde_json::from_str(&s.export_json(false, false, None).unwrap()).unwrap();
    assert_eq!(plain["format"], "figlock-export-1");
    assert_eq!(plain["secrets_included"], false);
    assert_eq!(plain["items"].as_array().unwrap().len(), 1);
    assert_eq!(plain["items"][0]["id"], id);
    assert!(plain["items"][0]["fields"].get("password").is_none());
    assert_eq!(plain["items"][0]["secret_fields"][0], "password");
    assert!(!plain.to_string().contains(SECRET));

    let with_deleted: serde_json::Value =
        serde_json::from_str(&s.export_json(false, true, None).unwrap()).unwrap();
    assert_eq!(with_deleted["items"].as_array().unwrap().len(), 2);

    let full: serde_json::Value =
        serde_json::from_str(&s.export_json(true, false, None).unwrap()).unwrap();
    assert_eq!(full["secrets_included"], true);
    assert_eq!(full["items"][0]["fields"]["password"], SECRET);

    // FIG-332: a list of ids narrows the file to those items. The deleted one is left out unless it is named,
    // and a malformed id is refused rather than ignored.
    let only: serde_json::Value =
        serde_json::from_str(&s.export_json(true, true, Some(vec![id.clone()])).unwrap()).unwrap();
    assert_eq!(only["items"].as_array().unwrap().len(), 1);
    assert_eq!(only["items"][0]["id"], id);
    assert!(!only.to_string().contains("old-note-body"));
    assert_eq!(
        s.export_json(false, false, Some(vec!["nope".into()])).err(),
        Some(FigLockError::InvalidInput)
    );
    let none: serde_json::Value =
        serde_json::from_str(&s.export_json(false, false, Some(vec![])).unwrap()).unwrap();
    assert!(none["items"].as_array().unwrap().is_empty());
}
