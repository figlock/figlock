# ADR-0052: Drive sync follows the changes feed

- Status: Accepted
- Date: 2026-11-29
- Decision: D52 in `docs/decisions.md`
- Amends: `sync.md` 10
- Task: FIG-283 (follow-up to ADR-0047)

## Context

Every sync listed the whole Drive appDataFolder, so a sync that found nothing new still took about three seconds
and several requests, and the app polls every 15 seconds. ADR-0047 left this open: no event reaches us when another
device writes to Drive, so the poll stays, but the poll can be made cheap.

## Decision

1. **The Drive adapter keeps an index.** It holds every file it has seen (id, name, size, created time, nonce) and
   the Drive changes-feed page token the index is current to. `list` asks the feed (`changes.list`, space
   `appDataFolder`) what changed since the token, applies it, and answers from the index. An unchanged vault is one
   small request. Changes are applied by file id, so replaying our own writes, or the same change twice, is harmless.
2. **The index is rebuilt from a full listing** (after taking a fresh start token, so nothing during the listing is
   missed) when there is none, when the feed refuses the token (400, 404, 410), when the feed answers something
   that is not a feed, and at least once a day. A request that fails (offline, throttled, signed out) is reported as
   such and keeps the index. A feed that never ends is `Unavailable` after the same page bound as a listing.
3. **The index is kept in a file** so a one-shot CLI command, the next launch of an app and an iOS sync that builds a
   new store each time are as cheap as one in the same process. The file holds names, sizes and ids only (what the
   storage provider already sees), is written through a temporary file, and is validated on load like any Drive
   answer; a damaged one is ignored. It belongs to one Google account: signing in, signing out and forgetting the
   grant delete it (CLI and desktop: `drive-index.json` in the config folder; iOS: Application Support).
4. **Lookups that decide something stay authoritative.** `put_new`, `put_replace`, `delete` and `get` still look a
   name up in Drive itself; only the listing is incremental. The sync engine and the `BlobStore` contract do not
   change, and the sync rules and test vectors do not change.

## Consequences

- A sync with nothing new is one request, on iOS, desktop and CLI alike.
- A file that Drive reports late shows up one sync later, as an eventually complete listing already allows.
- The worst a wrong index can do is delay a file until the next full listing; blobs are authenticated ciphertext,
  so a tampered index file cannot make the engine accept anything it would not accept from Drive.
