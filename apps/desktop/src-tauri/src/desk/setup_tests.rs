//! What the first-run screens ask of the core (FIG-434): FigLock's own folder, a look for a vault before any
//! credentials, the Secret Key copied while it is being made, and the key kept for the Touch ID offer inside the
//! vault. Each scenario runs as a child with its own device config (see `tests.rs`).

use super::tests::{code_of, desk, folder, password, scenario_in};
use super::*;

fn scenario(name: &str) {
    scenario_in("setup_tests", name);
}

fn test_dir() -> PathBuf {
    PathBuf::from(std::env::var("FIGLOCK_TEST_DIR").unwrap())
}

/// Make a vault in `storage`'s folder and open it, as the create screens do, without Touch ID.
fn create_in(d: &Desk, path: &str, pw: &str) -> String {
    let key = d.create(&folder(path), pw).unwrap().secret_key;
    let groups: Vec<&str> = key.split('-').collect();
    assert!(
        d.check_kit_key(&groups[groups.len() - 2..].join("-"))
            .unwrap()
    );
    d.recovery_skip(true).unwrap();
    d.finish_create(false).unwrap();
    key
}

#[test]
fn a_new_vault_goes_in_figlocks_own_folder_and_it_says_when_one_is_there() {
    scenario("default_folder_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn default_folder_inner() {
    let home = Desk::default_folder().unwrap();
    assert_eq!(
        PathBuf::from(&home.path),
        PathBuf::from(std::env::var("FIGLOCK_HOME").unwrap()).join("vault")
    );
    assert!(!home.has_vault);
    // The kit names it for what it is to the person, not by its folder's name.
    let place = config::Place {
        local: PathBuf::from(&home.path),
        remotes: Vec::new(),
    };
    assert_eq!(figlock_session::kit::storage_label(&place), "This Mac");

    let d = desk();
    create_in(&d, &home.path, &password());
    assert!(Desk::default_folder().unwrap().has_vault);
}

#[test]
fn a_vault_is_looked_for_before_any_credentials_are_asked() {
    scenario("find_vault_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn find_vault_inner() {
    let d = desk();
    let full = test_dir().join("full");
    let empty = test_dir().join("empty");
    std::fs::create_dir_all(&empty).unwrap();
    create_in(&d, full.to_str().unwrap(), &password());
    d.lock();
    config::forget();

    assert!(d.find_vault(&folder(full.to_str().unwrap())).unwrap());
    assert!(!d.find_vault(&folder(empty.to_str().unwrap())).unwrap());
    // A folder that is not there is an error, never "no vault".
    let gone = test_dir().join("gone");
    assert_eq!(
        code_of(d.find_vault(&folder(gone.to_str().unwrap())).unwrap_err()),
        "folder"
    );
    // Google Drive with no sign-in says so instead of answering.
    let drive = Storage {
        path: None,
        drive: true,
        icloud: false,
    };
    assert_eq!(code_of(d.find_vault(&drive).unwrap_err()), "drive_sign_in");
}

#[test]
fn a_stale_local_copy_never_passes_for_the_vault_in_icloud_drive() {
    scenario("find_vault_icloud_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn find_vault_icloud_inner() {
    let d = desk();
    // A vault left in FigLock's folder from before, and an iCloud Drive with an empty FigLock folder.
    create_in(&d, &Desk::default_folder().unwrap().path, &password());
    d.lock();
    config::forget();
    std::fs::create_dir_all(test_dir().join("icloud/FigLock")).unwrap();
    let icloud = Storage {
        path: None,
        drive: false,
        icloud: true,
    };
    assert!(!matches!(d.find_vault(&icloud), Ok(true)));
}

#[test]
fn the_secret_key_being_made_can_be_copied_and_nothing_else() {
    scenario("copy_new_key_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn copy_new_key_inner() {
    let d = desk();
    assert_eq!(code_of(d.copy_new_secret_key().unwrap_err()), "failed");
    let path = test_dir().join("vault");
    let key = d
        .create(&folder(path.to_str().unwrap()), &password())
        .unwrap()
        .secret_key;
    assert_eq!(d.copy_new_secret_key().unwrap(), 30);
    assert_eq!(
        std::fs::read_to_string(test_dir().join("clipboard")).unwrap(),
        key
    );
    // It leaves the clipboard on the same timer as any copied secret.
    d.clear_clipboard(true);
    assert_eq!(
        std::fs::read_to_string(test_dir().join("clipboard")).unwrap(),
        ""
    );
}

#[test]
fn the_key_for_the_touch_id_offer_lives_only_as_long_as_the_new_session() {
    scenario("setup_key_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn setup_key_inner() {
    let d = desk();
    let pw = password();
    let key = create_in(&d, test_dir().join("vault").to_str().unwrap(), &pw);
    // Kept only where this Mac can ask for Touch ID; a machine without it never holds the key.
    assert_eq!(d.inner().setup_auk.is_some(), touch_available());

    // Locking drops it, and an ordinary unlock never makes one.
    d.lock();
    assert!(d.inner().setup_auk.is_none());
    assert_eq!(
        code_of(d.turn_touch_id_on_after_setup().unwrap_err()),
        "locked"
    );
    d.unlock(&pw, Some(&key)).unwrap();
    assert!(d.inner().setup_auk.is_none());
}

#[test]
fn closing_the_setup_prompt_drops_the_key_for_touch_id() {
    scenario("forget_setup_key_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn forget_setup_key_inner() {
    let d = desk();
    create_in(&d, test_dir().join("vault").to_str().unwrap(), &password());
    assert_eq!(d.inner().setup_auk.is_some(), touch_available());

    // "Not now" closes the prompt; Touch ID then needs the password in Settings.
    d.forget_setup_key();
    assert!(d.inner().setup_auk.is_none());
    let refused = code_of(d.turn_touch_id_on_after_setup().unwrap_err());
    if touch_available() {
        assert_eq!(refused, "setup_over");
    } else {
        assert_eq!(refused, "touch_unavailable");
    }
}

/// Whether this machine can show the Touch ID or device password prompt at all.
fn touch_available() -> bool {
    quick::system().is_ok_and(|q| q.available())
}
