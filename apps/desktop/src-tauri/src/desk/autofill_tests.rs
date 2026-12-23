//! AutoFill publishing against a real folder (ADR-0057). Each scenario runs as a child with its own device config
//! (see `tests.rs`); the App Group is a folder and the shared keychain group is a folder, and the Secure Enclave
//! quick unlock files are stand-ins, because the publisher only checks that they exist and copies them.

#[cfg(target_os = "macos")]
use std::collections::BTreeMap;
use std::path::PathBuf;

#[cfg(target_os = "macos")]
use super::items::ItemDraft;
use super::tests::{code_of, created_key, desk, password, scenario_in};
use super::*;

fn scenario(name: &str) {
    scenario_in("autofill_tests", name);
}

fn test_dir() -> PathBuf {
    PathBuf::from(std::env::var("FIGLOCK_TEST_DIR").unwrap())
}

fn unlocked(d: &Desk) {
    let pw = password();
    let key = created_key(d, &pw);
    let groups: Vec<&str> = key.split('-').collect();
    assert!(
        d.check_kit_key(&groups[groups.len() - 2..].join("-"))
            .unwrap()
    );
    d.recovery_skip(true).unwrap();
    assert_eq!(d.finish_create(false).unwrap().phase, "unlocked");
}

#[cfg(target_os = "macos")]
fn login(title: &str, url: &str) -> ItemDraft {
    ItemDraft {
        fields: [
            ("title", title),
            ("username", "mira@example.com"),
            ("url/a1", url),
            ("password", "made-up-for-this-test"),
        ]
        .iter()
        .map(|(f, v)| ((*f).to_owned(), (*v).to_owned()))
        .collect::<BTreeMap<_, _>>(),
        clear: Vec::new(),
        add_files: Vec::new(),
        remove_files: Vec::new(),
    }
}

fn pretend_secure_enclave_touch_id_is_on() {
    let home = config::home().unwrap();
    std::fs::write(home.join("quick-unlock.qk"), b"qk").unwrap();
    std::fs::write(home.join("quick-unlock.blob"), b"blob").unwrap();
}

#[cfg(target_os = "macos")]
fn ops_in_copy() -> usize {
    fn count(dir: &std::path::Path) -> usize {
        std::fs::read_dir(dir).map_or(0, |entries| {
            entries
                .flatten()
                .map(|e| {
                    if e.path().is_dir() {
                        count(&e.path())
                    } else {
                        usize::from(e.path().extension().is_some_and(|x| x == "op"))
                    }
                })
                .sum()
        })
    }
    count(&test_dir().join("group/vault/log"))
}

// AutoFill is only ever available on macOS (the credential provider extension), so the scenario that turns it on
// runs there. The others hold on every platform: Linux CI (Dependabot pull requests) runs them too.
#[cfg(target_os = "macos")]
#[test]
fn autofill_is_turned_on_kept_current_and_turned_off() {
    scenario("autofill_lifecycle_inner");
}

#[cfg(target_os = "macos")]
#[test]
#[ignore = "runs as a child of the test above"]
fn autofill_lifecycle_inner() {
    let d = desk();
    unlocked(&d);
    let shared = test_dir().join("shared-secrets");

    // Without Secure Enclave Touch ID there is nothing for the extension to unlock with.
    let state = d.state().unwrap();
    assert!(!state.autofill.available && !state.autofill.on);
    assert_eq!(
        code_of(d.turn_autofill_on().unwrap_err()),
        "autofill_unavailable"
    );
    assert!(!test_dir().join("group").exists());

    pretend_secure_enclave_touch_id_is_on();
    assert!(d.state().unwrap().autofill.available);
    let state = d.turn_autofill_on().unwrap();
    assert!(state.autofill.on && state.autofill.published);
    let group = test_dir().join("group");
    assert!(group.join("vault/vault.json").is_file());
    assert!(group.join("device/quick-unlock.qk").is_file());
    assert!(group.join("device/quick-unlock.blob").is_file());
    let keys: Vec<_> = std::fs::read_dir(&shared).unwrap().flatten().collect();
    assert_eq!(keys.len(), 1);
    assert!(
        keys[0]
            .file_name()
            .to_string_lossy()
            .starts_with("device-keys.")
    );
    assert_eq!(std::fs::read(keys[0].path()).unwrap().len(), 80);

    // A save reaches the copy at the next sync round, which a save makes happen at once.
    let before = ops_in_copy();
    d.add_item("login", login("Example", "https://example.com"))
        .unwrap();
    d.sync_tick();
    assert!(ops_in_copy() > before);

    // A full unlock makes it current too, and a locked vault leaves the copy for the extension.
    d.lock();
    assert!(d.state().unwrap().autofill.published);

    // Touch ID off takes the extension's key with it, so the copy and the shared device keys go.
    let pw_state = d.state().unwrap();
    assert!(pw_state.autofill.on);
    std::fs::remove_file(config::home().unwrap().join("quick-unlock.blob")).unwrap();
    d.sync_tick();
    let state = d.state().unwrap();
    assert!(!state.autofill.on && !state.autofill.published);
    assert!(!group.join("vault").exists());
    assert!(std::fs::read_dir(&shared).unwrap().next().is_none());
}

#[test]
fn turning_autofill_off_removes_the_copy_and_the_shared_keys() {
    scenario("autofill_off_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn autofill_off_inner() {
    let d = desk();
    unlocked(&d);
    pretend_secure_enclave_touch_id_is_on();
    d.turn_autofill_on().unwrap();
    let state = d.turn_autofill_off().unwrap();
    assert!(!state.autofill.on && !state.autofill.published);
    assert!(!test_dir().join("group/vault").exists());
    assert!(
        std::fs::read_dir(test_dir().join("shared-secrets"))
            .unwrap()
            .next()
            .is_none()
    );
    // Repeating it is harmless, and a sync round does not bring the copy back.
    d.turn_autofill_off().unwrap();
    d.sync_tick();
    assert!(!test_dir().join("group/vault").exists());
}

#[test]
fn turning_autofill_on_needs_the_vault_open() {
    scenario("autofill_locked_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn autofill_locked_inner() {
    let d = desk();
    unlocked(&d);
    pretend_secure_enclave_touch_id_is_on();
    d.lock();
    assert_eq!(code_of(d.turn_autofill_on().unwrap_err()), "locked");
}

#[test]
fn a_failed_turn_on_leaves_nothing_in_the_container() {
    scenario("autofill_failed_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn autofill_failed_inner() {
    let d = desk();
    unlocked(&d);
    pretend_secure_enclave_touch_id_is_on();
    // The shared keychain cannot be written (a file where its folder should be), as on a build not signed for AutoFill.
    std::fs::write(test_dir().join("shared-secrets"), b"not a folder").unwrap();
    assert_eq!(
        code_of(d.turn_autofill_on().unwrap_err()),
        "autofill_failed"
    );
    let view = d.autofill_view();
    assert!(!view.on && !view.published);
    assert!(!test_dir().join("group/vault").exists());
    assert!(!test_dir().join("group/device").exists());
}
