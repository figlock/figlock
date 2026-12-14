# FigLock for Android - Material 3 reference

The reference for every Android screen (FIG-357). It keeps the iPhone app's theme (`design/tokens.css`), copy and logo,
and uses native Material 3 controls wherever iOS uses a platform control. Build and review Android UI against it, and
update it in OpenDesign before changing how an Android screen looks. It is a reference, not shipped code
(`design/DESIGN.md` 11).

Open `index.html` in a browser. It is one self-contained file with no network requests. All sample data is made up.

## What differs from iOS on purpose

| iOS | Android |
| --- | --- |
| Floating pill tab bar | Bottom navigation bar with the active indicator |
| Top-right capsule with More and + | Large top app bar with an overflow menu (Password generator, Recently deleted); add is a floating action button at the bottom right |
| Round back chevron | Top app bar back arrow |
| Sheet with an X | Modal bottom sheet with a drag handle |
| Capsule buttons, label-above text fields | Material 3 buttons, outlined text fields with floating labels |
| Face ID | Biometric prompt wording (fingerprint or face) |
| iCloud Drive | Device folder |

The logo is the in-app logo with rounded corners (22.3 percent of its size), as on iOS. Generator length and passphrase
word count use a minus and plus stepper, as on iOS, not a slider.

## Controls (top bar)

Theme (light, dark or both) and device size (412 x 915 dp or 360 x 800 dp). Frames are grouped by flow: welcome and vault
source, create vault, unlock, vault, new secret, item detail, settings.
