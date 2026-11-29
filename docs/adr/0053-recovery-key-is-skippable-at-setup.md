# ADR-0053: The Recovery Key step at setup is skippable

- Status: Accepted
- Date: 2026-11-29
- Decision: D53 in `docs/decisions.md`
- Amends: ADR-0027 (Recovery Key as a required choice at setup)
- Task: FIG-315

## Context

ADR-0027 made the Recovery Key a required choice at setup. The desktop asked for a typed acknowledgement before it
let someone go without one. That reads as a penalty for a choice the product allows, and it sat between the person
and a finished vault.

## Decision

1. The step stays, after the Emergency Kit and its check, on every app that creates a vault (desktop, iPhone and iPad).
   It explains in a line what the key is for and offers "Create Recovery Key" and "Skip for now".
2. "Skip for now" needs no acknowledgement, shows no warning and is never followed by a nag. Settings keeps the
   Recovery Key section, with one quiet line, so it can be turned on later.
3. "Create Recovery Key" shows the single `FLR1-` code once, with save and a typed check of its last two groups, as
   the Emergency Kit does. On iPhone the confirmed key is written into the `vault.json` that creation stores, so a
   vault is never stored half way.
4. No change to the crypto, the file format or the core: the choice was already recorded as `recovery_skip` on the
   desktop, and the iPhone simply makes no key.
