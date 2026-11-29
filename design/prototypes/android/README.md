# FigLock for Android - Material 3 prototype

Reference prototype for the Android phone app, built from `design/DESIGN.md` and `design/tokens.css` and matching the
iPhone, iPad and desktop prototypes (same screen set, flow, wording and brand). It is a reference, not shipped code
(`design/DESIGN.md` 11).

Open `index.html` in a browser. It is one self-contained file with no network requests. All sample data is made up.
Sample sign-in for the unlock screen: vault password `sample-vault-pass`, Secret Key `FL1-ABCD-EFGH-JKLM-NPQR-STUV`.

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
| Biometric wording | Fingerprint or face, in buttons, the BiometricPrompt and approvals. |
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

## Material 3 component mapping per screen

| Screen | Material 3 components |
| ------ | --------------------- |
| Welcome | Filled, tonal, outlined and text buttons stacked, edge-to-edge hero. |
| Create vault (3 steps) | Small top app bar with back arrow, linear progress indicator, filled text fields with floating labels and supporting text, trailing icon buttons (show), password strength meter, banner, modal bottom sheet for Emergency Kit options, circular loading state on the button. |
| Pair a new device | Small top app bar, segmented button (Scan code, Enter code), outlined text field with error supporting text, circular progress indicator, switch in a list item. |
| Unlock | Filled button with biometric icon, filled text field with trailing visibility toggle, tonal and text buttons, error supporting text, paused-entry banner, BiometricPrompt dialog. |
| Recovery | Small top app bar, filled text field, list items with leading icons and trailing chevrons, banner. |
| Vault list | Large collapsing top app bar (title fades into the small bar on scroll), search bar, filter chips, two-line list items with leading icon, split trailing icon button and teal agent marker, extended FAB (Add item), navigation bar (3 destinations), overflow menu. |
| Search view | Full-screen search view (back arrow, input, clear), recent searches list, results with a "why it matched" chip and typo correction. |
| Item detail | Small top app bar with edit and overflow menu, list items with overline labels and trailing slots (copy, reveal), countdown linear progress, input-style chips for tags, host chips, delete list item that opens a dialog. |
| Add and edit item | Top app bar with close and filled Save, outlined text fields with floating labels, multi-line field, input chips with remove, discard changes dialog. |
| Password generator | Modal bottom sheet with drag handle, slider, two switches, filled and tonal buttons. |
| New item | Modal bottom sheet with three list items. |
| Settings | Large collapsing top app bar, list subheaders, list items with chevrons and a trailing switch, navigation bar. |
| Security | Small top app bar, switches, radio-button dialog for Auto-lock, confirmation dialogs, three-line list items. |
| Devices | List items with split overflow menu, device sheet, rename dialog with text field, revoke dialog, tonal button. |
| Sync and storage | Radio list items, status list item, tonal button with busy state, snackbar. |
| Friendly error state | Hero with icon, filled and text buttons. |
| Recently deleted | Small top app bar with overflow menu (Restore all, Delete all forever), three-line list items with a tonal Restore button, modal bottom sheet per item, delete forever dialog, empty state. |
| Agents | Large top app bar, teal list items, text button Revoke, revoke dialog, navigation bar badge. |
| Agent approval card | Modal bottom sheet with teal edge, list of who, what, how, where and how long, single-select filter chips, filled teal (or warning for Reveal) button and outlined Deny, BiometricPrompt. |
| Delete confirmation | Basic dialog with icon, headline, supporting text, text Cancel and tonal danger Delete, snackbar with Undo. |
| Privacy cover | Recents (Overview) screen with a blanked FigLock card. |
| AutoFill dropdown | Autofill popup list under the focused outlined text field, then BiometricPrompt, then filled fields. |
| Credential Manager | Modal bottom sheet with provider option cards, outlined and text buttons, then BiometricPrompt. |
| Expanded window | Navigation rail, list pane with search bar and extended FAB, detail pane. A medium window (600 to 839 dp) keeps the rail with one pane. |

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
