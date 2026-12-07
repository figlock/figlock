# ADR-0054: Quick unlock has no idle, age or restart limit

- Status: Accepted
- Date: 2026-12-08
- Decision: D54 in `docs/decisions.md`
- Amends: ADR-0041 decision 6 and 7, ADR-0025, `crypto.md` 8
- Task: FIG-351

## Context

`crypto.md` 8 required the password again after a phone restart, 4 hours without use and 7 days since the last
password unlock. On the phone this broke AutoFill: the extension cannot ask for a password, so after a few idle
hours or a restart it showed "Open FigLock" instead of filling. Apple's Passwords fills at any time. The limits were
defaults meant for a desktop session, and on a phone they add friction without a matching gain: the key `QK` is
already a Secure Enclave key that needs a current Face ID or Touch ID match on every use, is
`ThisDeviceOnly` and is ended by the system when the enrolled faces change.

## Decision

1. The policy has no clock and no boot id, on iPhone, iPad, the Mac app and the CLI (they share one rule in
   `figlock-session`). The 4 hour idle limit, the 7 day full-unlock limit and the restart rule are removed, for the
   apps and for the iOS AutoFill extension alike. `FIGLOCK_QUICK_IDLE_SECS` goes away with them. The broker's own
   idle lock for agents (ADR-0050) and the desktop auto-lock timer are separate and unchanged: they lock the app
   screen, and Touch ID opens it again.
2. The password is asked again only when the hardware or the vault forces it:
   - the password changed on another device (the vault no longer opens with the key Face ID holds: `passwordChanged`);
   - the enrolled Face ID or Touch ID set changed, or the key is gone (`biometricsChanged`, ADR-0046);
   - 5 Face ID attempts in a row were not recognised (`tooManyFailures`);
   - the person turned Face ID off, or removed the vault from the phone.
3. A quick unlock state saved before this change may name a removed rule. It decodes as `passwordChanged`: Face ID was
   already ended, so the password is needed once, and the next password unlock turns Face ID on again.
4. `crypto.md` 8 now states the rule once for every platform.
5. No change to the blob format, the keys or the extension's read-only, no-derivation rule.

## Consequences

- AutoFill works when the app is closed, after idle time and after a restart (after the first passcode unlock iOS
  needs to use the Secure Enclave key at all).
- A phone that is unlocked by someone else still needs that person's face for every vault unlock; a stolen phone
  with a known passcode but unknown face gets nothing, as `.biometryCurrentSet` has no passcode fallback.
- The cost: a vault is no longer re-locked behind the password by time. A person who wants that can turn Face ID off.
