# ADR-0056: A keychain item is moved to the team access list when it is read

- Status: Accepted
- Date: 2026-12-22
- Decision: D56 in `docs/decisions.md`
- Amends: ADR-0031
- Task: FIG-430

## Context

ADR-0031 made new keychain items (device keys, Secret Key, quick unlock key) readable by any app of our team, so
the signed CLI and the signed desktop app share them without a prompt. It fixed older items only "on the next
write". A read never writes, so a Mac with older items kept seeing the "FigLock wants to use your confidential
information" password prompt on every unlock. On a real login keychain (FIG-430) 14 FigLock items were found:
the oldest carry only `cdhash:<one development binary>` in their partition list, and the signed release app is
prompted for each of them. Some newer items list the team plus extra `cdhash:` entries added by local builds.

## Decision

- **A successful read of a FigLock keychain item checks its partition list** (reading an access list needs no
  prompt). If the running binary is signed by a team and the list has no `teamid:<that team>` entry, the item is
  rewritten through the shared-access writer from ADR-0031, with the secret just read.
- **Best effort, and never lossy.** The rewrite deletes the old item before adding the new one, so after it the
  item is read back when the rewrite reports a failure; if it is gone or holds a different secret, the secret
  just read is written back with the default list. A successful rewrite is not read back (see Consequences).
  The read succeeds either way.
- **At most one attempt per item per process** (a set keyed by service and account), so a failed or declined
  rewrite does not raise the prompt again on every later read.
- **Unsigned and ad-hoc builds never migrate:** they have no team to write, so rewriting would only loop.
- **A denied prompt cannot be migrated.** The person allows the one prompt on the old item (Always Allow is not
  needed); after that the item is on the team list and never prompts again.
- Extra `cdhash:` entries next to the team entry are harmless and left alone.
- No change to crypto, the vault format or the device list.

## Alternatives considered

- **Rewrite on every read:** deletes and re-adds items constantly and can prompt on the delete.
- **Tell people to delete old items by hand:** works, but only after they have been prompted repeatedly.
- **Leave it to the next write:** the status quo; a device that only unlocks never writes.

## Consequences

- The first read of an old item with a signed build still prompts (macOS shows the password dialog twice for
  that one read), then never again. Measured on a real login keychain (FIG-430): the read costs 2 prompts, the
  access-list read and the rewrite add none, and a read-back after a successful rewrite added 1 more, so it
  now runs only when the rewrite reports a failure (to restore a lost item).
- One extra access-list read per keychain read. Measured as negligible next to the keychain read itself.
