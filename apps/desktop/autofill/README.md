# FigLock AutoFill for Mac

The macOS AutoFill credential provider (ADR-0057, FIG-429): a sandboxed app extension that Safari and other apps
use to fill logins after Touch ID. It ships inside the desktop app as `Contents/PlugIns/FigLockAutoFill.appex`.

- `Extension/` is the extension: it reads the vault copy the desktop app publishes into the App Group container
  `8MA98VD2G2.com.figlock.shared`, opens it with the Secure Enclave quick unlock key, and never writes.
- `Host/` is a small test host (a login form and a demo publisher) used to try the extension without the desktop
  app. It is not shipped.
- `project.yml` is the XcodeGen spec; the Xcode project is generated and not committed.
- `Host.entitlements` and `Extension.entitlements` are applied when signing, with the two provisioning profiles
  (`scripts/sign-macos-autofill.sh`). The AutoFill entitlement is restricted, so an unsigned or ad hoc build cannot
  be tested: sign with the Developer ID certificate, see `docs/macos-signing.md`.

Build the extension with `scripts/build-macos-autofill.sh`. The desktop app turns AutoFill on in Settings, and the
person switches FigLock on once under AutoFill & Passwords in System Settings.
