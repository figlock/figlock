package com.figlock.android

import android.app.Application
import android.os.Build
import com.figlock.android.auth.AuthStateStore
import com.figlock.android.auth.DriveAccess
import com.figlock.android.auth.GoogleDrive
import com.figlock.android.auth.GoogleOAuthConfig
import com.figlock.android.auth.GoogleSession
import com.figlock.android.auth.KeystoreSealer
import com.figlock.android.autofill.LiveVault
import com.figlock.android.ffi.keepCallbackThreadsAttached
import com.figlock.android.vault.AppSettings
import com.figlock.android.vault.DeviceNicknames
import com.figlock.android.vault.KeyKeeper
import com.figlock.android.vault.QuickUnlock
import com.figlock.android.vault.SyncScheduler
import com.figlock.android.vault.SyncSettings
import com.figlock.android.vault.ThrottleStore
import com.figlock.android.vault.VaultRepository
import com.figlock.android.vault.VaultSync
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
            accountStore =
                AuthStateStore(
                    File(noBackupFilesDir, "google-account.bin"),
                    KeystoreSealer(WRAP_ALIAS, "google-account"),
                ),
        )
    }

    /** Google Drive as the place to open a vault from. Tests replace it with a folder before the activity starts. */
    val drive: DriveAccess get() = driveOverride ?: googleDrive

    /** Use [access] instead of Google Drive, or Google Drive again with null. For tests. */
    fun overrideDrive(access: DriveAccess?) {
        driveOverride = access
    }

    private var driveOverride: DriveAccess? = null
    private val googleDrive: DriveAccess by lazy {
        GoogleDrive(
            googleSession,
            BuildConfig.GOOGLE_CLIENT_ID,
            File(noBackupFilesDir, "drive-index.json"),
            File(noBackupFilesDir, "sync-state-drive.properties"),
        )
    }

    /** Fingerprint unlock: a Keystore key that needs the sensor for every use (ADR-0055 amendment). */
    val quickUnlock: QuickUnlock get() = quickOverride ?: realQuickUnlock

    /** Use [quick] instead of the sensor-bound one, or the real one again with null. For tests, which cannot touch a sensor. */
    fun overrideQuickUnlock(quick: QuickUnlock?) {
        quickOverride = quick
    }

    private var quickOverride: QuickUnlock? = null
    private val realQuickUnlock: QuickUnlock by lazy { QuickUnlock(File(noBackupFilesDir, "quick-unlock")) }

    /** This phone's local vault in `filesDir/vault`; its keys are sealed in the no-backup folder. */
    val vault: VaultRepository by lazy {
        VaultRepository(
            folder = File(filesDir, "vault"),
            keeper = KeyKeeper(File(noBackupFilesDir, "keys")) { purpose -> KeystoreSealer(WRAP_ALIAS, purpose) },
            deviceName = Build.MODEL ?: "Android",
            quick = quickUnlock,
        )
    }

    /** Whether the vault is kept in Google Drive, and the engine that mirrors the two. */
    val syncSettings: SyncSettings by lazy { SyncSettings(File(noBackupFilesDir, "sync-settings.properties")) }
    val syncScheduler: SyncScheduler by lazy { SyncScheduler(this) }
    val sync: VaultSync by lazy {
        VaultSync(
            vault,
            { drive },
            syncSettings,
            onEnabledChanged = { on -> if (on) syncScheduler.ensurePeriodic() else syncScheduler.cancel() },
            onChange = syncScheduler::pushSoon,
        )
    }

    override fun onCreate() {
        super.onCreate()
        keepCallbackThreadsAttached()
        // A phone that keeps its vault in Drive keeps syncing in the background, also after a restart or an update.
        if (syncSettings.driveEnabled) syncScheduler.ensurePeriodic()
    }

    /** Wrong password guesses, kept across restarts so killing the app does not reset the count. */
    val throttleStore: ThrottleStore by lazy {
        ThrottleStore(File(noBackupFilesDir, "password-throttle.bin"), KeystoreSealer(WRAP_ALIAS, "password-throttle"))
    }

    /** The names this phone gave to the vault's devices (Settings > Devices). They stay on this phone. */
    val deviceNicknames: DeviceNicknames by lazy {
        DeviceNicknames.Preferences(getSharedPreferences("device-names", MODE_PRIVATE))
    }

    /** The vault while the app has it open, for the autofill service to read (FIG-185). Null while it is locked. */
    val liveVault: LiveVault = LiveVault()

    /** Appearance and auto-lock (Settings > General). They stay on this phone. */
    val appSettings: AppSettings by lazy {
        AppSettings.Preferences(getSharedPreferences("app-settings", MODE_PRIVATE))
    }

    private companion object {
        /** One Keystore key wraps everything this app keeps at rest; each blob binds its own purpose. */
        const val WRAP_ALIAS = "figlock-secret-wrap"
    }
}
