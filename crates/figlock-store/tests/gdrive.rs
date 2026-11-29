//! Google Drive adapter behaviour that only a Drive-shaped provider can break: duplicate names, throttling,
//! token refresh and revocation, ambiguous creates, big uploads and hostile responses. The shared contract
//! lives in `contract.rs`.
#![cfg(feature = "gdrive")]

mod support;

use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::Duration;

use figlock_store::{BlobStore, GoogleDrive, MAX_BLOB_BYTES, StaticToken, StoreError, TokenSource};
use support::fake_drive::{FakeDrive, Feed};

fn drive(fake: &FakeDrive) -> GoogleDrive {
    GoogleDrive::with_endpoint(&fake.base, StaticToken("good-token".into()))
        .unwrap()
        .with_retry_delays(vec![Duration::from_millis(5); 3])
}

fn count(fake: &FakeDrive, method: &str, path_prefix: &str) -> usize {
    fake.state
        .lock()
        .unwrap()
        .requests
        .iter()
        .filter(|(m, p)| m == method && p.starts_with(path_prefix))
        .count()
}

#[test]
fn oldest_duplicate_wins_for_reads_and_list_and_delete_removes_all() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.plant("log/aa/00000001.op", b"first");
    fake.plant("log/aa/00000001.op", b"second");
    fake.plant("log/aa/00000002.op", b"other");

    assert_eq!(d.get("log/aa/00000001.op").unwrap(), b"first");
    let listed = d.list("log/aa/").unwrap();
    assert_eq!(listed.len(), 2, "a duplicate is listed once");
    assert_eq!(listed[0].size, 5, "and with the oldest copy's size");
    assert_eq!(
        d.put_new("log/aa/00000001.op", b"x"),
        Err(StoreError::Exists)
    );

    d.delete("log/aa/00000001.op").unwrap();
    assert_eq!(d.get("log/aa/00000001.op"), Err(StoreError::NotFound));
    assert_eq!(
        fake.names(),
        ["log/aa/00000002.op"],
        "no duplicate resurfaces"
    );
}

#[test]
fn files_with_foreign_names_are_ignored() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    d.put_new("vault.json", b"{}").unwrap();
    for name in [
        "Notes (copy).txt",
        "UPPER.op",
        "../escape",
        ".hidden",
        "a b",
    ] {
        fake.plant(name, b"junk");
    }
    let paths: Vec<_> = d.list("").unwrap().into_iter().map(|e| e.path).collect();
    assert_eq!(paths, ["vault.json"]);
}

#[test]
fn listing_follows_pages() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.state.lock().unwrap().page_size = 2;
    for i in 1..=7 {
        d.put_new(&format!("log/aa/{i:08}.op"), b"x").unwrap();
    }
    assert_eq!(d.list("log/aa/").unwrap().len(), 7);
}

struct Refreshing {
    calls: AtomicUsize,
    invalidations: Arc<AtomicUsize>,
}

impl TokenSource for Refreshing {
    fn access_token(&self) -> figlock_store::Result<String> {
        let n = self.calls.fetch_add(1, Ordering::SeqCst);
        // The first token is stale; anything after an invalidation is good.
        Ok(
            if self.invalidations.load(Ordering::SeqCst) == 0 && n == 0 {
                "stale"
            } else {
                "good-token"
            }
            .into(),
        )
    }
    fn invalidate(&self) {
        self.invalidations.fetch_add(1, Ordering::SeqCst);
    }
}

#[test]
fn an_expired_token_is_refreshed_once_and_the_call_succeeds() {
    let fake = FakeDrive::start();
    let inv = Arc::new(AtomicUsize::new(0));
    let d = GoogleDrive::with_endpoint(
        &fake.base,
        Refreshing {
            calls: AtomicUsize::new(0),
            invalidations: inv.clone(),
        },
    )
    .unwrap();
    d.put_new("vault.json", b"{}").unwrap();
    assert_eq!(d.get("vault.json").unwrap(), b"{}");
    assert_eq!(inv.load(Ordering::SeqCst), 1, "refreshed exactly once");
}

#[test]
fn a_revoked_token_is_unauthorized_not_a_loop_and_not_a_missing_vault() {
    let fake = FakeDrive::start();
    let d = GoogleDrive::with_endpoint(&fake.base, StaticToken("revoked".into())).unwrap();
    assert_eq!(d.get("vault.json"), Err(StoreError::Unauthorized));
    assert_eq!(d.put_new("vault.json", b"x"), Err(StoreError::Unauthorized));
    assert_eq!(d.list("").unwrap_err(), StoreError::Unauthorized);
    assert_eq!(d.delete("vault.json"), Err(StoreError::Unauthorized));
    assert!(fake.names().is_empty());
    assert!(
        fake.hits() <= 8,
        "two attempts per call at most, got {}",
        fake.hits()
    );
}

#[test]
fn throttling_and_server_errors_are_retried() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    d.put_new("vault.json", b"{}").unwrap();
    // 429, 503 and a 403 rate-limit reason, then success.
    fake.state.lock().unwrap().fail_next = vec![429, 503, 403];
    assert_eq!(d.get("vault.json").unwrap(), b"{}");
}

#[test]
fn persistent_failure_is_unavailable_not_notfound() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    d.put_new("vault.json", b"{}").unwrap();
    fake.state.lock().unwrap().fail_next = vec![503; 20];
    assert_eq!(d.get("vault.json"), Err(StoreError::Unavailable));
    assert_eq!(d.list("").unwrap_err(), StoreError::Unavailable);
}

#[test]
fn a_small_create_costs_one_upload_and_one_name_listing() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    d.put_new("log/aa/00000001.op", b"x").unwrap();
    let hits = fake.hits();
    assert_eq!(
        hits, 2,
        "the create and the check that we won, no lookup first"
    );
    assert_eq!(count(&fake, "POST", "/upload"), 1);
}

#[test]
fn a_refused_create_is_not_followed_by_a_listing() {
    let fake = FakeDrive::start();
    let d = GoogleDrive::with_endpoint(&fake.base, StaticToken("revoked".into())).unwrap();
    assert_eq!(d.put_new("vault.json", b"x"), Err(StoreError::Unauthorized));
    assert_eq!(count(&fake, "GET", "/drive/v3/files"), 0);
}

#[test]
fn a_create_whose_response_was_lost_is_not_repeated() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.state.lock().unwrap().lose_next_create_response = true;
    d.put_new("log/aa/00000001.op", b"once").unwrap();
    assert_eq!(fake.names(), ["log/aa/00000001.op"], "exactly one copy");
    assert_eq!(
        count(&fake, "POST", "/upload"),
        1,
        "the landed create was found by its nonce"
    );
    assert_eq!(d.get("log/aa/00000001.op").unwrap(), b"once");
}

#[test]
fn losing_a_create_race_to_another_client_reports_exists_and_leaves_one_copy() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.plant("log/aa/00000001.op", b"theirs");
    assert_eq!(
        d.put_new("log/aa/00000001.op", b"mine"),
        Err(StoreError::Exists)
    );
    assert_eq!(fake.names().len(), 1);
    assert_eq!(d.get("log/aa/00000001.op").unwrap(), b"theirs");
}

#[test]
fn big_blobs_use_a_resumable_session() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    let big: Vec<u8> = (0..6 * 1024 * 1024u32).map(|i| (i % 251) as u8).collect();
    d.put_new("snap/aa-00000001.snap", &big).unwrap();
    assert_eq!(d.get("snap/aa-00000001.snap").unwrap(), big);
    let bigger = vec![9u8; 7 * 1024 * 1024];
    d.put_replace("snap/aa-00000001.snap", &bigger).unwrap();
    assert_eq!(d.get("snap/aa-00000001.snap").unwrap(), bigger);
    assert_eq!(
        fake.state.lock().unwrap().max_multipart_seen,
        0,
        "nothing over 5 MiB went multipart"
    );
    assert_eq!(fake.names().len(), 1);
}

#[test]
fn an_upload_session_on_another_host_is_refused_and_never_sees_the_token() {
    let fake = FakeDrive::start();
    let evil = FakeDrive::start();
    fake.state.lock().unwrap().session_host = Some(evil.base.clone());
    let d = drive(&fake);
    let big = vec![1u8; 6 * 1024 * 1024];
    assert_eq!(
        d.put_new("snap/aa-00000001.snap", &big),
        Err(StoreError::Unavailable)
    );
    assert_eq!(
        evil.hits(),
        0,
        "the bearer token and the ciphertext stayed on the API host"
    );
}

#[test]
fn an_oversized_remote_file_is_refused_without_downloading_it() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.plant(
        "log/aa/00000001.op",
        &vec![0u8; MAX_BLOB_BYTES as usize + 1],
    );
    assert_eq!(d.get("log/aa/00000001.op"), Err(StoreError::TooLarge));
    assert_eq!(
        count(&fake, "GET", "/drive/v3/files/"),
        0,
        "no download was attempted"
    );
}

#[test]
fn only_the_app_data_folder_is_touched() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    d.put_new("vault.json", b"{}").unwrap();
    d.put_replace("vault.json", b"{ }").unwrap();
    d.list("").unwrap();
    // The fake asserts `spaces=appDataFolder` on every listing and `parents=[appDataFolder]` on every
    // create; reaching here means neither was violated.
    assert!(count(&fake, "GET", "/drive/v3/files") >= 2);
}

#[test]
fn reading_a_listed_blob_takes_one_request() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    for i in 1..=3 {
        d.put_new(&format!("log/aa/{i:08}.op"), b"x").unwrap();
    }
    d.list("log/aa/").unwrap();
    let before = fake.hits();
    for i in 1..=3 {
        assert_eq!(d.get(&format!("log/aa/{i:08}.op")).unwrap(), b"x");
    }
    assert_eq!(
        fake.hits() - before,
        3,
        "no per-file name lookup after a listing"
    );
}

#[test]
fn a_stale_listing_never_returns_old_or_wrong_data() {
    let fake = FakeDrive::start();
    let (mine, other) = (drive(&fake), drive(&fake));
    mine.put_new("vault.json", b"v1").unwrap();
    mine.list("").unwrap();

    // Another client replaces the content in place, then deletes and recreates another path.
    other.put_replace("vault.json", b"v2").unwrap();
    assert_eq!(
        mine.get("vault.json").unwrap(),
        b"v2",
        "same id, current bytes"
    );

    other.put_new("inbox/r1.req", b"first").unwrap();
    mine.list("").unwrap();
    other.delete("inbox/r1.req").unwrap();
    assert_eq!(
        mine.get("inbox/r1.req"),
        Err(StoreError::NotFound),
        "deleted file is not served"
    );
    other.put_new("inbox/r1.req", b"second").unwrap();
    assert_eq!(
        mine.get("inbox/r1.req").unwrap(),
        b"second",
        "a new file under the old name"
    );

    // This client's own writes drop its shortcut.
    mine.list("").unwrap();
    mine.delete("inbox/r1.req").unwrap();
    assert_eq!(mine.get("inbox/r1.req"), Err(StoreError::NotFound));
    mine.put_replace("vault.json", b"v3").unwrap();
    assert_eq!(mine.get("vault.json").unwrap(), b"v3");
}

#[test]
fn the_account_email_comes_from_the_about_call_and_hostile_values_are_dropped() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.state.lock().unwrap().account_email = Some("person@example.com".into());
    assert_eq!(
        d.account_email().unwrap().as_deref(),
        Some("person@example.com")
    );
    assert_eq!(count(&fake, "GET", "/drive/v3/about"), 1);

    // No email in the answer, or text that is not an address (it would be printed to a terminal).
    for odd in [
        None,
        Some("no-at-sign"),
        Some("a@b"),
        Some("a@b.c\u{1b}[31m"),
        Some("@x.com"),
    ] {
        fake.state.lock().unwrap().account_email = odd.map(str::to_owned);
        assert_eq!(d.account_email().unwrap(), None, "{odd:?}");
    }

    // A refused token is an error, not a missing address.
    let stranger = GoogleDrive::with_endpoint(&fake.base, StaticToken("bad".into()))
        .unwrap()
        .with_retry_delays(vec![Duration::from_millis(5); 3]);
    assert_eq!(stranger.account_email(), Err(StoreError::Unauthorized));
}

// ---- the changes feed (FIG-283, ADR-0052) ---------------------------------------------------------------

fn exact(fake: &FakeDrive, method: &str, path: &str) -> usize {
    fake.state
        .lock()
        .unwrap()
        .requests
        .iter()
        .filter(|(m, p)| m == method && p == path)
        .count()
}

fn requests_since_forgot(fake: &FakeDrive) -> usize {
    fake.state.lock().unwrap().requests.len()
}

fn forget_requests(fake: &FakeDrive) {
    fake.state.lock().unwrap().requests.clear();
}

fn paths(d: &GoogleDrive) -> Vec<String> {
    d.list("").unwrap().into_iter().map(|e| e.path).collect()
}

#[test]
fn an_unchanged_vault_costs_one_small_request() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    for i in 1..=5 {
        fake.plant(&format!("log/aa/{i:08}.op"), b"x");
    }
    assert_eq!(paths(&d).len(), 5);
    assert_eq!(
        exact(&fake, "GET", "/drive/v3/files"),
        1,
        "the first sync lists everything"
    );

    forget_requests(&fake);
    assert_eq!(paths(&d).len(), 5);
    assert_eq!(paths(&d).len(), 5);
    assert_eq!(
        exact(&fake, "GET", "/drive/v3/files"),
        0,
        "no full listing again"
    );
    assert_eq!(
        exact(&fake, "GET", "/drive/v3/changes"),
        2,
        "one feed request per sync"
    );
    assert_eq!(requests_since_forgot(&fake), 2, "and nothing else");
}

#[test]
fn changes_made_elsewhere_show_up_and_deletions_go() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.plant("vault.json", b"{}");
    fake.plant("log/aa/00000001.op", b"one");
    assert_eq!(paths(&d), ["log/aa/00000001.op", "vault.json"]);

    // Another device adds an op, rewrites the vault file and deletes nothing yet.
    let other = drive(&fake);
    other.put_new("log/aa/00000002.op", b"two!").unwrap();
    other.put_replace("vault.json", b"{\"v\":2}").unwrap();
    let listed = d.list("").unwrap();
    assert_eq!(listed.len(), 3);
    assert_eq!(
        listed.iter().find(|e| e.path == "vault.json").unwrap().size,
        7,
        "a rewritten file shows its new size"
    );
    assert_eq!(d.get("log/aa/00000002.op").unwrap(), b"two!");

    other.delete("log/aa/00000001.op").unwrap();
    assert_eq!(paths(&d), ["log/aa/00000002.op", "vault.json"]);
    assert_eq!(d.get("log/aa/00000001.op"), Err(StoreError::NotFound));
    assert_eq!(
        exact(&fake, "GET", "/drive/v3/changes"),
        2,
        "one feed request for each of the two listings after the first"
    );
}

#[test]
fn our_own_writes_are_replayed_by_the_feed_without_harm() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    assert!(paths(&d).is_empty());
    d.put_new("log/aa/00000001.op", b"mine").unwrap();
    d.put_replace("vault.json", b"{}").unwrap();
    assert_eq!(paths(&d), ["log/aa/00000001.op", "vault.json"]);
    d.delete("log/aa/00000001.op").unwrap();
    assert_eq!(paths(&d), ["vault.json"]);
    forget_requests(&fake);
    assert_eq!(
        paths(&d),
        ["vault.json"],
        "and then there is nothing left to replay"
    );
    assert_eq!(requests_since_forgot(&fake), 1);
}

#[test]
fn the_feed_is_followed_across_pages() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    assert!(paths(&d).is_empty());
    fake.state.lock().unwrap().page_size = 2;
    for i in 1..=7 {
        fake.plant(&format!("log/aa/{i:08}.op"), b"x");
    }
    forget_requests(&fake);
    assert_eq!(paths(&d).len(), 7);
    assert_eq!(exact(&fake, "GET", "/drive/v3/changes"), 4);
    forget_requests(&fake);
    assert_eq!(paths(&d).len(), 7);
    assert_eq!(
        exact(&fake, "GET", "/drive/v3/changes"),
        1,
        "the token moved to the end of the feed"
    );
}

#[test]
fn duplicates_still_resolve_to_the_oldest_copy_through_the_feed() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.plant("log/aa/00000001.op", b"first");
    assert_eq!(d.list("").unwrap()[0].size, 5);
    fake.plant("log/aa/00000001.op", b"second-copy");
    let listed = d.list("").unwrap();
    assert_eq!(listed.len(), 1);
    assert_eq!(
        listed[0].size, 5,
        "a later duplicate never replaces the oldest"
    );
    assert_eq!(d.get("log/aa/00000001.op").unwrap(), b"first");
}

#[test]
fn a_refused_token_falls_back_to_a_full_listing_and_recovers() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.plant("vault.json", b"{}");
    assert_eq!(paths(&d), ["vault.json"]);
    fake.plant("log/aa/00000001.op", b"x");

    fake.state.lock().unwrap().feed = Feed::TokenGone;
    forget_requests(&fake);
    assert_eq!(
        paths(&d),
        ["log/aa/00000001.op", "vault.json"],
        "the answer is still right"
    );
    assert_eq!(exact(&fake, "GET", "/drive/v3/files"), 1);
    assert_eq!(exact(&fake, "GET", "/drive/v3/changes/startPageToken"), 1);

    fake.state.lock().unwrap().feed = Feed::Honest;
    forget_requests(&fake);
    assert_eq!(paths(&d).len(), 2);
    assert_eq!(
        exact(&fake, "GET", "/drive/v3/files"),
        0,
        "the new token works again"
    );
}

#[test]
fn a_feed_that_is_not_a_feed_falls_back_to_a_full_listing() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.plant("vault.json", b"{}");
    assert_eq!(paths(&d).len(), 1);
    fake.state.lock().unwrap().feed = Feed::Garbage;
    fake.plant("log/aa/00000001.op", b"x");
    assert_eq!(paths(&d).len(), 2);
}

#[test]
fn a_feed_that_never_ends_is_an_error_not_a_hang() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    assert!(paths(&d).is_empty());
    fake.state.lock().unwrap().feed = Feed::Endless;
    assert_eq!(d.list(""), Err(StoreError::Unavailable));
    // The index is kept, so once the provider behaves the next sync is cheap again.
    fake.state.lock().unwrap().feed = Feed::Honest;
    forget_requests(&fake);
    assert!(paths(&d).is_empty());
    assert_eq!(exact(&fake, "GET", "/drive/v3/files"), 0);
}

#[test]
fn a_failed_feed_request_is_reported_and_keeps_the_index() {
    let fake = FakeDrive::start();
    let d = drive(&fake);
    fake.plant("vault.json", b"{}");
    assert_eq!(paths(&d).len(), 1);
    fake.state.lock().unwrap().fail_next = vec![503; 4];
    assert_eq!(d.list(""), Err(StoreError::Unavailable));
    forget_requests(&fake);
    assert_eq!(paths(&d).len(), 1);
    assert_eq!(
        exact(&fake, "GET", "/drive/v3/files"),
        0,
        "no full listing was needed to recover"
    );

    // A revoked sign-in is still reported as such, not turned into a rebuild.
    fake.state.lock().unwrap().token = "other".into();
    assert_eq!(d.list(""), Err(StoreError::Unauthorized));
}

#[test]
fn the_index_survives_a_restart_in_its_file() {
    let fake = FakeDrive::start();
    let dir = tempfile::tempdir().unwrap();
    let file = dir.path().join("sub").join("drive-index.json");
    fake.plant("vault.json", b"{}");
    fake.plant("log/aa/00000001.op", b"x");
    assert_eq!(paths(&drive(&fake).with_index_file(&file)).len(), 2);

    // Something changes while no process is running.
    fake.plant("log/aa/00000002.op", b"y");
    forget_requests(&fake);
    let again = drive(&fake).with_index_file(&file);
    assert_eq!(
        paths(&again).len(),
        3,
        "the change since the last run is seen"
    );
    assert_eq!(
        exact(&fake, "GET", "/drive/v3/files"),
        0,
        "without listing everything"
    );
    assert_eq!(exact(&fake, "GET", "/drive/v3/changes"), 1);

    // A command that finds nothing new is a single request, run after run.
    forget_requests(&fake);
    assert_eq!(paths(&drive(&fake).with_index_file(&file)).len(), 3);
    assert_eq!(requests_since_forgot(&fake), 1);
}

#[test]
fn a_damaged_or_hostile_index_file_is_ignored_not_trusted() {
    let fake = FakeDrive::start();
    let dir = tempfile::tempdir().unwrap();
    let file = dir.path().join("drive-index.json");
    fake.plant("vault.json", b"{}");
    let good = {
        assert_eq!(paths(&drive(&fake).with_index_file(&file)).len(), 1);
        std::fs::read_to_string(&file).unwrap()
    };
    let hostile = [
        "not json".to_owned(),
        String::new(),
        good.replace("\"v\":1", "\"v\":99"),
        good.replace("vault.json", "../escape"),
        good.replace("\"token\":\"", "\"token\":\"a b/"),
        r#"{"v":1,"token":"1","built":0,"files":[{"id":"x/y","name":"vault.json","size":1,"created":"c"}]}"#.to_owned(),
    ];
    for bad in hostile {
        std::fs::write(&file, &bad).unwrap();
        forget_requests(&fake);
        assert_eq!(
            paths(&drive(&fake).with_index_file(&file)),
            ["vault.json"],
            "{bad}"
        );
        assert_eq!(
            exact(&fake, "GET", "/drive/v3/files"),
            1,
            "a full listing replaced it: {bad}"
        );
    }
}

#[test]
fn an_index_older_than_a_day_is_listed_in_full_again() {
    let fake = FakeDrive::start();
    let dir = tempfile::tempdir().unwrap();
    let file = dir.path().join("drive-index.json");
    fake.plant("vault.json", b"{}");
    assert_eq!(paths(&drive(&fake).with_index_file(&file)).len(), 1);
    let old = std::fs::read_to_string(&file).unwrap();
    let built = old
        .split("\"built\":")
        .nth(1)
        .unwrap()
        .split([',', '}'])
        .next()
        .unwrap()
        .to_owned();
    std::fs::write(
        &file,
        old.replace(&format!("\"built\":{built}"), "\"built\":1"),
    )
    .unwrap();
    forget_requests(&fake);
    assert_eq!(paths(&drive(&fake).with_index_file(&file)).len(), 1);
    assert_eq!(exact(&fake, "GET", "/drive/v3/files"), 1);
    assert_eq!(exact(&fake, "GET", "/drive/v3/changes"), 0);
}
