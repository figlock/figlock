//! Publishing what the macOS AutoFill extension reads (ADR-0057, FIG-429).
//!
//! The extension is sandboxed, so it cannot see this Mac's FigLock home or the login keychain. After a full unlock,
//! and again after a sync, the desktop app copies into the App Group container `<team>.com.figlock.shared`:
//!
//! - `vault/`: the ciphertext vault folder (`vault.json`, `devices/`, `log/`), a mirror of the local copy;
//! - `device/quick-unlock.qk` and `quick-unlock.blob`: the Secure Enclave key blob and the Account Unlock Key
//!   wrapped to it (`quick_se`), which only this Mac's chip and Touch ID can open;
//! - `device/quick-unlock.json` (the failed-attempt state, restarted by an unlock here) and `device/vault-present`;
//!
//! and puts the device keys, the one secret the extension needs next to the vault (the quick unlock blob is bound
//! to the device id and the unlock checks for a revoked device), into the data protection keychain under the shared
//! access group, in the layout of the iPhone app (`SecretKeyKeeper`: account `device-keys.<vault id>`, the 16 byte
//! device id, then the sign seed and the agreement key). Nothing of the vault is readable without Touch ID, the
//! Secret Key and the password are never copied, and the extension never writes anything back.

use std::fs;
use std::path::{Path, PathBuf};

use figlock_core::{DeviceKeys, ItemType, ItemView};
use zeroize::Zeroizing;

use crate::config;
use crate::error::{Fail, Res};

/// App Group and keychain access group: the team id first, as a macOS group must.
pub const GROUP: &str = "8MA98VD2G2.com.figlock.shared";
/// The keychain service the extension reads the device keys under.
pub const SERVICE: &str = "com.figlock.desktop.autofill";

/// Where the shared secret goes. The system one is the data protection keychain; tests use memory.
pub trait SharedSecrets {
    fn put(&self, account: &str, secret: &[u8]) -> Res<()>;
    fn delete(&self, account: &str) -> Res<()>;
}

/// The data protection keychain under [`GROUP`]. Fails without the `keychain-access-groups` entitlement, so a build
/// that is not signed for AutoFill (a debug build, the command line tool) cannot publish.
pub struct System;

#[cfg(target_os = "macos")]
impl SharedSecrets for System {
    fn put(&self, account: &str, secret: &[u8]) -> Res<()> {
        figlock_biometric::keychain::put_in_group(GROUP, SERVICE, account, secret).map_err(|code| {
            Fail::new(if code == -34018 {
                "this build of FigLock is not signed for AutoFill".to_owned()
            } else {
                format!("could not share the device keys with the AutoFill extension (keychain error {code})")
            })
        })
    }

    fn delete(&self, account: &str) -> Res<()> {
        figlock_biometric::keychain::delete_in_group(GROUP, SERVICE, account).map_err(|code| {
            Fail::new(format!(
                "could not remove the shared device keys (keychain error {code})"
            ))
        })
    }
}

#[cfg(not(target_os = "macos"))]
impl SharedSecrets for System {
    fn put(&self, _account: &str, _secret: &[u8]) -> Res<()> {
        Err(Fail::new("AutoFill is only on macOS"))
    }

    fn delete(&self, _account: &str) -> Res<()> {
        Ok(())
    }
}

/// Files in a folder, for tests that have no entitled keychain: `FIGLOCK_AUTOFILL_SECRETS` names the folder.
pub struct FileSecrets(pub PathBuf);

impl SharedSecrets for FileSecrets {
    fn put(&self, account: &str, secret: &[u8]) -> Res<()> {
        fs::create_dir_all(&self.0)?;
        fs::write(self.0.join(account), secret)?;
        Ok(())
    }

    fn delete(&self, account: &str) -> Res<()> {
        match fs::remove_file(self.0.join(account)) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e.into()),
            _ => Ok(()),
        }
    }
}

/// Where the device keys go in this process: the data protection keychain, or a folder for tests.
pub fn secrets() -> Box<dyn SharedSecrets + Send + Sync> {
    match std::env::var_os("FIGLOCK_AUTOFILL_SECRETS").filter(|v| !v.is_empty()) {
        Some(dir) => Box::new(FileSecrets(dir.into())),
        None => Box::new(System),
    }
}

/// The App Group folder. `FIGLOCK_AUTOFILL_CONTAINER` replaces it for tests.
pub fn container() -> Res<PathBuf> {
    if let Some(p) = std::env::var_os("FIGLOCK_AUTOFILL_CONTAINER").filter(|v| !v.is_empty()) {
        return Ok(p.into());
    }
    let home = std::env::var_os("HOME").ok_or_else(|| Fail::new("cannot find the home folder"))?;
    Ok(PathBuf::from(home)
        .join("Library/Group Containers")
        .join(GROUP))
}

/// What a publish copies from.
pub struct Source<'a> {
    /// The FigLock home, where `quick-unlock.qk` and `quick-unlock.blob` live.
    pub home: &'a Path,
    /// This Mac's local copy of the vault folder.
    pub vault_dir: &'a Path,
    pub vault_id: &'a str,
    pub device: &'a DeviceKeys,
}

const QUICK_FILES: [&str; 2] = ["quick-unlock.qk", "quick-unlock.blob"];

fn account(vault_id: &str) -> String {
    format!("device-keys.{vault_id}")
}

/// Whether the Secure Enclave quick unlock the extension needs is on in `home`.
pub fn quick_unlock_ready(home: &Path) -> bool {
    QUICK_FILES.iter().all(|f| home.join(f).is_file())
}

/// Copy the vault, the quick unlock files and the device keys to where the extension reads them. Fails with a
/// sentence for the person when Touch ID is not on through the Secure Enclave, because the extension has no other
/// way to open the vault. `fresh_unlock` is a full unlock in this app: it restarts the failed-attempt count the
/// extension keeps, as the iPhone app does; a routine republish leaves the count alone. Returns whether anything
/// the extension reads changed.
pub fn publish(
    src: &Source<'_>,
    container: &Path,
    secrets: &dyn SharedSecrets,
    fresh_unlock: bool,
) -> Res<bool> {
    if !quick_unlock_ready(src.home) {
        return Err(Fail::new(
            "AutoFill needs Touch ID turned on for FigLock on this Mac. Turn it on in Settings first.",
        ));
    }
    if !src.vault_dir.join("vault.json").is_file() {
        return Err(Fail::new(
            "there is no vault on this Mac to share with AutoFill",
        ));
    }
    config::private_dir(container)?;
    let device = container.join("device");
    config::private_dir(&device)?;
    let mut changed = mirror(src.vault_dir, &container.join("vault"))?;
    for name in QUICK_FILES {
        changed |= copy_if_different(&src.home.join(name), &device.join(name))?;
    }
    let state = device.join("quick-unlock.json");
    if fresh_unlock || !state.is_file() {
        write_file(&state, br#"{"wanted":true,"policy":{"failedAttempts":0}}"#)?;
    }
    write_file(&device.join("vault-present"), b"")?;
    // The same bytes again are not a change, but the item is put every time: it is the one thing a keychain reset
    // or another build could have removed.
    secrets.put(&account(src.vault_id), &device_blob(src.device))?;
    Ok(changed)
}

/// Stop sharing: remove the copies and the device keys. Safe to repeat.
pub fn unpublish(container: &Path, vault_id: Option<&str>, secrets: &dyn SharedSecrets) -> Res<()> {
    for folder in ["vault", "device"] {
        match fs::remove_dir_all(container.join(folder)) {
            Ok(()) => {}
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {}
            Err(e) => return Err(e.into()),
        }
    }
    match vault_id {
        Some(id) => secrets.delete(&account(id)),
        None => Ok(()),
    }
}

/// Whether a copy is in place.
pub fn is_published(container: &Path) -> bool {
    container.join("device/vault-present").is_file()
}

/// The sites and usernames Safari offers FigLock logins for, as the JSON `figlock_biometric::identities` takes
/// (ADR-0057): one entry per login and distinct host, with the record id the extension is asked to fill. No
/// password goes in. A login without a username is left out, as on the iPhone: the system needs one to offer it.
pub fn identities_json(items: &[ItemView]) -> String {
    let mut out = Vec::new();
    for item in items {
        if item.item_type != ItemType::Login || item.deleted {
            continue;
        }
        let Some(username) = item
            .fields
            .get("username")
            .map(|u| u.as_str())
            .filter(|u| !u.is_empty())
        else {
            continue;
        };
        let mut seen = std::collections::BTreeSet::new();
        for (name, url) in &item.fields {
            if !name.starts_with("url/") {
                continue;
            }
            if let Some(domain) = host_of(url).filter(|h| seen.insert(h.clone())) {
                out.push(serde_json::json!({
                    "domain": domain, "username": username, "record": hex::encode(item.id),
                }));
            }
        }
    }
    serde_json::Value::Array(out).to_string()
}

/// The lower-case host of a website field: a bare domain or a url, with `www.`, a port, a path and a trailing dot
/// removed (the matching rule of `ServiceMatch.host(of:)` in the Swift package).
fn host_of(text: &str) -> Option<String> {
    let text = text.trim();
    if text.is_empty() {
        return None;
    }
    let rest = text.split_once("://").map_or(text, |(_, rest)| rest);
    let authority = rest.split(['/', '?', '#']).next()?;
    let authority = authority.rsplit('@').next()?;
    let host = authority.split(':').next()?.to_lowercase();
    let host = host.trim_end_matches('.');
    let host = host.strip_prefix("www.").unwrap_or(host);
    (host.contains('.')).then(|| host.to_owned())
}

fn device_blob(device: &DeviceKeys) -> Zeroizing<Vec<u8>> {
    let mut b = Zeroizing::new(Vec::with_capacity(80));
    b.extend_from_slice(&device.device_id);
    b.extend_from_slice(device.sign_seed.expose());
    b.extend_from_slice(device.agree_priv.expose());
    b
}

fn write_file(path: &Path, bytes: &[u8]) -> Res<()> {
    let tmp = path.with_extension("tmp");
    fs::write(&tmp, bytes)?;
    fs::rename(&tmp, path)?;
    Ok(())
}

fn copy_file(from: &Path, to: &Path) -> Res<()> {
    write_file(to, &fs::read(from)?)
}

fn copy_if_different(from: &Path, to: &Path) -> Res<bool> {
    let bytes = fs::read(from)?;
    if fs::read(to).is_ok_and(|have| have == bytes) {
        return Ok(false);
    }
    write_file(to, &bytes)?;
    Ok(true)
}

/// Make `to` hold the same files as `from`. A changed `vault.json` or device record is replaced by rename, so the
/// extension never reads half a file; an op file never changes once written, so it is copied only when missing or
/// of another size. Files only `to` has are removed, which is how a compacted log or a removed device leaves.
fn mirror(from: &Path, to: &Path) -> Res<bool> {
    let mut changed = !to.is_dir();
    fs::create_dir_all(to)?;
    let mut wanted = std::collections::BTreeSet::new();
    for entry in fs::read_dir(from)? {
        let entry = entry?;
        let name = entry.file_name();
        if name.to_string_lossy().starts_with('.') {
            continue;
        }
        wanted.insert(name.clone());
        let (src, dst) = (entry.path(), to.join(&name));
        if entry.file_type()?.is_dir() {
            changed |= mirror(&src, &dst)?;
        } else if needs_copy(&src, &dst)? {
            copy_file(&src, &dst)?;
            changed = true;
        }
    }
    for entry in fs::read_dir(to)? {
        let entry = entry?;
        if wanted.contains(&entry.file_name()) {
            continue;
        }
        if entry.file_type()?.is_dir() {
            fs::remove_dir_all(entry.path())?;
        } else {
            fs::remove_file(entry.path())?;
        }
        changed = true;
    }
    Ok(changed)
}

fn needs_copy(src: &Path, dst: &Path) -> Res<bool> {
    let Ok(have) = fs::metadata(dst) else {
        return Ok(true);
    };
    if src.extension().is_some_and(|e| e == "op") {
        return Ok(have.len() != fs::metadata(src)?.len());
    }
    Ok(fs::read(src)? != fs::read(dst)?)
}

#[cfg(test)]
mod tests {
    use std::cell::RefCell;
    use std::collections::BTreeMap;

    use super::*;

    #[derive(Default)]
    struct Memory(RefCell<BTreeMap<String, Vec<u8>>>);

    impl SharedSecrets for Memory {
        fn put(&self, account: &str, secret: &[u8]) -> Res<()> {
            self.0
                .borrow_mut()
                .insert(account.to_owned(), secret.to_vec());
            Ok(())
        }

        fn delete(&self, account: &str) -> Res<()> {
            self.0.borrow_mut().remove(account);
            Ok(())
        }
    }

    struct Rig {
        _dir: tempfile::TempDir,
        home: PathBuf,
        vault: PathBuf,
        container: PathBuf,
        device: DeviceKeys,
    }

    fn rig(with_quick: bool) -> Rig {
        let dir = tempfile::tempdir().unwrap();
        let home = dir.path().join("home");
        let vault = home.join("vault");
        fs::create_dir_all(vault.join("devices")).unwrap();
        fs::create_dir_all(vault.join("log/aa")).unwrap();
        fs::write(vault.join("vault.json"), b"v1").unwrap();
        fs::write(vault.join("devices/aa.json"), b"record").unwrap();
        fs::write(vault.join("log/aa/00000001.op"), b"op1").unwrap();
        if with_quick {
            fs::write(home.join("quick-unlock.qk"), b"qk-blob").unwrap();
            fs::write(home.join("quick-unlock.blob"), b"wrapped").unwrap();
        }
        let container = dir.path().join("group");
        Rig {
            home,
            vault,
            container,
            device: DeviceKeys::generate().unwrap(),
            _dir: dir,
        }
    }

    fn publish_rig(r: &Rig, secrets: &Memory) -> Res<bool> {
        publish_as(r, secrets, true)
    }

    fn publish_as(r: &Rig, secrets: &Memory, fresh_unlock: bool) -> Res<bool> {
        publish(
            &Source {
                home: &r.home,
                vault_dir: &r.vault,
                vault_id: "abc",
                device: &r.device,
            },
            &r.container,
            secrets,
            fresh_unlock,
        )
    }

    #[test]
    fn the_vault_the_quick_unlock_files_and_the_device_keys_are_shared() {
        let r = rig(true);
        let secrets = Memory::default();
        publish_rig(&r, &secrets).unwrap();
        let c = &r.container;
        assert_eq!(fs::read(c.join("vault/vault.json")).unwrap(), b"v1");
        assert_eq!(
            fs::read(c.join("vault/devices/aa.json")).unwrap(),
            b"record"
        );
        assert_eq!(
            fs::read(c.join("vault/log/aa/00000001.op")).unwrap(),
            b"op1"
        );
        assert_eq!(
            fs::read(c.join("device/quick-unlock.qk")).unwrap(),
            b"qk-blob"
        );
        assert_eq!(
            fs::read(c.join("device/quick-unlock.blob")).unwrap(),
            b"wrapped"
        );
        assert!(is_published(c));
        let state: serde_json::Value =
            serde_json::from_slice(&fs::read(c.join("device/quick-unlock.json")).unwrap()).unwrap();
        assert_eq!(state["wanted"], true);
        assert_eq!(state["policy"]["failedAttempts"], 0);
        let kept = secrets.0.borrow();
        let blob = kept.get("device-keys.abc").expect("device keys kept");
        assert_eq!(blob.len(), 80);
        assert_eq!(&blob[..16], &r.device.device_id);
        assert_eq!(&blob[16..48], r.device.sign_seed.expose());
        assert_eq!(&blob[48..], r.device.agree_priv.expose());
    }

    #[test]
    fn nothing_secret_but_the_device_keys_is_written_as_a_file() {
        let r = rig(true);
        publish_rig(&r, &Memory::default()).unwrap();
        let seed = hex::encode(r.device.sign_seed.expose());
        for entry in walk(&r.container) {
            let bytes = fs::read(&entry).unwrap();
            assert!(
                !String::from_utf8_lossy(&bytes).contains(&seed),
                "{entry:?}"
            );
        }
    }

    fn walk(dir: &Path) -> Vec<PathBuf> {
        let mut out = Vec::new();
        for e in fs::read_dir(dir).unwrap() {
            let p = e.unwrap().path();
            if p.is_dir() {
                out.extend(walk(&p));
            } else {
                out.push(p);
            }
        }
        out
    }

    #[test]
    fn a_second_publish_adds_new_ops_replaces_changes_and_drops_what_left() {
        let r = rig(true);
        let secrets = Memory::default();
        publish_rig(&r, &secrets).unwrap();
        fs::write(r.vault.join("log/aa/00000002.op"), b"op2").unwrap();
        fs::write(r.vault.join("vault.json"), b"v2").unwrap();
        fs::remove_file(r.vault.join("devices/aa.json")).unwrap();
        publish_rig(&r, &secrets).unwrap();
        let c = &r.container;
        assert_eq!(
            fs::read(c.join("vault/log/aa/00000002.op")).unwrap(),
            b"op2"
        );
        assert_eq!(fs::read(c.join("vault/vault.json")).unwrap(), b"v2");
        assert!(!c.join("vault/devices/aa.json").exists());
    }

    #[test]
    fn only_a_fresh_unlock_restarts_the_failed_attempts_the_extension_counted() {
        let r = rig(true);
        let secrets = Memory::default();
        publish_rig(&r, &secrets).unwrap();
        let state_path = r.container.join("device/quick-unlock.json");
        fs::write(
            &state_path,
            br#"{"wanted":true,"policy":{"failedAttempts":4}}"#,
        )
        .unwrap();
        publish_as(&r, &secrets, false).unwrap();
        assert!(
            fs::read_to_string(&state_path)
                .unwrap()
                .contains(r#""failedAttempts":4"#)
        );
        publish_as(&r, &secrets, true).unwrap();
        assert!(
            fs::read_to_string(&state_path)
                .unwrap()
                .contains(r#""failedAttempts":0"#)
        );
    }

    #[test]
    fn a_publish_says_whether_anything_changed() {
        let r = rig(true);
        let secrets = Memory::default();
        assert!(publish_as(&r, &secrets, false).unwrap());
        assert!(!publish_as(&r, &secrets, false).unwrap());
        fs::write(r.vault.join("log/aa/00000002.op"), b"op2").unwrap();
        assert!(publish_as(&r, &secrets, false).unwrap());
        fs::write(r.home.join("quick-unlock.blob"), b"rewrapped").unwrap();
        assert!(publish_as(&r, &secrets, false).unwrap());
        assert!(!publish_as(&r, &secrets, false).unwrap());
    }

    #[test]
    fn without_secure_enclave_touch_id_nothing_is_shared() {
        let r = rig(false);
        let secrets = Memory::default();
        let err = publish_rig(&r, &secrets).unwrap_err();
        assert!(err.0.contains("Touch ID"), "{}", err.0);
        assert!(!r.container.exists());
        assert!(secrets.0.borrow().is_empty());
    }

    #[test]
    fn without_a_vault_nothing_is_shared() {
        let r = rig(true);
        fs::remove_file(r.vault.join("vault.json")).unwrap();
        assert!(publish_rig(&r, &Memory::default()).is_err());
        assert!(!is_published(&r.container));
    }

    fn login(id: u8, fields: &[(&str, &str)]) -> ItemView {
        ItemView {
            id: [id; 16],
            item_type: ItemType::Login,
            vault: "personal".to_owned(),
            deleted: false,
            fields: fields
                .iter()
                .map(|(k, v)| ((*k).to_owned(), Zeroizing::new((*v).to_owned())))
                .collect(),
            updated: figlock_core::Stamp {
                wall: 1,
                counter: 0,
            },
        }
    }

    #[test]
    fn a_login_is_offered_for_each_of_its_sites_with_no_password_in_the_list() {
        let items = vec![
            login(
                1,
                &[
                    ("username", "mira@example.com"),
                    ("url/a1", "https://www.GitHub.com/login"),
                    ("url/a2", "accounts.spotify.com:443"),
                    ("url/a3", "github.com"),
                    ("password", "never-in-the-list"),
                ],
            ),
            login(2, &[("url/a1", "https://example.org")]),
            login(3, &[("username", "x"), ("url/a1", "intranet")]),
        ];
        let json = identities_json(&items);
        assert!(!json.contains("never-in-the-list"));
        let list: Vec<serde_json::Value> = serde_json::from_str(&json).unwrap();
        let domains: Vec<_> = list.iter().map(|i| i["domain"].as_str().unwrap()).collect();
        assert_eq!(domains, ["github.com", "accounts.spotify.com"]);
        assert!(list.iter().all(|i| i["record"] == hex::encode([1u8; 16])));
        assert!(list.iter().all(|i| i["username"] == "mira@example.com"));
    }

    #[test]
    fn deleted_and_other_kinds_of_item_are_not_offered() {
        let mut gone = login(1, &[("username", "a"), ("url/a1", "example.com")]);
        gone.deleted = true;
        let mut note = login(2, &[("username", "a"), ("url/a1", "example.com")]);
        note.item_type = ItemType::Note;
        assert_eq!(identities_json(&[gone, note]), "[]");
    }

    #[test]
    fn stopping_removes_the_copies_and_the_device_keys_and_can_be_repeated() {
        let r = rig(true);
        let secrets = Memory::default();
        publish_rig(&r, &secrets).unwrap();
        unpublish(&r.container, Some("abc"), &secrets).unwrap();
        assert!(!is_published(&r.container));
        assert!(!r.container.join("vault").exists());
        assert!(secrets.0.borrow().is_empty());
        unpublish(&r.container, Some("abc"), &secrets).unwrap();
    }
}
