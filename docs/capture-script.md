# Website capture script

The order in which we record every FigLock flow for figlock.com (FIG-410). Two stories, in this order: first what an
everyday person does with passwords and websites, then what a developer does with tokens and agents.
`docs/feature-matrix.md` lists every feature; each take below names the matrix rows it covers.

## Ground rules

- **Capture builds only.** iOS and iPad: a TestFlight build from the `Release (iOS)` workflow run by hand with **capture** ticked (temporary, FIG-411 reverts it), or a debug build with `OTHER_SWIFT_FLAGS='$(inherited) -DFIGLOCK_CAPTURE'` on a simulator.
  Android: `./gradlew assembleDebug -Pfiglock.capture=true` (refuses release tasks). The Mac app and the CLI do not
  block recording. Never ship a capture build and never turn the switch into a user setting.
- **Made-up data only.** One demo persona and vault ("Alex Rivera", items in the table below). No real accounts, tokens,
  Drive account or Secret Key on screen. Use a throwaway Google account for Drive and revoke it afterwards.
- **Status bar:** 9:41, full battery, full signal (`xcrun simctl status_bar ... override`; Android demo mode).
- **Light and dark:** record every take in light. Then re-record the hero takes (marked LD) in dark. The site swaps the
  clip with `prefers-color-scheme`. The rest of the takes are not worth doubling: same flow, same timing.
- **Format:** phones 1170x2532 or native, iPad landscape 13 inch, Mac window 1440x900 at 2x, CLI terminal 100x30 in the
  brand font and colours. 30 fps, no audio, each take 10 to 40 s so it can loop. Name: `<device>-<nn>-<slug>-<light|dark>.mp4`.
- **Who:** `[C]` Claude records it end to end. `[H]` hybrid: Claude drives, you give Face ID, Touch ID or fingerprint, or do the
  taps Claude cannot (real iPhone). `[Y]` you record it yourself.

## Set-up, once (not recorded)

1. Build the demo vault on the Mac with the CLI, from a clean `~/Library/Application Support` data dir (`figlock init`,
   then `figlock add` for the items below). Sync it to the throwaway Drive. This vault is what the phones join in part 2.
2. iPhone and iPad simulators: boot, set appearance, `-figlock-seed-demo -figlock-unlock-demo` gives a standalone demo
   vault for the solo takes.
3. Android emulator (Pixel, API 35) with a fingerprint enrolled (`adb emu finger touch 1`). Real phone for the autofill takes.

Demo items: *Everyday* - Netflix, Gmail, Amazon, Bank of Example (logins with websites), Wi-Fi password note, Passport
scan (document), Insurance policy (document), Home alarm code (note). *Developer* - OpenAI token (allowed host
`api.openai.com`), GitHub token, Stripe test key, `.env` bundle for "shop-api", SSH key "deploy".

## Part 1 - Everyday person (every device, solo)

Run each take on the Mac app, iPhone, iPad and Android unless the row says otherwise. The CLI has its own part 3.

| # | Take | Matrix rows | Who |
| --- | --- | --- | --- |
| 1.01 | Welcome, **create a vault**: choose where (Drive), master password with live strength meter, Secret Key shown | 9.1, 17.1 to 17.3, 2.10 | C (sim), H (Android Keystore prompt) |
| 1.02 | **Emergency Kit** saved and the "check you saved it" step | 8.3 | C |
| 1.03 | **Recovery Key** offered, saved, verified by typing the last groups | 8.6, 17.4 | C |
| 1.04 | **Quick unlock** offered and turned on (Touch ID, Face ID, fingerprint) | 7.3, 7.4, 7.18, 17.5 | H |
| 1.05 | Lock, then **unlock with biometrics** and with the password | 7.1, 7.2, 7.5 | H |
| 1.06 | **Add a website login**: title, username, generated password, website, tags, notes (LD) | 3.1, 3.13, 3.16, 2.1 to 2.7 | C |
| 1.07 | **Generator**: length, symbols, passphrase mode, use this password | 2.1 to 2.9 | C |
| 1.08 | **Search and filter** the vault, empty search, clear button, tag chips (LD) | 4.1 to 4.9 | C |
| 1.09 | **Open a login**: reveal, copy, clipboard clears, secret re-masks | 1.4 to 1.7, 1.9 | C |
| 1.10 | **Secure note** (Wi-Fi, alarm code) and a **custom field** | 3.5, 3.15 | C |
| 1.11 | **Document**: attach a passport scan, save it back out | 3.9 to 3.11 | C |
| 1.12 | **Edit, delete, recently deleted, restore**, discard-changes guard | 5.1 to 5.9, 1.14 | C |
| 1.13 | **Password health**: weak, reused, old, opt-in breach check (Mac, Android) | 12.1 to 12.5 | C |
| 1.14 | **Autofill on the phone**: open a login page in Safari / Chrome and an app, tap the suggestion, unlock, fill (LD) | 16.1 to 16.3 | H, real device |
| 1.15 | **Sync**: sync now, status line, sign in to Google, several places, sync off | 10.1 to 10.10 | C |
| 1.16 | **Settings tour**: Security (auto-lock, show Secret Key, change password, rotate key), Appearance, Sync, About | 7.8 to 7.15, 8.1, 8.2, 1.18, 1.22 | C, H for biometric prompts |
| 1.17 | **Forgot password**: reset with the Recovery Key | 8.9 | C |
| 1.18 | **Screen protection**: the shipped app hides itself (record the *normal* build, from a real phone camera or the cover) | 7.16 | Y |
| 1.19 | **Remove the vault from this device** | 9.12 | C |

## Part 2 - Sequences across devices

| # | Take | Matrix rows | Who |
| --- | --- | --- | --- |
| 2.01 | **Mac to iPhone.** Mac: Settings > Devices > Add device, invite code and fingerprint. iPhone: Open an existing vault, Join, enter code, compare the short code, wait for approval. Mac approves. The vault appears with all items. Repeat on the iPad. (LD) | 11.4 to 11.6, 9.5, 17.6 | H (Face ID, approval on the Mac) |
| 2.02 | **Mac to Android.** Same flow with the Android app, fingerprint at the end. (LD) | 11.4 to 11.6, 17.6 | H |
| 2.03 | **Change on one, see it on the others**: add a login on the Mac, sync, it shows on iPhone and Android; edit on Android, shows on the Mac | 10.1, 10.23 | C + H |
| 2.04 | **Devices list**: this device, fingerprints, rename, **revoke** a device, the removed device's screen | 11.1 to 11.3, 11.7 to 11.9 | C |
| 2.05 | **Open from Drive on a fresh phone** (second Android take, not via a Mac approval) | 9.6 | C |

## Part 3 - Developers and agents (Mac app and CLI)

| # | Take | Matrix rows | Who |
| --- | --- | --- | --- |
| 3.01 | **CLI install** (`brew install` or `curl figlock.com/install.sh`), `figlock --help`, `figlock open` | 14.4, 1.3, 9.5 | C |
| 3.02 | **Install the CLI from the Mac app** (Settings > Command line tool) | 14.1 to 14.3 | C |
| 3.03 | `figlock add`, `get`, `copy`, `find`, `generate`, `--json`, pipe a secret from stdin | 1.1, 5.1, 6.10 | C |
| 3.04 | **API token and env bundle** in the app: allowed hosts, expiry, paste a `.env` (Mac) | 3.3, 3.4, 3.6, 3.7 | C |
| 3.05 | **SSH key item** | 3.8 | C |
| 3.06 | **Import** from a Chrome / Bitwarden CSV (dry run first) and **export** | 6.1 to 6.9 | C |
| 3.07 | **Agent flow, broker HTTP:** an agent (Claude Code in a terminal) calls `figlock http https://api.openai.com/...`; the Mac shows the approval card with program, path and reason; Touch ID; the response comes back, the token never printed. Then a call to a host not on the allow-list is refused (LD) | 13.8, 13.9, 13.18, 13.19 | H (Touch ID) |
| 3.08 | **Agent flow, `figlock run`:** inject a bundle as environment variables, output scrubbed of the secret | 13.14 to 13.17 | H (Touch ID) |
| 3.09 | **Grant lifetimes and revoke**: once, 15 min, until lock; `broker grants`, `broker revoke` | 13.2, 13.3, 13.11 | H |
| 3.10 | **Audit log**: `figlock audit`, verify the chain, a refused request in the log | 13.24 to 13.26 | C |
| 3.11 | **Skill install**: `figlock skill install`, the agent reads it and uses the broker | 13.1 | C |
| 3.12 | **Lock the broker**, forget all grants | 13.5 | C |

## How each device is recorded

| Device | Tool | Notes |
| --- | --- | --- |
| iPhone and iPad simulators | `xcrun simctl io <id> recordVideo --codec h264 out.mp4`; Claude drives with the Xcode device-interaction tools or the XCUITest flows | Face ID prompts: Claude sends the match with `xcrun simctl spawn <id> notifyutil -p com.apple.BiometricKit_Sim.pearl.match` (Face ID) after enrolling in Features > Face ID |
| Real iPhone (autofill, Face ID) | QuickTime > New Movie Recording over USB, or the control-centre recorder | You tap; Claude only prepares the vault and watches |
| Android emulator | `adb shell screenrecord`, driven by `adb shell input` and UIAutomator; fingerprint with `adb emu finger touch 1` | Needs `brew install android-platform-tools` |
| Real Android | scrcpy `--record`, you give the fingerprint | Autofill take 1.14 |
| Mac app | `screencapture -v` or `ffmpeg -f avfoundation`, Claude drives the window with computer-use | You give Touch ID |
| CLI | `asciinema rec`, rendered with `agg` to GIF/MP4 | Real run against the demo vault, no editing of output |

## Order of work

1. Build the demo vault and all four capture builds (Claude).
2. Part 1 on each simulator and emulator, light mode (Claude), then the LD takes in dark (Claude).
3. Part 3 CLI takes that need no biometrics (Claude).
4. A sitting together for every H take: 1.04, 1.05, 1.14, 2.01, 2.02, 3.07 to 3.09.
5. Review each clip, trim, name, attach to FIG-410, hand over to the site task.
