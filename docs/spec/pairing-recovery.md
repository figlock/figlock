# FigLock pairing and recovery specification

Status: draft v1 (FIG-18). Defines how a new device joins a vault, what the Secret Key contains, every
supported recovery path and the optional Recovery Key, and how a device is revoked.
Keys and primitives are in `crypto.md`; storage layout and sync in `sync.md`.

The words MUST, SHOULD and MAY are used as in RFC 2119.

## 1. Principles

- With no server, **nobody can reset a forgotten password for the user**, not us, not the storage provider.
  Recovery is therefore designed in, and the product says plainly which losses are recoverable.
- A device that holds the password and the Secret Key is authorised by definition; pairing is a
  convenience that moves the Secret Key to a new device without typing it, not a gate that grants keys.
- Recovery paths are few, each is tested end to end, and each ends with the old credentials invalidated.

## 2. Terms

| Term | Meaning |
| ---- | ------- |
| Trusted device `T` | a device that is paired, unlocked and holds the vault key in memory |
| New device `N` | the device being added |
| Invite | a one-time, short-lived offer created on `T`, shown as a short code and QR |
| Secret Key | printable document holding the Secret Key and how to use it |
| Recovery Key `RK` | optional asymmetric key pair that can unwrap the Vault Key when the password is lost |

## 3. Device pairing

### 3.1 What `N` needs

To open the vault `N` needs three things: access to the storage (the same Google Drive account, folder or
sync service), the password (typed by the user), and the Secret Key. Pairing delivers the third.
Alternatively the user types the Secret Key from the downloaded copy and skips pairing (section 3.5).

### 3.2 Flow (online, with a trusted device)

```
T (unlocked)                         storage                         N (new)
1. user taps "Add a device"
   T makes invite secret s (100 bit),
   ephemeral X25519 pair (Et)
   writes inbox/<invite_id>.inv ───►
   shows code and QR (carries s)
                                                                  2. user chooses "Add this device",
                                                                     scans or types the code
                                                                     N derives invite_id from s,
                                                                     reads .inv, makes keys
                                                                     and ephemeral En
                                         ◄─── writes inbox/<invite_id>.req
3. T reads .req, derives K, opens it.
   T shows "Add 'Work MacBook'?" and
   the new device's key fingerprint
   user confirms with biometrics
   T writes devices/<N>.json (signed
   by the authority key) and
   inbox/<invite_id>.resp ────────►
   T deletes .inv, later .req/.resp
                                                                  4. N reads .resp, opens it, gets
                                                                     the Secret Key and device record.
                                                                     User types the password.
                                                                     N derives AUK, unwraps VK,
                                                                     verifies the device record.
                                                                     N stores keys, deletes the files.
```

### 3.3 Cryptography of the invite

```
s          = 100 random bits, shown as 5 groups of 4 Crockford base32 characters: XXXX-XXXX-XXXX-XXXX-XXXX
             (as bytes: the 100-bit big-endian integer in 13 bytes, top 4 bits zero; this is what HKDF uses)
invite_id  = HKDF(s, salt = vault_id, info = "figlock/v1/invite-id", L = 16)    # hex in the file name
```

1. `T` writes `inbox/<invite_id>.inv` (plaintext, public): a JSON object with exactly the members
   `{"v": 1, "vault_id": hex, "invite_id": hex, "et_pub": hex, "expires_at": unix ms}`.
2. `N` derives `invite_id` from `s`, reads the `.inv`, generates its device keys and an ephemeral `En`, and
   computes
   ```
   shared = X25519(En_priv, Et_pub)
   K_req  = HKDF(ikm = shared || s, salt = invite_id, info = "figlock/v1/invite-req", L = 32)
   K_resp = HKDF(ikm = shared || s, salt = invite_id, info = "figlock/v1/invite-resp", L = 32)
   ```
3. `N` writes `inbox/<invite_id>.req` = `En_pub || seal(K_req, cbor({device_id, device_name, sign_pub,
   agree_pub[, replaces]}), aad("invite-req", vault_id, invite_id))`. `replaces` (16 bytes, optional, ADR-0044
   amendment) is the id `N` had before it was removed from this vault; `T` copies it into the device record.
   `device_id` is the 16 random bytes `N` chose for itself, so that `T` can write `devices/<device_id>.json` and `N` can check the response against it.
4. `T` reads it, derives the same keys from `En_pub`, `Et_priv` and `s`, opens the request and shows the
   device name and the fingerprint of `sign_pub` to the user. The fingerprint is
   `Crockford(SHA-256("figlock/v1/device-fingerprint" || 0x00 || sign_pub)[0..10])`: 16 characters shown as
   four groups of four, and `N` shows the same string on its own screen so the user can compare them.
5. On approval `T` writes the signed device record (`crypto.md` 7.4) and
   `inbox/<invite_id>.resp = seal(K_resp, cbor({secret_key, device_id}), aad("invite-resp", vault_id,
   invite_id))`.

Properties:

- The request and response plaintexts are CBOR maps with exactly the members named above (`replaces` only when
  present), nothing else;
  anything else is rejected. `secret_key` in the response is the 16 raw Secret Key bytes.
- A storage attacker sees `Et_pub`, `En_pub` and sealed blobs but not `s`, so cannot derive `K_req` or
  `K_resp` and cannot read the device name or the Secret Key. An attacker who swaps `Et_pub` learns nothing
  for the same reason, and `N` simply fails to open the response.
- `s` is shown only on `T`'s screen and in the QR, never stored in the vault or logs, and is 100 bits, so
  guessing it online or offline against the files is infeasible in the 10-minute lifetime.
- The `.resp` contains the Secret Key but not the password and not `VK`. Stealing it needs `K_resp`.
- The password is still required on `N`. A thief who intercepted everything still lacks the password.

### 3.4 Rules

- An invite lives 10 minutes (`expires_at`), is single use, and `T` deletes the `.inv` as soon as a valid
  `.req` arrives or the invite expires. A valid request consumes the invite even if the user then declines,
  so a second request for the same invite is refused. Only one invite can be open at a time per device.
  `N` refuses an `.inv` whose `invite_id` does not match the one it derives from `s` and `vault_id`, or
  whose `expires_at` has passed.
- `T` MUST require a biometric or password confirmation before approving, and show the requesting
  device's name, platform and key fingerprint. Approval never happens automatically.
- Anyone can write files to `inbox/` (the storage allows it), so every file there is untrusted until it
  opens under the right key. Malformed, expired or unrelated files are deleted by `T` and ignored, and
  files older than 24 hours are cleaned up by any device.
- `N` MUST NOT accept a `.resp` whose `device_id` does not match its own, or a device record that does not
  verify against the authority key derived after unlock.
- **A wrong password is retried in place.** `N` MUST tell two failures apart when it opens the answer with the
  typed password. If the `.resp` does not open, is for another device, or the device record is missing or does not
  verify, the answer is unusable: `N` drops the pairing and asks the user to get a new invite. If the `.resp`
  opened but the password does not unlock the vault, `N` keeps the answer, says the password is not right and lets
  the user type it again with no new invite and no second approval. Telling them apart is safe because the Secret
  Key is not typed on `N` (it comes out of the answer), so this is not a password-versus-Secret-Key oracle
  (`crypto.md` 10), and a storage attacker cannot open the answer to reach the second case. `N` cannot check the
  password before the answer arrives: it has no Secret Key until then, and a password-only check in `vault.json`
  would let anyone with the storage guess passwords offline without the Secret Key.
- The `inbox/` directory is also used for shares in a later phase; those get their own file extension.

### 3.5 Pairing without a trusted device

If no trusted device is available, the user types the password and the Secret Key from the
Secret Key on `N`. `N` derives `AUK` and unwraps `VK`, derives the authority key, creates its own device
record and signs it (any holder of `VK` can). The user is told the vault now has a new device and sees it
in the device list on the next sync, from where it can be revoked.

### 3.6 Offline and edge cases

- `T` and `N` do not need to be on the same network, only the same storage. Time between steps is bounded
  by the 10-minute expiry.
- If storage is slow, `N` polls every 3 seconds for up to 2 minutes and then shows "Waiting for the other
  device".
- Two devices claiming the same `device_id`: `device_id` is random per device; a collision (2^-128) is
  treated as a fork (`sync.md` 8) and the later one is rejected.

## 4. Revoking a device

1. The user picks "Remove device" on any unlocked device.
2. It confirms by name and warns that the removed device keeps a copy of everything it already synced
   (`crypto.md` 9.1, threat model D8).
3. The device rotates `VK` (new `key_epoch`), re-signs `vault.json` with the device in the `revoked` list and
   the `revoked_at` stamp, rewraps the keys and writes a snapshot (`sync.md` 9). The member formats are in
   `crypto.md` 9.2; the removed device's name goes into the `revoked` entry, sealed (ADR-0036), so the device
   lists keep showing it. The device re-signs the records of the remaining devices with the new authority key
   (`devices/<id>.json` is replaced, see `sync.md` 3), so it MUST have loaded all current records first.
   Revoking the device itself is refused. On unlock a record that is revoked or does not verify against the
   current authority key is skipped, never trusted, and does not fail the unlock.
4. Every other device is asked for a full unlock on its next sync, because its quick-unlock `AUK` wrap is
   still valid but it needs the new wrapped `VK`; the password is not changed unless the user chose
   so. It is recommended after losing a device.
5. If the lost device may have been unlocked, the user SHOULD also change the password and rotate the
   Secret Key (`crypto.md` 9). The UI offers this in the same flow.
6. **What the revoked device sees (FIG-135).** A device that opens, unlocks or syncs and finds its own device
   id in the signed `revoked` list (`crypto.md` 9.2) is removed. It MUST stop writing: every change it could
   make (new, edited, deleted or restored items, an import, adding or removing a device, changing the password
   or keys, the Recovery Key) is refused before anything is written, so it never produces an op file the other
   devices would drop. It MUST NOT write a device record for itself. Reading its copy keeps working. It says,
   in plain words: "This device was removed from the vault on <date>. Changes made here are no longer
   accepted. Your copy stays readable. Remove the vault from this device, or join again with a new invite."
   The date is the signed `revoked_at`; the list does not name who removed the device, so the message does not
   either.
   Phone and Mac apps (FIG-431) also stop syncing: they cancel background sync, sign out of Google Drive,
   forget the Drive index and sync state and, on iPhone and Mac, drop every remote (iCloud Drive and folder
   remotes included). The encrypted copies in the storage are not deleted and the readable local copy stays.
   The Sync screens say the device was removed and offer no way to add or turn on a remote; joining again
   with a new invite is the way back.
7. **While the window or session is open (FIG-138).** A long-lived session that refreshes and finds a newer
   `vault.json` whose `revoked` list names its own device id MUST treat it as removed at once: refuse every
   write and show the message with that entry's `revoked_at`. It cannot verify the signature (the new authority
   key needs a full unlock), so this only stops writes; the next full unlock checks the list as in step 6 and is
   what decides whether the device is removed.
   A device that has not synced since the revocation cannot know and behaves as before; the message appears
   the first time it opens the vault from a copy that carries the revocation, which asks for a full unlock
   (step 4) because the new `vault.json` is at a higher `key_epoch`. Its own earlier writes that reached the
   others before `revoked_at` stay valid (`sync.md` 9).
8. **Clients.** CLI: `add`, `edit`, `import`, `device add|revoke`, `password change` and `secret-key rotate`
   refuse with the message and a non-zero exit; reads (`find`, `get`, `copy`) work; `device list` prints the
   message and marks the row of this device `revoked`. Desktop: a screen with "Add this Mac again with an
   invite code", "Keep reading my copy" and "Remove this vault from this Mac"; reading shows a banner with the
   same message. Removing the vault from the device forgets its config, device keys, kept Secret Key and quick
   unlock entry, and leaves the vault folder and the storage copy alone. An app MAY keep the device's own id (never a key)
   so that adding the vault again writes a record with `replaces` for it (ADR-0044); the iPhone, desktop and CLI apps do, and send it in the join request too (3.3). The desktop has no export of the readable
   copy yet: "Keep reading my copy" is how to get at the data there, and `figlock export` reads it from the CLI.
   iPhone and iPad: after every sync and unlock the app reads the stored `vault.json`; when its `revoked` list names this device (a hint only, step 7) the session refuses every write (`DeviceRemoved`), edit, delete and restore controls turn off, and a banner on every screen shows the message with "Remove vault from this iPhone" (join again from the first screen with a new invite). Reading keeps working (FIG-318).

## 5. Secret Key

The kit is a printable PDF or a file the user can save, produced at vault creation, whenever the Secret Key is
rotated (FIG-31), and **on demand** (FIG-134): it is a pure function of the vault name, the storage label, a
date and the Secret Key, so it can be made again at any time from the key the device keeps, with no new crypto.

Contents:

- Title, product name and a version marker `FL-KIT-1`.
- The Secret Key in the display format of `crypto.md` 4.1, in the mono font with groups, plus a QR code of
  the same string.
- The vault name, the storage in use (for example "Google Drive, account name") and the date the Secret Key was downloaded ("Downloaded", not
  when the vault was), so the user knows what the Secret Key belongs to and which copy is the newest. No password, no `VK`, no other key.
- Plain-language steps: install FigLock, choose the storage, sign in, type the password, type or scan
  the Secret Key.
- A blank line labelled "Password (optional, write it elsewhere)" with a warning against storing it
  with the kit.
- A clear sentence that anyone with the kit and the password can open the vault, and that FigLock cannot
  recover a lost password or Secret Key unless a Recovery Key was set up.

Forced verification (MUST, vault creation and each new kit):

1. After the kit is shown or saved, the user is asked to re-enter the last two groups of the Secret Key from
   the saved or printed copy. Copy and paste is allowed, because the user may check a PDF.
2. The vault does not finish creation until this passes. "Skip" exists but leaves a banner "Secret Key
   not confirmed" in the app, and quick unlock is not offered until confirmed.
3. A new kit invalidates the old one when the Secret Key rotates; the app says so and lists the date.

**On demand (FIG-134).** Settings, Secret Key has "Download Secret Key", and the CLI has
`figlock secret-key kit <path>`. Both read the kept Secret Key behind the same gate as Show Secret Key (Touch
ID or the device password, or none when quick unlock is off, ADR-0037),
render the PDF in memory and write it only to the path the person picks, owner-only and never over an existing
file without `--force`. A device that keeps no key makes it only from the password and Secret Key typed
and checked against the vault; the CLI refuses and says so. A kit saved again holds the same Secret Key as the
original while the key has not rotated; after a rotation only the new kit is valid (step 3 above), and an old
one stays only as clutter. Nothing about it is uploaded, logged or cached, and the buffer is zeroized.

The kit file never leaves the device on its own: no cloud upload, no analytics, no copy to the clipboard
except by explicit user action, and the clipboard clears after 30 seconds.

## 6. Recovery cases

| # | Situation | Recoverable? | How |
| - | --------- | ------------ | --- |
| R1 | Forgot the password, a paired device is unlocked or has quick unlock | Yes | On `T`: Settings > Change password. The user proves presence with biometrics; `T` rewraps `VK` under a new `AUK` (`crypto.md` 9). No data re-encrypted. Optionally rotate the Secret Key and make a new kit. |
| R2 | Forgot the password, no usable device, has the Secret Key, Recovery Key set up | Yes | Use `RK` (section 7): recover `VK`, set a new password and Secret Key, publish a new kit |
| R3 | Forgot the password, no usable device, no Recovery Key | **No** | The `VK` is only wrapped under `AUK`; without the password it cannot be derived. The app says this at setup and in the kit. |
| R4 | Lost the Secret Key, knows the password, has a paired device | Yes | On `T`: show the Secret Key (biometrics), or rotate it and make a new kit |
| R9 | The Secret Key was rotated on another device (`sk_gen` in `vault.json` is higher than the kept key's, `crypto.md` 9.4) | Yes | The unlock screen says so before anything is typed and asks for the new key (from that device's downloaded Secret Key or Show Secret Key); one entry is kept and not asked again. A running app shows a banner with Update now, the CLI says it on the next command and in `figlock sync status`. A wrong password never asks for the Secret Key. |
| R5 | Lost the Secret Key, knows the password, no device, no Recovery Key | **No** | Same reason as R3 |
| R6 | Lost every device, has password and Secret Key | Yes | Install FigLock on a new device, sign in to the storage, type the password and the Secret Key (section 3.5), and optionally revoke the lost ones |
| R7 | Storage account lost or wiped | Yes, if any device is left | Any device re-uploads its local copy (`sync.md` 8, rollback); with no device and no copy it is lost |
| R8 | Device stolen | Yes | Revoke it (section 4), rotate the password and Secret Key if it was unlocked |

**From the unlock screen (FIG-139).** A device that already has the vault MUST offer "I forgot my password or
Secret Key" on its unlock screen, not only on first run. It lists R1 (change the password on another unlocked
device), R2 (opens the Recovery Key flow for this device's own vault, which keeps the same device identity and
asks for no storage), R3 and R5 (says plainly that without a device or a Recovery Key the vault cannot be opened and
that FigLock has no way to reset it, and offers "Remove this vault from this Mac", which leaves the folder, the
storage copy and the kept Secret Key alone), and R4 (the Secret Key, or Show Secret Key on another device).

A device keeps the Secret Key whether or not quick unlock is on (ADR-0034), so R9 is the only time a person who
has the vault on this device types it again. Rotation on a device updates its own kept key and `sk_gen` in the
same step; a password change and a revocation leave both alone.

The app shows these cases in plain words in the setup flow ("What happens if I forget my password?") so
the user decides about the Recovery Key knowingly.

## 7. Recovery Key (optional)

For users who cannot accept R3 and R5. It is off by default and offered during setup and in Settings.

### 7.1 Construction

`RK` is a long-term X25519 key pair `(rk_priv, rk_pub)`.

- `vault.json` stores `rk_pub` and `wrapped_vk_rk = seal_to(rk_pub, VK, aad("vk-wrap-rk", vault_id, u32(key_epoch)))`.
- `seal_to(pub, plaintext, aad)` generates an ephemeral X25519 pair, computes `shared = X25519(eph_priv, pub)`,
  derives `key = HKDF(shared, salt = eph_pub || pub, info = "figlock/v1/seal-to", L = 32)` and outputs
  `eph_pub || seal(key, plaintext, aad)`.
- Because wrapping needs only the public half, any unlocked device can rewrap `VK` for `RK` when `VK`
  rotates (`crypto.md` 9.1) without knowing `rk_priv`. This resolves the open question in `crypto.md`: `RK`
  wraps `VK`, not `AUK`, and survives password changes.
- `rk_priv` (32 bytes) is shown once and never stored by FigLock. It is written down as a single code (`FLR1-` +
  Crockford base32 with a check, like the Secret Key; the exact format is `crypto.md` 4.2) on a one page PDF with a
  QR code. The `vault.json` members are in `crypto.md` 9.3.

### 7.2 Removed: Shamir split

An earlier version split `rk_priv` into SLIP-0039 cards. That was removed (ADR-0045, FIG-242): SLIP-0039 is not
published by a standards body, and no FigLock feature on the phone used it. FIG-243 looks for a standards-based way
to give several people recovery. This number is kept so references to 7.3 and 7.4 stay valid.

### 7.3 Using the Recovery Key

1. On a fresh install, user chooses "Open an existing vault", selects the storage, then "Forgot your password?"
   next to the password field and "Use Recovery Key".
2. They type the code. The app reads `rk_priv` from it and opens `wrapped_vk_rk`.
3. It derives the authority key, shows what it found (vault name, number of items, last change), and asks
   for a **new password**. A new Secret Key is generated, `AUK` derived, `VK` rewrapped, `vault.json`
   re-signed, and the old Secret Key is invalidated. A new Secret Key is produced and verified.
4. It offers to rotate `RK` (new key pair, new code) because the old ones were just used on a device the
   user may not fully trust; this is the default.
5. It recommends revoking all other devices and re-pairing them, since whoever held the old credentials may
   still hold them.

On the phones (iPhone and Android, FIG-441) step 4 is not offered yet: the Recovery Key stays valid after a reset and a
user who wants a new one uses Settings > Security > Replace Recovery Key. Every reset still makes a new Secret Key, so
the Secret Key screen says it is new and that other devices need it. This is a known gap against step 4, not a decision
to drop the rotation; the CLI and desktop follow step 4.

### 7.3.1 In the CLI (FIG-290)

`figlock init --recovery-key` (or answering yes when asked at a terminal) makes the key with the vault;
`--no-recovery-key` skips it. `figlock recovery-key enable`, `replace` and `disable` do the same as Settings, after the
password and Secret Key are proved; `status` reads `vault.json` only. A new code is shown once and checked by typing
its last two groups back (`--saved` is the script's word that it was stored) before `vault.json` is written, and
`--kit <path>` writes the one page PDF. `figlock forgot` is 7.3 for the CLI: it opens the vault with the code (on a
device that has the vault, or on a new one given `--store`, `--drive`, `--icloud` or `--sync-folder`), asks for a new
password, makes a new Secret Key and, by default, a new Recovery Key (`--keep-recovery-key` keeps the one just
used), shows them and checks them, and only then writes `vault.json`. A wrong code, a short password or a failed
check changes nothing. Quick unlock is turned off, other devices ask for a full unlock, and the command says to
revoke devices that are not trusted.

### 7.4 Risks stated to the user

- Anyone who has the code can open the vault without the password. It should be kept apart from the downloaded Secret Key
  and from the password, in a place only the owner can reach.
- The Recovery Key does not replace a good Secret Key; it covers the case where the password is lost.

## 8. Failure and abuse handling

- **Brute force of unlock.** There is no server to rate-limit, so cost is carried by Argon2id and the Secret
  Key (`crypto.md` 5). Local UI delays apply after 5 failed attempts on one device (increasing up to 10
  minutes) to blunt shoulder-surfing, not offline attacks.
- **Phishing the invite code.** The code is useless without the storage account and is only accepted by
  FigLock apps; the docs say never to read it out or type it into a website.
- **Malicious `.inv` or `.req` files in `inbox/`.** Treated as untrusted input: size limits (16 KiB),
  strict CBOR parsing, fuzzed (`sync.md` 12), and never applied without a valid seal.
- **A kit photographed.** The Secret Key alone is not enough without the password; the app says so and
  recommends rotating the Secret Key if a Secret Key is lost.

## 9. Required tests and vectors (FIG-20)

1. Invite: `invite_id`, `K_req`, `K_resp` from fixed `s`, `Et`, `En`; request and response seal/open; wrong
   `s` fails; swapped `Et_pub` fails; expired and reused invite refused.
2. Secret Key content check (no password, correct Secret Key encoding); verify step accepts and
   rejects the right and wrong groups.
3. `seal_to` round trip; rewrap of `VK` for `rk_pub` after rotation without `rk_priv`.
4. Recovery R1, R2, R6 end to end in a test harness with two simulated devices; R3 and R5 fail with the
   documented error and no partial state.
5. Revocation: revoked device cannot open files of the new epoch; kept data stays readable by others.

## 10. Open questions

- Whether the invite should also carry the storage account hint (for example the Drive account name) so `N`
  can warn on a mismatch. Left out of v1 to keep the invite minimal.
- A "heir" or time-delayed recovery for the death of the owner is out of scope. Giving several people a share of
  recovery is FIG-243.
