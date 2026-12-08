# FigLock for Android - Material 3 prototype

Reference prototype for the Android phone app, built from `design/DESIGN.md` and `design/tokens.css` and matching the
iPhone, iPad and desktop prototypes (same screen set, flow, wording and brand). It is a reference, not shipped code
(`design/DESIGN.md` 11).

Open `index.html` in a browser. It is one self-contained file with no network requests. All sample data is made up.
Sample sign-in for the unlock screen: vault password `sample-vault-pass`, Secret Key `FL1-ABCD-EFGH-JKLM-NPQR-STUV` (the check step asks for `NPQR-STUV`).

## Brand and colour

- Only FigLock tokens are used: colours, type sizes, 4 dp spacing, radius, motion and the 48 dp touch target.
  Material 3 roles are mapped onto them in the page CSS (primary, tonal container, surface container, outline,
  inverse surface). No new colours or type scales.
- **Dynamic colour is off.** Material You is worth offering later as an opt-in setting ("Match my wallpaper").
  Agent teal and the status colours (success, warning, danger) should stay fixed in that mode, so "teal means an
  agent" and the contrast numbers in `DESIGN.md` still hold. Re-check contrast for every generated palette.
- Type is Roboto (named in the font stack; no font file is bundled, so it falls back to the system sans-serif).
  Secrets use the JetBrains Mono stack. Icons are inline SVG drawn in the Material Symbols outline style; the Android
  app uses the Material Symbols font, mapped by name as set out in `design/DESIGN.md` 7.

## Controls (left panel)

| Control | What it does |
| ------- | ------------ |
| Device size | 360 x 800 dp or 412 x 915 dp. Drawn at true dp, then scaled to fit the window. |
| Theme | Light, dark, or system. |
| Text size | Default, large (130 percent), 200 percent. Rows and buttons wrap, nothing truncates. |
| Biometric wording | Fingerprint or face, in buttons, the Settings row, the BiometricPrompt and approvals. |
| Reduce motion | Removes slides, fades, ripples and sheet motion. State changes stay. |
| TalkBack overlay | Numbered focus order and spoken labels on unlock, vault list, item detail and the agent approval card. The order is also listed in the panel. |
| Screen | Picker for every screen, plus previous and next. Every screen is also reachable by tapping. |
| System back | Plays the predictive back animation, then goes back. Dragging from the left edge of the screen does the same. |
| Restart app | Back to the welcome screen with fresh sample data. |

The expanded window reference changes the handset to 840 x 720 dp (navigation rail, list and detail panes).

## Android behaviour shown

- Edge to edge: content draws under the status bar and gesture bar, with insets applied to bars, sheets and the snackbar.
- Predictive back: edge drag preview (scale and corner radius) on screens and sheets.
- Modal sheets have a drag handle and drag to dismiss. Scrims and Escape close overlays.
- Secrets are masked by default (fixed-length dots). Show reveals for 10 seconds with a countdown bar and text.
  Copy says the clipboard clears in 30 seconds. FigLock is blanked in recents.
- Simulated, not real: the BiometricPrompt match (tap the sensor), the camera viewfinder, Google Drive sign-in,
  the Chrome page behind AutoFill and Credential Manager, and the file picker.

## Kept in step with the iPhone app

The screens, order, wording and flows follow the shipped iPhone app (checked against the app on a simulator, 8 Dec 2026),
not just the iPhone prototype. When the iPhone app changes, change this file in the same pull request. What is the same:

- **Welcome**: logo centred, one line of copy, two buttons (Create a new vault, Open an existing vault). Open an existing vault
  lists Join by pairing and Google Drive. Android supports Google Drive as its only remote (ADR-0055): there is no folder on this phone and no
  iCloud Drive row, so ignore the iPhone's iCloud Drive and folder options when comparing. Sync and Recover your vault follow the same rule.
- **Create vault**: 5 steps (password with an 8 character minimum, Secret Key, Download your Secret Key, Check that you saved
  it with the last two groups, optional Recovery Key with Skip for now).
- **Unlock**: logo and wordmark top left, "Enter your password", Unlock at the foot, Forgot password. With fingerprint (or face) on,
  it first shows "Welcome back" with the biometric button and Use password. (The iPhone starts Face ID by itself; Android's
  BiometricPrompt opens on its own too, here it waits for a tap so the screen can be reviewed.)
- **Vault**: Vault title, a more menu (Password generator, Recently deleted) and a plus button in the top bar, Search, chips
  All / Passwords / Notes / Other, an item count, grouped rows with a tinted icon tile and a chevron, bottom navigation with two
  destinations (Vault, Settings). Touch and hold a row for Copy username, Copy password and Edit (the iPhone swipe action).
  There is no FAB: New secret is the plus button, as on the iPhone and iPad.
- **New secret** sheet: Password, Secure note, Document, then More for Developer (API token, Env bundle, SSH key).
- **Item detail**: one card of labelled rows; tap a row to copy, the eye shows a secret for 10 seconds; the more menu has Edit and Delete.
- **Edit**: Name, Username, Password (eye and generator, "Unchanged" for an existing one, Remove the stored password), One-time code
  secret, Websites with Add website, Add custom field, Notes, Tags.
- **Generator**: Password or Passphrase, with the same options (length, lowercase, uppercase, digits, symbols, avoid look-alikes;
  words, separator, capitalize, add a number).
- **Settings**: General (Appearance, Auto-lock, Fingerprint), This vault (Security, Password health, Devices, Sync, Import, Export),
  More (Remove this vault, About FigLock, Lock). Security is Vault password, Secret Key and Recovery Key, plus an Android-only
  Privacy group (block screenshots and recents preview).
- **Devices** (WhatsApp style: Add device card, Your devices list), **Sync** (Where your vault is kept), **Recently deleted**
  (items stay until restored, Recover all), **Password health**, **Import**, **Export** and **Remove this vault** use the iPhone wording.
- **Dark theme** is the iPhone one: a true black canvas with iOS-style grey cards. The colour tokens are the current
  `design/tokens.css`, inlined.

What is deliberately different (Android conventions): Material 3 components and the top app bar, switches and radio rows,
BiometricPrompt, Credential Manager and AutoFill dropdown, the predictive back gesture, navigation rail on wide windows, and the
Agents screens. The Agents tab is not in the iPhone app yet, so it is not in the bottom navigation here; the Agents and approval
card screens stay in the screen picker as the reference for when agent approvals reach mobile.

## Material 3 component mapping per screen

| Screen | Material 3 components |
| ------ | --------------------- |
| Welcome | Hero with centred logo, filled and tonal buttons stacked in a sticky foot. |
| Open an existing vault | Small top app bar with back, grouped list card with tinted icon tiles and chevrons. |
| Create vault (5 steps) | Small top app bar with back arrow, linear progress indicator, filled text fields with floating labels and supporting text, trailing icon buttons (show), password strength meter, banner, modal bottom sheet for the Secret Key download options, circular loading state on the button. |
| Pair this phone | Small top app bar, segmented button (Scan code, Enter code), outlined text field with error supporting text, circular progress indicator, filled text field for the password after approval. |
| Unlock | Centred hero with filled and tonal buttons (fingerprint first), or brand row, filled text field with trailing visibility toggle, filled Unlock button, text buttons, paused-entry banner, BiometricPrompt dialog. |
| Recovery | Small top app bar, filled text field, list items with leading icons and trailing chevrons, banner. |
| Vault list | Large collapsing top app bar with more and plus icon buttons, search bar, filter chips, grouped card of two-line list items with a tinted icon tile and chevron, navigation bar (2 destinations), overflow menu. |
| Search view | Full-screen search view (back arrow, input, clear), recent searches list, results with a "why it matched" chip and typo correction. |
| New secret | Modal bottom sheet with drag handle, grouped cards of list items, expandable More row. |
| Item detail | Small top app bar with an overflow menu (Edit, Delete), one card of list items with overline labels, row tap to copy, trailing reveal toggle, countdown linear progress, tag chips. |
| Edit item | Top app bar with close and filled Save, outlined text fields with floating labels, multi-line field, text buttons, input chips with remove, discard changes dialog. |
| Generator | Modal bottom sheet, segmented button (Password, Passphrase), slider, switches, strength meter, filled and tonal buttons. |
| Settings | Large collapsing top app bar, section headers, grouped cards of list items with tinted icon tiles, values and chevrons, navigation bar. |
| Appearance, Auto-lock | Small top app bar, radio list items. |
| Fingerprint | Small top app bar, list items, BiometricPrompt to turn on. |
| Security | Small top app bar, section headers, list items, text button (Show), switch, dialogs, modal sheet to change the password. |
| Password health | Small top app bar, list item button for the breach check, list of items with problems. |
| Devices | Large title, card with illustration and filled button, list items, device sheet, rename dialog with text field, revoke dialog, add device sheet with pairing code. |
| Sync | Section header, list items for each place, tonal button with busy state, snackbar. |
| Import, Export | Radio list items, switches in list items, filled buttons, BiometricPrompt before exporting secrets. |
| Remove this vault | List items, confirmation dialog, dialog with a text field to confirm Delete everywhere. |
| Friendly error state | Hero with icon, filled and text buttons. |
| Recently deleted | Small top app bar with overflow menu (Recover all, Delete all forever), three-line list items with a tonal Restore button, modal bottom sheet per item, delete forever dialog, empty state. |
| Agents | Large top app bar, teal list items, text button Revoke, revoke dialog. Not in the bottom navigation (the iPhone app has no Agents tab yet). |
| Agent approval card | Modal bottom sheet with teal edge, list of who, what, how, where and how long, single-select filter chips, filled teal (or warning for Reveal) button and outlined Deny, BiometricPrompt. |
| Delete confirmation | Basic dialog with icon, headline, supporting text, text Cancel and tonal danger Delete, snackbar with Undo. |
| Privacy cover | Recents (Overview) screen with a blanked FigLock card. |
| AutoFill dropdown | Autofill popup list under the focused outlined text field, then BiometricPrompt, then filled fields. |
| Credential Manager | Modal bottom sheet with provider option cards, outlined and text buttons, then BiometricPrompt. |
| Expanded window | Navigation rail, list pane with search bar and plus button, detail pane. A medium window (600 to 839 dp) keeps the rail with one pane. |

## Motion

Emphasized easing (`--ease-standard`) at the token durations: 80 ms press, 120 ms small state, 200 ms menus, dialogs
and sheets, 320 ms screen changes. Screens slide 30 dp and fade (forward from the right, back from the left). Reduce
motion sets all durations to 0 and removes ripples.

## Notes for the Compose build

- Use the token names as constants (`FigLockColors`, `FLSpace`, `FLRadius`) and build the Material 3 `ColorScheme`
  from them. Do not enable dynamic colour until the opt-in is designed.
- Use `BiometricPrompt`, Credential Manager and the AutoFill framework for real. `FLAG_SECURE` gives the recents
  cover and screenshot blocking.
- The handset frame, status bar and gesture bar are presentation only, not app UI.
