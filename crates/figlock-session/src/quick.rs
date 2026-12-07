//! Quick unlock (`docs/spec/crypto.md` 8): after one full unlock the Account Unlock Key is kept in the
//! platform keystore, and later commands ask for Touch ID or the device password instead of the
//! password and Secret Key.
//!
//! The key lives only in the keystore; `quick-unlock.json` in the FigLock home holds the policy state (failed
//! attempts) and never a secret. There is no idle, age or restart limit (ADR-0054): the key stays until the
//! password or Secret Key changes (here or on another device), the user turns it off, the device is revoked, or
//! five prompts in a row are declined. All of those go through [`Quick::forget`] or the failure count.

use std::fs;
use std::io::Write;
use std::path::PathBuf;

use figlock_biometric::Outcome;
use figlock_core::Key;
use serde_json::{Value, json};
use zeroize::Zeroizing;

use crate::config;
use crate::error::{Fail, Res};
use crate::quick_se::{Chip, Hardware};
use crate::session::Ui;

/// Declined prompts in a row before quick unlock switches itself off.
const MAX_FAILURES: u64 = 5;

/// What the person asked for at `figlock init`.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum InitChoice {
    /// No flag: ask on a terminal, default Yes.
    Ask,
    Yes,
    No,
}

pub enum InitOutcome {
    On,
    Off,
    /// This machine cannot ask for Touch ID or the device password.
    Unavailable,
    Failed(Fail),
}

/// What the platform gives quick unlock. Injected so tests need no keychain and no screen.
pub trait Backend {
    fn available(&self) -> bool;
    /// Ask the person at the keyboard (Touch ID or the device password). A backend whose key is itself behind
    /// the prompt (the Secure Enclave) opens it here and hands it out from `get_key`.
    fn confirm(&self, vault: &str, reason: &str) -> Outcome;
    fn put_key(&self, vault: &str, key: &[u8; 32]) -> Res<()>;
    fn get_key(&self, vault: &str) -> Res<Option<Zeroizing<[u8; 32]>>>;
    /// Whether a key is kept, without reading it.
    fn has_key(&self, vault: &str) -> Res<bool>;
    fn delete_key(&self, vault: &str) -> Res<()>;
    /// Keep a key where no prompt is needed to read it back (the login keychain). Backends with one tier keep
    /// it where `put_key` does.
    fn put_key_plain(&self, vault: &str, key: &[u8; 32]) -> Res<()> {
        self.put_key(vault, key)
    }
    /// Read a key without asking the person, when that is possible: `None` for a key that sits behind a prompt.
    fn get_key_quiet(&self, vault: &str) -> Res<Option<Zeroizing<[u8; 32]>>> {
        self.get_key(vault)
    }
    /// How the kept key is protected, for `quick-unlock status`: `None` when nothing is kept.
    fn protection(&self, _vault: &str) -> Option<&'static str> {
        None
    }
}

/// Why a command still needs the password.
#[derive(Debug, PartialEq, Eq)]
pub enum Fallback {
    /// Quick unlock is not turned on for this vault, or was never filled.
    Off,
    /// It was switched off by policy; the message says why.
    Expired(&'static str),
    /// The prompt was declined, cancelled or could not be shown.
    NotConfirmed,
}

pub enum Fetch {
    Key(Key),
    Full(Fallback),
}

pub struct Quick<B: Backend> {
    home: PathBuf,
    backend: B,
}

pub fn system() -> Res<Quick<Hardware<Chip, System>>> {
    let home = config::home()?;
    let backend = Hardware::new(
        home.clone(),
        config::device_id(),
        Chip,
        System::QUICK_UNLOCK,
    );
    Ok(Quick::new(home, backend))
}

impl<B: Backend> Quick<B> {
    pub fn new(home: PathBuf, backend: B) -> Self {
        Quick { home, backend }
    }

    fn state_path(&self) -> PathBuf {
        self.home.join("quick-unlock.json")
    }

    fn read_state(&self) -> Option<Value> {
        serde_json::from_slice(&fs::read(self.state_path()).ok()?).ok()
    }

    fn write_state(&self, state: &Value) -> Res<()> {
        config::private_dir(&self.home)?;
        let tmp = self.home.join(".quick-unlock.json.tmp");
        let _ = fs::remove_file(&tmp);
        let written = config::create_private_file(&tmp).and_then(|mut f| {
            f.write_all(state.to_string().as_bytes())?;
            f.sync_all()
        });
        if let Err(e) = written.and_then(|()| fs::rename(&tmp, self.state_path())) {
            let _ = fs::remove_file(&tmp);
            return Err(e.into());
        }
        Ok(())
    }

    fn state_for(&self, vault: &str) -> Option<Value> {
        self.read_state()
            .filter(|s| s["vault_id"] == vault && s["enabled"] == true)
    }

    fn fresh_state(&self, vault: &str) -> Value {
        json!({
            "vault_id": vault,
            "enabled": true,
            "failures": 0,
        })
    }

    /// Turn quick unlock on and keep `auk`. The caller has just done a full unlock.
    pub fn enable(&self, vault: &str, auk: &Key) -> Res<()> {
        if !self.backend.available() {
            return Err(Fail::new(
                "this machine cannot ask for Touch ID or the device password, so quick unlock is unavailable",
            ));
        }
        self.backend.put_key(vault, auk.expose())?;
        self.write_state(&self.fresh_state(vault))
    }

    /// What `figlock init` does about quick unlock once the vault exists. `ask` is only called when
    /// `interactive` and the choice is left open; a failed question counts as No. `auk` derives the key and only
    /// runs once enrolment is going ahead.
    pub fn offer_at_init(
        &self,
        choice: InitChoice,
        interactive: bool,
        ask: impl FnOnce() -> Res<bool>,
        vault: &str,
        auk: impl FnOnce() -> Res<Key>,
    ) -> InitOutcome {
        if choice == InitChoice::No {
            return InitOutcome::Off;
        }
        if !self.backend.available() {
            return InitOutcome::Unavailable;
        }
        let yes = match choice {
            InitChoice::Yes => true,
            _ if !interactive => false,
            _ => ask().unwrap_or(false),
        };
        if !yes {
            return InitOutcome::Off;
        }
        match auk().and_then(|auk| self.enable(vault, &auk)) {
            Ok(()) => InitOutcome::On,
            Err(e) => InitOutcome::Failed(e),
        }
    }

    /// After a full unlock: refresh the kept key when quick unlock is on.
    pub fn remember(&self, vault: &str, auk: &Key) -> Res<()> {
        if self.state_for(vault).is_none() {
            return Ok(());
        }
        self.enable(vault, auk)
    }

    /// Whether quick unlock is turned on for `vault`, and whether a key is currently kept.
    pub fn status(&self, vault: &str) -> (bool, bool) {
        let on = self.state_for(vault).is_some();
        let kept = on && matches!(self.backend.has_key(vault), Ok(true));
        (on, kept)
    }

    /// Lock: drop the kept key. Quick unlock stays on, so the next full unlock refills it.
    pub fn lock(&self, vault: &str) -> Res<()> {
        self.backend.delete_key(vault)
    }

    /// Turn quick unlock off and drop the key and the policy state. Used on user request, and by password
    /// change, Secret Key rotation and device revocation.
    pub fn forget(&self, vault: &str) -> Res<()> {
        self.backend.delete_key(vault)?;
        match fs::remove_file(self.state_path()) {
            Ok(()) => Ok(()),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
            Err(e) => Err(e.into()),
        }
    }

    /// Like `fetch`, but a keystore failure is a warning and a fall back to the password, since
    /// quick unlock is only a convenience.
    pub fn fetch_or_full(&self, vault: &str, ui: &dyn Ui) -> Fetch {
        self.fetch(vault).unwrap_or_else(|e| {
            ui.warn(&format!("quick unlock is unavailable: {e}"));
            Fetch::Full(Fallback::NotConfirmed)
        })
    }

    /// Whether this machine can ask for Touch ID or the device password.
    pub fn available(&self) -> bool {
        self.backend.available()
    }

    /// How the kept key is protected, when quick unlock is on: `secure-enclave` or the login keychain.
    pub fn protection(&self, vault: &str) -> Option<&'static str> {
        self.backend.protection(vault)
    }

    /// Why the kept key can no longer be used, from the stored state alone. Only failed attempts end it: no
    /// idle, age or restart rule (ADR-0054).
    fn expired(&self, state: &Value) -> Option<&'static str> {
        if state["failures"].as_u64().unwrap_or(0) >= MAX_FAILURES {
            Some("quick unlock was switched off after too many failed attempts")
        } else {
            None
        }
    }

    /// Whether [`fetch`](Self::fetch) would ask for Touch ID right now instead of falling back to the
    /// password. Reads state only: it shows no prompt and changes nothing, so a program that cannot type a
    /// password can decide whether to try (ADR-0040).
    pub fn usable(&self, vault: &str) -> bool {
        self.state_for(vault)
            .is_some_and(|s| self.expired(&s).is_none())
            && self.backend.has_key(vault).unwrap_or(false)
    }

    /// The kept key, after the policy checks and the prompt.
    pub fn fetch(&self, vault: &str) -> Res<Fetch> {
        let Some(mut state) = self.state_for(vault) else {
            return Ok(Fetch::Full(Fallback::Off));
        };
        let num = |k: &str| state[k].as_u64().unwrap_or(0);
        let expired = self.expired(&state);
        if let Some(why) = expired {
            self.backend.delete_key(vault)?;
            return Ok(Fetch::Full(Fallback::Expired(why)));
        }
        if !self.backend.has_key(vault)? {
            return Ok(Fetch::Full(Fallback::Off));
        }
        match self.backend.confirm(vault, "unlock your FigLock vault") {
            Outcome::Confirmed => {}
            Outcome::Declined => {
                let failures = num("failures") + 1;
                state["failures"] = json!(failures);
                self.write_state(&state)?;
                if failures >= MAX_FAILURES {
                    self.backend.delete_key(vault)?;
                }
                return Ok(Fetch::Full(Fallback::NotConfirmed));
            }
            Outcome::TimedOut | Outcome::Unavailable => {
                return Ok(Fetch::Full(Fallback::NotConfirmed));
            }
        }
        let Some(bytes) = self.backend.get_key(vault)? else {
            return Ok(Fetch::Full(Fallback::Off));
        };
        state["failures"] = json!(0);
        self.write_state(&state)?;
        Ok(Fetch::Key(Key::from_bytes(*bytes)))
    }
}

/// This machine's keystore: the login keychain on macOS, behind a Touch ID or device-password prompt.
/// Elsewhere quick unlock is unavailable until that platform gets an adapter.
pub struct System {
    /// The keychain service the item is filed under, so each kept secret has its own.
    #[cfg_attr(
        not(target_os = "macos"),
        allow(dead_code, reason = "only the macOS keychain uses it")
    )]
    service: &'static str,
}

impl System {
    /// The Account Unlock Key kept for quick unlock.
    pub const QUICK_UNLOCK: System = System {
        service: "com.figlock.cli",
    };
    /// The Secret Key kept on the device (ADR-0027).
    pub const SECRET_KEY: System = System {
        service: "com.figlock.cli.secret-key",
    };
}

#[cfg(target_os = "macos")]
impl Backend for System {
    fn available(&self) -> bool {
        figlock_biometric::available()
    }

    fn confirm(&self, _vault: &str, reason: &str) -> Outcome {
        figlock_biometric::confirm(reason, std::time::Duration::from_secs(60))
    }

    fn protection(&self, vault: &str) -> Option<&'static str> {
        matches!(self.has_key(vault), Ok(true)).then_some("keychain")
    }

    fn put_key(&self, vault: &str, key: &[u8; 32]) -> Res<()> {
        crate::keychain::put(self.service, vault, key).map_err(|_| {
            crate::error::Fail::of(
                crate::error::FailKind::KeychainDenied,
                "could not save the key in the macOS keychain",
            )
        })
    }

    fn get_key(&self, vault: &str) -> Res<Option<Zeroizing<[u8; 32]>>> {
        match security_framework::passwords::get_generic_password(self.service, vault) {
            Ok(bytes) => Ok(<[u8; 32]>::try_from(bytes.as_slice())
                .ok()
                .map(Zeroizing::new)),
            Err(e) if e.code() == ERR_SEC_ITEM_NOT_FOUND => Ok(None),
            Err(_) => Err(crate::error::Fail::of(
                crate::error::FailKind::KeychainDenied,
                "could not read the key from the macOS keychain",
            )),
        }
    }

    fn has_key(&self, vault: &str) -> Res<bool> {
        self.get_key(vault).map(|k| k.is_some())
    }

    fn delete_key(&self, vault: &str) -> Res<()> {
        match security_framework::passwords::delete_generic_password(self.service, vault) {
            Ok(()) => Ok(()),
            Err(e) if e.code() == ERR_SEC_ITEM_NOT_FOUND => Ok(()),
            Err(_) => Err(crate::error::Fail::of(
                crate::error::FailKind::KeychainDenied,
                "could not remove the key from the macOS keychain",
            )),
        }
    }
}

#[cfg(target_os = "macos")]
const ERR_SEC_ITEM_NOT_FOUND: i32 = -25300;

#[cfg(not(target_os = "macos"))]
impl Backend for System {
    fn available(&self) -> bool {
        false
    }
    fn confirm(&self, _vault: &str, _reason: &str) -> Outcome {
        Outcome::Unavailable
    }
    fn put_key(&self, _vault: &str, _key: &[u8; 32]) -> Res<()> {
        Err(Fail::new(
            "quick unlock is not available on this platform yet",
        ))
    }
    fn get_key(&self, _vault: &str) -> Res<Option<Zeroizing<[u8; 32]>>> {
        Ok(None)
    }
    fn has_key(&self, _vault: &str) -> Res<bool> {
        Ok(false)
    }
    fn delete_key(&self, _vault: &str) -> Res<()> {
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use std::cell::{Cell, RefCell};
    use std::rc::Rc;

    use super::*;

    const VAULT: &str = "0123456789abcdef0123456789abcdef";

    #[derive(Default)]
    struct Shared {
        key: RefCell<Option<[u8; 32]>>,
        answer: Cell<Option<Outcome>>,
        asked: Cell<u32>,
    }

    #[derive(Clone, Default)]
    struct Fake(Rc<Shared>);

    impl Backend for Fake {
        fn available(&self) -> bool {
            true
        }
        fn confirm(&self, _vault: &str, _reason: &str) -> Outcome {
            self.0.asked.set(self.0.asked.get() + 1);
            self.0.answer.get().unwrap_or(Outcome::Confirmed)
        }
        fn put_key(&self, _vault: &str, key: &[u8; 32]) -> Res<()> {
            *self.0.key.borrow_mut() = Some(*key);
            Ok(())
        }
        fn get_key(&self, _vault: &str) -> Res<Option<Zeroizing<[u8; 32]>>> {
            Ok((*self.0.key.borrow()).map(Zeroizing::new))
        }
        fn has_key(&self, _vault: &str) -> Res<bool> {
            Ok(self.0.key.borrow().is_some())
        }
        fn delete_key(&self, _vault: &str) -> Res<()> {
            *self.0.key.borrow_mut() = None;
            Ok(())
        }
    }

    fn setup() -> (tempfile::TempDir, Fake, Quick<Fake>) {
        let dir = tempfile::tempdir().unwrap();
        let fake = Fake::default();
        let quick = Quick::new(dir.path().to_path_buf(), fake.clone());
        (dir, fake, quick)
    }

    fn key() -> Key {
        Key::from_bytes([7; 32])
    }

    fn got_key(f: Fetch) -> bool {
        matches!(f, Fetch::Key(k) if k.expose() == &[7; 32])
    }

    struct Broken;

    impl Backend for Broken {
        fn available(&self) -> bool {
            true
        }
        fn confirm(&self, _vault: &str, _reason: &str) -> Outcome {
            Outcome::Confirmed
        }
        fn put_key(&self, _vault: &str, _key: &[u8; 32]) -> Res<()> {
            Err(Fail::new("keychain locked"))
        }
        fn get_key(&self, _vault: &str) -> Res<Option<Zeroizing<[u8; 32]>>> {
            Err(Fail::new("keychain locked"))
        }
        fn has_key(&self, _vault: &str) -> Res<bool> {
            Err(Fail::new("keychain locked"))
        }
        fn delete_key(&self, _vault: &str) -> Res<()> {
            Err(Fail::new("keychain locked"))
        }
    }

    #[test]
    fn usable_tells_whether_touch_id_alone_would_unlock_and_never_asks() {
        let (_d, fake, quick) = setup();
        assert!(!quick.usable(VAULT), "off");
        quick.enable(VAULT, &key()).unwrap();
        assert!(quick.usable(VAULT));
        assert!(!quick.usable("another vault"));
        // Each way it stops being usable without a password.
        assert!(quick.usable(VAULT), "no idle, age or restart limit");
        *fake.0.key.borrow_mut() = None;
        assert!(!quick.usable(VAULT), "the kept key is gone");
        // A keychain that fails is not usable either.
        let broken = Quick::new(_d.path().to_path_buf(), Broken);
        assert!(!broken.usable(VAULT));
        // It never showed a prompt or changed what is kept.
        assert_eq!(fake.0.asked.get(), 0);
    }

    #[test]
    fn a_keychain_failure_falls_back_to_the_full_prompt() {
        struct Silent;
        impl Ui for Silent {
            fn password(&self) -> Res<zeroize::Zeroizing<String>> {
                unreachable!()
            }
            fn secret_key(&self) -> Res<figlock_core::SecretKey> {
                unreachable!()
            }
            fn notice(&self, _: &str) {}
            fn warn(&self, _: &str) {}
        }
        let dir = tempfile::tempdir().unwrap();
        let (_d, _fake, good) = setup();
        good.enable(VAULT, &key()).unwrap();
        let state = std::fs::read(good.state_path()).unwrap();
        std::fs::write(dir.path().join("quick-unlock.json"), state).unwrap();
        let q = Quick::new(dir.path().to_path_buf(), Broken);
        assert!(q.fetch(VAULT).is_err());
        assert!(matches!(
            q.fetch_or_full(VAULT, &Silent),
            Fetch::Full(Fallback::NotConfirmed)
        ));
    }

    #[test]
    fn off_until_enabled_and_nothing_is_asked_or_kept() {
        let (_d, fake, q) = setup();
        assert!(matches!(
            q.fetch(VAULT).unwrap(),
            Fetch::Full(Fallback::Off)
        ));
        // A full unlock without opting in must not leave a key behind.
        q.remember(VAULT, &key()).unwrap();
        assert!(fake.0.key.borrow().is_none());
        assert_eq!(fake.0.asked.get(), 0);
    }

    #[test]
    fn enabled_returns_the_key_only_after_the_prompt_is_confirmed() {
        let (_d, fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        assert!(got_key(q.fetch(VAULT).unwrap()));
        assert_eq!(fake.0.asked.get(), 1);
    }

    #[test]
    fn an_old_state_with_stale_times_and_a_restart_still_unlocks() {
        let (d, fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        let path = d.path().join("quick-unlock.json");
        let mut state: Value = serde_json::from_slice(&fs::read(&path).unwrap()).unwrap();
        state["unlocked_at"] = json!(1);
        state["last_used"] = json!(1);
        state["boot_id"] = json!("boot-from-years-ago");
        fs::write(&path, state.to_string()).unwrap();
        assert!(q.usable(VAULT));
        assert!(got_key(q.fetch(VAULT).unwrap()));
        assert_eq!(fake.0.asked.get(), 1);
    }

    #[test]
    fn a_declined_prompt_gives_no_key() {
        let (_d, fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        for answer in [Outcome::Declined, Outcome::TimedOut, Outcome::Unavailable] {
            fake.0.answer.set(Some(answer));
            assert!(matches!(
                q.fetch(VAULT).unwrap(),
                Fetch::Full(Fallback::NotConfirmed)
            ));
        }
    }

    #[test]
    fn five_declined_attempts_delete_the_key() {
        let (_d, fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        fake.0.answer.set(Some(Outcome::Declined));
        for _ in 0..4 {
            q.fetch(VAULT).unwrap();
        }
        assert!(fake.0.key.borrow().is_some(), "four failures keep the key");
        q.fetch(VAULT).unwrap();
        assert!(fake.0.key.borrow().is_none(), "the fifth deletes it");
        // Even a confirmed prompt cannot bring it back; only a full unlock can.
        fake.0.answer.set(Some(Outcome::Confirmed));
        assert!(matches!(q.fetch(VAULT).unwrap(), Fetch::Full(_)));
    }

    #[test]
    fn a_confirmed_attempt_resets_the_failure_count() {
        let (_d, fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        fake.0.answer.set(Some(Outcome::Declined));
        for _ in 0..4 {
            q.fetch(VAULT).unwrap();
        }
        fake.0.answer.set(Some(Outcome::Confirmed));
        assert!(got_key(q.fetch(VAULT).unwrap()));
        fake.0.answer.set(Some(Outcome::Declined));
        for _ in 0..4 {
            q.fetch(VAULT).unwrap();
        }
        assert!(fake.0.key.borrow().is_some());
    }

    #[test]
    fn nothing_but_failures_locks_it() {
        let (_d, fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        assert!(got_key(q.fetch(VAULT).unwrap()));
        assert!(got_key(q.fetch(VAULT).unwrap()));
        assert!(fake.0.key.borrow().is_some());
    }

    #[test]
    fn a_full_unlock_refills_a_locked_but_enabled_entry() {
        let (_d, fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        q.lock(VAULT).unwrap();
        assert!(fake.0.key.borrow().is_none());
        assert!(matches!(q.fetch(VAULT).unwrap(), Fetch::Full(_)));
        q.remember(VAULT, &key()).unwrap();
        assert!(got_key(q.fetch(VAULT).unwrap()));
    }

    #[test]
    fn forget_removes_the_key_and_the_state() {
        let (d, fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        q.forget(VAULT).unwrap();
        assert!(fake.0.key.borrow().is_none());
        assert!(!d.path().join("quick-unlock.json").exists());
        assert!(matches!(
            q.fetch(VAULT).unwrap(),
            Fetch::Full(Fallback::Off)
        ));
        q.forget(VAULT).unwrap();
    }

    #[test]
    fn another_vaults_state_is_ignored() {
        let (_d, _fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        assert!(matches!(
            q.fetch("ffff").unwrap(),
            Fetch::Full(Fallback::Off)
        ));
    }

    #[test]
    fn the_state_file_holds_no_key_material() {
        let (d, _fake, q) = setup();
        q.enable(VAULT, &key()).unwrap();
        let text = fs::read_to_string(d.path().join("quick-unlock.json")).unwrap();
        assert!(!text.contains(&hex::encode([7u8; 32])));
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let mode = fs::metadata(d.path().join("quick-unlock.json"))
                .unwrap()
                .permissions()
                .mode();
            assert_eq!(mode & 0o077, 0);
        }
    }

    #[test]
    fn init_offer_on_a_terminal_defaults_to_yes_when_asked() {
        let (_d, fake, q) = setup();
        let out = q.offer_at_init(InitChoice::Ask, true, || Ok(true), VAULT, || Ok(key()));
        assert!(matches!(out, InitOutcome::On));
        assert!(fake.0.key.borrow().is_some());
        assert!(q.status(VAULT).0);
    }

    #[test]
    fn init_offer_declined_keeps_nothing() {
        let (_d, fake, q) = setup();
        let out = q.offer_at_init(InitChoice::Ask, true, || Ok(false), VAULT, || Ok(key()));
        assert!(matches!(out, InitOutcome::Off));
        assert!(fake.0.key.borrow().is_none());
        assert!(!q.status(VAULT).0);
    }

    #[test]
    fn init_offer_never_asks_or_enables_without_a_terminal() {
        let (_d, fake, q) = setup();
        let out = q.offer_at_init(
            InitChoice::Ask,
            false,
            || panic!("must not ask"),
            VAULT,
            || Ok(key()),
        );
        assert!(matches!(out, InitOutcome::Off));
        assert!(fake.0.key.borrow().is_none());
    }

    #[test]
    fn init_flags_skip_the_question() {
        let (_d, fake, q) = setup();
        let no = q.offer_at_init(
            InitChoice::No,
            true,
            || panic!("must not ask"),
            VAULT,
            || Ok(key()),
        );
        assert!(matches!(no, InitOutcome::Off));
        assert!(fake.0.key.borrow().is_none());
        let yes = q.offer_at_init(
            InitChoice::Yes,
            false,
            || panic!("must not ask"),
            VAULT,
            || Ok(key()),
        );
        assert!(matches!(yes, InitOutcome::On));
        assert!(fake.0.key.borrow().is_some());
    }

    #[test]
    fn init_offer_that_cannot_be_answered_counts_as_no() {
        let (_d, fake, q) = setup();
        let out = q.offer_at_init(
            InitChoice::Ask,
            true,
            || Err(Fail::new("no terminal")),
            VAULT,
            || Ok(key()),
        );
        assert!(matches!(out, InitOutcome::Off));
        assert!(fake.0.key.borrow().is_none());
    }

    #[test]
    fn init_offer_reports_a_failed_enrolment_and_leaves_it_off() {
        let dir = tempfile::tempdir().unwrap();
        let q = Quick::new(dir.path().to_path_buf(), Broken);
        let out = q.offer_at_init(InitChoice::Yes, true, || Ok(true), VAULT, || Ok(key()));
        assert!(matches!(out, InitOutcome::Failed(_)));
        assert!(!q.status(VAULT).0);
    }

    #[test]
    fn init_offer_derives_the_key_only_when_enrolling() {
        let (_d, _fake, q) = setup();
        let derive = || -> Res<Key> { panic!("must not derive") };
        assert!(matches!(
            q.offer_at_init(InitChoice::No, true, || Ok(true), VAULT, derive),
            InitOutcome::Off
        ));
        assert!(matches!(
            q.offer_at_init(InitChoice::Ask, false, || Ok(true), VAULT, derive),
            InitOutcome::Off
        ));
        assert!(matches!(
            q.offer_at_init(InitChoice::Ask, true, || Ok(false), VAULT, derive),
            InitOutcome::Off
        ));
    }

    #[test]
    fn init_offer_on_a_machine_without_the_hardware_says_so() {
        struct NoHardware(Fake);
        impl Backend for NoHardware {
            fn available(&self) -> bool {
                false
            }
            fn confirm(&self, v: &str, r: &str) -> Outcome {
                self.0.confirm(v, r)
            }
            fn put_key(&self, v: &str, k: &[u8; 32]) -> Res<()> {
                self.0.put_key(v, k)
            }
            fn get_key(&self, v: &str) -> Res<Option<Zeroizing<[u8; 32]>>> {
                self.0.get_key(v)
            }
            fn has_key(&self, v: &str) -> Res<bool> {
                self.0.has_key(v)
            }
            fn delete_key(&self, v: &str) -> Res<()> {
                self.0.delete_key(v)
            }
        }
        let dir = tempfile::tempdir().unwrap();
        let fake = Fake::default();
        let q = Quick::new(dir.path().to_path_buf(), NoHardware(fake.clone()));
        let out = q.offer_at_init(InitChoice::Yes, true, || Ok(true), VAULT, || Ok(key()));
        assert!(matches!(out, InitOutcome::Unavailable));
        assert!(fake.0.key.borrow().is_none());
    }
}
