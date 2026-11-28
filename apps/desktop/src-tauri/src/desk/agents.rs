//! The Agents page (FIG-289): what agents are still approved to use, ending an approval, locking the broker, and
//! reading the audit log. The same data as `figlock broker grants`, `broker revoke` and `figlock audit`. **No
//! secret and no token is ever here**: a grant list holds none, and an audit record is a strict list of members
//! (`figlock-core` `audit.rs`) that cannot hold a secret value.

use std::collections::BTreeMap;

use figlock_broker::approve::{duration, how};
use figlock_broker::audit;
use figlock_broker::proto::{Code, Mode as GrantMode, Ttl};
use figlock_core::audit_clean_text;
use serde::Serialize;

use super::broker_host::Mode;
use super::items::locked;
use super::{CmdError, CmdRes, Desk};

/// The most audit records one page of the window holds, newest first. The log itself is never cut.
const AUDIT_ROWS: usize = 1000;

#[derive(Serialize, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct GrantRow {
    /// The broker's grant id (16 hex digits); it is what Revoke names. It is not a token.
    pub id: String,
    pub program: String,
    pub program_path: String,
    /// What the program calls itself. Not checked.
    pub says: Option<String>,
    /// What it may use, in words: an item's title, a tag, or the whole vault.
    pub what: String,
    /// `item`, `tag`, `vault` or `name`.
    pub scope: &'static str,
    pub how: &'static str,
    /// The mode, for the short label: `http`, `run` or `reveal`.
    pub mode: &'static str,
    pub duration: &'static str,
    /// Seconds left, or `None` when it lasts until the broker locks (or is one use).
    pub seconds_left: Option<u64>,
}

#[derive(Serialize, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct AgentsView {
    /// Who answers agents: this window, a broker in a terminal, or nobody.
    pub mode: Mode,
    /// The broker this window hosts is locked (the person locked it, or the vault changed): agents are told
    /// `locked` until the next unlock.
    pub locked: bool,
    pub grants: Vec<GrantRow>,
}

#[derive(Serialize, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct AuditRow {
    pub seq: u64,
    pub at_ms: u64,
    pub event: String,
    pub program: Option<String>,
    pub program_path: Option<String>,
    /// The item (by title), tag or vault this record is about.
    pub what: Option<String>,
    /// The title of the item, when the record names one: what the filter by item matches.
    pub item: Option<String>,
    pub host: Option<String>,
    pub field: Option<String>,
    pub mode: Option<String>,
    pub reason: Option<String>,
    pub code: Option<String>,
}

#[derive(Serialize, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct AuditView {
    /// Every record up to the end verified. `false` when one failed: the rows stop before it.
    pub verified: bool,
    /// The record that failed verification; later records are not shown.
    pub broken_at: Option<u64>,
    /// Bytes remain after the last whole record: an incomplete write, or damage.
    pub damaged_tail: bool,
    /// Records that verified, in all.
    pub total: usize,
    /// Newest first, at most [`AUDIT_ROWS`].
    pub rows: Vec<AuditRow>,
}

fn base(path: &str) -> String {
    let name = path
        .rsplit('/')
        .next()
        .filter(|n| !n.is_empty())
        .unwrap_or(path);
    audit_clean_text(name, 60)
}

fn str_of(v: &serde_json::Value, key: &str) -> Option<String> {
    v.get(key).and_then(|x| x.as_str()).map(str::to_owned)
}

/// What a scope is, in words, and its kind.
fn scope_words(
    scope: &serde_json::Value,
    titles: &BTreeMap<String, String>,
) -> (String, &'static str) {
    if let Some(id) = scope.get("item").and_then(|x| x.as_str()) {
        let title = titles
            .get(id)
            .cloned()
            .unwrap_or_else(|| "an item that is no longer in the vault".to_owned());
        return (audit_clean_text(&title, 120), "item");
    }
    if let Some(tag) = scope.get("tag").and_then(|x| x.as_str()) {
        return (
            format!("Every item tagged \"{}\"", audit_clean_text(tag, 64)),
            "tag",
        );
    }
    if let Some(name) = scope.get("name").and_then(|x| x.as_str()) {
        return (
            format!("The item called \"{}\"", audit_clean_text(name, 64)),
            "name",
        );
    }
    ("Every item in the vault".to_owned(), "vault")
}

/// The audit log's own `scope` text (`item:<hex>`, `tag:x`, `vault`) as words.
pub(super) fn audit_scope_words(
    label: &str,
    titles: &BTreeMap<String, String>,
) -> (String, Option<String>) {
    if let Some(id) = label.strip_prefix("item:") {
        let title = titles
            .get(id)
            .cloned()
            .unwrap_or_else(|| "an item that is no longer in the vault".to_owned());
        return (audit_clean_text(&title, 120), Some(title));
    }
    if let Some(tag) = label.strip_prefix("tag:") {
        return (
            format!("Every item tagged \"{}\"", audit_clean_text(tag, 64)),
            None,
        );
    }
    match label {
        "vault" => ("Every item in the vault".to_owned(), None),
        _ => ("An item chosen by name".to_owned(), None),
    }
}

fn mode_of(s: &str) -> (&'static str, &'static str) {
    let m = match s {
        "http" => GrantMode::Http,
        "reveal" => GrantMode::Reveal,
        _ => GrantMode::Run,
    };
    (how(m), m.as_str())
}

fn ttl_words(s: &str) -> &'static str {
    duration(match s {
        "once" => Ttl::Once,
        "15m" => Ttl::Min15,
        "session" => Ttl::Session,
        "1d" => Ttl::Day,
        _ => Ttl::UntilLock,
    })
}

impl Desk {
    /// The grants in force, and who answers agents.
    pub fn agents(&self) -> CmdRes<AgentsView> {
        let mode = self.broker_mode();
        let Some(broker) = self.broker().filter(|_| mode == Mode::Hosting) else {
            return Ok(AgentsView {
                mode,
                locked: false,
                grants: Vec::new(),
            });
        };
        // The broker's lock first, then the session's: the order everywhere (see `broker_host`).
        let list = broker.grants();
        let locked_broker = broker.is_locked();
        let titles = self.titles().unwrap_or_default();
        let grants = list["grants"]
            .as_array()
            .map(|all| {
                all.iter()
                    .map(|g| {
                        let exe = g["peer"]["exe"].as_str().unwrap_or("an unknown program");
                        let (what, scope) = scope_words(&g["scope"], &titles);
                        let (words, mode) = mode_of(g["mode"].as_str().unwrap_or("run"));
                        GrantRow {
                            id: g["id"].as_str().unwrap_or_default().to_owned(),
                            program: base(exe),
                            program_path: audit_clean_text(exe, 300),
                            says: str_of(g, "label").map(|l| audit_clean_text(&l, 100)),
                            what,
                            scope,
                            how: words,
                            mode,
                            duration: ttl_words(g["ttl"].as_str().unwrap_or("until-lock")),
                            seconds_left: g["expires_in"].as_u64(),
                        }
                    })
                    .collect()
            })
            .unwrap_or_default();
        Ok(AgentsView {
            mode,
            locked: locked_broker,
            grants,
        })
    }

    /// End one grant now. Resolves `false` when it had already ended on its own.
    pub fn agent_revoke(&self, id: &str) -> CmdRes<bool> {
        let broker = self.broker().ok_or_else(locked)?;
        match broker.revoke_grant(id) {
            Ok(()) => Ok(true),
            Err(Code::NoGrant) => Ok(false),
            Err(_) => Err(CmdError::new(
                "revoke_failed",
                "Could not end that approval, because the audit log could not be written. It is still in force; try again.",
            )),
        }
    }

    /// Lock the broker: every grant ends, and agents are told `locked` until the vault is unlocked again.
    pub fn agent_lock_broker(&self) -> CmdRes<()> {
        self.broker().ok_or_else(locked)?.lock_by_person();
        Ok(())
    }

    /// This device's audit log, verified, newest first.
    pub fn agent_audit(&self) -> CmdRes<AuditView> {
        let titles = self.titles()?;
        self.with_session(|inner| {
            let session = inner.session.as_ref().ok_or_else(locked)?;
            let path = audit::path_for(&session.vault).map_err(CmdError::from)?;
            let bytes = match std::fs::read(&path) {
                Ok(b) => b,
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => Vec::new(),
                Err(_) => {
                    return Err(CmdError::new(
                        "audit_unreadable",
                        "The audit log could not be read.",
                    ));
                }
            };
            let (chain, damaged_tail) = session.vault.read_audit_log(&bytes);
            let total = chain.records.len();
            let rows = chain
                .records
                .iter()
                .rev()
                .take(AUDIT_ROWS)
                .map(|r| {
                    let d = serde_json::Value::Object(r.d.clone());
                    let exe = d["peer"]["exe"].as_str();
                    let (what, item) = match d["scope"].as_str() {
                        Some(label) => {
                            let (w, i) = audit_scope_words(label, &titles);
                            (Some(w), i)
                        }
                        None => match d["item"].as_str() {
                            Some(id) => {
                                let t = titles.get(id).cloned().unwrap_or_else(|| {
                                    "an item that is no longer in the vault".to_owned()
                                });
                                (Some(audit_clean_text(&t, 120)), Some(t))
                            }
                            None => (None, None),
                        },
                    };
                    AuditRow {
                        seq: r.seq,
                        at_ms: r.t,
                        event: r.ev.clone(),
                        program: exe.map(base),
                        program_path: exe.map(|e| audit_clean_text(e, 300)),
                        what,
                        item,
                        host: str_of(&d, "host"),
                        field: str_of(&d, "field"),
                        mode: str_of(&d, "mode"),
                        reason: str_of(&d, "reason").map(|x| audit_clean_text(&x, 200)),
                        code: str_of(&d, "code"),
                    }
                })
                .collect();
            Ok(AuditView {
                verified: chain.first_bad.is_none(),
                broken_at: chain.first_bad,
                damaged_tail,
                total,
                rows,
            })
        })
    }
}
