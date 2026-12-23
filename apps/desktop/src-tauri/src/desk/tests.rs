//! The vault lifecycle against a real folder. The device config lives under `FIGLOCK_HOME`, and the workspace
//! forbids the `unsafe` that setting an environment variable needs, so each scenario re-runs this test
//! binary as a child with its own environment: the `#[test]` runs the child, the `#[ignore]`d function is
//! the scenario.

use std::process::Command;

use super::*;

pub(super) fn scenario_in(module: &str, name: &str) {
    let dir = tempfile::tempdir().unwrap();
    // A clipboard that is a file, so a scenario can see what a copy left and what a clear did.
    let clip = dir.path().join("clipboard");
    std::fs::write(&clip, "").unwrap();
    for (script, body) in [
        ("copy.sh", "#!/bin/sh\ncat > \"$FIGLOCK_TEST_CLIP\"\n"),
        ("paste.sh", "#!/bin/sh\ncat \"$FIGLOCK_TEST_CLIP\"\n"),
    ] {
        let path = dir.path().join(script);
        std::fs::write(&path, body).unwrap();
        std::fs::set_permissions(&path, std::os::unix::fs::PermissionsExt::from_mode(0o755))
            .unwrap();
    }
    let out = Command::new(std::env::current_exe().unwrap())
        .args([
            "--exact",
            &format!("desk::{module}::{name}"),
            "--ignored",
            "--nocapture",
        ])
        .env("FIGLOCK_HOME", dir.path().join("home"))
        .env("FIGLOCK_DEVICE_KEYS", "file")
        .env("FIGLOCK_TEST_VAULT", dir.path().join("vault"))
        .env("FIGLOCK_TEST_CLIP", &clip)
        .env("FIGLOCK_CLIPBOARD_COPY", dir.path().join("copy.sh"))
        .env("FIGLOCK_CLIPBOARD_PASTE", dir.path().join("paste.sh"))
        .env("FIGLOCK_TEST_DIR", dir.path())
        // The AutoFill copy and its device keys go to folders, never the real App Group or keychain group.
        .env("FIGLOCK_AUTOFILL_CONTAINER", dir.path().join("group"))
        .env(
            "FIGLOCK_AUTOFILL_SECRETS",
            dir.path().join("shared-secrets"),
        )
        // Never the real iCloud Drive: a scenario that wants one makes this folder.
        .env("FIGLOCK_ICLOUD_DIR", dir.path().join("icloud"))
        .output()
        .unwrap();
    assert!(
        out.status.success(),
        "{}\n{}",
        String::from_utf8_lossy(&out.stdout),
        String::from_utf8_lossy(&out.stderr)
    );
}

fn scenario(name: &str) {
    scenario_in("tests", name);
}

/// A fresh password for one scenario: generated, never a literal.
pub(super) fn password() -> String {
    SecretKey::random().unwrap().format().to_string()
}

pub(super) fn desk() -> Desk {
    Desk::with(
        KdfParams::FLOOR,
        Duration::from_secs(300),
        Duration::from_secs(30),
    )
}

/// A folder as the window sends it.
pub(super) fn folder(path: &str) -> Storage {
    Storage {
        path: Some(path.to_owned()),
        drive: false,
        icloud: false,
    }
}

/// Drive with the default local folder, as the window sends it for "open from Google Drive".
fn drive_only() -> Storage {
    Storage {
        path: None,
        drive: true,
        icloud: false,
    }
}

pub(super) fn vault_dir() -> String {
    std::env::var("FIGLOCK_TEST_VAULT").unwrap()
}

/// The Secret Key of a vault being created, as the person would type it.
pub(super) fn created_key(d: &Desk, password: &str) -> String {
    d.create(&folder(&vault_dir()), password)
        .unwrap()
        .secret_key
}

pub(super) fn code_of(e: CmdError) -> &'static str {
    e.code
}

#[test]
fn create_lock_and_unlock_with_wrong_and_right_credentials() {
    scenario("create_lock_and_unlock_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn create_lock_and_unlock_inner() {
    let d = desk();
    let (pw, wrong) = (password(), password());
    assert_eq!(d.state().unwrap().phase, "none");
    assert_eq!(
        code_of(d.create(&folder(&vault_dir()), &pw[..4]).unwrap_err()),
        "weak_password"
    );
    let key = created_key(&d, &pw);
    // Nothing is on disk until the Secret Key has been confirmed.
    assert!(
        !std::path::Path::new(&vault_dir())
            .join("vault.json")
            .exists()
    );
    assert_eq!(d.state().unwrap().phase, "none");

    // Storage is never written before the Secret Key check has passed, whatever the window does.
    assert_eq!(
        code_of(d.finish_create(false).unwrap_err()),
        "key_not_confirmed"
    );
    assert!(
        !std::path::Path::new(&vault_dir())
            .join("vault.json")
            .exists()
    );
    assert_eq!(d.state().unwrap().phase, "none");

    // The forced check: the last two groups, typed back.
    let groups: Vec<&str> = key.split('-').collect();
    assert!(!d.check_kit_key("AAAA-AAAA").unwrap());
    assert!(
        d.check_kit_key(&groups[groups.len() - 2..].join("-"))
            .unwrap()
    );
    assert!(!d.emergency_kit().unwrap().is_empty());

    d.recovery_skip(true).unwrap();
    assert_eq!(d.finish_create(false).unwrap().phase, "unlocked");
    assert!(
        std::path::Path::new(&vault_dir())
            .join("vault.json")
            .exists()
    );

    d.lock();
    assert_eq!(d.state().unwrap().phase, "locked");

    let other = SecretKey::random().unwrap().format().to_string();
    assert_eq!(
        code_of(d.unlock(&wrong, Some(&key)).unwrap_err()),
        "wrong_credentials"
    );
    assert_eq!(
        code_of(d.unlock(&pw, Some(&other)).unwrap_err()),
        "wrong_credentials"
    );
    assert_eq!(
        code_of(d.unlock(&pw, Some("FL1-nope")).unwrap_err()),
        "bad_secret_key"
    );
    assert_eq!(
        code_of(d.unlock(&pw[..0], Some(&key)).unwrap_err()),
        "empty_password"
    );
    assert_eq!(d.state().unwrap().phase, "locked");

    assert_eq!(d.unlock(&pw, Some(&key)).unwrap().phase, "unlocked");
    // Turning Touch ID off when it was never on is harmless and leaves the vault open (FIG-141).
    assert!(!d.turn_touch_id_off().unwrap().quick_unlock);
    assert_eq!(d.state().unwrap().phase, "unlocked");
    // Touch ID was never turned on, so it cannot unlock, and says to type the credentials.
    d.lock();
    assert_eq!(code_of(d.turn_touch_id_off().unwrap_err()), "locked");
    assert_eq!(code_of(d.turn_touch_id_on(&pw, "").unwrap_err()), "locked");
    assert_eq!(code_of(d.quick_unlock().unwrap_err()), "quick_unavailable");
    assert_eq!(d.state().unwrap().phase, "locked");
    // A second vault cannot be made over the first.
    assert!(d.create(&folder(&vault_dir()), &password()).is_err());
}

#[test]
fn an_abandoned_create_leaves_nothing_behind() {
    scenario("abandoned_create_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn abandoned_create_inner() {
    let d = desk();
    created_key(&d, &password());
    d.cancel_create();
    assert_eq!(code_of(d.finish_create(false).unwrap_err()), "failed");
    assert_eq!(d.state().unwrap().phase, "none");
    assert!(
        !std::path::Path::new(&vault_dir())
            .join("vault.json")
            .exists()
    );
}

#[test]
fn an_existing_vault_opens_on_a_new_device_only_with_both_credentials() {
    scenario("open_existing_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn open_existing_inner() {
    let (pw, wrong) = (password(), password());
    // Make a vault, then forget this device so the same folder is "someone else's" vault.
    let d = desk();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    assert!(
        d.check_kit_key(&groups[groups.len() - 2..].join("-"))
            .unwrap()
    );
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();
    d.lock();
    config::forget();
    assert_eq!(d.state().unwrap().phase, "none");

    let other = SecretKey::random().unwrap().format().to_string();
    let dir = vault_dir();
    std::fs::create_dir_all(format!("{dir}/../empty")).unwrap();
    assert_eq!(
        code_of(
            d.open_existing(&folder(&dir), &wrong, &key, false)
                .unwrap_err()
        ),
        "wrong_credentials"
    );
    assert_eq!(
        code_of(
            d.open_existing(&folder(&dir), &pw, &other, false)
                .unwrap_err()
        ),
        "wrong_credentials"
    );
    assert_eq!(
        code_of(
            d.open_existing(&folder(&dir), &pw, "garbage", false)
                .unwrap_err()
        ),
        "bad_secret_key"
    );
    assert_eq!(
        code_of(
            d.open_existing(&folder(&format!("{dir}/../empty")), &pw, &key, false)
                .unwrap_err()
        ),
        "no_vault"
    );
    // The failures set nothing up.
    assert_eq!(d.state().unwrap().phase, "none");

    assert_eq!(
        d.open_existing(&folder(&dir), &pw, &key, false)
            .unwrap()
            .phase,
        "unlocked"
    );
    // The key typed to open the vault is held for this session (ADR-0030), and gone when it locks.
    assert!(d.state().unwrap().secret_key_held);
    d.lock();
    assert!(!d.state().unwrap().secret_key_held);
}

#[test]
fn the_lock_timer_locks_on_idle_and_after_sleep() {
    let s = Duration::from_secs;
    assert!(!should_lock(s(10), s(1), s(300)));
    assert!(should_lock(s(300), s(1), s(300)));
    // The Mac slept: one tick arrives a long time after the last.
    assert!(should_lock(s(10), SLEEP_GAP, s(300)));
    // The time Settings chose is the one that counts, down to the shortest.
    assert!(!should_lock(s(59), s(1), s(60)));
    assert!(should_lock(s(60), s(1), s(60)));
}

#[test]
fn the_date_on_the_kit_is_the_calendar_date() {
    assert_eq!(civil_date(0), "1970-01-01");
    assert_eq!(civil_date(1_700_000_000_000), "2023-11-14");
    assert_eq!(civil_date(951_782_400_000), "2000-02-29");
}

#[test]
fn choosing_google_drive_needs_a_sign_in_first() {
    scenario("drive_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn drive_inner() {
    let d = desk();
    assert!(!drive::status().unwrap().signed_in);

    // Not signed in: every way of picking Drive says so, and nothing is set up.
    assert_eq!(
        code_of(storage_place(&drive_only(), true).unwrap_err()),
        "drive_sign_in"
    );
    assert_eq!(
        code_of(d.create(&drive_only(), &password()).unwrap_err()),
        "drive_sign_in"
    );
    assert_eq!(
        code_of(
            d.open_existing(&drive_only(), &password(), "garbage", false)
                .unwrap_err()
        ),
        "bad_secret_key",
        "a bad Secret Key is reported before Drive is touched"
    );
    assert_eq!(d.state().unwrap().phase, "none");

    // Signed in (a made-up token: nothing here talks to Google).
    config::save_drive_token(&password()).unwrap();
    assert!(drive::status().unwrap().signed_in);
    assert_eq!(
        storage_place(&drive_only(), true).unwrap().remotes,
        [Remote::Drive]
    );
    // Opening or joining from Drive keeps Drive as the vault's remote, so sync is on once the person is in.
    assert_eq!(
        storage_place(&drive_only(), false).unwrap().remotes,
        [Remote::Drive]
    );

    // A damaged token file is removed on sign-out, with nothing to revoke at Google.
    let token = config::home().unwrap().join("drive-token.json");
    std::fs::write(&token, b"{not json").unwrap();
    assert!(!drive::sign_out().unwrap().revoked);
    assert!(!token.exists());
    assert!(!drive::status().unwrap().signed_in);

    // Signing out when signed out is harmless.
    assert!(!drive::sign_out().unwrap().revoked);
}

/// The window listens to the app core's events (a sync ran, the vault locked). Tauri refuses `listen` from a
/// window whose capability does not grant it, and the window then just never hears: live sync updates and the
/// auto-lock notice stop with no error on screen. It also sets its own light or dark theme so the title bar follows
/// Appearance (FIG-412). The capability file is the contract Tauri reads.
#[test]
fn the_main_window_may_listen_to_the_app_cores_events_set_its_theme_and_nothing_more() {
    let raw = std::fs::read_to_string(
        std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("capabilities/default.json"),
    )
    .unwrap();
    let cap: serde_json::Value = serde_json::from_str(&raw).unwrap();
    assert_eq!(cap["windows"], serde_json::json!(["main"]));
    let mut granted: Vec<&str> = cap["permissions"]
        .as_array()
        .unwrap()
        .iter()
        .map(|p| p.as_str().unwrap())
        .collect();
    granted.sort_unstable();
    assert_eq!(
        granted,
        [
            "core:event:allow-listen",
            "core:event:allow-unlisten",
            "core:window:allow-set-theme"
        ],
        "no filesystem, shell or network permission: listening to events and setting its own theme only"
    );
}

#[test]
fn the_window_sends_a_folder_and_whether_to_sync_it() {
    let f: Storage = serde_json::from_str(r#"{"path":"/tmp/v"}"#).unwrap();
    assert_eq!(f, folder("/tmp/v"));
    let d: Storage = serde_json::from_str(r#"{"drive":true}"#).unwrap();
    assert_eq!(d, drive_only());
    let both: Storage = serde_json::from_str(r#"{"path":"/tmp/v","drive":true}"#).unwrap();
    assert_eq!((both.path.as_deref(), both.drive), (Some("/tmp/v"), true));
    assert_eq!(there(&d), "this Google Drive");
    assert_eq!(there(&f), "that folder");
}

fn there(s: &Storage) -> &'static str {
    s.there()
}

#[test]
fn picking_neither_a_folder_nor_drive_is_refused() {
    let none = Storage {
        path: None,
        drive: false,
        icloud: false,
    };
    assert_eq!(code_of(storage_place(&none, true).unwrap_err()), "folder");
    let blank = Storage {
        path: Some("  ".into()),
        drive: false,
        icloud: false,
    };
    assert_eq!(code_of(storage_place(&blank, true).unwrap_err()), "folder");
}

#[test]
fn sync_is_off_until_turned_on_and_turning_it_on_needs_a_sign_in() {
    scenario("sync_off_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn sync_off_inner() {
    let d = desk();
    let pw = password();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    assert!(
        d.check_kit_key(&groups[groups.len() - 2..].join("-"))
            .unwrap()
    );
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();

    let v = d.sync_status().unwrap();
    assert!(!v.enabled);
    assert_eq!(v.state, "off");
    assert_eq!(v.message, None);
    assert_eq!(
        v.local_folder.as_deref(),
        Some(canonical(&vault_dir()).as_str())
    );
    assert!(!d.sync_tick(), "no sync runs while it is off");
    assert_eq!(d.sync_now(None, false).unwrap().state, "off");

    // Not signed in: nothing is changed.
    assert_eq!(code_of(d.sync_enable().unwrap_err()), "drive_sign_in");
    assert!(!config::load().unwrap().place.syncs());

    // Signed in with a made-up token but a build with no Google client (like a source build): the first sync
    // fails, so sync is not left on.
    config::save_drive_token(&password()).unwrap();
    assert_eq!(code_of(d.sync_enable().unwrap_err()), "sync_failed");
    assert!(!config::load().unwrap().place.syncs());
    assert_eq!(d.sync_status().unwrap().state, "off");

    // Turning it off when it is off is harmless.
    assert_eq!(d.sync_disable().unwrap().state, "off");
}

#[test]
fn signing_out_of_google_turns_sync_off_and_leaves_the_vault_alone() {
    scenario("sign_out_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn sign_out_inner() {
    let d = desk();
    let pw = password();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    d.check_kit_key(&groups[groups.len() - 2..].join("-"))
        .unwrap();
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();

    // Not signed in: nothing to say about when.
    let v = d.sync_status().unwrap();
    assert!(!v.signed_in && v.signed_in_secs_ago.is_none());

    // Signed in: the window can say when, and sync is on.
    config::save_drive_token(&password()).unwrap();
    config::add_remote(Remote::Drive).unwrap();
    let v = d.sync_status().unwrap();
    assert!(v.signed_in && v.enabled);
    assert!(v.signed_in_secs_ago.is_some_and(|s| s < 60));
    // Signed in without a recorded address: none is shown, and asking offline changes nothing.
    assert_eq!(v.signed_in_as, None);

    // Signed in with an address: the window gets it, and signing out takes it away again.
    config::save_drive_token_with_email(&password(), Some("mira@example.com")).unwrap();
    assert_eq!(
        d.sync_status().unwrap().signed_in_as.as_deref(),
        Some("mira@example.com")
    );

    // A damaged token file has nothing to revoke at Google, so this needs no network.
    let token = config::home().unwrap().join("drive-token.json");
    std::fs::write(&token, "not json").unwrap();
    let out = d.sync_sign_out().unwrap();
    assert!(!out.revoked);
    assert!(!token.exists(), "the local sign-in is gone");
    let v = d.sync_status().unwrap();
    assert!(!v.signed_in && !v.enabled && v.state == "off");
    assert_eq!(v.signed_in_as, None, "the address goes with the sign-in");
    assert!(!config::load().unwrap().place.syncs());
    // The vault on this Mac is untouched and still open.
    assert_eq!(d.state().unwrap().phase, "unlocked");
    assert!(
        std::path::Path::new(&vault_dir())
            .join("vault.json")
            .is_file()
    );

    // Signing out when signed out is harmless.
    assert!(!d.sync_sign_out().unwrap().revoked);
}

fn canonical(p: &str) -> String {
    std::fs::canonicalize(p).unwrap().display().to_string()
}

#[test]
fn a_failing_remote_shows_as_a_state_and_backs_off_without_touching_the_vault() {
    scenario("sync_failing_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn sync_failing_inner() {
    let d = desk();
    let pw = password();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    d.check_kit_key(&groups[groups.len() - 2..].join("-"))
        .unwrap();
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();
    // A device with sync on and no working sign-in, as after the sign-in was revoked.
    config::add_remote(Remote::Drive).unwrap();

    let v = d.sync_status().unwrap();
    assert!(v.enabled);
    assert_eq!(v.state, "idle", "nothing has failed yet");

    assert_eq!(d.sync_now(None, false).unwrap().state, "failed");
    let v = d.sync_status().unwrap();
    assert!(v.message.is_some());
    assert!(!d.sync_tick(), "backing off: not due again yet");
    // The vault itself is untouched and still opens.
    assert_eq!(d.state().unwrap().phase, "unlocked");
    assert!(d.list_items("").unwrap().is_empty());
}

#[test]
fn what_another_device_synced_shows_up_in_the_open_vault() {
    scenario("sync_pull_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn sync_pull_inner() {
    use figlock_store::{BlobStore, LocalFolder};
    let d = desk();
    let pw = password();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    d.check_kit_key(&groups[groups.len() - 2..].join("-"))
        .unwrap();
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();
    assert!(d.list_items("").unwrap().is_empty());

    // A second device of the same vault writes into the folder, as a sync would leave it.
    let store = LocalFolder::open(std::path::Path::new(&vault_dir())).unwrap();
    let vault_json = store.get("vault.json").unwrap();
    let records: Vec<Vec<u8>> = store
        .list("devices/")
        .unwrap()
        .iter()
        .map(|e| store.get(&e.path).unwrap())
        .collect();
    let key = figlock_core::SecretKey::parse(&key).unwrap();
    let auk = Vault::unlock_key(&vault_json, &pw, &key).unwrap();
    let (mut other, record) = Vault::unlock_with_key(
        &vault_json,
        &auk,
        figlock_core::DeviceKeys::generate().unwrap(),
        "Other Mac",
        &records,
        now_ms(),
    )
    .unwrap();
    store
        .put_new(
            &format!("devices/{}.json", hex::encode(other.device_id())),
            &record.unwrap(),
        )
        .unwrap();
    other
        .add_item(
            figlock_core::ItemType::Login,
            "Personal",
            &[("title", "From the other Mac")],
            now_ms(),
        )
        .unwrap();
    let file = other.commit().unwrap().unwrap();
    store.put_new(&file.path, &file.bytes).unwrap();

    // What the sync thread does after a pull.
    assert!(!d.absorb_pull_for_test(), "nothing to flag: a clean pull");
    let titles: Vec<String> = d
        .list_items("")
        .unwrap()
        .into_iter()
        .map(|i| i.title)
        .collect();
    assert_eq!(titles, vec!["From the other Mac".to_owned()]);

    // Another process on this Mac, the CLI, writes into the same folder with no sync involved (FIG-126).
    other
        .add_item(
            figlock_core::ItemType::Login,
            "Personal",
            &[("title", "From the command line")],
            now_ms(),
        )
        .unwrap();
    let file = other.commit().unwrap().unwrap();
    store.put_new(&file.path, &file.bytes).unwrap();
    assert!(d.refresh_local(), "the window looks again and finds it");
    assert_eq!(d.list_items("").unwrap().len(), 2);
    assert!(!d.refresh_local(), "nothing new the second time");
}

#[test]
fn unlocking_again_clears_the_lock_and_unlock_notice() {
    scenario("sync_needs_unlock_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn sync_needs_unlock_inner() {
    let d = desk();
    let pw = password();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    d.check_kit_key(&groups[groups.len() - 2..].join("-"))
        .unwrap();
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();
    config::add_remote(Remote::Drive).unwrap();

    d.flag_needs_unlock_for_test();
    assert!(d.sync_status().unwrap().needs_unlock);
    d.lock();
    assert_eq!(d.unlock(&pw, Some(&key)).unwrap().phase, "unlocked");
    assert!(!d.sync_status().unwrap().needs_unlock);
}

#[test]
fn failures_a_person_can_act_on_get_their_own_code_and_plain_words() {
    for (kind, code, says) in [
        (FailKind::KeychainDenied, "keychain_denied", "choose Allow"),
        (FailKind::DeviceKeysLost, "device_keys_lost", "invite code"),
        (
            FailKind::StorageUnreachable,
            "storage_unreachable",
            "connection",
        ),
        (
            FailKind::StorageSignedOut,
            "storage_signed_out",
            "sign in again",
        ),
        (FailKind::VaultMissing, "vault_missing", "folder"),
    ] {
        let e = CmdError::from(Fail::of(
            kind,
            "could not read the device keys from the keychain",
        ));
        assert_eq!(e.code, code);
        assert!(e.message.contains(says), "{}", e.message);
        // Sentence case with a full stop, and none of the core's lowercase text.
        assert!(
            e.message.starts_with(|c: char| c.is_uppercase()),
            "{}",
            e.message
        );
        assert!(e.message.ends_with('.'), "{}", e.message);
        assert!(!e.message.contains("keychain)"), "{}", e.message);
    }
    // Anything unclassified keeps the core's message.
    let e = CmdError::from(Fail::new("vault.json is damaged"));
    assert_eq!(
        (e.code, e.message.as_str()),
        ("failed", "vault.json is damaged")
    );
}

#[test]
fn a_revoked_google_sign_in_is_not_called_signed_in() {
    scenario("revoked_sign_in_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn revoked_sign_in_inner() {
    let d = desk();
    let pw = password();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    d.check_kit_key(&groups[groups.len() - 2..].join("-"))
        .unwrap();
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();
    config::save_drive_token(&password()).unwrap();
    config::add_remote(Remote::Drive).unwrap();
    let v = d.sync_status().unwrap();
    assert!(v.signed_in && v.signed_in_secs_ago.is_some());

    // Google refused the last sync: the token is still on disk, but it is not a sign-in any more.
    let state = config::home().unwrap().join("sync-state.json");
    std::fs::write(
        &state,
        r#"{"synced":true,"last_sync_ms":1,"sign_in_refused":true}"#,
    )
    .unwrap();
    let v = d.sync_status().unwrap();
    assert!(!v.signed_in, "the screen must not say signed in");
    assert_eq!(v.signed_in_secs_ago, None);

    // Signing in again clears it.
    figlock_session::sync::clear_sign_in_refused();
    assert!(d.sync_status().unwrap().signed_in);
}

#[test]
fn a_dead_google_sign_in_reads_as_plain_words_on_unlock() {
    let e = CmdError::from(Fail::from(figlock_session::sync::SyncError::SignIn));
    assert_eq!(e.code, "storage_signed_out");
    assert!(
        e.message.contains("Google has stopped FigLock's access"),
        "{}",
        e.message
    );
    assert!(!e.message.contains("figlock drive login"), "{}", e.message);
}

#[test]
fn icloud_is_its_own_place_with_its_own_state_and_never_needs_a_sign_in() {
    scenario("icloud_remote_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn icloud_remote_inner() {
    let d = desk();
    let pw = password();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    d.check_kit_key(&groups[groups.len() - 2..].join("-"))
        .unwrap();
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();

    // iCloud Drive off or signed out: a clear error that says what to switch on, and nothing changes.
    let v = d.sync_status().unwrap();
    assert!(v.icloud.available && !v.icloud.ready);
    assert!(
        v.icloud
            .help
            .as_deref()
            .unwrap()
            .contains("System Settings")
    );
    let err = d.sync_enable_icloud().unwrap_err();
    assert_eq!(err.code, "failed");
    assert!(err.message.contains("System Settings"), "{}", err.message);
    assert!(!config::load().unwrap().place.syncs());

    // iCloud Drive on: no sign-in step. The folder and its README are made, and the first sync uploads.
    let icloud = std::path::PathBuf::from(std::env::var("FIGLOCK_ICLOUD_DIR").unwrap());
    std::fs::create_dir_all(&icloud).unwrap();
    let v = d.sync_enable_icloud().unwrap();
    assert!(v.enabled && v.icloud.ready && v.icloud.folder_exists);
    assert_eq!(v.state, "idle");
    assert_eq!(v.remotes.len(), 1);
    let row = &v.remotes[0];
    assert_eq!(
        (row.kind, row.name.as_str(), row.state),
        ("icloud", "iCloud Drive", "idle")
    );
    assert!(row.last_sync_secs_ago.is_some());
    assert!(icloud.join("FigLock/vault.json").is_file());
    assert!(icloud.join("FigLock/README.txt").is_file());
    assert!(!v.signed_in, "iCloud has no sign-in");

    // Opening or joining from iCloud Drive keeps that folder as the vault's remote: sync is on with nothing to
    // switch on in Settings, and Google Drive is not involved.
    let from_icloud = Storage {
        path: None,
        drive: false,
        icloud: true,
    };
    assert_eq!(
        storage_place(&from_icloud, false).unwrap().remotes,
        [Remote::Folder(figlock_session::icloud::folder().unwrap())]
    );

    // Google Drive can be on beside it; each is its own row, and sync-now of one leaves the other alone.
    config::add_remote(Remote::Drive).unwrap();
    let v = d.sync_status().unwrap();
    assert_eq!(
        v.remotes.iter().map(|r| r.kind).collect::<Vec<_>>(),
        ["icloud", "drive"]
    );
    let v = d.sync_now(Some(&v.remotes[0].id), false).unwrap();
    assert_eq!(v.remotes[0].state, "idle");
    assert_eq!(v.remotes[1].state, "idle", "Drive has not been tried yet");
    // Drive fails (no sign-in) without touching iCloud's state or slowing it.
    let v = d.sync_now(Some("drive"), false).unwrap();
    assert_eq!(v.remotes[1].state, "failed");
    assert_eq!(v.remotes[0].state, "idle");
    assert_eq!(
        v.state, "failed",
        "the sidebar word is the one that needs attention"
    );

    // iCloud Drive signed out mid-use: unavailable at once, clear words, and no data lost.
    let folder = icloud.join("FigLock");
    let away = icloud.with_file_name("icloud-away");
    std::fs::rename(&icloud, &away).unwrap();
    let v = d.sync_status().unwrap();
    assert_eq!(v.remotes[0].state, "unavailable");
    assert!(
        v.remotes[0]
            .message
            .as_deref()
            .unwrap()
            .contains("System Settings")
    );
    let v = d.sync_now(Some(&v.remotes[0].id), false).unwrap();
    assert_eq!(v.remotes[0].state, "unavailable");
    assert!(
        !folder.exists(),
        "FigLock never recreates iCloud Drive's folder"
    );
    assert!(d.list_items("").unwrap().is_empty());
    // And it recovers by itself when iCloud Drive is back with its files.
    std::fs::rename(&away, &icloud).unwrap();
    let v = d.sync_now(Some(&v.remotes[0].id), false).unwrap();
    assert_eq!(v.remotes[0].state, "idle");

    // Turn iCloud off alone: Drive stays configured.
    let id = v.remotes[0].id.clone();
    let v = d.sync_disable_remote(&id).unwrap();
    assert_eq!(v.remotes.len(), 1);
    assert_eq!(v.remotes[0].kind, "drive");
    assert!(
        folder.join("vault.json").is_file(),
        "the copy in iCloud is left alone"
    );
}

#[test]
fn a_window_can_ask_for_icloud_as_where_a_vault_lives() {
    let s: Storage = serde_json::from_str(r#"{"icloud":true}"#).unwrap();
    assert_eq!(s.there(), "iCloud Drive");
    let both: Storage =
        serde_json::from_str(r#"{"path":"/tmp/v","drive":true,"icloud":true}"#).unwrap();
    assert!(both.drive && both.icloud);
}

#[test]
fn a_sync_folder_is_added_checked_and_turned_off() {
    scenario("sync_folder_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn sync_folder_inner() {
    let d = desk();
    let pw = password();
    let key = created_key(&d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    d.check_kit_key(&groups[groups.len() - 2..].join("-"))
        .unwrap();
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();
    let base = std::path::PathBuf::from(std::env::var("FIGLOCK_TEST_DIR").unwrap());
    let listing = |p: &std::path::Path| {
        let mut v: Vec<_> = std::fs::read_dir(p)
            .unwrap()
            .map(|e| e.unwrap().file_name().to_string_lossy().into_owned())
            .collect();
        v.sort();
        v
    };

    // The vault folder itself, and one inside it, are refused.
    let local = config::load().unwrap().place.local;
    let inside = local.join("sub");
    std::fs::create_dir_all(&inside).unwrap();
    for bad in [&local, &inside] {
        let e = d.sync_add_folder(&bad.display().to_string()).unwrap_err();
        assert_eq!(e.code, "failed");
        assert!(!config::load().unwrap().place.syncs());
    }
    // A missing folder is refused and not created.
    let gone = base.join("not-there");
    assert!(d.sync_add_folder(&gone.display().to_string()).is_err());
    assert!(!gone.exists());

    // A folder of other files is refused and left exactly as it was.
    let photos = base.join("photos");
    std::fs::create_dir(&photos).unwrap();
    std::fs::write(photos.join("holiday.jpg"), b"not a vault").unwrap();
    let before = listing(&photos);
    let e = d
        .sync_add_folder(&photos.display().to_string())
        .unwrap_err();
    assert!(
        e.message.contains("already holds other files"),
        "{}",
        e.message
    );
    assert_eq!(listing(&photos), before);
    assert_eq!(
        std::fs::read(photos.join("holiday.jpg")).unwrap(),
        b"not a vault"
    );
    assert!(!config::load().unwrap().place.syncs());

    // An empty folder (with only a sync tool's marker) takes the vault, and shows as a row.
    let nas = base.join("nas");
    std::fs::create_dir_all(nas.join(".stfolder")).unwrap();
    let v = d.sync_add_folder(&nas.display().to_string()).unwrap();
    assert!(v.enabled);
    assert_eq!(v.remotes.len(), 1);
    assert_eq!(v.remotes[0].kind, "folder");
    assert_eq!(v.remotes[0].state, "idle");
    assert!(nas.join("vault.json").is_file());
    // Adding it again changes nothing.
    assert_eq!(
        d.sync_add_folder(&nas.display().to_string())
            .unwrap()
            .remotes
            .len(),
        1
    );

    // A different vault's folder is refused by the first sync, and nothing stays on.
    let other = base.join("other-vault");
    std::fs::create_dir(&other).unwrap();
    std::fs::write(other.join("vault.json"), b"{\"vault_id\":\"x\"}").unwrap();
    assert!(d.sync_add_folder(&other.display().to_string()).is_err());
    assert_eq!(d.sync_status().unwrap().remotes.len(), 1);

    // Turn it off: the copy is left alone.
    let id = d.sync_status().unwrap().remotes[0].id.clone();
    let v = d.sync_disable_remote(&id).unwrap();
    assert!(v.remotes.is_empty() && !v.enabled);
    assert!(nas.join("vault.json").is_file());
}
