package com.figlock.android

import android.app.Application
import com.figlock.android.auth.AuthStateStore
import com.figlock.android.auth.GoogleOAuthConfig
import com.figlock.android.auth.GoogleSession
import com.figlock.android.auth.KeystoreSealer
import java.io.File

/** Process-wide state lives here once the vault session exists (FIG-182). */
class FigLockApp : Application() {
    /** Google sign-in and the access tokens for Drive. The sign-in file sits in the no-backup folder, Keystore sealed. */
    val googleSession: GoogleSession by lazy {
        GoogleSession(
            context = this,
            config = GoogleOAuthConfig(BuildConfig.GOOGLE_CLIENT_ID),
            store =
                AuthStateStore(
                    File(noBackupFilesDir, "google-auth.bin"),
                    KeystoreSealer(alias = "figlock-secret-wrap", purpose = "google-auth"),
                ),
        )
    }
}
