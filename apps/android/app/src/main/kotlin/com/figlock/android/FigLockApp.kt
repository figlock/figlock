package com.figlock.android

import android.app.Application
import android.os.Build
import com.figlock.android.auth.AuthStateStore
import com.figlock.android.auth.GoogleOAuthConfig
import com.figlock.android.auth.GoogleSession
import com.figlock.android.auth.KeystoreSealer
import com.figlock.android.vault.KeyKeeper
import com.figlock.android.vault.ThrottleStore
import com.figlock.android.vault.VaultRepository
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
                    KeystoreSealer(WRAP_ALIAS, "google-auth"),
                ),
        )
    }

    /** This phone's local vault in `filesDir/vault`; its keys are sealed in the no-backup folder. */
    val vault: VaultRepository by lazy {
        VaultRepository(
            folder = File(filesDir, "vault"),
            keeper = KeyKeeper(File(noBackupFilesDir, "keys")) { purpose -> KeystoreSealer(WRAP_ALIAS, purpose) },
            deviceName = Build.MODEL ?: "Android",
        )
    }

    /** Wrong password guesses, kept across restarts so killing the app does not reset the count. */
    val throttleStore: ThrottleStore by lazy {
        ThrottleStore(File(noBackupFilesDir, "password-throttle.bin"), KeystoreSealer(WRAP_ALIAS, "password-throttle"))
    }

    private companion object {
        /** One Keystore key wraps everything this app keeps at rest; each blob binds its own purpose. */
        const val WRAP_ALIAS = "figlock-secret-wrap"
    }
}
