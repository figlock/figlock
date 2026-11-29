//! Opening the vault's storage from this device's config: the local folder, and the remote it syncs to.

use figlock_store::{BlobStore, GoogleDrive, GoogleOAuth, LocalFolder, StoreError};

use crate::config::{self, Place, Remote};
use crate::drive::no_client;
use crate::error::{Fail, Res};

/// The local vault folder. Every read and write of the vault goes through it (ADR-0026).
pub fn open(place: &Place) -> Res<Box<dyn BlobStore>> {
    open_local(&place.local)
}

pub fn open_local(path: &std::path::Path) -> Res<Box<dyn BlobStore>> {
    if !path.is_dir() {
        return Err(Fail::new(format!(
            "the vault folder is missing or not available: {}\n\
             Nothing was created and nothing was deleted. If it was moved, point FigLock at it with \
             `figlock locate <folder>`. If it is on a drive that is not connected, connect it. If sync was on, \
             `figlock restore-vault` brings the vault back from Google Drive or iCloud Drive. To stop using this \
             vault on this device, run `figlock forget` (the folder and synced copies are not touched); the \
             desktop app offers the same ways forward.",
            path.display()
        )));
    }
    Ok(Box::new(LocalFolder::open(path)?))
}

/// Open `remote`. A folder remote is checked against `local` every time, not only when it is added: the
/// vault folder may have been moved onto it since.
pub fn open_remote(remote: &Remote, local: &std::path::Path) -> Res<Box<dyn BlobStore>> {
    match remote {
        Remote::Drive => open_drive(),
        Remote::Folder(path) => {
            check_remote_folder(local, path)?;
            // `LocalFolder::open` makes a missing folder. In iCloud Drive that must not happen on its own: a
            // `FigLock` folder made here before the other device's has arrived is synced as a second folder
            // ("FigLock 2"). A folder that was there and is gone means iCloud Drive was turned off.
            if crate::icloud::is_icloud_path(path) && !path.is_dir() {
                return Err(Fail::new(crate::icloud::missing_message(path)));
            }
            Ok(Box::new(LocalFolder::open(path)?))
        }
    }
}

/// A folder remote must be a different place from the local vault folder: syncing a folder with itself
/// would do nothing, and one inside the other would copy the vault into itself. Compared by real path, so a
/// symlink or a different spelling of the same directory does not get past it.
pub fn check_remote_folder(local: &std::path::Path, folder: &std::path::Path) -> Res<()> {
    if !folder.is_absolute() {
        return Err(Fail::new(format!(
            "the sync folder must be a full path: {}",
            folder.display()
        )));
    }
    let real = |p: &std::path::Path| {
        // A folder that does not exist yet is created later; compare it through its nearest existing parent.
        let mut tail = Vec::new();
        let mut cur = p.to_path_buf();
        loop {
            if let Ok(c) = std::fs::canonicalize(&cur) {
                return tail.iter().rev().fold(c, |acc, seg| acc.join(seg));
            }
            match (cur.file_name().map(ToOwned::to_owned), cur.parent()) {
                (Some(name), Some(parent)) => {
                    tail.push(name);
                    cur = parent.to_path_buf();
                }
                _ => return p.to_path_buf(),
            }
        }
    };
    let (l, f) = (real(local), real(folder));
    if l == f {
        return Err(Fail::new(format!(
            "{} is this device's vault folder itself, so it cannot be a sync folder too",
            folder.display()
        )));
    }
    if l.starts_with(&f) || f.starts_with(&l) {
        return Err(Fail::new(format!(
            "{} and the vault folder {} contain one another, so it cannot be a sync folder",
            folder.display(),
            local.display()
        )));
    }
    Ok(())
}

/// What a folder the person picks to sync an existing vault to must be: a different place from the local vault
/// folder (see [`check_remote_folder`]), there, and either empty or already holding a vault (`vault.json`; whether
/// it is *this* vault is for the first sync to decide, and it refuses another one before writing anything).
/// Anything else is refused and left untouched: FigLock never adds its files to a folder that holds other
/// things. Hidden entries (`.DS_Store`, Syncthing's `.stfolder`, a Dropbox marker) are not "other things".
pub fn check_new_sync_folder(local: &std::path::Path, folder: &std::path::Path) -> Res<()> {
    check_remote_folder(local, folder)?;
    let entries = std::fs::read_dir(folder).map_err(|_| {
        Fail::new(format!(
            "{} is not a folder FigLock can read. Nothing was changed",
            folder.display()
        ))
    })?;
    let (mut has_vault, mut other) = (false, false);
    for e in entries.flatten() {
        let name = e.file_name().to_string_lossy().into_owned();
        match name.as_str() {
            "vault.json" | ".vault.json.icloud" => has_vault = true,
            n if n.starts_with('.') => {}
            _ => other = true,
        }
    }
    if other && !has_vault {
        return Err(Fail::new(format!(
            "{} already holds other files, so FigLock will not put a vault in it. Pick an empty folder, or the \
             folder that already holds this vault. Nothing was changed",
            folder.display()
        )));
    }
    Ok(())
}

/// Whether a vault is already stored at `place`, in the local folder or its remote. Only a definite "not
/// there" counts as no: an unreachable or signed-out store must not look empty, or a second vault could be
/// created next to the first.
pub fn vault_exists(place: &Place) -> Res<bool> {
    let mut stores = Vec::new();
    // A new vault's folder may not exist yet, which is an empty folder, not an error.
    if place.local.is_dir() {
        stores.push(open_local(&place.local)?);
    }
    for remote in &place.remotes {
        stores.push(open_remote(remote, &place.local)?);
    }
    for store in stores {
        match store.get("vault.json") {
            Ok(_) => return Ok(true),
            Err(StoreError::NotFound) => {}
            Err(e) => return Err(e.into()),
        }
    }
    Ok(false)
}

/// Google Drive as this device is signed in to it. Never prompts or opens a browser: a missing or dead
/// sign-in is an error that names the fix.
pub fn open_drive() -> Res<Box<dyn BlobStore>> {
    let token = config::load_drive_token()?
        .ok_or_else(|| Fail::new("not signed in to Google Drive; run `figlock drive login`"))?;
    let oauth = GoogleOAuth::from_env().ok_or_else(no_client)?;
    let source = oauth.token_source(figlock_store::Credentials {
        refresh_token: token.to_string(),
    });
    let drive = GoogleDrive::new(source);
    // Remember the listing between runs, so a sync that finds nothing new is one small request (FIG-283).
    Ok(Box::new(match config::drive_index_file() {
        Ok(file) => drive.with_index_file(file),
        Err(_) => drive,
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_new_sync_folder_must_be_empty_or_hold_a_vault_and_is_never_touched() {
        let dir = tempfile::tempdir().unwrap();
        let local = dir.path().join("vault");
        std::fs::create_dir(&local).unwrap();
        let before = |p: &std::path::Path| {
            let mut v: Vec<_> = std::fs::read_dir(p)
                .unwrap()
                .map(|e| e.unwrap().file_name())
                .collect();
            v.sort();
            v
        };

        // Empty, with only the markers a sync tool leaves: fine.
        let empty = dir.path().join("empty");
        std::fs::create_dir_all(empty.join(".stfolder")).unwrap();
        std::fs::write(empty.join(".DS_Store"), b"x").unwrap();
        check_new_sync_folder(&local, &empty).unwrap();

        // Other files and no vault: refused, and exactly as it was.
        let full = dir.path().join("photos");
        std::fs::create_dir(&full).unwrap();
        std::fs::write(full.join("holiday.jpg"), b"x").unwrap();
        let was = before(&full);
        let Err(Fail(message, _)) = check_new_sync_folder(&local, &full) else {
            panic!("a folder of other files must be refused");
        };
        assert!(message.contains("already holds other files"), "{message}");
        assert_eq!(before(&full), was);

        // Already holds a vault: allowed (the first sync decides if it is this one).
        let has = dir.path().join("has");
        std::fs::create_dir(&has).unwrap();
        std::fs::write(has.join("vault.json"), b"{}").unwrap();
        std::fs::write(has.join("notes.txt"), b"x").unwrap();
        check_new_sync_folder(&local, &has).unwrap();

        // The vault folder itself, one inside it, one containing it, and a missing folder: refused.
        assert!(check_new_sync_folder(&local, &local).is_err());
        let inside = local.join("sub");
        std::fs::create_dir(&inside).unwrap();
        assert!(check_new_sync_folder(&local, &inside).is_err());
        assert!(check_new_sync_folder(&local, dir.path()).is_err());
        assert!(check_new_sync_folder(&local, &dir.path().join("gone")).is_err());
        assert!(!dir.path().join("gone").exists());
    }

    #[test]
    fn a_missing_folder_names_itself_and_the_ways_forward() {
        let dir = tempfile::tempdir().unwrap();
        let gone = dir.path().join("vault");
        let Err(Fail(message, _)) = open_local(&gone) else {
            panic!("a missing folder must not open");
        };
        assert!(message.contains(&gone.display().to_string()));
        assert!(message.contains("desktop app"));
        for way in ["figlock locate", "figlock restore-vault", "figlock forget"] {
            assert!(message.contains(way), "{message}");
        }
    }
}
