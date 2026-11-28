//! The Agents page's data (FIG-289), against a real broker and a real audit log (see `tests.rs` for how
//! scenarios run).

use std::collections::BTreeMap;

use figlock_broker::approve::{ApprovalRequest, Approver, Decision};
use figlock_broker::peer::PeerId;
use figlock_broker::server::Dispatch;

use super::device_tests::unlocked;
use super::items::ItemDraft;
use super::tests::scenario_in;
use super::*;

fn scenario(name: &str) {
    scenario_in("agents_tests", name);
}

struct AllowAll;

impl Approver for AllowAll {
    fn approve(&self, _: &ApprovalRequest, _: Duration) -> Decision {
        Decision::Allow
    }
}

fn agent() -> PeerId {
    PeerId {
        uid: figlock_broker::peer::my_uid(),
        pid: Some(4242),
        exe: Some("/opt/agent/bin/deploy-bot".into()),
        parents: vec!["/bin/zsh".into()],
    }
}

fn ask(hub: &figlock_broker::hub::Hub, line: &str) -> serde_json::Value {
    serde_json::from_str(&hub.handle(&agent(), line, &|| true).line).unwrap()
}

fn draft(fields: &[(&str, &str)]) -> ItemDraft {
    ItemDraft {
        fields: fields
            .iter()
            .map(|(f, v)| ((*f).to_owned(), (*v).to_owned()))
            .collect::<BTreeMap<_, _>>(),
        clear: Vec::new(),
        add_files: Vec::new(),
        remove_files: Vec::new(),
    }
}

#[test]
fn audit_scope_labels_read_as_what_they_allow() {
    let none = BTreeMap::new();
    let words = |l: &str| agents::audit_scope_words(l, &none).0;
    assert_eq!(words("vault"), "Every item in the vault");
    assert_eq!(words("title"), "An item chosen by name");
    assert_eq!(words("tag:work"), "Every item tagged \"work\"");
}

#[test]
fn grants_are_listed_by_title_revoked_at_once_and_the_audit_log_is_read_and_checked() {
    scenario("agents_inner");
}

#[test]
#[ignore = "runs as a child of the test above"]
fn agents_inner() {
    *super::broker_host::TEST_APPROVER.lock().unwrap() = Some(|| Box::new(AllowAll));
    let d = Desk::with(KdfParams::FLOOR, Duration::from_secs(300), Duration::ZERO);
    let hub = d.host_for_test();
    unlocked(&d);

    let secret = "sk_live_NEVER_SHOWN_0123456789";
    let item = d
        .add_item(
            "token",
            draft(&[
                ("title", "Stripe key"),
                ("provider", "Stripe"),
                ("token", secret),
            ]),
        )
        .unwrap();
    let grant = |scope: &str, mode: &str, ttl: &str| {
        let r = ask(
            &hub,
            &format!(
                r#"{{"v":1,"id":"g","op":"grant.request","scope":{scope},"mode":"{mode}","ttl":"{ttl}","label":"deploy bot","reason":"ship it"}}"#
            ),
        );
        assert_eq!(r["ok"], true, "{r}");
        r["grant"]["token"].as_str().unwrap().to_owned()
    };
    let token = grant(&format!(r#"{{"item":"{item}"}}"#), "run", "until-lock");
    grant(r#"{"vault":true}"#, "run", "15m");

    // The list names the item by its title and the program by its checked name. No token, no secret.
    let v = d.agents().unwrap();
    assert_eq!(v.mode, super::broker_host::Mode::Hosting);
    assert!(!v.locked);
    assert_eq!(v.grants.len(), 2);
    let stripe = v.grants.iter().find(|g| g.scope == "item").unwrap();
    assert_eq!(stripe.what, "Stripe key");
    assert_eq!(stripe.program, "deploy-bot");
    assert_eq!(stripe.program_path, "/opt/agent/bin/deploy-bot");
    assert_eq!(stripe.says.as_deref(), Some("deploy bot"));
    assert_eq!(stripe.mode, "run");
    assert_eq!(stripe.seconds_left, None);
    let all = v.grants.iter().find(|g| g.scope == "vault").unwrap();
    assert_eq!(all.what, "Every item in the vault");
    assert!(all.seconds_left.is_some_and(|s| s <= 900 && s > 0));
    let shown = serde_json::to_string(&v).unwrap();
    assert!(!shown.contains(&token), "a token must never be listed");
    assert!(!shown.contains(secret));

    // Revoke ends the grant at once: the agent's next use is refused.
    let use_line = format!(
        r#"{{"v":1,"id":"u","op":"run.env","token":"{token}","item":"{item}","vars":{{"GH_TOKEN":"token"}}}}"#
    );
    assert_eq!(
        ask(&hub, &use_line)["ok"],
        true,
        "the grant works before it is revoked"
    );
    assert!(d.agent_revoke(&stripe.id).unwrap());
    assert_eq!(d.agents().unwrap().grants.len(), 1);
    let refused = ask(&hub, &use_line);
    assert!(
        matches!(
            refused["error"]["code"].as_str(),
            Some("no_grant" | "expired")
        ),
        "{refused}"
    );
    // Revoking one that already ended is not an error.
    assert!(!d.agent_revoke(&stripe.id).unwrap());

    // The audit log: verified, newest first, in words, and without any secret or token.
    let log = d.agent_audit().unwrap();
    assert!(log.verified && log.broken_at.is_none() && !log.damaged_tail);
    assert_eq!(log.total, log.rows.len());
    assert!(log.rows.windows(2).all(|w| w[0].seq > w[1].seq));
    // Newest first: the refused use after the revoke, then the revoke.
    assert_eq!(log.rows[0].event, "use.refused");
    assert_eq!(log.rows[1].event, "grant.revoked");
    assert!(log.rows.iter().any(|r| r.event == "grant.approved"
        && r.item.as_deref() == Some("Stripe key")
        && r.program.as_deref() == Some("deploy-bot")));
    let text = serde_json::to_string(&log).unwrap();
    assert!(!text.contains(&token) && !text.contains(secret));

    // Lock the broker: every grant ends and agents are told so, while the window stays unlocked.
    d.agent_lock_broker().unwrap();
    let v = d.agents().unwrap();
    assert!(v.locked && v.grants.is_empty());
    assert_eq!(
        ask(&hub, r#"{"v":1,"id":"s","op":"status"}"#)["locked"],
        true
    );
    assert_eq!(d.state().unwrap().phase, "unlocked");

    // A log that fails verification is shown as such: the rows stop before the bad record.
    let before = d.agent_audit().unwrap();
    let path = {
        let inner = d.inner();
        let vault = &inner.session.as_ref().unwrap().vault;
        figlock_broker::audit::path_for(vault).unwrap()
    };
    let mut bytes = std::fs::read(&path).unwrap();
    let last = bytes.len() - 1;
    bytes[last] ^= 0xff;
    std::fs::write(&path, bytes).unwrap();
    let broken = d.agent_audit().unwrap();
    assert!(!broken.verified, "a damaged record must not verify");
    assert_eq!(broken.broken_at, Some(before.total as u64));
    assert_eq!(broken.total, before.total - 1);
}
