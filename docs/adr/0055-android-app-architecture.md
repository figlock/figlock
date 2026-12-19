# ADR-0055: Android app architecture - local vault in app storage, Google Drive only, Keystore quick unlock, two autofill surfaces

- Status: Accepted (owner confirmed minSdk 34 and the Drive-only trade-off, 2026-12-09; minSdk lowered to 33 by the amendment at the end, 2026-12-13)
- Date: 2026-12-09
- Decision: D55 in `docs/decisions.md`
- Supersedes in part: ADR-0001 (the Android half; ADR-0042 already moved Android to phase 5b)
- Builds on: ADR-0004 (native shell, shared Rust core), ADR-0010, ADR-0021, ADR-0025, ADR-0026, ADR-0027, ADR-0034,
  ADR-0037, ADR-0038, ADR-0041 (the iOS architecture this mirrors), ADR-0043, ADR-0046, ADR-0047, ADR-0052, ADR-0054
- Task: FIG-179. Unblocks FIG-180 (build), FIG-181 (theme), FIG-182 (storage and unlock), FIG-183 (screens),
  FIG-184 (sync), FIG-185 (autofill), FIG-186 (approvals)

## Context

ADR-0042 deferred the Android design until iOS had shipped, "with the iOS lessons in hand". What iOS taught us, and
what the code and specs say today:

- The vault is always a local folder, mirrored to a remote by one Rust sync engine (`figlock-sync`) whose platform
  parts come in through UniFFI foreign traits (ADR-0041 decision 3). `figlock-ffi` already generates Kotlin
  bindings (its README, `tests/bindings.rs`), but nothing builds them for Android yet.
- iOS needed a `BlobStore` in Swift only because iCloud files need `NSFileCoordinator`. A plain app-private folder
  needs no coordination, and `FolderStore` already exists in Rust.
- On iOS the AutoFill extension is a separate process with a small memory limit, which forced "read only, never
  derive a key" (ADR-0041 decision 7). Android autofill services run in the app's own process.
- Quick unlock on iOS is a Secure Enclave P-256 key with the ADR-0025 blob, bound to the current biometric set
  (ADR-0046) and with no idle, age or restart limit (ADR-0054). `crypto.md` 8 already names Android Keystore as an
  allowed home for `QK`.
- The owner decided that **Android supports Google Drive as its only remote.** There is no Storage Access Framework
  folder, no OneDrive or Dropbox folder and no other provider on the phone.
- The Android prototype (`design/prototypes/android/`, FIG-312 and FIG-355) is approved. It still lists "a folder on
  this phone" under Open an existing vault, which this ADR removes.

## Decision

**1. Targets and platform.** One Android app module (Kotlin, Jetpack Compose, Material 3, single activity) with the
autofill and credential provider services declared in the same app, all in the **default process** so there is one
vault session and no cross-process locking. Application id `com.figlock.android` (same pattern as `com.figlock.ios`, confirmed in FIG-180). **minSdk 33
(Android 13), targetSdk the current stable level** (the amendment at the end lowered this from 34). Reasons:
Keystore key agreement (`PURPOSE_AGREE_KEY`) starts at 31, `AutofillService` at 26, and nothing else the app needs is
newer than 33; `CredentialProviderService` (Credential Manager providers) starts at 34 and is the one feature the
floor gives up below that. One test floor (API 33) keeps the test matrix small. Phones only in v1: layouts must adapt to window size classes
(the prototype has medium and expanded references) but there is no separate tablet or foldable work. ABIs:
`arm64-v8a` and `x86_64` (emulator and Chromebooks); no 32 bit builds.

**2. The vault is a local folder in app-private storage.** `Context.filesDir/vault`, the ADR-0026 rule with the app
sandbox as the default folder. Android's file-based encryption protects it at rest and no other app can read it;
it is ciphertext either way. The app sets `android:allowBackup="false"` and `dataExtractionRules` to exclude
everything (cloud backup and device transfer), because the quick unlock blob and device identity must not move to
another phone. The local store is the Rust `FolderStore` called directly: atomic write is temporary file and rename,
reads tolerate a concurrent write, so Kotlin supplies no `BlobStore` for it. Nothing in the vault is ever written to
shared storage or the Storage Access Framework.

**3. Remote is `drive` or nothing.** The remote slot of ADR-0026 and ADR-0043 stays as it is in the core and on the
other platforms; **the Android app only ever creates a `drive` remote and never offers `folder`.** Drive stays
optional (local-first, ADR-0026): a vault can live on the phone alone, but then it cannot be joined or synced from
another device, and Settings > Sync says so. A vault on desktop that only syncs to an iCloud or other folder is not
reachable from Android until Drive is added there (the desktop and iPhone apps already support several remotes,
ADR-0043). The Drive adapter, changes feed (ADR-0052), same-vault check and lost-remote handling are the shared Rust
code, unchanged. A `config.json` with `folder` remotes opened on Android is read and left alone, never written
back or shown as a choice.

**4. Google sign-in uses AppAuth in a Custom Tab.** Authorization code with PKCE (S256), the same flow as iOS
(`ASWebAuthenticationSession`) and the desktop loopback flow (ADR-0021), implemented with AppAuth-Android over a
Custom Tab, scope `drive.appdata` only. It works without Google Play services, which matters for de-Googled phones
and keeps the Rust `DriveStore` unchanged: Kotlin implements the `AccessTokens` foreign trait and holds the
refresh token. The Google Cloud client is an **Android client** (package name and signing certificate, no client
secret to inject, so ADR-0021's build-time secret does not apply). Google gates the custom-scheme redirect for
Android clients behind a console setting; **FIG-182 starts with a spike that turns it on and proves refresh works
on a release-signed build.** The fallback, if Google refuses, is the Play services Authorization API (short-lived
tokens, no refresh token held by us, requires Play services); that choice would amend this decision. The consent
screen publishing work (FIG-66, FIG-46) covers Android too.

   **Spike result (2026-12-09, FIG-182): Google accepts it.** An Android client with the custom URI scheme enabled
   (package `com.figlock.android` and the SHA-1 of the signing key) signed in through AppAuth on a release-signed,
   R8-minified build, returned a refresh token for `drive.appdata` only, refreshed it, and the Rust `DriveStore`
   listed the app data folder with the refreshed token. The Play services fallback is not needed. Each signing key
   (local release, Play upload, Play App Signing) needs its own Android client or SHA-1 on one.

**5. Sync timing (ADR-0047 on Android).** The engine runs in app code, never in a service of its own:
- on launch and foreground;
- after every save: a WorkManager **expedited one-time work** (network constraint, unique name so writes within
  2 s share one more run) so a push survives the process being killed;
- a periodic WorkManager backstop every 15 minutes (the platform minimum), network required;
- pull-to-refresh.
No foreground service and no always-on process. A stale copy shows its "last synced" time (ADR-0026). The autofill
service never syncs.

**6. Keys.** *(The `QK` key and the 5 second window below were replaced by an AES-GCM per-use key; see the FIG-182 amendment at the end. The rest of this decision stands.)*
- **`QK` is an Android Keystore EC P-256 key** (`PURPOSE_AGREE_KEY`), in **StrongBox when the phone has it**
  (`setIsStrongBoxBacked`, falling back to the TEE-backed Keystore, never to a software key), with
  `setUserAuthenticationRequired(true)` and `setUserAuthenticationParameters(5, AUTH_BIOMETRIC_STRONG)`,
  `setInvalidatedByBiometricEnrollment(true)`. Only **Class 3 (strong) biometrics** count; there is **no device
  PIN, pattern or password fallback**, the same rule as ADR-0046. Phones with only weak face unlock offer no quick
  unlock, and the Settings row says why.
- **The blob is the ADR-0025 / `crypto.md` 8 construction unchanged** (ephemeral ECDH to the `QK` public point,
  HKDF, XChaCha20-Poly1305 seal of `AUK`), produced and opened by the same `figlock-ffi` calls the iPhone uses
  (`seal_for_quick_unlock`, `open_quick_unlock`). Kotlin only moves bytes between Keystore, the app folder and
  those calls. No new crypto, no new vectors. `qu_blob` lives in `noBackupFilesDir`.
- **Why a 5 second authentication window.** `BiometricPrompt.CryptoObject` has no `KeyAgreement` form, so a per-use
  prompt cannot be tied to the ECDH operation itself. The prompt is shown and the ECDH runs inside the window it
  opens; the key is unusable outside it and without a fresh prompt. The cost is that code already running inside the
  unlocked app process could use the key for up to 5 seconds after a prompt, which is the same exposure as the
  unlocked session holding `AUK`. **FIG-182 verifies on a StrongBox phone and a TEE-only phone that
  `PURPOSE_AGREE_KEY` with a timed biometric window works as described.** If a device class cannot, the fallback is
  an AES-256-GCM Keystore key with per-use authentication (`CryptoObject(Cipher)`) wrapping `AUK` directly, which
  `crypto.md` 8 allows ("the platform's equivalent wrap") but which needs its own vectors and an amendment here
  before code.
- Quick unlock ends when the system invalidates `QK` (a fingerprint or face was added, `KeyPermanentlyInvalidatedException`:
  `biometricsChanged`), after 5 failed attempts (`tooManyFailures`), when the password or Secret Key changed
  elsewhere (`passwordChanged`), or when turned off or the vault is removed. **No idle, age or restart limit**
  (ADR-0054). The password path stays and a full unlock turns quick unlock on again.
- **The Secret Key and the device keys** are wrapped by a **second Keystore key**: AES-256-GCM, no user
  authentication, StrongBox when available, `ThisDeviceOnly` by construction (Keystore keys are not backed up). The
  wrapped bytes sit in `noBackupFilesDir`. It is read without a prompt, so a password unlock never shows a
  biometric prompt (ADR-0037); ADR-0034 (`sk_gen`) and ADR-0038 (opt-out and opt-in) apply unchanged. This is tier 2
  of ADR-0027 (an OS-protected store, readable by the app while the phone is unlocked); tier 1 is not available
  because the key must be readable without a prompt. The refresh token is stored the same way.
- Secret screens set `FLAG_SECURE`. The Overview (recents) card is blanked. Settings > Security > Privacy
  ("Block screenshots and recents preview", default on) extends `FLAG_SECURE` to every FigLock screen; the screens
  that show a secret keep it on regardless. Clipboard copies carry `ClipDescription.EXTRA_IS_SENSITIVE` and clear
  after 30 seconds. The Secret Key download offers Save to Files and Print and never Copy (as on iOS, FIG-218).
  Auto-lock follows the app going to the background longer than the auto-lock time (default 5 minutes). A lock
  zeroizes the session through the handle's `lock()` (`figlock-ffi` README).

**7. Autofill, two surfaces, one session.**
- **`AutofillService`** (API 26 and up in the framework; we require 33) fills usernames and passwords in apps and in
  browsers that support third-party autofill. It ships first (FIG-185).
- **Credential Manager `CredentialProviderService`** (Android 14 and later only; Android 13 phones get the
  `AutofillService` above and no credential sheet entry) serves password credentials in the Android 14+ credential
  sheet and is the home for **passkeys**, which stay a spike (the Android half of FIG-167) and are not in the first
  release. A person picks FigLock once under "Passwords, passkeys & autofill".
- Both are served from the app process, so unlike iOS (ADR-0041 decision 7) they use the **same unlocked session
  and may unlock themselves**: with no live session the dataset or credential option carries an authentication
  intent that opens a small transparent unlock activity running quick unlock (the BiometricPrompt of decision 6).
  If quick unlock is off, ended or never set up, it hands over to the full unlock screen in the app. **Neither
  service runs a password derivation inline** in the autofill call; a derivation only happens in the unlock activity.
- Matching uses the website or the app's package name and signature (`assetlinks.json` association where the site
  publishes one) against an item's websites; a package name without a verified association is never matched to a
  domain automatically. One secret is returned per fill, and the service holds no vault data after the response.
- Autofill is not read off the screen: **no accessibility service**, which would see every field of every app.
- Unlike iOS there is no identity store to keep in step, so a plain lock leaves nothing behind and removing the
  vault needs nothing extra beyond closing the session.

**8. Onboarding.** Pairing first (QR scan with CameraX and ML Kit barcode scanning bundled so it works without
Play services, or a typed code), then Google Drive, then create a vault. "Open an existing vault" lists **Join by
pairing** and **Google Drive** only; the prototype's "a folder on this phone" row and the folder option in Sync go
away. Creating a vault on the phone, opening one from Drive and typing the Secret Key from the saved copy stay
available. The "Secret Key" wording follows the iPhone app (the Emergency Kit rename, #560).

**9. Agent approvals.** Same protocol as iOS (ADR-0041 decision 9, ADR-0019): the relay forwards an end-to-end
encrypted request and the phone answers with an approval signed by the device key, bound to the request id and
nonce. The relay gets an **FCM sender** beside APNs (ADR-0042); the push is a high-priority data message carrying
only an opaque id, and the app fetches the encrypted request. The notification opens the approval card, which asks
for the biometric prompt before signing. Without Play services there is no push; the card still appears when the
app is opened or comes to the foreground and polls. FIG-186 is blocked on the relay work in FIG-53.

**10. Repo and build.** All Android code is in this repo under `apps/android/` (ADR-0015), Gradle with Kotlin DSL
and a version catalog.
- `figlock-ffi` is cross-compiled for `arm64-v8a` and `x86_64` with `cargo-ndk` from a Gradle task (`just android-ffi`
  runs the same). Libraries are linked for **16 KB page size** (required for Play on current API levels).
- Kotlin bindings are generated at build time from the compiled library (the README commands, `--language kotlin`)
  into the build directory and **not committed**. The generated code needs JNA, taken from Maven as the `aar`.
- R8 is on for release with the keep rules the UniFFI and JNA classes need; a release build runs the instrumented
  smoke test once so a missing rule fails CI, not a customer.
- The Compose theme is generated from `design/tokens.css` with a drift check, as for SwiftUI (FIG-181). Dynamic
  colour stays off (prototype README); agent teal and status colours are fixed.
- CI: one job path-filtered to `apps/android/**`, `crates/figlock-core/**`, `crates/figlock-ffi/**`,
  `crates/figlock-sync/**` and `crates/figlock-store/**`, running Android Lint, ktlint, JVM unit tests, the bindings
  test, and instrumented tests on a Gradle managed emulator. A failing job blocks the merge like the iOS one.
- Releases: a tag builds a signed AAB and uploads it to the Play **internal track**. Play App Signing holds the app
  key; the upload key lives in a protected GitHub Actions environment, never in the repo (FIG-188). Official builds
  are made with the signing certificate registered for the Google client in decision 4.

## Consequences

- One implementation of sync, merge, quick unlock crypto and the vault session across desktop, iOS and Android,
  tested by the same suites. Android adds no new crypto and no new vectors, on the condition of the FIG-182 spike.
- Android is simpler than iOS where the platform allows it: no extension process, no app group, no `BlobStore` in
  Kotlin, one process for autofill and the app.
- A person who keeps a vault only in iCloud or another folder cannot open it on Android until Drive is added on
  another device. The owner accepted this: to open a vault on Android, sync it to Google Drive from the other device, and the reverse. It is stated in the Sync screen and the docs.
- Quick unlock needs Class 3 biometrics, so a phone with only weak face unlock gets the password every time.
- The 5 second window in decision 6 is a weaker binding than the Secure Enclave per-use prompt on iOS. It is recorded
  in `docs/spec/threat-model.md` by FIG-182 and revisited if Android adds a per-use key agreement.
- `crypto.md` 8 gets an Android note (Keystore details, Class 3 only) in FIG-182, as FIG-160 did for iOS.
- Follow-ups done with this ADR: the Android prototype dropped the folder option from Open an existing vault, Recover your vault
  and Sync; FIG-184 is retitled "Android: sync with Google Drive"; FIG-182 says Secret Key step and carries the
  quick unlock window check.

## Alternatives considered

- **Storage Access Framework folder as an extra remote:** matches iCloud on iOS but needs persisted URI grants,
  slow `DocumentFile` access, per-provider quirks and no atomic rename. Rejected by the owner; Drive only.
- **The vault in a Storage Access Framework folder as the working copy:** the same quirks on every read and write.
  Rejected.
- **Play services Authorization API for Drive:** simplest sign-in, but needs Play services and gives short-lived
  tokens with no refresh token for the Rust engine to rely on. Kept as the fallback in decision 4.
- **Credential Manager only:** passwords in browsers and apps that do not call Credential Manager would not fill.
  **AutofillService only:** no passkey path and a worse experience on Android 14 and later. Both ship, the second only where the OS has it.
- **An accessibility service for autofill:** reads every screen of every app. Rejected.
- **AES-GCM Keystore key with per-use `CryptoObject(Cipher)` as the primary quick unlock:** tighter binding, but a
  different blob and new vectors on one platform. Kept as the fallback in decision 6.
- **Device PIN or pattern as a fallback for quick unlock:** anyone who knows the PIN could open the vault. Rejected,
  as ADR-0046 did for the passcode.
- **Jetpack `EncryptedSharedPreferences` or `EncryptedFile` for the Secret Key:** deprecated by Google, and a plain
  Keystore AES-GCM key does the same job with less to audit.
- **minSdk lower than 34:** reaches more phones but gives up Credential Manager providers and doubles the autofill
  test matrix. Rejected on 2026-12-09 with minSdk 34; 33 was accepted later (see the amendment), 32 and below are
  still rejected.
- **Kotlin Multiplatform or a cross-platform UI:** rejected in ADR-0004.

## Amendment (FIG-182): minSdk 33 (Android 13)

Decision 1 set minSdk 34 for one reason that mattered, the Credential Manager provider service. The first real
phone to test on runs Android 13, and the owner accepted giving up what only Android 14 has in exchange for reaching
it (2026-12-13). The decision now reads:

- **minSdk 33.** Everything built so far (local vault, Drive sync, WorkManager, AppAuth sign-in, Settings) and
  everything still planned except one item runs on 33: Keystore `PURPOSE_AGREE_KEY` (31),
  `setUserAuthenticationParameters` (30), `BiometricPrompt` Class 3, `AutofillService` (26), `FLAG_SECURE`, the
  sensitive clipboard extra (33). Android Lint with minSdk 33 reports no API level problem on the code of this ADR.
- **What is given up:** on Android 13 FigLock is not offered in the Android 14 credential sheet and cannot be a
  passkey provider. Passwords still fill through `AutofillService` in apps and browsers that support third party
  autofill. Passkeys were a spike only (the Android half of FIG-167) and stay one for Android 14 and later.
- **FIG-185 consequence:** the `CredentialProviderService` is declared and registered for API 34 and later only
  (`@RequiresApi(34)`, with the manifest entry in a `values-v34` or `tools:targetApi` guarded form) so the app never
  loads the class on 33. The autofill service is the only fill path on 33 and must be complete without it.
- **Test floor:** the managed device and the local emulator image move to API 33 (`pixel6Api33`). When the
  Credential Manager provider is built, it gets its own API 34 managed device for that service only, so the matrix
  stays one floor for the app and one extra device for one service.
- **Unchanged:** the quick unlock design, the Drive-only remote, the 5 second window, 16 KB pages and targetSdk.
  Android 13 stops getting security updates from Google sooner than Android 14; the app adds no new risk there
  because the vault key never leaves the Keystore-sealed paths of decisions 6 and 7.

## Amendment (FIG-182): quick unlock key is an AES-GCM Keystore key with per-use authentication

**Spike result (2026-12-14, OnePlus DN2101, Android 13, Keymaster 4.1 hardware keystore, no StrongBox, Class 3
fingerprint).** The decision 6 key failed the "never a software key" rule on this phone:

- A `PURPOSE_AGREE_KEY` EC P-256 key reports `SECURITY_LEVEL_SOFTWARE` from `KeyInfo` and from its key attestation,
  while a plain EC `PURPOSE_SIGN` key on the same phone is `TRUSTED_ENVIRONMENT`. Keymaster 4.x TEEs do not do key
  agreement, so Keystore silently emulates it in software. There is no flag to refuse that, and Android 13 phones
  with a Keymaster 4.x TEE are the floor we support, so the design cannot promise hardware on its own floor.
- The 5 second window itself worked: ECDH was refused with no prompt, allowed right after a fingerprint, and
  refused about 7 seconds later.
- An AES-256-GCM key with `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)` (per-use authentication) is
  `TRUSTED_ENVIRONMENT` on the same phone.

**Decision: the AES-GCM `CryptoObject(Cipher)` fallback named in decision 6 replaces the EC key for every phone**
(one design, not two by device class). The shape keeps `AUK` inside Rust:

- `QW` is 32 random bytes made by `new_quick_unlock_wrap_key` (`figlock-ffi`). Kotlin seals it with an Android
  Keystore AES-256-GCM key `QK`: `setUserAuthenticationRequired(true)`, `setUserAuthenticationParameters(0,
  AUTH_BIOMETRIC_STRONG)` (a prompt for every use, tied to the `Cipher` through `BiometricPrompt.CryptoObject`),
  `setInvalidatedByBiometricEnrollment(true)`, StrongBox when the phone has it (never a software key: the key is
  checked with `KeyInfo` and quick unlock is refused if it is not hardware-backed). The result, `qw_blob` (12 byte IV
  then the GCM output, no AAD needed because the key and file are device-local), sits in `noBackupFilesDir`.
- `qu_blob` is the **software-key variant of `crypto.md` 8, unchanged**, sealed under `QW`:
  `seal(QW, AUK, aad("quick-unlock", vault_id, device_id))`, through `UnlockKey.seal_for_quick_unlock_wrapped` and
  `open_quick_unlock_wrapped`. Those calls use the existing `figlock-core` functions, which already have vectors
  (`quick-unlock.json`), so **no new vectors** are needed; the hardware half is tested on devices. `AUK` never
  crosses to Kotlin; `QW` crosses for the length of one call and is zeroed.
- A quick unlock shows a `BiometricPrompt` (Class 3 only, no device credential fallback, ADR-0046), the system
  releases `QK` for that one `Cipher.doFinal`, and `QW` opens `qu_blob`. There is **no timed window**, so code in
  the process cannot reuse the key after a prompt, which removes the cost described in decision 6.
- Ends as before: a new fingerprint (`KeyPermanentlyInvalidatedException`), 5 failed attempts, a changed password or
  Secret Key, turning it off, removing the vault. No idle, age or restart limit (ADR-0054).
- Still unverified on hardware: invalidation when a fingerprint is added, and a StrongBox phone. FIG-182 checks both
  before it closes.

Superseded by this amendment: the `PURPOSE_AGREE_KEY` key, the 5 second window and the ephemeral-ECDH blob (`seal_for_quick_unlock`
and `open_quick_unlock`, which stay for iOS and macOS only). The alternatives entry "AES-GCM Keystore key with per-use
`CryptoObject(Cipher)`" is now the chosen design.

## Amendment: saving logins and the Credential Manager provider (FIG-375, FIG-383)

Decision 7 says what both autofill surfaces share. What was settled when they were built:

- **Save after a form.** Every `FillResponse` for a form with a password field carries `SaveInfo`, so the system calls
  `onSaveRequest` when the form is submitted. The service reads the submitted values there (a fill never reads them) and
  holds one login in memory (`LiveVault.offerSave`, taken once, dropped after 5 minutes). **No password travels in an
  intent.** With the app's vault open the service compares first and asks nothing when the same login (same site or
  app, same user, same password) is already stored. Otherwise the system opens the confirm screen (the same
  `AutofillAuthActivity`, so locked vaults use the same fingerprint then password steps) which shows the name (editable),
  website and user and never the password, and says "Save" or, when the same user has another password, "Update
  password". Nothing is written before the person says yes. The item is written through the app's `VaultEditor` when
  the vault is open (list and sync follow), else through a one-off editor on the vault the screen opened and then
  closed. A web form is saved with `https://host`, an app with `androidapp://package`, which is what matching finds
  again. A form with no password field is never offered.
- **Credential Manager, passwords only.** `FigLockCredentialService` (declared in the manifest enabled only on API 34
  and up, through a `values-v34` bool) answers `BeginGetPasswordOption`. With the vault open it lists one entry per
  matching login; locked, one "Unlock FigLock" authentication action. The sheet unlocks in one screen and answers in
  another, so the unlock screen **hands the open vault to the answer screen** (`LiveVault.hand`, taken once, closed
  after 60 seconds if nobody takes it) and a person unlocks once, not twice. The answer is the one login that was
  tapped. Creating credentials through the sheet and clearing state do nothing; passkeys stay a spike.
- **Who is asking.** A browser's origin is used only when the platform reports it, which needs the caller on Google's
  list of privileged apps (bundled as `assets/privileged_browsers.json`, refreshed by hand from
  `gstatic.com/gpm-passkeys-privileged-apps/apps.json`). Any other caller is its package name, which matches only
  `androidapp://` items. The rule from decision 7 is unchanged: a package is never matched to a domain.

