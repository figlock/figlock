# ADR-0057: Mac AutoFill starts with the native credential provider, the browser extension follows

- Status: Proposed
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

## Open questions, to settle before code

- **Vault access path:** the desktop vault lives in a user folder, outside the extension's sandbox. Candidates: an
  App Group container copy the app writes after each commit (as on iOS), or a security-scoped bookmark. The App
  Group copy is the working assumption.
- **Packaging an appex inside the Tauri bundle:** Tauri copies extra files into the bundle through
  `bundle.macOS.files`, and the appex is built with Xcode or `xcodebuild` in the release workflow and signed
  and notarized with the app. Needs a spike.
- **Quick unlock from a second process:** confirm the Secure Enclave key can be used from the extension process
  (the iOS design says yes, with a shared keychain group).
- **Memory and item count:** measure a full replay of 10,000 logins in the extension process, as FIG-166 did on
  iOS.

## Alternatives considered

- **Browser extension first:** covers more browsers, but needs the native-messaging host and a larger new surface.
  Kept as the next step.
- **Accessibility-based typing into other apps:** broad permissions and fragile; rejected, as on Android (ADR-0055).

## Consequences

- Safari and native apps get AutoFill with Touch ID; other browsers wait for the extension.
- The desktop build gains an Xcode step and a second signed bundle component.
