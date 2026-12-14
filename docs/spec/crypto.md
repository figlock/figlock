# FigLock crypto specification

Status: draft v1 (FIG-16). Covers key derivation, the key hierarchy, encryption, signing, quick unlock,
rotation and versioning. The sync format is in `sync.md` (FIG-17) and pairing and recovery in
`pairing-recovery.md` (FIG-18). Test vectors for every rule here live in `docs/spec/vectors/` (FIG-20); a rule
without a vector is not done.

The words MUST, SHOULD and MAY are used as in RFC 2119.

## 1. Goals and non-goals

Goals:

- Storage (Google Drive, iCloud Drive, a folder) sees only ciphertext, counts, sizes and timestamps.
- A stolen copy of the vault cannot be brute-forced from a weak password, because a 128-bit Secret
  Key is also required.
- Every device can work offline with a full local copy.
- A revoked device cannot read anything written after revocation.
- Only standard primitives, one construction per purpose, no custom cryptography.

Non-goals:

- Protecting against malware on an unlocked device, or a fully malicious agent with shell access.
- Hiding file counts, sizes or timestamps from the storage provider.
- Post-quantum security. Versioning (section 12) leaves room to add it.

## 2. Primitives

| Purpose                  | Primitive                              | Rust crate (RustCrypto) |
| ------------------------ | -------------------------------------- | ----------------------- |
| Password hashing         | Argon2id v1.3, RFC 9106                | `argon2`                |
| Key derivation           | HKDF-SHA-256, RFC 5869                 | `hkdf`, `sha2`          |
| Authenticated encryption | XChaCha20-Poly1305 (24-byte nonce)     | `chacha20poly1305`      |
| Signatures               | Ed25519 (pure), RFC 8032               | `ed25519-dalek`         |
| Key agreement            | X25519, RFC 7748                       | `x25519-dalek`          |
| Hash                     | SHA-256                                | `sha2`                  |
| Randomness               | OS CSPRNG (`getrandom`; `crypto.getRandomValues` in WASM) | `getrandom` |
| Zeroization              | `zeroize` on every secret buffer       | `zeroize`               |

No other primitive may be used without an ADR and new test vectors.

## 3. Conventions

- All keys are 32 bytes unless stated. Integers in framing are big-endian.
- `||` is byte concatenation.
- Every `HKDF` call uses SHA-256 and an explicit `info` string of the form `figlock/v1/<purpose>`. Distinct
  purposes MUST use distinct `info` strings. Unless stated, the HKDF salt is empty (a string of 32 zero
  bytes per RFC 5869).
- `lp(x)` is `u32(len(x)) || x`.
- **AAD.** `aad(ctx, parts...) = u16(len(ctx)) || ctx || lp(part1) || lp(part2) || ...` where `ctx` is an ASCII
  string naming the use. AAD binds every ciphertext to what it is for, so a ciphertext cannot be replayed in
  another place.
- **Envelope.** Every AEAD ciphertext is stored as `0x01 || nonce(24) || ciphertext || tag(16)`. The first byte
  is the format version (section 12). Nonces are 24 fresh random bytes per encryption, never reused or
  derived. With XChaCha20 random nonces are safe for any realistic number of messages per key.
- `seal_to(pub, plaintext, aad)` encrypts to an X25519 public key with an ephemeral key pair, as defined in
  `pairing-recovery.md` 7.1; it is the only public-key encryption construction in FigLock.
- `seal(key, plaintext, aad)` and `open(key, envelope, aad)` denote the above. `open` MUST fail on any
  mismatch and MUST NOT return partial plaintext.
- **Signed JSON** files (`vault.json`, `devices/*.json`) are canonicalised with JCS (RFC 8785) before signing.
  Binary values inside JSON (ids, public keys, salts, signatures) are lower case hex strings; the signature
  covers the JCS form of the object without its `signature` member, under the context string
  `figlock/v1/<device-record|vault-json>` followed by a zero byte (section 7.4).
  Op and snapshot payloads inside ciphertext are deterministic CBOR (RFC 8949 section 4.2).
- **Text.** Passwords are normalised to Unicode NFKD, encoded as UTF-8, with no trimming. The same
  rule applies on every platform.
- **Identifiers.** `vault_id`, `device_id` and `item_id` are 16 random bytes, shown as lowercase hex.

## 4. Secrets and where they live

| Name | Size | Created | Stored |
| ---- | ---- | ------- | ------ |
| Password `pw` | user chosen | by the user | nowhere; in the user's head or password manager |
| Secret Key `SK` | 128 bit | at vault creation | Secret Key (paper or file), and in each device's store whether or not quick unlock is on (ADR-0027, ADR-0034, ADR-0037: the shared OS login keychain item, or an owner-only file; deliberate releases still confirm with Touch ID or the device password when quick unlock is on) |
| Account Unlock Key `AUK` | 256 bit | derived at each full unlock | memory only (and hardware-wrapped for quick unlock, section 8) |
| Vault Key `VK` | 256 bit | at vault creation, random | storage, wrapped by `AUK` (and by the Recovery Key if enabled) |
| Item key `IK` | 256 bit | per item, random | inside the vault, wrapped by `VK` |
| Device signing key | Ed25519 | per device | device keystore only; never leaves the device |
| Device agreement key | X25519 | per device | device keystore only |
| Recovery Key `RK` (optional) | X25519 pair | on request | `rk_pub` in `vault.json`; `rk_priv` printed as the `FLR1-` code, never stored (`pairing-recovery.md` 7) |

### 4.1 Secret Key format

`SK` is 16 random bytes. For display it is extended with a 4-byte check and written as Crockford base32
(32 characters, upper case, no padding):

```
check = SHA-256("figlock/v1/sk-check" || SK)[0..4]
text  = "FL1-" + groups of 4 characters of base32(SK || check), joined by "-"
        e.g. FL1-ABCD-EFGH-JKMN-PQRS-TVWX-YZ23-4567-89AB
```

Parsers accept lower case, ignore dashes and spaces, and map `I`, `L` to `1` and `O` to `0` (Crockford).
A wrong check MUST be reported as "typo in Secret Key", not as a wrong password.

### 4.2 Recovery Key format

`RK` is a 32 byte X25519 private key (`pairing-recovery.md` 7). As a single code it is extended with a 3-byte
check and written like the Secret Key, as Crockford base32 (56 characters, 14 groups of 4):

```
check = SHA-256("figlock/v1/rk-check" || rk_priv)[0..3]
text  = "FLR1-" + groups of 4 characters of base32(rk_priv || check), joined by "-"
```

Parsers behave as for the Secret Key (4.1): lower case, dashes and spaces ignored, `I` and `L` read as `1` and `O`
as `0` after the `FLR1` prefix is matched. A wrong check MUST be reported as "typo in Recovery Key". A Secret Key
(`FL1-`) is never accepted as a Recovery Key. The code is the only way `rk_priv` is
written down (`pairing-recovery.md` 7; SLIP-0039 shares were removed in ADR-0045).

## 5. Key derivation

Inputs: `pw`, `SK`, `vault_id`, `salt` (16 random bytes, public), Argon2 parameters `(m, t, p)` (public).

```
pw_key = Argon2id(password = NFKD(pw), salt = salt, m, t, p, output = 32 bytes)
sk_key = HKDF(ikm = SK, salt = vault_id, info = "figlock/v1/secret-key", L = 32)
AUK    = HKDF(ikm = pw_key || sk_key, salt = vault_id, info = "figlock/v1/account-unlock-key", L = 32)
```

Argon2id has no secret and no associated data inputs (both empty). Both inputs are required: with a
stolen vault and no Secret Key an attacker faces a 128-bit search no matter how weak `pw` is.

### 5.1 Argon2 parameters

Default profile at vault creation: `m = 65536 KiB (64 MiB), t = 3, p = 4` (RFC 9106 second recommended
option). Parameters are stored in `vault.json`, and one parameter set applies to the whole vault so that
every device derives the same key.

- Creation picks the default, or a stronger set if a benchmark on the creating device shows the unlock time
  stays under 1 s. It never picks weaker than the floor.
- Floor (a client MUST refuse to create or accept below it): `m >= 32768 KiB, t >= 2, p >= 1`.
- Ceiling (a client MUST refuse above it, to stop a hostile `vault.json` exhausting memory):
  `m <= 1048576 KiB (1 GiB), t <= 10, p <= 16`.
- A password change MAY raise the parameters. Lowering below the default requires an explicit user choice
  and never goes below the floor.
- Devices that cannot allocate `m` (for example a low-memory browser tab) show an error; they do not
  downgrade the vault.

A storage attacker who edits the parameters in `vault.json` cannot gain anything: `AUK` depends on them, so
the wrong values make `open` of the wrapped `VK` fail, and they are also in its AAD.

## 6. Key hierarchy

```
 pw ──Argon2id──┐
                ├─HKDF─► AUK ──unwraps──► VK ──HKDF──┬─► LK   op/snapshot encryption key
 SK ──HKDF──────┘                         │          ├─► WK   item key wrapping key
                                          │          └─► authority seed ► authority key (Ed25519)
                                          └──wraps──► IK per item (via WK)

 RK (optional): rk_priv ──opens seal_to(rk_pub)──► VK   (separate wrap, pairing-recovery.md 7)
 device keys: Ed25519 signing key + X25519 agreement key, one pair per device
```

Derivations from `VK` (HKDF-SHA-256, empty salt):

```
LK             = HKDF(VK, info = "figlock/v1/log-key",         L = 32)
WK             = HKDF(VK, info = "figlock/v1/item-key-wrap",   L = 32)
authority_seed = HKDF(VK, info = "figlock/v1/authority-seed",  L = 32)   # Ed25519 private seed
AK             = HKDF(VK, info = "figlock/v1/audit-key",       L = 32)   # broker audit records (7.5)
```

The **authority key** is the Ed25519 key pair generated from `authority_seed`. It is the vault's trust
anchor: it signs `vault.json` and the device records. Any device holding `VK` can derive it, so there is no
separate secret to store, and a device that verifies a signature derives the public key itself rather than
trusting a value read from storage.

### 6.1 Vault Key wrap

```
wrapped_vk = seal(AUK, VK,
                  aad("vk-wrap", vault_id, u32(key_epoch), kdf_params_bytes))
```

`kdf_params_bytes` is `u32(m) || u32(t) || u32(p) || lp(salt)`. It is stored in `vault.json` as
`wrapped_vk`.

## 7. Encrypting vault data

### 7.1 Items

An item is a set of named fields (title, type, URLs, username, secret fields, tags, notes, custom fields).
Its own key `IK` is 32 random bytes. Each field value is sealed on its own so that devices can merge edits
field by field (`sync.md`) without ever decrypting more than they need:

```
wrapped_ik  = seal(WK, IK, aad("item-key", vault_id, item_id, u32(key_epoch)))
field_blob  = seal(IK, cbor(value), aad("field", vault_id, item_id, field_id, hlc_bytes))
```

`hlc_bytes` is the 8-byte hybrid logical clock stamp of the write (`sync.md` section 5), so a field value
cannot be replayed under another stamp, field or item. Titles, URLs and usernames are fields, so they are
encrypted like everything else. Per-item keys let one item be re-keyed, exported or (later) shared without
exposing the vault.

### 7.2 Op batches, snapshots and the audit log

Files that devices write to storage (formats in `sync.md`) are encrypted as a whole with the log key:

```
envelope = seal(LK, cbor(payload),
                aad("log", vault_id, device_id, u64(seq), u32(key_epoch)))
```

`seq` is the file's sequence number in that device's folder. Because the AAD includes `device_id` and `seq`,
a file moved to another name or device fails to open. Snapshots use `aad("snap", ...)` with the same parameters. Item data inside the payload is already sealed under
`IK` (7.1), so a leaked `LK` alone does not reveal item contents.

### 7.3 Signing

Every op and snapshot file is signed by the device that wrote it. Sign the envelope, not the plaintext, so
a signature is checked before any decryption.

```
signature = Ed25519.sign(device_signing_key,
              "figlock/v1/file-sig" || 0x00 || vault_id || device_id || u64(seq) || SHA-256(header || envelope))
```

`header` is the plaintext file header defined in `sync.md` section 4 (magic, version, kind, `key_epoch`), so
the epoch that selects the decryption key is covered by the signature as well as by the AAD.

A reader MUST verify, in order: (1) `device_id` has a valid, non-revoked device record, (2) the signature,
(3) then decrypt. A file failing any step is ignored and reported, never partially applied.

### 7.4 Device records

`devices/<device_id>.json` holds `device_id`, name, `sign_pub` (Ed25519), `agree_pub` (X25519), `added_at`
and `epoch_added`, and optionally `replaces` (ADR-0044): the 32 hex character id of an earlier entry of the
same device, written when a device that was removed from the vault is added again. It is a hint for the device
list only (a list does not show that entry while this device is live) and grants nothing; one equal to the record's
own id or that does not read as an id is ignored. The authority key signs the JCS form of the record:

```
sig = Ed25519.sign(authority_key, "figlock/v1/device-record" || 0x00 || JCS(record))
```

A record without a valid authority signature is not a device. `vault.json` is signed the same way with
context `figlock/v1/vault-json`, so that after unlock any tampering with `salt`, parameters, epoch or
`min_format_version` is detected.

### 7.5 Audit records

The broker's audit log (`broker.md` 5) reuses the file container of `sync.md` 4 with `kind = 0x03`. It is
local to one device and never written to the vault folder. Each record is one container, built exactly like
an op file (7.2 and 7.3) with three differences:

- the envelope is sealed under `AK` (section 6), not `LK`, so the key that opens op files cannot open the log;
- the AAD context is `"audit"`: `aad("audit", vault_id, device_id, u64(seq), u32(key_epoch))`;
- the plaintext is canonical JSON (RFC 8785), not CBOR, and is not padded.

The signature input is unchanged (7.3), so `seq`, `device_id` and the header, which carries the kind, are
covered. A reader refuses a container whose kind is not the one it expects, so an op file cannot be replayed
as an audit record or the reverse. The hash chain (`prev` in the plaintext, `broker.md` 5) is checked above
the container, after the signature and decryption of each record.

Because `AK` derives from `VK`, a key rotation (9.1) changes it. Records written before a rotation stay
readable with the `AK` of their epoch, derived from the old `VK` held in `epoch_keys` (9.2); the `key_epoch`
in each header selects it.

## 8. Quick unlock (biometrics)

Quick unlock is local to a device and is never synced.

- The device creates a hardware-bound key `QK` that requires user presence: Secure Enclave (macOS, iOS),
  Android Keystore with `setUserAuthenticationRequired`, or TPM / Windows Hello. `QK` is non-exportable
  where the platform allows.
- After a full unlock the device stores `qu_blob = seal(QK, AUK, aad("quick-unlock", vault_id, device_id))`
  (or the platform's equivalent wrap). A biometric check releases `QK` use and yields `AUK`.
- The CLI broker daemon, desktop and mobile apps use the same blob format where the platform permits;
  where the platform gives only a keychain item protected by biometrics, that item holds `AUK` directly.
- **Secure Enclave variant (macOS, ADR-0025).** `QK` is a P-256 key agreement key that never leaves the chip, so
  the blob cannot be a symmetric `seal`. The unlock key is wrapped to `QK`'s public key instead:

  ```
  eph     = fresh P-256 key pair
  Z       = ECDH(eph_secret, QK_public)                      32 bytes, the x coordinate
  K       = HKDF-SHA256(ikm = Z, salt = eph_public || QK_public,
                        info = "figlock quick-unlock se v1" || vault_id || device_id, len = 32)
  qu_blob = 0x01 || eph_public (65 bytes, uncompressed) || seal(K, AUK, aad("quick-unlock", vault_id, device_id))
  ```

  Opening runs `ECDH(QK_secret, eph_public)` inside the chip, which asks for user presence first. The key is
  made with `.userPresence` (Touch ID or the device password) and the watch constraint on macOS, so a paired Apple
  Watch can approve where the Mac allows, and with `.biometryCurrentSet` on iOS (no passcode fallback, ADR-0046).
  Vectors for the software half are in `quick-unlock.json`.
- **Android variant (ADR-0055 amendment).** Keystore cannot promise a hardware key agreement key on every phone
  (Keymaster 4.x emulates it in software), so the blob is the software-key variant above. `QK` is replaced by a
  random 32 byte wrap key `QW`; `qu_blob = seal(QW, AUK, aad("quick-unlock", vault_id, device_id))`. `QW` itself is
  sealed by an Android Keystore AES-256-GCM key that needs a Class 3 biometric prompt for every use, so a quick
  unlock is one prompt, one `Cipher` operation, one `open`. Vectors: the software-key ones in `quick-unlock.json`.
- Quick unlock has **no idle, age or restart limit** (ADR-0054), so a restart, hours of inactivity or a week without
  the password never ask for it, and iOS AutoFill works with the app closed. A full password unlock is required only
  after 5 failed biometric attempts in a row, after the password or Secret Key changed (here or on another device,
  which shows as a kept key that no longer opens the vault), after the enrolled Face ID or Touch ID set changed (on
  iOS the system ends the key itself and quick unlock finds it gone, ADR-0046), and when quick unlock is turned off
  or the device is revoked.
- Disabling quick unlock or revoking the device deletes `qu_blob` and `QK`.

The web app (PWA) MAY keep `qu_blob` under a non-extractable WebCrypto key, and MAY offer passkey PRF as an
additional unlock path. PRF is never the only root of trust (research: PRF support and loss risks).

## 9. Changing keys

| Event | What changes | Data re-encrypted? |
| ----- | ------------ | ------------------ |
| Change password | New `pw`, new `salt`, new `AUK`; rewrap `VK`; update `vault.json` | No |
| Change Argon2 parameters | Same as above | No |
| Rotate Secret Key | New `SK`, new `AUK`; rewrap `VK`; `sk_gen` + 1 (9.4); new Secret Key | No |
| Revoke a device | New `VK` (epoch + 1), see 9.1 | Item keys rewrapped; payload files rewritten by compaction |
| Suspected `VK` compromise | Same as revoke | Same |

After any change the old wrapped material is removed from `vault.json`, and other devices learn of it at
their next sync and ask for a full unlock.

A password change, Argon2 parameter change or Secret Key rotation (the first three rows) writes a new
`vault.json` and nothing else. The signing device first checks the current credentials against the wrapped
`VK`, then picks a fresh `salt` (and a fresh `SK` when it is rotated), derives the new `AUK`, and replaces
`wrapped_vk` and the `kdf` member. `key_epoch`, `authority_pub`, `revoked` and `epoch_keys` are unchanged, the
file is signed with the same authority key, and `revision` goes up by one. An old `AUK`, including one kept
for quick unlock, no longer opens the file. `VK` is not rotated, so this protects only against someone who
has not seen a copy of the earlier `vault.json`: after a revocation the change MUST be made before new
items are written, or the revoked device can still open that epoch with the old credentials and its copy.

### 9.1 Vault Key rotation

A revoked device still knows the old `VK`, so revocation MUST rotate it:

1. Generate `VK'`, `key_epoch' = key_epoch + 1`. Derive `LK'`, `WK'`, `authority'`.
2. Rewrap every `IK` under `WK'` and rewrite device records and `vault.json` with the new authority key,
   leaving the revoked device out and recording it in a signed `revoked` list.
3. Write a new snapshot (sync spec) sealed under `LK'`. Old op files stay readable by devices that hold the
   previous epoch key, which is kept in `vault.json` as `epoch_keys`:
   `epoch_key = seal(VK', VK_old, aad("epoch-key", vault_id, u32(old_epoch), u32(new_epoch)))`. Chains of
   epochs are opened newest first.
4. Rewrap `VK'` under `AUK`, and for `rk_pub` if a Recovery Key is enabled (this needs only the public key).

Rotation cannot recall data a revoked device already copied; it only protects what is written afterwards.
This limit MUST be stated in the UI and the threat model (FIG-19). The password and Secret Key are not
changed by a rotation, so a revoked device that also holds `AUK` or both credentials can still unwrap the new
`VK`; revoking a device whose credentials may be known is therefore followed by a password change and Secret
Key rotation (`pairing-recovery.md` 4). Doing both in one `vault.json` write, so `VK'` is never wrapped
under the old `AUK`, is `Vault::revoke_device_and_change_credentials` (ADR-0022 amendment).

### 9.2 `vault.json` members after a rotation

Two members are added to the signed body and are omitted while empty (epoch 1 vaults do not have them):

```
"revoked":    [ { "device_id": hex16, "sign_pub": hex32, "revoked_at": [wall_ms, counter], "epoch": N, "name": hex (optional) } ]
"epoch_keys": [ { "from": N, "to": N+1, "sealed": hex } ]
```

- `revoked` lists every revoked device. `sign_pub` is kept so that files the device wrote before the
  revocation still verify. `revoked_at` is the revoking device's clock stamp, and `epoch` is the new
  `key_epoch` produced by the revocation. A revoked device's record is not re-signed.
  An entry may also carry `"name"` (ADR-0036): the device name sealed as
  `seal(LK_epoch, name, aad("revoked-name", vault_id, device_id, u32(epoch)))`, hex, where `LK_epoch` is the Log Key
  (6) of the entry's own `epoch`, so later rotations leave it as it is and any device opens it with the key it
  has for that epoch. The revoking device writes it from the record it removes. A name that does not open is no
  name. A file with a `name` in any entry has `min_format_version` 2 (9.3).
- `epoch_keys` has one entry per rotation, in order. `sealed` is the `epoch_key` of step 3 above, sealed under
  the VK of epoch `to`. A reader opens the chain newest first from the current `VK`; entries must be
  contiguous (`to = from + 1`) down to epoch 1, or the file is refused.
- Item keys are wrapped under `WK` with the epoch in the AAD. After a rotation a reader tries the current
  epoch first and then older epochs from the chain, so items created before the rotation still open.
  The snapshot written at the rotation carries every item key rewrapped under the new `WK`.

### 9.3 Recovery Key members of `vault.json`

When a Recovery Key is enabled the signed body has two more members, both present or both absent, and
`min_format_version` is `2` instead of `1`, so a client that does not know them refuses the file instead of
rewriting it without them (it would silently drop the Recovery Key). Without the members it stays `1`:

```
"rk_pub":        hex32   the X25519 public key of RK
"wrapped_vk_rk": hex     seal_to(rk_pub, VK, aad("vk-wrap-rk", vault_id, u32(key_epoch)))
```

- Enabling, replacing or removing the Recovery Key writes a new `vault.json` (`revision` + 1) and nothing else.
  Enabling or replacing needs the password and Secret Key, like a credential change: `VK` is not kept in
  memory, so it is opened from `wrapped_vk` and sealed to the new `rk_pub`. Removing needs neither. A new
  `rk_pub` replaces the old one, so a code made for the old key stops working for the next `vault.json` and
  onwards.
- Every rotation of `VK` (9.1) rewraps `VK'` for `rk_pub` in the same write. Changing the password or the
  Secret Key leaves both members unchanged, as `VK` does not change.
- A reader refuses a file with only one of the two members, with the members and `min_format_version` 1, with
  `min_format_version` 2 and no members, or with sizes that cannot hold the structures.
  `rk_pub` is covered by the vault signature, so a storage attacker cannot swap in their own key.
- Recovery (`pairing-recovery.md` 7.3): the holder of `rk_priv` opens `wrapped_vk_rk` to get `VK`, derives the
  authority key and checks `authority_pub` and the signature exactly as an unlock does, then writes a new
  `vault.json` with a fresh salt and a fresh Secret Key wrapped under the new `AUK` for the new password,
  and with the same or a new `RK`. An old copy of `vault.json` still opens with the old credentials.

### 9.4 The Secret Key generation `sk_gen`

`vault.json` says which Secret Key it is wrapped under with a counter, so a device whose kept key is out of
date can tell that from a wrong password (ADR-0034). It is in the signed body, not secret, and reveals
nothing about the key.

```
"sk_gen": u32     omitted while it is 1; when written it is at least 2
```

- A new vault is generation 1. Only a new Secret Key raises it by one: a Secret Key rotation, a revocation that
  also rotates it (`revoke_device_and_change_credentials`), and recovery with a Recovery Key (it makes a fresh
  Secret Key). A new password, a change of Argon2 parameters, a revocation alone and enabling,
  replacing or removing the Recovery Key leave it. The counter does not wrap: at 2^32 - 1 a rotation fails.
- A body with `sk_gen` has `min_format_version` 2 (as with the Recovery Key members, 9.3), so a client that
  predates it refuses the file instead of rewriting it without the counter. A reader refuses `sk_gen` of 0 or 1
  (1 is written by omitting it), a value that is not an integer or does not fit 32 bits, `sk_gen` with
  `min_format_version` 1, and `min_format_version` 2 with none of `sk_gen`, the Recovery Key members and a `revoked` `name` (9.2).
- A device keeps the `sk_gen` its kept Secret Key belongs to, written with the key and replaced with it. At
  unlock it compares: equal means the kept key is current; the vault's higher means the Secret Key was changed
  on another device and the new one must be typed (the device then keeps it and the number); the vault's
  lower is a rolled-back `vault.json` and is refused (`sync.md` 8).
- The number read before unlocking is not authenticated (the signature is checked against a key derived from
  `VK`). It only chooses what to ask; the unlock that follows checks the file. A storage attacker who raises it
  can make a device ask for the key once, and the typed key must still open the vault.

Vectors: `sk-gen.json`.

## 10. Memory and implementation rules

- Secret values (`pw`, `SK`, `pw_key`, `AUK`, `VK`, `LK`, `WK`, `IK`, device private keys, plaintexts) are held
  in types that zeroize on drop, are never `Clone` by accident, never implement `Debug`/`Display`, and never
  appear in logs, errors or panic messages.
- Compare secrets and MACs in constant time. AEAD tag checking is done by the library.
- Lock memory pages (`mlock` or the platform equivalent) for long-lived keys where available, and disable
  core dumps in the broker daemon.
- Randomness only from the OS CSPRNG. A failure to obtain randomness aborts; there is no fallback.
- Decryption failures return one generic error to callers. Detailed reasons go only to a local debug log
  that never includes key or plaintext bytes.
- Unknown `info`, `ctx` or version values are errors, never ignored.

## 11. What the storage provider and a thief can learn

| Attacker | Learns | Cannot |
| -------- | ------ | ------ |
| Storage provider | file counts, sizes, timestamps, `vault_id`, KDF parameters, device ids, number of devices | titles, URLs, usernames, secrets, item counts per type |
| Thief with a copy of the vault, no `SK` | the above | brute-force `pw` (128-bit `SK` needed) |
| Thief with the vault and `SK`, no `pw` | an offline guessing target costing `m`/`t`/`p` per guess | skip the KDF |
| Revoked device | everything up to its revocation | anything written in the new epoch |
| Active storage attacker (write access) | can delete or withhold files, roll back to older files | forge ops (signatures), alter parameters undetected |

Rollback and withholding by a storage attacker are handled by the sync spec (sequence gaps, per-device
counters, snapshots signed with a high-water mark).

## 12. Versioning and agility

- Every envelope starts with a format version byte (`0x01` for this spec). A reader that sees a higher
  version than it supports MUST stop and tell the user to update, and MUST NOT write.
- `vault.json` carries `min_format_version` and `suite` (`"fl1"`: the primitives in section 2). Raising
  `min_format_version` is signed, so an attacker cannot lower it to force an old suite.
- A new suite (for example a post-quantum KEM) gets a new suite id and its own `info` strings. Suites are
  introduced by ADR with test vectors, and migration rewrites the vault, never mixes suites in one file.

## 13. Required test vectors (for FIG-20)

Vectors are JSON with inputs and expected outputs in hex, produced by the reference implementation and
reproduced by a second, independent implementation (for example Python `argon2-cffi` and PyNaCl) before
merge. Each rule gets a positive and a negative case.

1. Secret Key encode / decode, check mismatch, lower-case and confusable characters.
2. Argon2id with the default and floor parameters; NFKD normalisation of a non-ASCII password.
3. `sk_key`, `AUK` derivation end to end.
4. `VK` wrap/unwrap; wrong `AUK`, wrong parameters in AAD, wrong epoch.
5. `LK`, `WK`, `authority_seed` and the authority public key.
6. Item seal/open; wrong `item_id`, wrong version, tampered tag.
7. Log envelope seal/open; wrong `device_id` or `seq`.
8. File signature; wrong device, flipped envelope bit, revoked device.
9. Device record and `vault.json` signatures; altered parameter detected.
10. Vault Key rotation: epoch keys chain, old-epoch file still opens with `epoch_keys`.
11. Quick-unlock blob format (software-key variant only; hardware wraps are tested on devices).
12. Audit key `AK` and audit records: build, read, chain of two records; wrong key, flipped bit, wrong `seq`,
    op file read as audit record, audit record read as op file, and a broken, dropped or reordered chain.

## 14. Open questions

- Argon2 default `p = 4`: WASM runs lanes sequentially without threads, so unlock may be slower in the PWA.
  Benchmark in FIG-24; the floor and default can move by ADR before the first release.
- Decided in ADR-0019: the audit log uses `AK`, derived from `VK`. The broker holds `VK` anyway, so a
  separate append-only key would add nothing.
