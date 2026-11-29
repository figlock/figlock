//! The listing the Drive adapter keeps between syncs (FIG-283, ADR-0052).
//!
//! A full listing of the appDataFolder costs seconds even when nothing changed. Instead the adapter keeps
//! every file it has seen, plus a Drive changes-feed page token, and asks the feed what happened since. An
//! unchanged vault costs one small request. The index is only a shortcut for listing: it is rebuilt from a
//! full listing whenever the feed refuses the token or answers something unexpected, and at least once a day,
//! so a missed change can delay a file but never hide it for good. Everything read back from disk or from
//! Drive is validated like any other Drive answer, and the file holds only names, sizes and ids, no content.

use std::collections::HashMap;
use std::path::Path;
use std::time::{SystemTime, UNIX_EPOCH};

use serde_json::{Value, json};

use super::{Remote, parse_remote, plain_token};
use crate::path::validate_path;

/// A full listing is redone at least this often, whatever the feed says.
const REFRESH_SECS: u64 = 24 * 60 * 60;
const FORMAT: u64 = 1;

pub(super) struct Index {
    /// Where the changes feed continues from.
    pub token: String,
    /// When the files below were last listed in full, seconds since the epoch.
    pub built: u64,
    /// Every file in the folder by Drive id, duplicates included. The oldest copy per name is picked later.
    pub files: HashMap<String, Remote>,
}

pub(super) fn now_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_secs())
}

impl Index {
    /// A listing made `now` is trusted until a day has passed. A clock that went backwards counts as expired.
    pub fn fresh(&self, now: u64) -> bool {
        self.built <= now && now - self.built < REFRESH_SECS
    }

    /// Apply one page of the changes feed. A file that was removed, trashed or is not one of ours leaves the
    /// index; anything else replaces what was there under the same id. Applying a change twice is harmless,
    /// which is what lets the feed replay our own writes.
    pub fn apply(&mut self, changes: &[Value]) {
        for c in changes {
            let Some(id) = c["fileId"].as_str().filter(|i| plain_token(i)) else {
                continue;
            };
            let gone = c["removed"].as_bool().unwrap_or(false)
                || c["file"]["trashed"].as_bool().unwrap_or(false);
            match (gone, parse_remote(&c["file"])) {
                (false, Some(r)) if r.id == id => {
                    self.files.insert(r.id.clone(), r);
                }
                _ => {
                    self.files.remove(id);
                }
            }
        }
    }

    pub fn to_json(&self) -> String {
        let files: Vec<Value> = self
            .files
            .values()
            .map(|r| {
                json!({ "id": r.id, "name": r.name, "size": r.size, "created": r.created, "nonce": r.nonce })
            })
            .collect();
        json!({ "v": FORMAT, "token": self.token, "built": self.built, "files": files }).to_string()
    }

    /// The index stored at `path`, or `None` if it is missing, from another format, or fails any check. A
    /// damaged file is never half used: the caller falls back to a full listing.
    pub fn load(path: &Path) -> Option<Index> {
        let raw = std::fs::read(path).ok()?;
        let v: Value = serde_json::from_slice(&raw).ok()?;
        if v["v"].as_u64()? != FORMAT {
            return None;
        }
        let token = v["token"].as_str()?;
        if !plain_token(token) {
            return None;
        }
        let mut files = HashMap::new();
        for f in v["files"].as_array()? {
            let id = f["id"].as_str().filter(|i| plain_token(i))?;
            let name = f["name"].as_str()?;
            validate_path(name).ok()?;
            let r = Remote {
                id: id.to_owned(),
                name: name.to_owned(),
                size: f["size"].as_u64()?,
                created: f["created"].as_str()?.to_owned(),
                nonce: f["nonce"].as_str().map(str::to_owned),
            };
            files.insert(r.id.clone(), r);
        }
        Some(Index {
            token: token.to_owned(),
            built: v["built"].as_u64()?,
            files,
        })
    }

    /// Write the index next to where it is read, through a temporary file so a crash leaves the old one.
    /// Failing to save only costs the next sync a full listing, so the error is not reported.
    pub fn save(&self, path: &Path) {
        let tmp = path.with_extension("tmp");
        let write = || -> std::io::Result<()> {
            if let Some(dir) = path.parent() {
                std::fs::create_dir_all(dir)?;
            }
            std::fs::write(&tmp, self.to_json())?;
            std::fs::rename(&tmp, path)
        };
        if write().is_err() {
            let _ = std::fs::remove_file(&tmp);
        }
    }
}

/// Why the changes feed could not bring the index up to date.
pub(super) enum Feed {
    /// The feed cannot be used (token refused, malformed answer): list everything again.
    Rebuild,
    /// The request itself failed (offline, throttled, signed out): report it, keep the index for next time.
    Failed(crate::StoreError),
}
