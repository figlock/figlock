# Releasing the Android app to the Play internal track

A version tag builds the Android app and uploads it to Google Play's **internal testing** track (FIG-188).
`release-android.yml` does it, next to `release.yml` (Mac app and CLI) and `release-ios.yml` on the same `v*` tag. It
never publishes to the public: a build waits on the internal track until someone promotes it (public launch is Phase 6).

## How a build is made

- **Version.** The app follows the Cargo workspace version. `scripts/ios-version.sh` (it is not iOS specific) checks that
  the tag is `v<workspace version>` and prints the version name and a build number. A pre-release suffix is dropped:
  `v0.6.0-rc1` builds as 0.6.0.
- **versionCode.** The workflow run number, which only goes up, so Play accepts every upload. Re-running a failed
  run keeps its number, so a retry after a half-finished upload can be refused: start the workflow again by hand
  instead. A local build keeps versionCode 1 and name 0.0.0.
- **Signing.** Play App Signing. The workflow signs the bundle with the **upload key**; Play removes that signature and
  re-signs the app you install with the **app signing key** it holds. Losing the upload key is recoverable (Play can
  reset it); the app signing key never leaves Google.
- **Upload.** `just android-bundle` builds the R8 `.aab`; `r0adkll/upload-google-play` sends it to the `internal` track.
  The R8 mapping file goes with it so crash traces are readable, and both are kept as a workflow artifact.
- **Checks on the way.** The job fails before building if a secret is missing, and after building if the bundle is not
  signed or is signed with a debug key.

## One-time setup (account holder, not an agent)

Never put a key, password or the service account file in git, issues, logs or screenshots.

1. **Play Console account.** The developer account you already have.
2. **Create the app.** All apps, Create app: name FigLock, default language, App, Free. After the first upload, Play
   App Signing is on by default for new apps.
3. **Upload key.** Make one keystore, keep it in your password manager and never commit it. The alias must be `figlock`
   and the key password the same as the store password (the build uses those defaults):

   ```sh
   keytool -genkeypair -v -storetype PKCS12 -keystore figlock-upload.jks -alias figlock \
     -keyalg RSA -keysize 4096 -validity 9125 -dname "CN=FigLock upload key"
   ```
4. **Service account for CI.** In Google Cloud, in any project owned by the Google account that owns the Play Console (it does not have to be the project that holds the Drive OAuth client), enable the *Google Play Android Developer API*,
   create a service account and download a JSON key. In Play Console, Users and permissions, Invite new users, add the
   service account's email with permission on the FigLock app to **Release to testing tracks** (and view app
   information; for a draft app also *Edit and delete draft apps*), scoped to the FigLock app only. It can take a while to take effect.
5. **GitHub secrets.** In the `release` environment (the one the other release workflows use):

   ```sh
   base64 < figlock-upload.jks | tr -d '\n' | gh secret set ANDROID_UPLOAD_KEYSTORE --env release
   gh secret set ANDROID_UPLOAD_KEYSTORE_PASSWORD --env release
   gh secret set PLAY_SERVICE_ACCOUNT_JSON --env release < service-account.json
   ```
6. **Store listing and policy forms.** Required before the first internal release is accepted: app category, contact
   email, privacy policy URL (`https://figlock.com/privacy`), content rating questionnaire, target audience (18+, not
   for children), ads (none), the Data safety form (below) and the government apps, financial features and health
   declarations (all No).
7. **First upload by hand.** The Play API cannot create the app's first release. Build once locally with
   `just android-release`-style signing (set the `FIGLOCK_RELEASE_*` variables, run `just android-bundle` with
   `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` set) and upload the `.aab` under Testing, Internal testing,
   Create new release. Accept Play App Signing when asked.
8. **Google sign-in.** The OAuth Android client for `com.figlock.android` is bound to a signing SHA-1. Play re-signs the
   app, so also add **Play's app signing SHA-1** (Play Console, Test and release, App signing) as a client in
   the Google Cloud project, or Drive sign-in fails in the Play build. Keep the upload key's SHA-1 for local release builds.
9. **Testers.** Internal testing, Testers: create a list with your own Google account, copy the opt-in link and open
   it on the phone.

## Cut an internal build

Tag as in `docs/releasing.md` (the tag must match the workspace version), or start `Release (Android)` by hand from
`main` in the Actions tab: it builds the workspace version and uploads to the internal track only. Approve the
`release` environment when the run asks. A few minutes after the upload, the build shows on the internal track;
install it from the opt-in link on a physical phone.

## Data safety form (draft, confirm against the form)

FigLock has no server and no analytics, crash reporting or ads. The vault is encrypted on the phone and the only copy
that leaves it is ciphertext in the user's own Google Drive.

| Question | Answer |
| --- | --- |
| Does the app collect or share user data? | No data is sent to FigLock or its developers. Declare Drive sync as the user's own storage; see the two open points below |
| Is all data encrypted in transit? | Yes (HTTPS to Google; the vault is also end-to-end encrypted) |
| Can users request data deletion? | Yes: Settings, Remove this vault, and Delete the Drive copy. No account exists with us |
| Permissions | Biometric (fingerprint quick unlock) and network |

Open points to decide while filling the form, so the answers match the privacy policy:
- **Google sign-in and Drive.** Data goes to the user's own Drive through Google's SDK. The form's wording about
  "collected" is about data sent to you or a third party; this is the user's own storage, so it is normally answered
  as not collected.
- **Breach check.** The opt-in check sends the first five characters of a password's SHA-1 hash to Have I Been Pwned
  (`PasswordHealth.kt`). Declare it if Play counts that as sharing, as the safe reading.
- The privacy page still says the Android app is not built yet; update it when the first internal build is live.
