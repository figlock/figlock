//! The login keychain items FigLock keeps (device keys, the Secret Key, the quick unlock key), written so the
//! command line tool and the desktop app read each other's items without a keychain prompt (FIG-106).
//!
//! Reading and deleting use the plain `security-framework` calls; only creating needs the shared access list
//! (`figlock_biometric::keychain`), so that is what [`put`] adds.

use std::collections::BTreeSet;
use std::sync::Mutex;

use figlock_biometric::keychain::{
    ERR_SEC_DUPLICATE_ITEM, add_shared_generic_password, partitions, signing_team,
};
use security_framework::base::Error;
use security_framework::passwords::{
    delete_generic_password, get_generic_password, set_generic_password,
};

/// Read an item and, when it is one the signed app and CLI would be prompted for, move it to the team access
/// list (FIG-430).
///
/// An item made before FIG-106, or by an unsigned development build, trusts only one binary hash, and its
/// access list is only fixed when the item is next written. A read never wrote, so a person with such an item
/// saw the keychain prompt on every unlock. Once a read has succeeded (so the person allowed it, or it did
/// not need to be) this rewrites the item through [`put`], best effort, and at most once per item per process
/// so a failed or declined rewrite does not raise the prompt again on every read. When the rewrite reports a
/// failure the item is read back and, if it is gone or changed, the secret is written back with the default
/// list, so the item is not lost. A rewrite that succeeded is not read back: on an old item that read is one
/// more keychain prompt (measured, FIG-430). An unsigned build has no team to put on the item and leaves it alone.
pub fn read(service: &str, account: &str) -> Result<Vec<u8>, Error> {
    let secret = get_generic_password(service, account)?;
    if let Some(team) = signing_team()
        && claim(&ATTEMPTED, service, account)
        && matches!(partitions(service, account), Ok(list) if lacks_team(&list, &team))
        && put(service, account, &secret).is_err()
    {
        keep(
            &secret,
            || get_generic_password(service, account),
            || set_generic_password(service, account, &secret),
        );
    }
    Ok(secret)
}

/// Items this process has already tried to move, by service and account.
static ATTEMPTED: Mutex<BTreeSet<(String, String)>> = Mutex::new(BTreeSet::new());

/// Record an attempt on an item; true only the first time it is seen.
fn claim(attempted: &Mutex<BTreeSet<(String, String)>>, service: &str, account: &str) -> bool {
    attempted
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .insert((service.to_owned(), account.to_owned()))
}

/// After a rewrite, make sure the item still holds `secret`; when it does not, `restore` it.
fn keep<E>(
    secret: &[u8],
    current: impl FnOnce() -> Result<Vec<u8>, E>,
    restore: impl FnOnce() -> Result<(), E>,
) {
    if !matches!(current(), Ok(now) if now == secret) {
        let _ = restore();
    }
}

/// Whether a partition list leaves out `team`, so this team-signed binary is only trusted by luck of a code hash.
fn lacks_team(partitions: &[String], team: &str) -> bool {
    let wanted = format!("teamid:{team}");
    !partitions.contains(&wanted)
}

/// Save `secret` under `service` and `account`, readable by any app of this developer team.
///
/// An item written before FIG-106 has a per-app access list that `set_generic_password` would keep, so it is
/// replaced to get the new one. When it cannot be removed (another app made it and the person declined the
/// prompt) the secret is still updated in place and the old list stays until the item is next recreated. If
/// the shared item cannot be added after the old one was removed, the secret is stored with the default list
/// instead of being lost.
pub fn put(service: &str, account: &str, secret: &[u8]) -> Result<(), Error> {
    match add_shared_generic_password(service, account, secret) {
        Ok(()) => Ok(()),
        Err(ERR_SEC_DUPLICATE_ITEM) => {
            if delete_generic_password(service, account).is_ok() {
                add_shared_generic_password(service, account, secret)
                    .or_else(|_| set_generic_password(service, account, secret))
            } else {
                set_generic_password(service, account, secret)
            }
        }
        Err(code) => Err(Error::from_code(code)),
    }
}

#[cfg(test)]
mod tests {
    use std::process::Command;

    use super::*;

    #[test]
    fn an_item_is_claimed_once_per_process() {
        let attempted = Mutex::new(BTreeSet::new());
        assert!(claim(&attempted, "svc", "a"));
        assert!(!claim(&attempted, "svc", "a"));
        assert!(claim(&attempted, "svc", "b"));
        assert!(claim(&attempted, "other", "a"));
    }

    #[test]
    fn a_lost_or_changed_item_is_written_back_and_an_intact_one_is_left() {
        use std::cell::Cell;
        let restored = Cell::new(0);
        let restore = || {
            restored.set(restored.get() + 1);
            Ok::<(), ()>(())
        };
        keep(b"s", || Ok(b"s".to_vec()), restore);
        assert_eq!(restored.get(), 0);
        keep(b"s", || Err(()), restore);
        assert_eq!(restored.get(), 1);
        keep(b"s", || Ok(b"other".to_vec()), restore);
        assert_eq!(restored.get(), 2);
    }

    /// Writes to the real login keychain, so it runs only on request:
    /// `cargo test -p figlock-session --lib -- --ignored keychain`
    #[test]
    #[ignore = "writes a throwaway item to the login keychain"]
    fn an_item_from_before_the_shared_list_is_replaced_and_keeps_its_secret_current() {
        let service = "com.figlock.test.session-keychain";
        let account = format!("{:032x}", std::process::id());
        let cleanup = || {
            let _ = delete_generic_password(service, &account);
        };
        cleanup();

        // The old way: the default list, which trusts only this binary.
        set_generic_password(service, &account, b"old").expect("legacy item");
        put(service, &account, b"new").expect("put over it");
        assert_eq!(get_generic_password(service, &account).unwrap(), b"new");

        let dump = Command::new("/usr/bin/security")
            .args(["dump-keychain", "-a"])
            .output()
            .expect("run security");
        let dump = String::from_utf8_lossy(&dump.stdout).into_owned();
        cleanup();
        let block = dump
            .split("keychain: ")
            .find(|b| b.contains(&account))
            .expect("the item is in the keychain");
        let read = block
            .split("entry ")
            .find(|e| e.contains("decrypt"))
            .expect("a read entry");
        assert!(read.contains("applications: <null>"), "{block}");
    }

    #[test]
    fn only_a_list_without_our_team_is_stale() {
        let list = |v: &[&str]| v.iter().map(|s| (*s).to_owned()).collect::<Vec<_>>();
        assert!(lacks_team(&list(&["cdhash:ab"]), "T1"));
        assert!(lacks_team(&list(&[]), "T1"));
        assert!(lacks_team(&list(&["teamid:T2", "cdhash:ab"]), "T1"));
        assert!(!lacks_team(&list(&["teamid:T1"]), "T1"));
        assert!(!lacks_team(&list(&["cdhash:ab", "teamid:T1"]), "T1"));
    }

    /// Needs a binary signed with a team, so it runs only on request and by hand: build the test binary,
    /// `codesign -s "Apple Development" --force` it, then run it with `--ignored`. The stale-item path raises
    /// the keychain prompt it removes, so it is checked on a real Mac by hand (FIG-430).
    #[test]
    #[ignore = "writes a throwaway item to the login keychain and needs a team-signed test binary"]
    fn an_item_already_on_the_team_list_is_read_and_left_alone() {
        let service = "com.figlock.test.session-read-migrates";
        let account = format!("{:032x}", std::process::id());
        let _ = delete_generic_password(service, &account);
        let team = signing_team().expect("run this from a team-signed test binary");

        put(service, &account, b"secret").expect("put");
        let before = partitions(service, &account).expect("partitions");
        assert!(!lacks_team(&before, &team), "{before:?}");

        assert_eq!(read(service, &account).expect("read"), b"secret");
        let after = partitions(service, &account).expect("partitions");
        let _ = delete_generic_password(service, &account);
        assert_eq!(before, after);
    }
}
