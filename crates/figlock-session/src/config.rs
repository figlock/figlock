//! This device's local state: where the vault lives and this device's private keys.
//!
//! `config.json` names the store folder and the device. `device.json` names the device and, where the platform
//! has a keystore (`keystore.rs`), holds no secret: the private keys are in the keystore under the device id.
//! Without one it also holds the keys (owner-only permissions). A `device.json` from before the keystore
//! existed is moved over the first time it is read. Quick unlock keeps its policy state next to them
//! (`quick.rs`). The password and the Secret Key are never written here.

use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};

use figlock_core::{DeviceKeys, Key};
use serde_json::{Value, json};
use zeroize::Zeroizing;

use crate::error::{Fail, FailKind, Res};
use crate::keystore::{self, SecretStore};

/// Another location the local vault is kept matched to by sync (ADR-0026, FIG-196).
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Remote {
    /// The hidden appDataFolder in the Google Drive this device is signed in to (`figlock drive login`).
    Drive,
    /// A second folder, such as one in iCloud Drive or Dropbox, mirrored like Drive. Never the local folder.
    Folder(PathBuf),
}

impl Remote {
    /// A stable name for this remote: the key of its sync state, and how a message refers to it.
    pub fn id(&self) -> String {
        match self {
            Remote::Drive => "drive".to_owned(),
            Remote::Folder(p) => format!("folder:{}", p.display()),
        }
    }

    /// Words for a person: "Google Drive" or the folder's path.
    pub fn label(&self) -> String {
        match self {
            Remote::Drive => "Google Drive".to_owned(),
            Remote::Folder(p) => p.display().to_string(),
        }
    }

    fn to_json(&self) -> Value {
        match self {
            Remote::Drive => json!("drive"),
            Remote::Folder(p) => json!({ "folder": p.to_string_lossy() }),
        }
    }

    fn from_json(v: &Value) -> Option<Remote> {
        match v {
            Value::String(s) if s == "drive" => Some(Remote::Drive),
            Value::Object(o) => o
                .get("folder")
                .and_then(Value::as_str)
                .filter(|p| !p.is_empty())
                .map(|p| Remote::Folder(p.into())),
            _ => None,
        }
    }
}

/// Where this device's vault lives: always a local folder (possibly itself synced by iCloud Drive, Dropbox,
/// Syncthing), and any number of remotes that sync keeps matched to it, each on its own.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Place {
    pub local: PathBuf,
    pub remotes: Vec<Remote>,
}

impl Place {
    /// Whether this device syncs anywhere.
    pub fn syncs(&self) -> bool {
        !self.remotes.is_empty()
    }

    pub fn has_drive(&self) -> bool {
        self.remotes.contains(&Remote::Drive)
    }
}

pub struct Config {
    pub place: Place,
    pub device_name: String,
    /// How long the desktop waits without activity before it locks (FIG-133). `None` means the default; it
    /// is a per-device preference, so it is never synced.
    pub autolock_secs: Option<u64>,
}

/// Where the local copy goes when the person chooses Drive and does not pick a folder.
pub fn default_local_dir() -> Res<PathBuf> {
    Ok(home()?.join("vault"))
}

/// `FIGLOCK_HOME`, else the platform's per-user config directory.
pub fn home() -> Res<PathBuf> {
    use std::env::var_os;
    if let Some(h) = var_os("FIGLOCK_HOME").filter(|v| !v.is_empty()) {
        return Ok(h.into());
    }
    let base = if cfg!(windows) {
        var_os("APPDATA").map(PathBuf::from)
    } else if cfg!(target_os = "macos") {
        var_os("HOME").map(|h| PathBuf::from(h).join("Library/Application Support"))
    } else {
        var_os("XDG_CONFIG_HOME")
            .filter(|v| !v.is_empty())
            .map(PathBuf::from)
            .or_else(|| var_os("HOME").map(|h| PathBuf::from(h).join(".config")))
    };
    base.map(|b| b.join("figlock"))
        .ok_or_else(|| Fail::new("cannot find a home folder; set FIGLOCK_HOME"))
}

fn config_path(home: &Path) -> PathBuf {
    home.join("config.json")
}

fn device_path(home: &Path) -> PathBuf {
    home.join("device.json")
}

pub fn is_initialised() -> Res<bool> {
    Ok(config_path(&home()?).exists())
}

#[cfg(unix)]
pub fn private_dir(path: &Path) -> Res<()> {
    use std::os::unix::fs::{DirBuilderExt, PermissionsExt};
    fs::DirBuilder::new()
        .recursive(true)
        .mode(0o700)
        .create(path)?;
    // The folder is figlock's own; tighten it even when it already existed.
    fs::set_permissions(path, fs::Permissions::from_mode(0o700))?;
    Ok(())
}

#[cfg(not(unix))]
pub fn private_dir(path: &Path) -> Res<()> {
    fs::create_dir_all(path)?;
    Ok(())
}

/// A new owner-only file; fails if it exists.
pub fn create_private_file(path: &Path) -> std::io::Result<fs::File> {
    create_private(path)
}

#[cfg(unix)]
fn create_private(path: &Path) -> std::io::Result<fs::File> {
    use std::os::unix::fs::OpenOptionsExt;
    fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .mode(0o600)
        .open(path)
}

#[cfg(not(unix))]
fn create_private(path: &Path) -> std::io::Result<fs::File> {
    fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(path)
}

/// Save the config and device keys. Refuses to overwrite an existing device.
pub fn save(cfg: &Config, device: &DeviceKeys) -> Res<()> {
    save_in(&home()?, cfg, device, keystore::system().as_deref())
}

fn save_in(
    home: &Path,
    cfg: &Config,
    device: &DeviceKeys,
    store: Option<&dyn SecretStore>,
) -> Res<()> {
    private_dir(home)?;
    let body = config_body(cfg)?;
    let account = hex::encode(device.device_id);
    let keys = Zeroizing::new(match store {
        Some(_) => json!({ "device_id": account, "keystore": true }).to_string(),
        None => device_file(device).to_string(),
    });
    let mut f = create_private(&device_path(home))
        .map_err(|_| Fail::new("this device is already set up"))?;
    f.write_all(keys.as_bytes())?;
    if let Some(store) = store
        && let Err(e) = store.put(&account, &secret_blob(device))
    {
        let _ = fs::remove_file(device_path(home));
        return Err(e);
    }
    if let Err(e) = fs::write(config_path(home), body) {
        let _ = fs::remove_file(device_path(home));
        if let Some(store) = store {
            let _ = store.delete(&account);
        }
        return Err(e.into());
    }
    Ok(())
}

fn config_body(cfg: &Config) -> Res<String> {
    let path = cfg
        .place
        .local
        .to_str()
        .ok_or_else(|| Fail::new("the store path is not valid text"))?;
    let mut body = json!({ "store": path, "device_name": cfg.device_name });
    if cfg.place.syncs() {
        body["remotes"] = Value::Array(cfg.place.remotes.iter().map(Remote::to_json).collect());
    }
    if let Some(secs) = cfg.autolock_secs {
        body["autolock_secs"] = json!(secs);
    }
    Ok(body.to_string())
}

/// `device.json` with the keys in it, for platforms without a keystore.
fn device_file(device: &DeviceKeys) -> Value {
    json!({
        "device_id": hex::encode(device.device_id),
        "sign_seed": hex::encode(device.sign_seed.expose()),
        "agree_priv": hex::encode(device.agree_priv.expose()),
    })
}

/// What the keystore holds for a device: the sign seed, then the agreement private key.
fn secret_blob(device: &DeviceKeys) -> Zeroizing<Vec<u8>> {
    let mut b = Zeroizing::new(Vec::with_capacity(64));
    b.extend_from_slice(device.sign_seed.expose());
    b.extend_from_slice(device.agree_priv.expose());
    b
}

fn drive_token_path(home: &Path) -> PathBuf {
    home.join("drive-token.json")
}

fn drive_index_path(home: &Path) -> PathBuf {
    home.join("drive-index.json")
}

/// Where the Drive adapter keeps its listing and changes-feed token between runs (FIG-283). It belongs to the
/// signed-in account, so signing in or out removes it.
pub fn drive_index_file() -> Res<PathBuf> {
    Ok(drive_index_path(&home()?))
}

/// The remembered Drive listing is only valid for the account that made it.
fn forget_drive_index(home: &Path) {
    let _ = fs::remove_file(drive_index_path(home));
}

/// Keep the Google refresh token, owner-only. Written to a private temporary file and renamed into place, so
/// the token is never visible to other users and a crash cannot leave half a file.
pub fn save_drive_token(refresh_token: &str) -> Res<()> {
    save_drive_token_with_email(refresh_token, None)
}

/// [`save_drive_token`], with the Google account's email kept in the same file so that signing out removes
/// both at once. The email is only ever shown to the person, never logged.
pub fn save_drive_token_with_email(refresh_token: &str, email: Option<&str>) -> Res<()> {
    save_drive_token_in(&home()?, refresh_token, email)
}

fn save_drive_token_in(home: &Path, refresh_token: &str, email: Option<&str>) -> Res<()> {
    private_dir(home)?;
    let tmp = home.join(".drive-token.json.tmp");
    let _ = fs::remove_file(&tmp);
    let mut doc = json!({ "refresh_token": refresh_token });
    if let Some(email) = email {
        doc["email"] = json!(email);
    }
    let body = Zeroizing::new(doc.to_string());
    let written = create_private(&tmp).and_then(|mut f| {
        f.write_all(body.as_bytes())?;
        f.sync_all()
    });
    if let Err(e) = written.and_then(|()| fs::rename(&tmp, drive_token_path(home))) {
        let _ = fs::remove_file(&tmp);
        return Err(e.into());
    }
    // A new sign-in may be another account, whose files are not the ones the old listing describes.
    forget_drive_index(home);
    Ok(())
}

/// Records `email` for the sign-in that holds `refresh_token`, for a sign-in made before the address was kept.
/// Does nothing (returns `false`) when the stored sign-in is no longer that token, so a slow answer for the
/// previous account can never label a newer sign-in. The file keeps its modification time, which is the
/// sign-in time ([`drive_signed_in_ms`]).
pub fn save_drive_email_for(refresh_token: &str, email: &str) -> Res<bool> {
    save_drive_email_in(&home()?, refresh_token, email)
}

fn save_drive_email_in(home: &Path, refresh_token: &str, email: &str) -> Res<bool> {
    let path = drive_token_path(home);
    let raw = match fs::read(&path) {
        Ok(r) => Zeroizing::new(r),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(false),
        Err(e) => return Err(e.into()),
    };
    let mut doc: Value = serde_json::from_slice(&raw).map_err(|_| Fail::new("damaged sign-in"))?;
    if parse_drive_token(&raw).is_none_or(|t| *t != refresh_token) {
        return Ok(false);
    }
    let signed_in_at = fs::metadata(&path)?.modified()?;
    doc["email"] = json!(email);
    let tmp = home.join(".drive-token.json.tmp");
    let _ = fs::remove_file(&tmp);
    let body = Zeroizing::new(doc.to_string());
    let written = create_private(&tmp).and_then(|mut f| {
        f.write_all(body.as_bytes())?;
        f.set_modified(signed_in_at)?;
        f.sync_all()
    });
    if let Err(e) = written.and_then(|()| fs::rename(&tmp, &path)) {
        let _ = fs::remove_file(&tmp);
        return Err(e.into());
    }
    Ok(true)
}

/// When this device signed in to Google, as milliseconds since the epoch: the token file is only written at
/// sign-in, so its modification time is the sign-in time. `None` when there is no sign-in.
pub fn drive_signed_in_ms() -> Option<u64> {
    let modified = fs::metadata(drive_token_path(&home().ok()?))
        .ok()?
        .modified()
        .ok()?;
    let since = modified.duration_since(std::time::UNIX_EPOCH).ok()?;
    u64::try_from(since.as_millis()).ok()
}

/// The stored Google refresh token, or `None` when this device is not signed in to Google.
#[allow(dead_code)]
pub fn load_drive_token() -> Res<Option<Zeroizing<String>>> {
    load_drive_token_in(&home()?)
}

#[allow(dead_code)]
fn load_drive_token_in(home: &Path) -> Res<Option<Zeroizing<String>>> {
    let path = drive_token_path(home);
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        match fs::metadata(&path) {
            Ok(m) if m.permissions().mode() & 0o077 != 0 => {
                return Err(Fail::new(
                    "drive-token.json is readable by other users; run `chmod 600` on it or sign in again",
                ));
            }
            Ok(_) => {}
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(None),
            Err(e) => return Err(e.into()),
        }
    }
    let raw = match fs::read(&path) {
        Ok(r) => Zeroizing::new(r),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(None),
        Err(e) => return Err(e.into()),
    };
    parse_drive_token(&raw).map(Some).ok_or_else(|| {
        Fail::new("drive-token.json is damaged; sign in again with `figlock drive login`")
    })
}

fn parse_drive_token(raw: &[u8]) -> Option<Zeroizing<String>> {
    let v: Value = serde_json::from_slice(raw).ok()?;
    let token = v
        .get("refresh_token")
        .and_then(Value::as_str)
        .filter(|t| !t.is_empty())?;
    Some(Zeroizing::new(token.to_owned()))
}

/// The Google account's email as recorded at sign-in, or `None` when not signed in, signed in before the email
/// was kept, or Google did not say. Never makes a network call.
pub fn drive_signed_in_as() -> Option<String> {
    drive_signed_in_as_in(&home().ok()?)
}

fn drive_signed_in_as_in(home: &Path) -> Option<String> {
    let raw = Zeroizing::new(fs::read(drive_token_path(home)).ok()?);
    parse_drive_token(&raw)?;
    let v: Value = serde_json::from_slice(&raw).ok()?;
    v.get("email")?
        .as_str()
        .filter(|e| !e.is_empty())
        .map(str::to_owned)
}

/// What sign-out finds on disk. Unlike [`load_drive_token`] it reads a token file with loose permissions too:
/// that file may have leaked, which is the best reason to revoke it.
pub enum StoredDriveToken {
    Missing,
    Damaged,
    Token(Zeroizing<String>),
}

pub fn read_drive_token_for_logout() -> Res<StoredDriveToken> {
    match fs::read(drive_token_path(&home()?)) {
        Ok(raw) => Ok(match parse_drive_token(&Zeroizing::new(raw)) {
            Some(t) => StoredDriveToken::Token(t),
            None => StoredDriveToken::Damaged,
        }),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(StoredDriveToken::Missing),
        Err(e) => Err(e.into()),
    }
}

/// Delete the stored Google refresh token. Missing is fine.
pub fn forget_drive_token() -> Res<()> {
    let home = home()?;
    forget_drive_index(&home);
    match fs::remove_file(drive_token_path(&home)) {
        Ok(()) => Ok(()),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
        Err(e) => Err(e.into()),
    }
}

/// This device's id, read from `device.json` without touching any key.
pub fn device_id() -> Option<[u8; 16]> {
    let raw = fs::read(device_path(&home().ok()?)).ok()?;
    let id = serde_json::from_slice::<Value>(&raw)
        .ok()?
        .get("device_id")?
        .as_str()
        .map(str::to_owned)?;
    hex::decode(id).ok()?.try_into().ok()
}

fn earlier_device_path(home: &Path) -> PathBuf {
    home.join("earlier-device.json")
}

/// Keep this device's own id (never a key) for `vault` before the vault is removed from the device, so that adding
/// the vault again says which entry of the device list it replaces (ADR-0044). Best effort: without it the
/// device list shows the old entry too, which is only untidy.
pub fn remember_earlier_device(vault: &str) {
    if let (Ok(home), Some(id)) = (home(), device_id()) {
        let _ = remember_earlier_device_in(&home, vault, &id);
    }
}

pub(crate) fn remember_earlier_device_in(home: &Path, vault: &str, id: &[u8; 16]) -> Res<()> {
    private_dir(home)?;
    let mut all = fs::read(earlier_device_path(home))
        .ok()
        .and_then(|raw| serde_json::from_slice::<Value>(&raw).ok())
        .and_then(|v| v.as_object().cloned())
        .unwrap_or_default();
    all.insert(vault.to_owned(), json!(hex::encode(id)));
    let path = earlier_device_path(home);
    let tmp = path.with_extension("tmp");
    fs::write(&tmp, Value::Object(all).to_string())?;
    fs::rename(&tmp, &path)?;
    Ok(())
}

pub(crate) fn earlier_device_in(home: &Path, vault: &str) -> Option<[u8; 16]> {
    let raw = fs::read(earlier_device_path(home)).ok()?;
    let v = serde_json::from_slice::<Value>(&raw).ok()?;
    hex::decode(v.get(vault)?.as_str()?).ok()?.try_into().ok()
}

/// New keys for this device joining the vault in `vault_json`. When this device had the vault before and it was
/// removed, the keys carry the id it had, so the record written for it replaces the old entry (ADR-0044).
pub fn new_device_keys_for(vault_json: &[u8]) -> Res<DeviceKeys> {
    let mut keys = DeviceKeys::generate()?;
    if let (Ok(home), Ok(vault)) = (home(), crate::session::vault_id_of(vault_json)) {
        keys.replaces = earlier_device_in(&home, &vault).filter(|old| *old != keys.device_id);
    }
    Ok(keys)
}

/// Undo [`save`] after a later step of `init` failed.
pub fn forget() {
    if let Ok(home) = home() {
        forget_in(&home, keystore::system().as_deref());
    }
}

fn forget_in(home: &Path, store: Option<&dyn SecretStore>) {
    let _ = remove_device_in(home, store);
}

/// Like [`forget`], but says so when a key or file could not be removed. A key that will not delete leaves
/// `device.json` in place, so running it again can finish the job.
pub fn remove_device() -> Res<()> {
    remove_device_in(&home()?, keystore::system().as_deref())
}

fn remove_device_in(home: &Path, store: Option<&dyn SecretStore>) -> Res<()> {
    if let (Some(store), Ok(raw)) = (store, fs::read(device_path(home)))
        && let Some(id) = serde_json::from_slice::<Value>(&raw)
            .ok()
            .and_then(|v| v.get("device_id")?.as_str().map(str::to_owned))
    {
        store.delete(&id)?;
    }
    for path in [config_path(home), device_path(home)] {
        match fs::remove_file(&path) {
            Ok(()) => {}
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {}
            Err(e) => return Err(e.into()),
        }
    }
    Ok(())
}

fn not_set_up() -> Fail {
    Fail::new("no vault is set up on this device; run `figlock init --store <folder>`")
}

pub fn load() -> Res<Config> {
    load_in(&home()?)
}

fn load_in(home: &Path) -> Res<Config> {
    let raw = fs::read(config_path(home)).map_err(|_| not_set_up())?;
    let v: Value = serde_json::from_slice(&raw).map_err(|_| Fail::new("config.json is damaged"))?;
    let get = |k: &str| {
        v.get(k)
            .and_then(Value::as_str)
            .map(str::to_owned)
            .ok_or_else(|| Fail::new("config.json is damaged"))
    };
    let unknown = || Fail::new("config.json names a storage kind this version does not know");
    // `remotes` is the list; a config from before FIG-196 has one optional `remote` string instead.
    let mut remotes = Vec::new();
    match (v.get("remotes"), v.get("remote")) {
        (Some(Value::Array(list)), _) => {
            for item in list {
                let r = Remote::from_json(item).ok_or_else(unknown)?;
                if !remotes.contains(&r) {
                    remotes.push(r);
                }
            }
        }
        (Some(_), _) => return Err(unknown()),
        (None, Some(one)) => remotes.push(Remote::from_json(one).ok_or_else(unknown)?),
        (None, None) => {}
    }
    let (local, legacy) = match v.get("store_kind").and_then(Value::as_str) {
        None => (get("store")?.into(), false),
        // A Drive-only device from before ADR-0026: it gets a local folder, filled from Drive on first use.
        Some("drive") => (home.join("vault"), true),
        Some(_) => return Err(unknown()),
    };
    let cfg = Config {
        place: Place {
            local,
            remotes: if legacy { vec![Remote::Drive] } else { remotes },
        },
        device_name: get("device_name")?,
        autolock_secs: v.get("autolock_secs").and_then(Value::as_u64),
    };
    if legacy {
        // Written before anything is downloaded, so a crash leaves a config whose empty local folder the
        // next open fills from Drive.
        fs::write(config_path(home), config_body(&cfg)?)?;
    }
    Ok(cfg)
}

/// Add a remote to this device (a remote it already has stays as it is), keeping everything else in
/// `config.json`. Refuses a folder that is, holds or is inside the local vault folder.
pub fn add_remote(remote: Remote) -> Res<Config> {
    add_remote_in(&home()?, remote)
}

fn add_remote_in(home: &Path, remote: Remote) -> Res<Config> {
    let mut cfg = load_in(home)?;
    if let Remote::Folder(p) = &remote {
        crate::store::check_remote_folder(&cfg.place.local, p)?;
    }
    if !cfg.place.remotes.contains(&remote) {
        cfg.place.remotes.push(remote);
    }
    fs::write(config_path(home), config_body(&cfg)?)?;
    Ok(cfg)
}

/// Stop syncing to one remote, leaving the others.
pub fn remove_remote(remote: &Remote) -> Res<Config> {
    remove_remote_in(&home()?, remote)
}

fn remove_remote_in(home: &Path, remote: &Remote) -> Res<Config> {
    let mut cfg = load_in(home)?;
    cfg.place.remotes.retain(|r| r != remote);
    fs::write(config_path(home), config_body(&cfg)?)?;
    Ok(cfg)
}

/// Stop syncing anywhere.
pub fn clear_remotes() -> Res<Config> {
    let home = home()?;
    let mut cfg = load_in(&home)?;
    cfg.place.remotes.clear();
    fs::write(config_path(&home), config_body(&cfg)?)?;
    Ok(cfg)
}

fn key_gen_path(home: &Path) -> PathBuf {
    home.join("secret-key-gen.json")
}

/// The `sk_gen` of the Secret Key this device keeps for `vault` (`crypto.md` 9.4). Not secret. A device that
/// kept its key before the counter existed has generation 1, which is what every vault was until a client wrote
/// the member.
pub fn kept_sk_gen(vault: &str) -> u32 {
    home().map_or(1, |h| kept_sk_gen_in(&h, vault))
}

pub(crate) fn kept_sk_gen_in(home: &Path, vault: &str) -> u32 {
    fs::read(key_gen_path(home))
        .ok()
        .and_then(|raw| serde_json::from_slice::<Value>(&raw).ok())
        .and_then(|v| v.get(vault).and_then(Value::as_u64))
        .and_then(|n| u32::try_from(n).ok())
        .filter(|n| *n >= 1)
        .unwrap_or(1)
}

/// Record the generation of the Secret Key now kept for `vault`; `None` forgets it with the key.
pub fn set_kept_sk_gen(vault: &str, sk_gen: Option<u32>) -> Res<()> {
    set_kept_sk_gen_in(&home()?, vault, sk_gen)
}

pub(crate) fn set_kept_sk_gen_in(home: &Path, vault: &str, sk_gen: Option<u32>) -> Res<()> {
    private_dir(home)?;
    let mut all = fs::read(key_gen_path(home))
        .ok()
        .and_then(|raw| serde_json::from_slice::<Value>(&raw).ok())
        .and_then(|v| v.as_object().cloned())
        .unwrap_or_default();
    match sk_gen {
        Some(n) => {
            all.insert(vault.to_owned(), json!(n));
        }
        None => {
            all.remove(vault);
        }
    }
    let path = key_gen_path(home);
    let tmp = path.with_extension("tmp");
    fs::write(&tmp, Value::Object(all).to_string())?;
    fs::rename(&tmp, &path)?;
    Ok(())
}

fn key_opt_out_path(home: &Path) -> PathBuf {
    home.join("secret-key-opt-out.json")
}

/// Whether the person stopped keeping the Secret Key on this device for `vault` (FIG-142). Not secret. While
/// it is set nothing keeps the key again, not even a full unlock with the key typed.
pub fn key_opted_out(vault: &str) -> bool {
    home().is_ok_and(|h| key_opted_out_in(&h, vault))
}

pub(crate) fn key_opted_out_in(home: &Path, vault: &str) -> bool {
    fs::read(key_opt_out_path(home))
        .ok()
        .and_then(|raw| serde_json::from_slice::<Value>(&raw).ok())
        .and_then(|v| v.get(vault).and_then(Value::as_bool))
        .unwrap_or(false)
}

pub(crate) fn set_key_opted_out_in(home: &Path, vault: &str, opted_out: bool) -> Res<()> {
    private_dir(home)?;
    let mut all = fs::read(key_opt_out_path(home))
        .ok()
        .and_then(|raw| serde_json::from_slice::<Value>(&raw).ok())
        .and_then(|v| v.as_object().cloned())
        .unwrap_or_default();
    if opted_out {
        all.insert(vault.to_owned(), json!(true));
    } else {
        all.remove(vault);
    }
    let path = key_opt_out_path(home);
    let tmp = path.with_extension("tmp");
    fs::write(&tmp, Value::Object(all).to_string())?;
    fs::rename(&tmp, &path)?;
    Ok(())
}

/// Keep how long the desktop waits without activity before it locks, in `config.json`. `None` goes back to
/// the default.
pub fn set_autolock(secs: Option<u64>) -> Res<Config> {
    set_autolock_in(&home()?, secs)
}

fn set_autolock_in(home: &Path, secs: Option<u64>) -> Res<Config> {
    let mut cfg = load_in(home)?;
    cfg.autolock_secs = secs;
    fs::write(config_path(home), config_body(&cfg)?)?;
    Ok(cfg)
}

/// Point this device at a different local folder, keeping everything else in `config.json` (the vault folder
/// was moved, or restored into a new place).
pub fn set_local(local: PathBuf) -> Res<Config> {
    set_local_in(&home()?, local)
}

fn set_local_in(home: &Path, local: PathBuf) -> Res<Config> {
    let mut cfg = load_in(home)?;
    cfg.place.local = local;
    fs::write(config_path(home), config_body(&cfg)?)?;
    Ok(cfg)
}

pub fn load_device() -> Res<DeviceKeys> {
    load_device_in(&home()?, keystore::system().as_deref())
}

fn load_device_in(home: &Path, store: Option<&dyn SecretStore>) -> Res<DeviceKeys> {
    let path = device_path(home);
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let mode = fs::metadata(&path)
            .map_err(|_| not_set_up())?
            .permissions()
            .mode();
        if mode & 0o077 != 0 {
            return Err(Fail::new(
                "device.json is readable by other users; run `chmod 600` on it before continuing",
            ));
        }
    }
    let raw = Zeroizing::new(fs::read(&path).map_err(|_| not_set_up())?);
    let damaged = || Fail::new("device.json is damaged");
    let v: Value = serde_json::from_slice(&raw).map_err(|_| damaged())?;
    let field = |k: &str| -> Res<Zeroizing<Vec<u8>>> {
        let s = v.get(k).and_then(Value::as_str).ok_or_else(damaged)?;
        Ok(Zeroizing::new(hex::decode(s).map_err(|_| damaged())?))
    };
    let device_id: [u8; 16] = field("device_id")?
        .as_slice()
        .try_into()
        .map_err(|_| damaged())?;

    if v.get("keystore") == Some(&Value::Bool(true)) {
        let store = store.ok_or_else(|| {
            Fail::new(
                "this device keeps its keys in the platform keystore, which is not in use here; unset FIGLOCK_DEVICE_KEYS",
            )
        })?;
        let blob = store.get(&hex::encode(device_id))?.ok_or_else(|| {
            Fail::of(
                FailKind::DeviceKeysLost,
                "the device keys are missing from the keychain; add this device again with the pairing flow",
            )
        })?;
        return keys_from_blob(device_id, &blob).ok_or_else(|| {
            Fail::of(
                FailKind::DeviceKeysLost,
                "the device keys in the keychain are damaged; add this device again",
            )
        });
    }

    let keys = DeviceKeys {
        device_id,
        sign_seed: Key::from_slice(&field("sign_seed")?).map_err(|_| damaged())?,
        agree_priv: Key::from_slice(&field("agree_priv")?).map_err(|_| damaged())?,
        replaces: None,
    };
    if let Some(store) = store {
        // A device set up before the keystore existed. A failed move leaves the file as it was, and the
        // keys still work from it.
        let _ = move_to_keystore(home, store, &keys);
    }
    Ok(keys)
}

fn keys_from_blob(device_id: [u8; 16], blob: &[u8]) -> Option<DeviceKeys> {
    if blob.len() != 64 {
        return None;
    }
    Some(DeviceKeys {
        device_id,
        sign_seed: Key::from_slice(&blob[..32]).ok()?,
        agree_priv: Key::from_slice(&blob[32..]).ok()?,
        replaces: None,
    })
}

/// Put the keys in the keystore, check they read back the same, then replace `device.json` with a copy that
/// names the device only. The file is replaced by rename, so a crash leaves either the old or the new one.
fn move_to_keystore(home: &Path, store: &dyn SecretStore, keys: &DeviceKeys) -> Res<()> {
    let account = hex::encode(keys.device_id);
    store.put(&account, &secret_blob(keys))?;
    let stored = store.get(&account)?;
    if stored.as_deref().map(Vec::as_slice) != Some(secret_blob(keys).as_slice()) {
        let _ = store.delete(&account);
        return Err(Fail::new("the keystore did not keep the device keys"));
    }
    let tmp = home.join(".device.json.tmp");
    let _ = fs::remove_file(&tmp);
    let body = json!({ "device_id": account, "keystore": true }).to_string();
    let written = create_private(&tmp).and_then(|mut f| {
        f.write_all(body.as_bytes())?;
        f.sync_all()
    });
    if let Err(e) = written.and_then(|()| fs::rename(&tmp, device_path(home))) {
        let _ = fs::remove_file(&tmp);
        return Err(e.into());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_new_sign_in_drops_the_remembered_drive_listing() {
        let d = tempfile::tempdir().unwrap();
        save_drive_token_in(d.path(), "refresh-a", None).unwrap();
        fs::write(drive_index_path(d.path()), "{}").unwrap();
        save_drive_token_in(d.path(), "refresh-b", None).unwrap();
        assert!(!drive_index_path(d.path()).exists());
    }

    #[test]
    fn drive_token_round_trips_and_is_owner_only() {
        let d = tempfile::tempdir().unwrap();
        assert!(load_drive_token_in(d.path()).unwrap().is_none());
        save_drive_token_in(d.path(), "refresh-a", None).unwrap();
        save_drive_token_in(d.path(), "refresh-b", None).unwrap();
        assert_eq!(
            &**load_drive_token_in(d.path()).unwrap().unwrap(),
            "refresh-b"
        );
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let mode = fs::metadata(drive_token_path(d.path()))
                .unwrap()
                .permissions()
                .mode();
            assert_eq!(mode & 0o777, 0o600);
            // A token anyone else can read is refused, not silently used.
            fs::set_permissions(
                drive_token_path(d.path()),
                fs::Permissions::from_mode(0o644),
            )
            .unwrap();
            assert!(load_drive_token_in(d.path()).is_err());
        }
        let names: Vec<_> = fs::read_dir(d.path())
            .unwrap()
            .map(|e| e.unwrap().file_name())
            .collect();
        assert_eq!(names, ["drive-token.json"], "no temporary file left behind");
    }

    #[test]
    fn the_account_email_lives_beside_the_token_and_goes_with_it() {
        let d = tempfile::tempdir().unwrap();
        assert_eq!(drive_signed_in_as_in(d.path()), None);
        save_drive_token_in(d.path(), "refresh-a", Some("me@example.com")).unwrap();
        assert_eq!(
            drive_signed_in_as_in(d.path()).as_deref(),
            Some("me@example.com")
        );
        assert_eq!(
            &**load_drive_token_in(d.path()).unwrap().unwrap(),
            "refresh-a"
        );
        // Signing in again as someone else must not keep the old address.
        save_drive_token_in(d.path(), "refresh-b", None).unwrap();
        assert_eq!(drive_signed_in_as_in(d.path()), None);
        save_drive_token_in(d.path(), "refresh-c", Some("me@example.com")).unwrap();
        fs::remove_file(drive_token_path(d.path())).unwrap();
        assert_eq!(drive_signed_in_as_in(d.path()), None);
    }

    #[test]
    fn a_late_email_is_kept_for_the_same_sign_in_only_and_keeps_the_sign_in_time() {
        let d = tempfile::tempdir().unwrap();
        // Nothing stored: nothing to label.
        assert!(!save_drive_email_in(d.path(), "refresh-a", "me@example.com").unwrap());

        save_drive_token_in(d.path(), "refresh-a", None).unwrap();
        let earlier = std::time::SystemTime::now() - std::time::Duration::from_secs(5 * 86_400);
        fs::OpenOptions::new()
            .write(true)
            .open(drive_token_path(d.path()))
            .unwrap()
            .set_modified(earlier)
            .unwrap();

        // An answer for a token that is no longer the stored one is dropped.
        assert!(!save_drive_email_in(d.path(), "refresh-old", "other@example.com").unwrap());
        assert_eq!(drive_signed_in_as_in(d.path()), None);

        assert!(save_drive_email_in(d.path(), "refresh-a", "me@example.com").unwrap());
        assert_eq!(
            drive_signed_in_as_in(d.path()).as_deref(),
            Some("me@example.com")
        );
        assert_eq!(
            &**load_drive_token_in(d.path()).unwrap().unwrap(),
            "refresh-a"
        );
        let after = fs::metadata(drive_token_path(d.path()))
            .unwrap()
            .modified()
            .unwrap();
        assert_eq!(after, earlier, "the sign-in time must not move");
        let names: Vec<_> = fs::read_dir(d.path())
            .unwrap()
            .map(|e| e.unwrap().file_name())
            .collect();
        assert_eq!(names, ["drive-token.json"], "no temporary file left behind");
    }

    #[test]
    fn a_damaged_drive_token_asks_for_a_new_sign_in() {
        let d = tempfile::tempdir().unwrap();
        save_drive_token_in(d.path(), "x", None).unwrap();
        fs::write(drive_token_path(d.path()), b"{}").unwrap();
        assert!(
            load_drive_token_in(d.path())
                .unwrap_err()
                .0
                .contains("sign in again")
        );
    }

    use std::cell::{Cell, RefCell};
    use std::collections::HashMap;

    /// An in-memory keystore, so no test touches the real keychain.
    #[derive(Default)]
    struct Fake {
        items: RefCell<HashMap<String, Vec<u8>>>,
        fail_put: Cell<bool>,
        fail_delete: Cell<bool>,
    }

    impl SecretStore for Fake {
        fn put(&self, account: &str, secret: &[u8]) -> Res<()> {
            if self.fail_put.get() {
                return Err(Fail::new("keystore refused"));
            }
            self.items
                .borrow_mut()
                .insert(account.into(), secret.to_vec());
            Ok(())
        }
        fn get(&self, account: &str) -> Res<Option<Zeroizing<Vec<u8>>>> {
            Ok(self
                .items
                .borrow()
                .get(account)
                .map(|v| Zeroizing::new(v.clone())))
        }
        fn delete(&self, account: &str) -> Res<()> {
            if self.fail_delete.get() {
                return Err(Fail::new("keystore is locked"));
            }
            self.items.borrow_mut().remove(account);
            Ok(())
        }
    }

    fn cfg() -> Config {
        Config {
            place: Place {
                local: "/vault".into(),
                remotes: vec![Remote::Drive],
            },
            device_name: "Laptop".into(),
            autolock_secs: None,
        }
    }

    fn same(a: &DeviceKeys, b: &DeviceKeys) -> bool {
        a.device_id == b.device_id
            && a.sign_seed.expose() == b.sign_seed.expose()
            && a.agree_priv.expose() == b.agree_priv.expose()
    }

    fn file_text(home: &Path) -> String {
        String::from_utf8(fs::read(device_path(home)).unwrap()).unwrap()
    }

    #[test]
    fn with_a_keystore_device_json_holds_no_secret() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, Some(&store)).unwrap();

        let text = file_text(d.path());
        assert!(!text.contains(&hex::encode(keys.sign_seed.expose())));
        assert!(!text.contains(&hex::encode(keys.agree_priv.expose())));
        assert!(!text.contains("sign_seed") && !text.contains("agree_priv"));
        assert!(same(
            &load_device_in(d.path(), Some(&store)).unwrap(),
            &keys
        ));
    }

    #[test]
    fn without_a_keystore_the_keys_stay_in_the_owner_only_file() {
        let d = tempfile::tempdir().unwrap();
        let keys = DeviceKeys::generate().unwrap();
        save_in(d.path(), &cfg(), &keys, None).unwrap();
        assert!(same(&load_device_in(d.path(), None).unwrap(), &keys));
        assert!(file_text(d.path()).contains("sign_seed"));
    }

    #[test]
    fn an_existing_device_moves_to_the_keystore_on_first_read() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, None).unwrap();

        assert!(same(
            &load_device_in(d.path(), Some(&store)).unwrap(),
            &keys
        ));
        let text = file_text(d.path());
        assert!(!text.contains(&hex::encode(keys.sign_seed.expose())));
        assert!(!text.contains(&hex::encode(keys.agree_priv.expose())));
        assert_eq!(store.items.borrow().len(), 1);
        // The second read comes from the keystore alone.
        assert!(same(
            &load_device_in(d.path(), Some(&store)).unwrap(),
            &keys
        ));
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let mode = fs::metadata(device_path(d.path()))
                .unwrap()
                .permissions()
                .mode();
            assert_eq!(mode & 0o777, 0o600);
        }
        let names: Vec<_> = fs::read_dir(d.path())
            .unwrap()
            .map(|e| e.unwrap().file_name().into_string().unwrap())
            .collect();
        assert!(!names.iter().any(|n| n.contains("tmp")), "{names:?}");
    }

    #[test]
    fn a_keystore_that_refuses_leaves_the_file_and_the_keys_working() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, None).unwrap();
        store.fail_put.set(true);

        assert!(same(
            &load_device_in(d.path(), Some(&store)).unwrap(),
            &keys
        ));
        assert!(file_text(d.path()).contains("sign_seed"));
        assert!(store.items.borrow().is_empty());
    }

    #[test]
    fn a_removed_key_is_reported_not_replaced() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, Some(&store)).unwrap();
        store.items.borrow_mut().clear();

        let err = load_device_in(d.path(), Some(&store)).err().unwrap();
        assert!(err.0.contains("missing from the keychain"), "{}", err.0);
    }

    #[test]
    fn damaged_or_mismatched_keystore_contents_are_refused() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, Some(&store)).unwrap();
        let account = hex::encode(keys.device_id);

        for bad in [vec![], vec![7u8; 63], vec![7u8; 65]] {
            store.items.borrow_mut().insert(account.clone(), bad);
            let err = load_device_in(d.path(), Some(&store)).err().unwrap();
            assert!(err.0.contains("damaged"), "{}", err.0);
        }
        // Another device's secret under this device's name opens nothing it should not: the id comes from
        // device.json, and the keys are whatever the keystore holds, so the unlock check fails later.
        let other = DeviceKeys::generate().unwrap();
        store
            .items
            .borrow_mut()
            .insert(account, secret_blob(&other).to_vec());
        let loaded = load_device_in(d.path(), Some(&store)).unwrap();
        assert_eq!(loaded.device_id, keys.device_id);
        assert!(!same(&loaded, &keys));
    }

    #[test]
    fn a_keystore_device_cannot_be_read_without_the_keystore() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, Some(&store)).unwrap();
        let err = load_device_in(d.path(), None).err().unwrap();
        assert!(err.0.contains("platform keystore"), "{}", err.0);
    }

    #[test]
    fn a_refusing_keystore_leaves_no_half_set_up_device() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        store.fail_put.set(true);
        assert!(save_in(d.path(), &cfg(), &keys, Some(&store)).is_err());
        assert!(!device_path(d.path()).exists() && !config_path(d.path()).exists());
    }

    #[test]
    fn forgetting_a_device_removes_its_keys_from_the_keystore() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, Some(&store)).unwrap();
        forget_in(d.path(), Some(&store));
        assert!(store.items.borrow().is_empty());
        assert!(!device_path(d.path()).exists() && !config_path(d.path()).exists());
    }

    #[test]
    fn removing_a_device_reports_a_keystore_that_will_not_delete_and_keeps_device_json() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, Some(&store)).unwrap();
        store.fail_delete.set(true);
        assert!(remove_device_in(d.path(), Some(&store)).is_err());
        assert!(device_path(d.path()).exists());
        store.fail_delete.set(false);
        remove_device_in(d.path(), Some(&store)).unwrap();
        assert!(!device_path(d.path()).exists() && !config_path(d.path()).exists());
        remove_device_in(d.path(), Some(&store)).unwrap();
    }

    #[test]
    fn a_second_save_does_not_replace_the_device() {
        let d = tempfile::tempdir().unwrap();
        let (store, keys) = (Fake::default(), DeviceKeys::generate().unwrap());
        save_in(d.path(), &cfg(), &keys, Some(&store)).unwrap();
        let again = DeviceKeys::generate().unwrap();
        assert!(save_in(d.path(), &cfg(), &again, Some(&store)).is_err());
        assert!(same(
            &load_device_in(d.path(), Some(&store)).unwrap(),
            &keys
        ));
        assert_eq!(store.items.borrow().len(), 1);
    }

    #[test]
    fn a_folder_with_and_without_drive_round_trips() {
        let d = tempfile::tempdir().unwrap();
        let keys = DeviceKeys::generate().unwrap();
        let mut c = cfg();
        c.place = Place {
            local: d.path().join("v"),
            remotes: Vec::new(),
        };
        save_in(d.path(), &c, &keys, None).unwrap();
        let back = load_in(d.path()).unwrap();
        assert_eq!(back.place, c.place);
        assert!(
            !fs::read_to_string(config_path(d.path()))
                .unwrap()
                .contains("remote")
        );

        c.place.remotes = vec![Remote::Drive];
        fs::write(config_path(d.path()), config_body(&c).unwrap()).unwrap();
        assert_eq!(load_in(d.path()).unwrap().place, c.place);
    }

    #[test]
    fn the_auto_lock_time_round_trips_and_survives_other_changes() {
        let d = tempfile::tempdir().unwrap();
        let keys = DeviceKeys::generate().unwrap();
        let mut c = cfg();
        c.place.local = d.path().join("v");
        save_in(d.path(), &c, &keys, None).unwrap();
        assert_eq!(load_in(d.path()).unwrap().autolock_secs, None);
        assert!(
            !fs::read_to_string(config_path(d.path()))
                .unwrap()
                .contains("autolock")
        );

        assert_eq!(
            set_autolock_in(d.path(), Some(900)).unwrap().autolock_secs,
            Some(900)
        );
        assert_eq!(load_in(d.path()).unwrap().autolock_secs, Some(900));
        // Another change to `config.json` keeps it.
        remove_remote_in(d.path(), &Remote::Drive).unwrap();
        set_local_in(d.path(), d.path().join("moved")).unwrap();
        assert_eq!(load_in(d.path()).unwrap().autolock_secs, Some(900));

        set_autolock_in(d.path(), None).unwrap();
        assert_eq!(load_in(d.path()).unwrap().autolock_secs, None);
    }

    #[test]
    fn a_drive_only_device_gets_a_local_folder_and_is_rewritten_once() {
        let d = tempfile::tempdir().unwrap();
        fs::write(
            config_path(d.path()),
            r#"{"store_kind":"drive","device_name":"Old"}"#,
        )
        .unwrap();
        let c = load_in(d.path()).unwrap();
        assert_eq!(c.place.local, d.path().join("vault"));
        assert_eq!(c.place.remotes, [Remote::Drive]);
        assert_eq!(c.device_name, "Old");
        let text = fs::read_to_string(config_path(d.path())).unwrap();
        assert!(!text.contains("store_kind"), "rewritten in the new shape");
        assert_eq!(
            load_in(d.path()).unwrap().place,
            c.place,
            "and stable after"
        );
    }

    #[test]
    fn an_unknown_remote_is_refused() {
        let d = tempfile::tempdir().unwrap();
        fs::write(
            config_path(d.path()),
            r#"{"store":"/v","remote":"s3","device_name":"x"}"#,
        )
        .unwrap();
        assert!(load_in(d.path()).is_err());
    }

    #[test]
    fn the_remote_can_be_turned_on_and_off() {
        let d = tempfile::tempdir().unwrap();
        let keys = DeviceKeys::generate().unwrap();
        let mut c = cfg();
        c.place.remotes.clear();
        save_in(d.path(), &c, &keys, None).unwrap();
        let on = add_remote_in(d.path(), Remote::Drive).unwrap();
        assert_eq!(on.place.remotes, [Remote::Drive]);
        assert_eq!(load_in(d.path()).unwrap().place.remotes, [Remote::Drive]);
        let off = remove_remote_in(d.path(), &Remote::Drive).unwrap();
        assert_eq!(off.place, c.place);
        assert_eq!(load_in(d.path()).unwrap().device_name, "Laptop");
    }

    #[test]
    fn a_config_from_before_the_list_reads_unchanged_and_is_written_in_the_new_shape() {
        let d = tempfile::tempdir().unwrap();
        let old = r#"{"store":"/v","remote":"drive","device_name":"Old"}"#;
        fs::write(config_path(d.path()), old).unwrap();
        let c = load_in(d.path()).unwrap();
        assert_eq!(c.place.remotes, [Remote::Drive]);
        assert_eq!(
            fs::read_to_string(config_path(d.path())).unwrap(),
            old,
            "reading rewrites nothing"
        );

        // The next change writes the list; the old `remote` key is gone.
        let c = add_remote_in(d.path(), Remote::Folder(d.path().join("icloud"))).unwrap();
        let text = fs::read_to_string(config_path(d.path())).unwrap();
        assert!(text.contains("\"remotes\""), "{text}");
        assert!(!text.contains("\"remote\""), "{text}");
        assert_eq!(load_in(d.path()).unwrap().place, c.place);
        assert_eq!(c.place.remotes.len(), 2);
    }

    #[test]
    fn several_remotes_round_trip_in_order_without_duplicates() {
        let d = tempfile::tempdir().unwrap();
        let keys = DeviceKeys::generate().unwrap();
        let mut c = cfg();
        c.place = Place {
            local: d.path().join("v"),
            remotes: Vec::new(),
        };
        save_in(d.path(), &c, &keys, None).unwrap();
        let folder = Remote::Folder(d.path().join("icloud"));
        add_remote_in(d.path(), folder.clone()).unwrap();
        add_remote_in(d.path(), Remote::Drive).unwrap();
        add_remote_in(d.path(), folder.clone()).unwrap();
        assert_eq!(
            load_in(d.path()).unwrap().place.remotes,
            [folder.clone(), Remote::Drive]
        );
        // Turning one off leaves the other.
        remove_remote_in(d.path(), &Remote::Drive).unwrap();
        assert_eq!(load_in(d.path()).unwrap().place.remotes, [folder]);
    }

    #[test]
    fn a_folder_remote_that_is_the_local_folder_is_refused() {
        let d = tempfile::tempdir().unwrap();
        let keys = DeviceKeys::generate().unwrap();
        let mut c = cfg();
        let local = d.path().join("v");
        fs::create_dir_all(&local).unwrap();
        c.place = Place {
            local: local.clone(),
            remotes: Vec::new(),
        };
        save_in(d.path(), &c, &keys, None).unwrap();
        // The same directory, spelled differently, and one inside the other.
        for bad in [
            local.clone(),
            local.join("."),
            local.join("sub"),
            d.path().to_path_buf(),
        ] {
            assert!(
                add_remote_in(d.path(), Remote::Folder(bad.clone())).is_err(),
                "{bad:?}"
            );
        }
        assert!(load_in(d.path()).unwrap().place.remotes.is_empty());
        assert!(add_remote_in(d.path(), Remote::Folder(d.path().join("other"))).is_ok());
    }

    #[test]
    fn an_unknown_entry_in_the_list_is_refused() {
        let d = tempfile::tempdir().unwrap();
        fs::write(
            config_path(d.path()),
            r#"{"store":"/v","remotes":["drive",{"s3":"b"}],"device_name":"x"}"#,
        )
        .unwrap();
        assert!(load_in(d.path()).is_err());
    }
}

#[cfg(test)]
mod earlier_device_tests {
    use super::*;

    #[test]
    fn the_earlier_id_is_kept_per_vault() {
        let dir = tempfile::tempdir().unwrap();
        remember_earlier_device_in(dir.path(), "aa", &[1; 16]).unwrap();
        remember_earlier_device_in(dir.path(), "bb", &[2; 16]).unwrap();
        assert_eq!(earlier_device_in(dir.path(), "aa"), Some([1; 16]));
        assert_eq!(earlier_device_in(dir.path(), "bb"), Some([2; 16]));
        assert_eq!(earlier_device_in(dir.path(), "cc"), None);
    }
}
