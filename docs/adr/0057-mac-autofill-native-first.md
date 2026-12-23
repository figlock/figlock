# ADR-0057: Mac AutoFill starts with the native credential provider, the browser extension follows

- Status: Proposed (implemented in FIG-429: the extension, the publisher, the Settings switch and the packaging; awaiting review)
- Date: 2026-12-22
- Decision: D57 in `docs/decisions.md`
- Task: FIG-429

## Context

The iPhone app autofills logins through an AutoFill Credential Provider extension (ADR-0041 decision 7). The Mac
app has nothing like it: the feature matrix lists "Mac AutoFill / browser autofill" as not built. Two targets
exist on a Mac. macOS has its own credential provider framework (System Settings > General > AutoFill &
Passwords), used by Safari and native apps. Chrome, Firefox, Arc and Brave ignore it and need their own browser
extension (phase 4, WXT) with a native-messaging host.

## Decision

1. **Native first.** Build a macOS `ASCredentialProviderViewController` app extension and embed it in the
   desktop app bundle (`Contents/PlugIns/`). The browser extension is a separate follow-up task.
2. **Same shape as iOS.** The extension is read-only: it never syncs, never writes, never derives a key from the
   password. It unlocks only through quick unlock (the Secure Enclave key, ADR-0025 and ADR-0054) and holds one
   secret at a time.
3. **Shared code.** The Rust core compiled through the existing UniFFI Swift bindings reads the vault; Swift
   supplies the credential provider UI and the identity store (`ASCredentialIdentityStore`) so Safari can offer
   logins by website.
4. **Same team signing, no prompts.** The extension is signed by our team so it reads the shared keychain items
   without a prompt (ADR-0031 and ADR-0056).

## Spike findings (FIG-429, 2026-12-23)

Read from the repo and Apple's documentation, and confirmed with a spike host and extension (finding 1).

1. **Signing works on a Developer ID build (verified 2026-12-23).** The credential provider needs the
   `com.apple.developer.authentication-services.autofill-credential-provider` entitlement on the extension and on
   the app that contains it, and it is a restricted entitlement, so a provisioning profile must allow it.
   Release builds are signed today with a plain Developer ID Application certificate, no profile and no
   entitlements (`docs/macos-signing.md`, `scripts/sign-macos-app.sh`). The Apple Developer portal lists the
   capability for iOS, visionOS and macOS with Developer ID provisioning support. Two explicit App IDs were
   registered with it (`com.figlock.desktop` for the app and `com.figlock.desktop.autofill` for the extension),
   and a Developer ID profile was generated for each against the existing Developer ID Application
   certificate. Decoding both profiles shows platform OSX, team `8MA98VD2G2`, the AutoFill entitlement set to
   true, and `keychain-access-groups = 8MA98VD2G2.*`. A minimal host app and extension (`apps/desktop/autofill`) was then signed with
   `scripts/sign-macos-autofill.sh` (Developer ID, hardened runtime, both profiles embedded, sandboxed extension)
   and launched on macOS 27: `codesign --verify --strict --deep` passed, the extension registered with
   pluginkit and appeared under System Settings > General > AutoFill & Passwords as "FigLock". Apple notarized it (status Accepted, no profile or entitlement
   complaints), and a quarantined copy passes `spctl` as Notarized Developer ID and registers the extension.
   A fill test then ran against a login form in the spike host
   (Edit > AutoFill > Passwords, choose FigLock, click the test button). A SwiftUI form
   (`textContentType`) filled only the password field. A plain AppKit form (`NSTextField.contentType` set to
   username and password) filled both fields, so the system treats it as one login form. Web views in the
   Tauri window and in browsers are untested. Still to prove: a run on a second, clean Mac, a fill into a
   real Safari login page, and the Tauri web view. The profiles are not committed; the release workflow needs them as secrets.
2. **The extension must be sandboxed; the desktop app is not.** A macOS app extension runs in the App Sandbox.
   It cannot read the vault folder the person picked, `~/Library/Application Support/figlock` or the CLI's
   files. As on iOS, the app writes a copy the extension can read into a shared App Group container. On macOS
   the group id must start with the team id (`8MA98VD2G2.<name>`), and an App Groups entitlement is not
   restricted, so it needs no profile.
3. **Quick unlock from the extension.** The Secure Enclave key blob is a file (`quick-unlock.blob`), not a
   keychain item, so it can be copied into the group container and used by the extension with a Touch ID
   prompt. Whether a sandboxed extension can read the Secret Key, kept in the login keychain with a team
   partition list (ADR-0031), is not known: sandboxed apps normally reach only their own keychain access
   group. The likely answer is the same as iOS: the app also writes the Secret Key (or an `AUK`-sealed
   autofill index, ADR-0041 decision 7) into the group container sealed under the Secure Enclave key. Both profiles grant the keychain access group
   `8MA98VD2G2.*`, so the data protection keychain shared between the app and the extension is also possible.
4. **Packaging.** Tauri's `bundle.macOS.files` can place `FigLockAutoFill.appex` under `Contents/PlugIns/`
   (the CLI is already added through `externalBin`). The appex is built with `xcodebuild` from a small
   XcodeGen project, as `apps/ios/` does, then signed inside-out before the app by `sign-macos-app.sh`
   (nested code first), with its own entitlements and profile. The release workflow runs on `macos-latest`
   and has Xcode.
5. **Reuse.** `apps/ios/Shared` already holds the matching, identity-store and quick unlock code
   (`Autofill/ServiceMatch.swift`, `CredentialIdentities.swift`, `Unlock/*`). The extension should share it
   through that Swift package rather than copy it.

## Vault wiring design (FIG-429, 2026-12-23)

What the extension needs to open the vault, read from `AutofillAccess` (iOS) and the Rust unlock path:

- the vault folder (`vault.json`, `devices/`, `log/`), read-only;
- the quick unlock blobs: `quick-unlock.qk` (the opaque Secure Enclave key blob) and `quick-unlock.blob` (the Account
  Unlock Key wrapped to it). The Mac files have the iOS layout already, and the CLI and the desktop app already share
  them across two differently signed processes, so a third process of the same team can use them;
- the device keys. `open_quick_unlock` binds the blob to the device id and `unlock_vault_with_key` takes the device
  keys (they carry the revoked-device check), so throwaway keys would skip that check. The extension needs the real
  ones.

It does not need the Secret Key or the password, so finding 3's open question narrows to the device keys.

1. **The app publishes, the extension only reads.** After an unlock or a sync the desktop app copies the three items
   above into the App Group container `8MA98VD2G2.com.figlock.shared`: `vault/`, `device/`, `qk` and `blob` files.
   The extension opens that container read-only. Nothing in it is plain text except what is already ciphertext; the
   device keys are the one secret.
2. **Device keys in a shared keychain group.** The device keys go into the data protection keychain under the access
   group `8MA98VD2G2.com.figlock.shared`, as iOS does (`KeychainSecretStore(accessGroup:)`), not into a file. Both
   profiles grant `8MA98VD2G2.*`. The CLI keeps using the login keychain; the app is the only writer of the shared
   copy, so the CLI needs no profile.
3. **Swift side.** `apps/ios/Shared` builds for macOS 14 (done: the xcframework has a macOS slice, UIKit-only files are
   gated). The extension reuses `LocalVault`, `SecretKeyKeeper`, `QuickUnlock`, `AutofillAccess`, `ServiceMatch` and
   `VaultLog`; the one new piece is a chip over the Mac key blob (`CryptoKit` `dataRepresentation`, as
   `figlock-biometric/swift/enclave.swift`), where iOS keeps a permanent keychain key.
4. **Slices.** (a) Shared for macOS (this PR); (b) the extension with that chip, reading a vault from the container
   (a test publisher in the spike host fills it, so Touch ID, the list and the fill run end to end); (c) the desktop
   app's publisher and the shared keychain write (Rust plus a Swift shim); (d) `ASCredentialIdentityStore` so Safari
   suggests logins by site; (e) packaging in `bundle.macOS.files`, signing in `sign-macos-app.sh`, the release
   workflow secrets; (f) the 10,000 login memory measurement.

## As built (FIG-429)

- **Publisher.** `figlock-session::autofill` mirrors the vault folder into the App Group container, copies the two
  quick unlock files, and writes the 80 byte device keys into the shared keychain group
  (`figlock-biometric::keychain::put_in_group`). It is serialized with the vault by living in the desktop app's
  `Desk` (`desk/autofill.rs`): a full unlock republishes everything, the sync round (which a save also triggers)
  republishes what changed. `quick-unlock.json` (the failed attempt count the extension keeps) is only reset on a
  full unlock, so the extension's counter is not wiped by a background sync.
- **The Secret Key is not shared.** The quick unlock blob wraps the Account Unlock Key, which is all the extension
  needs, so the finding 3 question is closed: no password and no Secret Key reach the container.
- **Off means gone.** The Settings switch, Touch ID off and anything that ends the Secure Enclave key remove the
  copy, the shared device keys and the system identities. The wanted flag is `autofill.json` in the FigLock home.
- **Safari suggestions.** `figlock-biometric::identities` hands `ASCredentialIdentityStore` the site, username and
  record id of every login (no password). Logins with no username are left out, as on the iPhone.
- **Packaging.** `scripts/build-macos-autofill.sh` builds the extension (both architectures for the universal
  release), `tauri.bundle.conf.json` places it in `Contents/PlugIns`, and `sign-macos-app.sh` signs it and the app
  with their entitlements and the two Developer ID profiles. The release workflow needs the secrets
  `MACOS_APP_PROFILE` and `MACOS_AUTOFILL_PROFILE` (see `docs/macos-signing.md`).

## Still open

- A real Safari fill on a website and a clean-Mac install of the final signed release build.
- Memory and item count: measure a full replay of 10,000 logins in the extension process, as FIG-166 did.
- The browser extension, for browsers other than Safari.

## Alternatives considered

- **Browser extension first:** covers more browsers, but needs the native-messaging host and a larger new surface.
  Kept as the next step.
- **Accessibility-based typing into other apps:** broad permissions and fragile; rejected, as on Android (ADR-0055).

## Consequences

- Safari and native apps get AutoFill with Touch ID; other browsers wait for the extension.
- The desktop build gains an Xcode step and a second signed bundle component.
