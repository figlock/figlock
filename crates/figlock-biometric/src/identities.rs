//! The system credential identity store (ADR-0057): the sites and usernames Safari offers for FigLock, set from
//! the unlocked vault so a login is suggested without opening the extension first. No password goes in. Only
//! macOS has a store; elsewhere every call reports it as unavailable.

/// Why the identities could not be set.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Error {
    /// FigLock is not turned on under System Settings > AutoFill & Passwords, or this is not a Mac.
    NotEnabled,
    Failed,
}

/// Replace every identity with `json`: an array of `{"domain", "username", "record"}`.
pub fn replace(json: &str) -> Result<(), Error> {
    imp::replace(json)
}

/// Remove every identity FigLock registered.
pub fn clear() -> Result<(), Error> {
    imp::clear()
}

#[cfg(all(target_os = "macos", figlock_enclave))]
#[allow(
    unsafe_code,
    reason = "calls the Swift shim for the credential identity store"
)]
mod imp {
    use super::Error;

    unsafe extern "C" {
        fn figlock_identities_replace(json: *const u8, length: usize) -> i32;
        fn figlock_identities_clear() -> i32;
    }

    fn map(code: i32) -> Result<(), Error> {
        match code {
            0 => Ok(()),
            1 => Err(Error::NotEnabled),
            _ => Err(Error::Failed),
        }
    }

    pub fn replace(json: &str) -> Result<(), Error> {
        // SAFETY: the pointer and length describe `json`, which outlives the call; the shim only reads it.
        map(unsafe { figlock_identities_replace(json.as_ptr(), json.len()) })
    }

    pub fn clear() -> Result<(), Error> {
        // SAFETY: a call with no arguments.
        map(unsafe { figlock_identities_clear() })
    }
}

#[cfg(not(all(target_os = "macos", figlock_enclave)))]
mod imp {
    use super::Error;

    pub fn replace(_json: &str) -> Result<(), Error> {
        Err(Error::NotEnabled)
    }

    pub fn clear() -> Result<(), Error> {
        Err(Error::NotEnabled)
    }
}
