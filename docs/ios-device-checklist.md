# iOS on-device checklist

What the simulator and the XCUITests (`apps/ios/UITests`) cannot reach. Run it on a real iPhone before each
TestFlight build that touches the app, the AutoFill extension or sync. Use a made-up vault (`figlock` demo or a
fresh one), never real logins. Record the result of a run as a comment on the release task.

## What is automated, and where

| Area | Where |
| --- | --- |
| Onboarding, recovery, forgot password | `OnboardingUITests`, `ForgotPasswordUITests`, `RecoveryKeySettingsUITests` |
| Unlock, wrong password, pause | `LockScreenUITests` |
| Search, edit, add, lock and unlock again, settings rows | `VaultFlowUITests` |
| Item detail, tags, import, export, health, deleted items | the other `*UITests` files |
| Accessibility audit, largest text size, dark mode | paused (FIG-328); do the manual part below |
| iPad layout and keyboard | `IPadVaultUITests`, `IPadKeyboardUITests` |

## AutoFill (the extension cannot be driven in the simulator)

Settings > Passwords > Password Options: turn on FigLock, turn off other providers for the run.

Safari (iPhone):

1. Open a site whose host matches a login in the vault. Tap the username field: the QuickType bar offers
   FigLock; tapping it asks for Face ID and fills username and password.
2. Open a site with no matching login. The list shows "No saved login for <site>" with every login, newest first, and
   search works. Picking one fills it.
3. Cancel the Face ID prompt: nothing is filled and no error sticks.
4. Lock the vault in the app, then AutoFill again: it still asks only for Face ID and works (read only, ADR-0041).
5. A page with a one-time-code or credit card field does not offer FigLock logins.

Three apps (use any apps that have a login form; note the names in the run record):

6. A first-party app with web credentials (for example an app whose site is in the vault): the suggestion appears on
   the username field.
7. An app with a custom text field (a banking or social app): the keyboard key "Passwords" lists FigLock.
8. An app that shows its login in an in-app browser: AutoFill works there as in Safari.

For each: filled values are the right ones, the extension returns to the app within about 2 seconds, and nothing is
left on the pasteboard.

Also check: the extension's memory stays under its limit with a large vault (import 10,000 generated items first).

## Quick unlock and device-only behaviour

1. Face ID unlock works after a cold start; a failed Face ID falls back to the password.
2. Changing enrolled faces (or removing and re-adding Face ID) makes quick unlock ask for the password once
   (`.biometryCurrentSet`).
3. The vault folder is excluded from backups and uses protection class `completeUntilFirstUserAuthentication` (the
   simulator does not report it; check with a debug build and the file attributes in Xcode's device container).
4. Copy a password: the pasteboard clears after 30 seconds and the copy does not appear in Universal Clipboard.
5. App switcher and screen recording show the privacy cover, not vault content.

## Two-device sync with a Mac

Needs a Mac with the FigLock desktop app or CLI, joined to the same vault, and the same Google Drive account (or the
same iCloud Drive folder).

1. Create an item on the phone. On the Mac `figlock sync` (or wait for the poll): the item is there.
2. Edit the same item's title on both devices while offline (airplane mode on the phone), then reconnect. Both devices
   converge to the same result with no error and no duplicate item.
3. Delete an item on the Mac: it moves to Recently deleted on the phone after a sync; Recover on the phone brings it
   back on the Mac.
4. Revoke the phone from the Mac's device list: the phone shows the removed-device banner and stops writing.
5. Add a tag on the phone: the tag shows on the Mac.

## Accessibility (manual part)

The automated Xcode audit is paused while it is made reliable on CI (FIG-328), so this section is now the only accessibility check. Also look at contrast, clipped text and tap-target size on each screen at the default and the largest text size, and in dark mode:

1. VoiceOver on: every screen reads in a sensible order, buttons say what they do, secret values read as hidden until
   revealed and are never spoken while hidden.
2. Dynamic Type at the largest accessibility size on the smallest iPhone: nothing is clipped and every control is
   reachable by scrolling.
3. Reduce Motion on: no parallax or large movement.
4. Increase Contrast and Bold Text on: text stays readable.
5. Compare each screen with `design/prototypes/ios`.
