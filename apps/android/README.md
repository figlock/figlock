# FigLock for Android

Kotlin and Jetpack Compose (Material 3) app over the Rust core, one activity, minSdk 33 (Android 13), application id
`com.figlock.android` (ADR-0055). Phones only in v1, `arm64-v8a` and `x86_64`, no 32 bit builds.

```
app/                       the app module
  src/main/kotlin/         app code: the activity, auth/ (AppAuth Google sign-in, Keystore-sealed token store), vault/
                           (VaultRepository local vault in filesDir/vault, KeyKeeper sealing device keys and the Secret
                           Key per vault, PasswordThrottle, and the vault browser: VaultLog replay, VaultBrowser, VaultItem rules, SecretReveal, ClipboardCopier, and the editor: ItemDraft and VaultEditor, one op file per change, the password generator over the Rust one in figlock-core, document files as `file/<id>/...` fields, opening a vault from storage: `SyncSupport`, `VaultRepository.openFromRemote`, and joining one with a typed pairing code: `VaultRepository.beginPairing` and `Pairing`; `auth/DriveAccess` is Google Drive as the screens see it; `VaultSync` runs the Rust sync engine between the vault folder and Drive; `SyncWork` is the WorkManager background sync; `QuickUnlock` is the fingerprint quick unlock over a Keystore AES-GCM key, see ADR-0055), ui/ (the Compose screens, `Kit.kt` and `Components.kt` with the shared Material 3 components built to `design/prototypes/android` (pill buttons, outlined fields with floating labels, filter chips, bordered list cards, top app bars, bottom navigation bar and extended FAB), and AppViewModel: create vault,
                           Secret Key check (the Secret Key can be saved or printed as a PDF first; the check box groups the last two groups by four and moves on by itself after the eighth character; Secret Key and Recovery Key fields group by four through the Rust core as they are typed or pasted), an optional Recovery Key step after the check (Skip leaves the vault without one) and one fingerprint offer at the end of onboarding, open an existing vault, join with a pairing code (dashes added as it is typed, pasted or scanned; Scan QR code uses the Google code scanner, so no camera permission), unlock (password or fingerprint; with fingerprint on, a quiet screen sits behind the system prompt and the password form shows after a miss, cancel or Use password), vault list, search, item detail (tags as chips), swipe a list row left to copy its secret, add, edit (the tags field turns words into chips after a comma or space; the generator opens as its own screen from the password field), delete and restore, and Settings: Security with the Secret Key to show for 10 seconds and the PDF to save or print, Sync with the Google account email, turn on or off (a Checking Google Drive row shows until the first sync finds the Drive usable; a Drive holding a different vault turns sync off and signs this phone out of that Google account) and deleting the Drive copy, Devices with Add device (off, with the reason under it, until Drive sync is on, and off for good once the vault removed this phone; an invite code and QR in Drive for the new device, its fingerprint to compare, then approval after the system fingerprint or screen lock prompt; `vault/DeviceInvite` over the Rust invite, `AddDeviceModel`, `ui/AddDeviceScreens`), rename (names kept on this phone only) and revoke, and Password health with the opt-in breach check, Import and Export over the Rust core with the system file pickers (secrets need the device screen lock), Appearance and Auto-lock, AutoFill (shows and opens the system setting; the service is in autofill/), Security with Change password and the Recovery Key (turn on, replace, turn off), Biometric unlock, Forgot password with Use Recovery Key (new password and new Secret Key, saved and checked before anything is stored, and an I lost my Recovery Key block with a confirmed Remove this vault from this phone), Remove this vault, a screen with Remove from this phone (local files, keys and Drive sign-in only) and Delete everywhere (typed phrase, also deletes the Drive copy), and About), autofill/ (`FigLockAutofillService` fills a username and password in apps and in browsers that support third party autofill, `AutofillAuthActivity` is the unlock and choose screen a suggestion opens, `FillMatching` matches a site by host or an app by package only, `LiveVault` shares the open vault with the service and holds a submitted login for the save screen and the vault an unlock hands to the credential sheet answer; `SaveMatching` decides new, update or same; `FigLockCredentialService` is the Android 14 Credential Manager provider for passwords; after a form is submitted the same screen asks to save the login, or update its password, and never shows the password; no accessibility service, one secret per fill, ADR-0055 decision 7 and its FIG-375 and FIG-383 amendment), and CoreCheck, which the smoke test calls into the Rust core
  src/androidTest/         instrumented tests: FfiSmokeTest runs the real Rust core on a device, KeystoreSealerTest, QuickUnlockTest (a non-auth Keystore key and a fake gate, the sensor is checked by hand),
                           GoogleSessionTest, VaultRepositoryTest and VaultOpenTest and VaultPairingTest (a folder stands in for Drive) need a real Keystore, OnboardingFlowTest, OpenExistingFlowTest, SettingsFlowTest, CredentialFlowTest, AutofillAuthTest, AutofillSaveTest (save and update from a form, and the credential sheet answer; the sheet tests need API 34), DevicesHealthFlowTest, AddDeviceFlowTest, DeviceInviteTest (the trusted side of pairing, with a folder for Drive), SettingsMoreFlowTest, AppFlowTest,
                           VaultBrowseTest, VaultEditFlowTest and AccessibilityTest (package `ui`; the last runs the Compose accessibility checks over every screen) drive the Compose screens and run in the debug build only
scripts/build-ffi.sh       cross-compiles figlock-ffi with cargo-ndk and generates the Kotlin bindings
gradle/libs.versions.toml  the version catalog; every dependency version lives here
```

## What is generated and not committed

`buildFfiDebug` and `buildFfiRelease` (Gradle tasks in `app/build.gradle.kts`) run `scripts/build-ffi.sh`, which
writes into `app/build/generated/ffi/<profile>/`:

- `jniLibs/<abi>/libfiglock_ffi.so` for `arm64-v8a` and `x86_64`, linked for 16 KB pages (Play requires it) and
  checked for it after the build;
- `kotlin/uniffi/figlock_ffi/figlock_ffi.kt`, the UniFFI bindings, generated from the built library so they always
  match the core. They need JNA, which comes from Maven as the `aar`.

Both are registered as generated sources of every variant, so a normal Gradle build produces them first. The task
inputs are the Rust crates the library is built from; an unchanged core is not rebuilt. Release builds turn R8 on
with `app/proguard-rules.pro`.

## Setup

- JDK 17, the Android SDK (platform 37.2, build tools 36, NDK 28.2) and `cargo install cargo-ndk --locked`.
- `rustup target add aarch64-linux-android x86_64-linux-android` (CI does both in the `android` job; `mise.toml` stays iOS and desktop only).
- `ANDROID_HOME` pointing at the SDK; `ANDROID_NDK_HOME` is optional (the newest NDK under the SDK is used).

## Commands (from the repo root)

| Command | What it does |
| --- | --- |
| `just android-ffi` | builds the library and bindings on their own, into `target/android-ffi` |
| `just android-lint` | ktlint and Android Lint, warnings are errors |
| `just android-test` | JVM unit tests |
| `just android-build` | debug app and R8 release app |
| `just android-uitest` | instrumented tests on the running emulator or phone |
| `just android-release` | R8 release APK signed with your local release key (see Release signing) |
| `just android-bundle` | the signed R8 `.aab` Play takes; needs `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` set (see `docs/android-release.md`) |
| `just android-smoke-release` | the instrumented tests against the R8 build, signed with the debug key, without the `ui` package and three classes (`AutofillAuthTest`, `AutofillSaveTest`, `SyncWorkTest`) that need unminified app or library classes; the debug run covers them (see `app/build.gradle.kts`) |
| `just android-uitest-managed` | instrumented tests on a Gradle managed emulator (what CI runs, needs KVM on Linux) |

On an Apple Silicon Mac the emulator needs an `arm64-v8a` system image
(`sdkmanager "system-images;android-33;google_apis;arm64-v8a"`).

## Release signing

`assembleRelease` signs with a local key when `FIGLOCK_RELEASE_STORE_FILE`, `FIGLOCK_RELEASE_STORE_PASSWORD` and
(optionally) `FIGLOCK_RELEASE_KEY_ALIAS` / `FIGLOCK_RELEASE_KEY_PASSWORD` are set in the environment or in
`~/.gradle/gradle.properties`. Without them the release build is unsigned, so CI and contributors still build. Keep
the keystore and passwords outside the repo. Google's OAuth Android client is bound to the package name and the
signing certificate SHA-1 (`keytool -list -v -keystore <jks>`), so each key you sign with needs its own client. The
Play upload key and Play App Signing are set up in `docs/android-release.md`.

## Theme

`theme/Tokens.generated.kt` is generated from `design/tokens.css` by `python3 design/gen-kotlin-theme.py` and is
committed; `just design-check` (CI) fails when the two differ. `FigLockTheme.kt` maps the tokens onto Material 3
roles (dynamic color off, true black dark canvas, agent teal as tertiary). Use `FLSpace`, `FLRadius`, `FLText` and
`FigLock.colors` rather than literals.

## CI

One job (`android` in `.github/workflows/ci.yml`), path-filtered to this folder, `design/tokens.css`, its generator and the Rust
crates the app links. It runs lint, unit tests, both builds, and the smoke test on a managed emulator for the debug
and the R8 release build, so a missing keep rule fails CI and not a customer. A crash or any failure in the release smoke results fails the job too, because Gradle reports success when the app process dies at startup.

## Capture builds (marketing recordings)

The shipped app hides itself from screenshots and recordings. For the website recordings (FIG-410, `docs/capture-script.md`)
build a capture variant with a demo vault, never a release:

```sh
./gradlew -Pfiglock.capture=true :app:assembleDebug   # lifts FLAG_SECURE; release tasks refuse the property
```
