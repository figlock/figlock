//! The trusted device's side of pairing (`pairing-recovery.md` 3.2): open an invite, show its code, read the
//! request that comes back, and approve it. The new device's side is in `join.rs`.
//!
//! The invite secret and the ephemeral key stay behind [`InviteHandle`]; the app gets the code text once (to
//! draw it as text and as a QR code) and the files to store, and never touches a key.

use std::sync::{Arc, Mutex};

use figlock_core::{Invite, JoinRequest, SecretKey, qr_rows};
use zeroize::Zeroizing;

use crate::error::{FigLockError, Result};
use crate::join::RequestFile;
use crate::session::VaultSession;

/// A request that opened under the invite: what the person is asked to approve. The fingerprint is shown on
/// both devices so they can be compared.
#[derive(uniffi::Record)]
pub struct InviteRequest {
    pub device_name: String,
    pub fingerprint: String,
}

/// What approving a request produced. Store `record` first (replace), then `response` (create-only), then
/// delete every path of `remove` (missing is fine).
#[derive(uniffi::Record)]
pub struct ApprovalFiles {
    pub record: RequestFile,
    pub response: RequestFile,
    pub remove: Vec<String>,
}

/// Everything `VaultSession::create_invite` returns.
#[derive(uniffi::Record)]
pub struct InviteStart {
    pub handle: Arc<InviteHandle>,
    /// `XXXX-XXXX-XXXX-XXXX-XXXX`. Show it, then drop the copy; never store or log it.
    pub code: String,
    /// Store at `inv.path` (`inbox/<invite id>.inv`, create-only) so the new device can find it.
    pub inv: RequestFile,
    /// Milliseconds since the Unix epoch after which the invite is refused.
    pub expires_ms: u64,
}

struct Open {
    invite: Invite,
    request: Option<JoinRequest>,
}

/// One open invite on the trusted device. Holds the invite secret in memory only.
#[derive(uniffi::Object)]
pub struct InviteHandle {
    state: Mutex<Open>,
    expires_ms: u64,
    inv_path: String,
    req_path: String,
}

#[uniffi::export]
impl InviteHandle {
    pub fn expires_ms(&self) -> u64 {
        self.expires_ms
    }

    /// Where the new device's request appears (`inbox/<invite id>.req`); poll it.
    pub fn request_path(&self) -> String {
        self.req_path.clone()
    }

    pub fn invite_path(&self) -> String {
        self.inv_path.clone()
    }

    /// Open the `.req` read from storage. `None` for a file that does not open under this invite (anyone can
    /// write to the inbox, so a stranger's file changes nothing and the caller deletes it). A request that
    /// opens consumes the invite, even if the person then declines.
    pub fn open_request(&self, bytes: Vec<u8>, now_ms: u64) -> Result<Option<InviteRequest>> {
        let mut st = self.state.lock().map_err(|_| FigLockError::Failed)?;
        if st.request.is_some() {
            return Err(FigLockError::Failed);
        }
        match st.invite.open_request(&bytes, now_ms) {
            Ok(request) => {
                let shown = InviteRequest {
                    device_name: request.device_name.clone(),
                    fingerprint: request.fingerprint(),
                };
                st.request = Some(request);
                Ok(Some(shown))
            }
            Err(_) => Ok(None),
        }
    }

    /// Approve the opened request. The caller has asked the person, with the name and fingerprint, and checked
    /// a biometric. `secret_key` is the vault's Secret Key as `FL1-...`. Fails with `Failed` when there is no
    /// opened request, the invite expired, or the device is already in the vault.
    pub fn approve(
        &self,
        session: Arc<VaultSession>,
        secret_key: String,
        now_ms: u64,
    ) -> Result<ApprovalFiles> {
        let secret_key = Zeroizing::new(secret_key);
        let key = SecretKey::parse(&secret_key).map_err(|_| FigLockError::InvalidInput)?;
        let st = self.state.lock().map_err(|_| FigLockError::Failed)?;
        let request = st.request.as_ref().ok_or(FigLockError::Failed)?;
        session.write(|v| {
            let a = v.approve_join(&st.invite, request, &key, now_ms)?;
            Ok(ApprovalFiles {
                record: RequestFile {
                    path: a.record.path,
                    bytes: a.record.bytes,
                },
                response: RequestFile {
                    path: a.response.path,
                    bytes: a.response.bytes,
                },
                remove: vec![self.inv_path.clone(), self.req_path.clone()],
            })
        })
    }

    /// Files to delete when the invite expires or the person cancels.
    pub fn cleanup_paths(&self) -> Vec<String> {
        vec![self.inv_path.clone(), self.req_path.clone()]
    }
}

#[uniffi::export]
impl VaultSession {
    /// Open an invite for a new device (`pairing-recovery.md` 3.2 step 1). Refused once this device is removed.
    pub fn create_invite(&self, now_ms: u64) -> Result<InviteStart> {
        self.write(|v| {
            let (invite, offer) = Invite::create(v.vault_id(), now_ms)?;
            let expires_ms = invite.expires_at();
            let handle = Arc::new(InviteHandle {
                expires_ms,
                inv_path: offer.inv_path.clone(),
                req_path: invite.req_path(),
                state: Mutex::new(Open {
                    invite,
                    request: None,
                }),
            });
            Ok(InviteStart {
                handle,
                code: offer.code.to_string(),
                inv: RequestFile {
                    path: offer.inv_path,
                    bytes: offer.inv,
                },
                expires_ms,
            })
        })
    }
}

/// The modules of a QR code for `text`, one string per row of `1` (dark) and `0` (light), without the quiet
/// zone. The same code the desktop draws, so a phone and a Mac show the same picture for the same invite.
#[uniffi::export]
pub fn qr_modules(text: String) -> Result<Vec<String>> {
    let text = Zeroizing::new(text);
    Ok(qr_rows(&text)?)
}
