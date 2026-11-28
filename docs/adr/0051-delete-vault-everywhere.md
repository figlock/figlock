# ADR-0051: Delete the vault everywhere is a separate, typed action next to removing it from this device

- Status: Accepted
- Date: 2026-11-29
- Decision: D51 in `docs/decisions.md`
- Amends: ADR-0035

## Context

Settings on the iPhone (and the recovery screens on the Mac and the CLI's `forget`) offer to remove the vault from
this device: its keys and config go, and the vault stays in Google Drive, iCloud Drive and any sync folder
(ADR-0026). ADR-0035 added a deliberate, typed deletion of the Google Drive copy, but a person who is done with
FigLock still has to delete the Drive copy, find and empty their iCloud Drive and other sync folders, remove the
local folder, sign out of Google and remove the device, each in a different place. ADR-0035 also said the local
vault is never deleted. FIG-310 asks for one action that removes the vault from everywhere, offered next to the
existing "remove from this device".

## Decision

1. **Two actions, worded apart, in Settings on the Mac and the iPhone, and as two commands in the CLI:**
   - *Remove from this Mac / iPhone / device* (`figlock forget`): forgets this device's config, keys, Secret Key
     and quick unlock entries. Every stored copy and every other device is untouched. Unchanged.
   - *Delete everywhere* (Mac and iPhone Settings, `figlock delete-everywhere`): permanently deletes the vault from
     Google Drive, every iCloud Drive and other sync folder, and this device's local folder, then forgets this
     device as above and signs out of Google.
2. **Hard to do by accident.** The window says exactly what goes, names each place, and keeps its button off until
   the person types `delete vault everywhere` (case and surrounding spaces ignored). The phrase is checked again in
   the shared core and the CLI, so no client can skip it. The CLI asks for the phrase at a terminal and takes
   `--confirm "<phrase>"` for scripts; with neither it refuses. It is a different phrase from ADR-0035's.
3. **Nothing is deleted unless every place can be checked first.** The core lists every remote and compares each
   remote's `vault.json` `vault_id` with this device's. A remote that cannot be reached, is signed out, cannot be
   opened or holds a different vault stops the whole action with nothing deleted anywhere (`SignIn`, `Offline`,
   `ForeignVault`, folder unavailable). A remote that is empty is skipped. The person can turn a failing place off
   in Sync and try again.
4. **Order makes it repeatable.** Remotes are emptied first, each with `vault.json` last and a listing check
   (ADR-0035 decision 2), then the local folder the same way, then this device is forgotten (Secret Key and quick
   unlock entries, sync state, Google sign-in revoked, config last). A run that fails half way leaves this device
   able to run it again, because the local `vault.json` and the config are removed last.
5. **Files outside FigLock's are never touched.** Only the files FigLock stores (`vault.json`, `devices/`, `log/`,
   `snap/`, `inbox/` and the like, whatever the store lists) are deleted. A folder is removed only if it is then
   empty; a sync folder is left in place so that other devices do not read its absence as iCloud Drive being off.
6. **No sync during the deletion.** The Mac and CLI take the sync lock, the iPhone marks every remote as running,
   so a sync cannot upload files back while they are deleted.
7. **Other devices** find the vault missing on their next sync and ask before uploading it again
   (`RemoteLost`, ADR-0035 decision 7). Deleting everywhere does not and cannot revoke a device that is offline; a
   device that still holds a copy can restore it only if its person says yes.
8. **Agents never run it.** `skill/SKILL.md` lists it with `figlock forget` among the commands an agent must not
   run for the user. It needs no unlock and no Touch ID, like ADR-0035, because it deletes ciphertext only; the
   typed phrase is the confirmation.

No crypto, file format or sync-algorithm change: the sync algorithm stays a set union with no mirrored deletes;
this is a separate, explicit operation, implemented once in `figlock-sync` (`delete_everywhere`) and used by the
CLI and Mac through `figlock-session` and by the iPhone through the FFI (`delete_vault_everywhere`).

## Consequences

- Anyone with the unlocked phone or Mac, or a shell with a Google sign-in, can delete the vault after typing a
  phrase. That is the same power ADR-0035 gave over the Drive copy and Google gives over hidden app data, and
  it now extends to the local copy. A person who wants a safety net exports first (Settings, Export).
- A vault that exists only on this device and has no remote is deleted with it: the dialog says so, and an
  export is the way out.
- Tests: the core deletes every remote and the local copy, needs the exact phrase, stops before any delete for a
  foreign or unreachable remote and refuses without a local vault (`crates/figlock-sync/src/lib.rs`); the FFI
  does the same through foreign stores (`crates/figlock-ffi/tests/sync.rs`); the CLI refuses without the phrase
  and removes everything with it (`crates/figlock-cli/tests/cli.rs`); the Mac core refuses without the phrase,
  removes folders and config (`apps/desktop/src-tauri/src/desk/remove_vault_tests.rs`); the Mac dialog and its
  states (`apps/desktop/src/RemoveVault.test.ts`, `apps/desktop/e2e/remove-vault.spec.ts`); the iPhone
  coordinator (`RemoteCoordinatorTests.swift`).

## Alternatives considered

- **One action with a checkbox "also delete everywhere":** rejected: the safe action and the irreversible one must
  not share a button.
- **Delete each place best effort and report:** rejected: a half-deleted vault whose Drive copy is gone but whose
  iCloud copy is not is the worst state to leave; checking every place first avoids it.
- **Require an unlock or Touch ID:** rejected, as in ADR-0035: the action deletes ciphertext, and a person who
  lost their password is exactly who may need it.
- **Revoke other devices too:** rejected: it needs an unlock and an online vault, and the vault is being deleted.
