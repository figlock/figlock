//! Settings, Remove this vault: from this Mac only, and everywhere (FIG-310, ADR-0051), against a real folder.

use std::path::Path;

use super::device_tests::unlocked;
use super::tests::{code_of, desk, scenario_in, vault_dir};
use super::*;

fn scenario(name: &str) {
    scenario_in("remove_vault_tests", name);
}

fn sync_dir() -> std::path::PathBuf {
    Path::new(&std::env::var("FIGLOCK_TEST_DIR").unwrap()).join("synced")
}

#[test]
fn removing_from_this_mac_needs_a_yes_and_leaves_every_stored_copy() {
    scenario("remove_here_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn remove_here_inner() {
    let d = desk();
    unlocked(&d);
    let folder = Path::new(&vault_dir()).to_path_buf();
    assert_eq!(
        code_of(d.remove_from_this_mac(false).unwrap_err()),
        "not_confirmed"
    );
    assert_eq!(d.state().unwrap().phase, "unlocked");

    d.remove_from_this_mac(true).unwrap();
    assert!(folder.join("vault.json").is_file(), "the folder stays");
    assert!(config::load().is_err(), "this Mac forgot the vault");
    assert_eq!(d.state().unwrap().phase, "none");
}

#[test]
fn deleting_everywhere_needs_the_phrase_and_empties_the_folders_and_this_mac() {
    scenario("delete_everywhere_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn delete_everywhere_inner() {
    let d = desk();
    unlocked(&d);
    let synced = sync_dir();
    std::fs::create_dir_all(&synced).unwrap();
    config::add_remote(config::Remote::Folder(synced.clone())).unwrap();
    figlock_session::sync::run(&config::load().unwrap(), false).unwrap();
    assert!(synced.join("vault.json").is_file());
    let folder = Path::new(&vault_dir()).to_path_buf();

    for typed in [
        "",
        "yes",
        "Personal",
        figlock_session::sync::DELETE_REMOTE_PHRASE,
    ] {
        assert_eq!(
            code_of(d.delete_vault_everywhere(typed).unwrap_err()),
            "not_confirmed",
            "{typed:?}"
        );
    }
    assert!(folder.join("vault.json").is_file());
    assert!(synced.join("vault.json").is_file());
    assert_eq!(d.state().unwrap().phase, "unlocked");

    d.delete_vault_everywhere(figlock_session::sync::DELETE_VAULT_PHRASE)
        .unwrap();
    assert!(!folder.join("vault.json").exists());
    assert!(!synced.join("vault.json").exists());
    assert!(config::load().is_err(), "this Mac forgot the vault");
    assert_eq!(d.state().unwrap().phase, "none");
}
