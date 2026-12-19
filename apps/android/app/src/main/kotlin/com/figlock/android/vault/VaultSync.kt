package com.figlock.android.vault

import com.figlock.android.auth.DriveAccess
import uniffi.figlock_ffi.SyncEngine
import uniffi.figlock_ffi.SyncFailure
import uniffi.figlock_ffi.SyncWarning
import java.io.File
import java.util.Properties

/** Whether this phone keeps its vault in Google Drive. One small properties file in the no-backup folder. */
class SyncSettings(
    private val file: File,
) {
    var driveEnabled: Boolean
        get() =
            synchronized(this) {
                try {
                    file.exists() &&
                        Properties().also { p -> file.inputStream().use(p::load) }.getProperty(DRIVE) == "1"
                } catch (_: java.io.IOException) {
                    false
                }
            }
        set(value) =
            synchronized(this) {
                file.parentFile?.mkdirs()
                val props = Properties().apply { setProperty(DRIVE, if (value) "1" else "0") }
                file.outputStream().use { props.store(it, null) }
            }

    private companion object {
        const val DRIVE = "drive"
    }
}

/** Why a sync did not finish. The screens word each case. */
enum class SyncProblem {
    /** Google refused the sign-in: sign in again. */
    SignIn,

    /** Could not reach Google Drive; the local vault still works. */
    Offline,

    /** Drive holds a different vault than this phone. Never merged. */
    ForeignVault,

    /** Drive has no vault but this phone synced to it before: uploading again needs a yes. */
    RemoteLost,

    Damaged,
    Failed,
}

/** Why deleting the Drive copy did not happen. Nothing is deleted in any of these cases except [Incomplete]. */
enum class DeleteProblem {
    SignIn,
    Offline,

    /** Drive holds a different vault than this phone: it is never touched. */
    ForeignVault,
    Damaged,

    /** Some files are still in Drive, or another sync was running. Nothing of the person's is lost: try again. */
    Incomplete,
    Failed,
}

sealed interface DeleteResult {
    /** [files] is how many files went from Drive. Sync is off on this phone afterwards. */
    data class Deleted(
        val files: Int,
    ) : DeleteResult

    data class Problem(
        val problem: DeleteProblem,
    ) : DeleteResult
}

sealed interface SyncResult {
    data class Done(
        val pulled: Int,
        val pushed: Int,
        /** Two phones changed `vault.json` at once; one copy was chosen by a fixed rule. */
        val forked: Boolean,
    ) : SyncResult

    data class Problem(
        val problem: SyncProblem,
    ) : SyncResult
}

/**
 * Mirrors this phone's vault folder and Google Drive with the one Rust sync engine (ADR-0055 decision 5). Which
 * files go where, and the rules for conflicts, are all in the engine; this class only supplies the stores, the
 * phone's own device id and the settings. [run] waits on the network: call it from a background thread.
 */
class VaultSync(
    private val repository: VaultRepository,
    private val drive: () -> DriveAccess,
    private val settings: SyncSettings,
    /** Told when Drive sync is turned on or off, to schedule or cancel the background sync. */
    private val onEnabledChanged: (Boolean) -> Unit = {},
    /** Told when a local change should reach Drive soon, even if the app is closed first. */
    private val onChange: () -> Unit = {},
) {
    var enabled: Boolean
        get() = settings.driveEnabled
        set(value) {
            settings.driveEnabled = value
            onEnabledChanged(value)
        }

    /** The vault changed on this phone. */
    fun noteChange() {
        if (enabled) onChange()
    }

    /** True once the person has signed in to Google, so "turn on" has something to turn on. */
    val signedIn: Boolean get() = drive().signedIn

    /** [confirmReupload] is the person's yes to uploading everything again after Drive lost the vault. */
    fun run(confirmReupload: Boolean = false): SyncResult = synchronized(RUNNING) { runNow(confirmReupload) }

    /**
     * Delete this vault's copy in Google Drive (ADR-0035), after the person typed the phrase of
     * [uniffi.figlock_ffi.deleteRemotePhrase]. The engine checks the phrase again, refuses when Drive holds another
     * vault, and forgets the sync state. Sync is turned off here afterwards, so this phone does not offer to upload
     * the vault again. The vault on this phone, its keys and the Google sign-in stay. Works with sync on or off, but
     * needs a sign-in. Waits on the network: call it from a background thread.
     */
    fun deleteDriveCopy(typed: String): DeleteResult =
        synchronized(RUNNING) {
            val access = drive()
            if (!access.signedIn) return DeleteResult.Problem(DeleteProblem.SignIn)
            try {
                val engine = SyncEngine(repository.openStore(), access.remote(), access.syncState(), WallClock, null)
                val files = engine.deleteRemote(typed)
                enabled = false
                DeleteResult.Deleted(files.toInt())
            } catch (failure: SyncFailure) {
                DeleteResult.Problem(
                    when (failure) {
                        is SyncFailure.SignIn -> DeleteProblem.SignIn
                        is SyncFailure.Offline, is SyncFailure.NotDownloaded -> DeleteProblem.Offline
                        is SyncFailure.ForeignVault -> DeleteProblem.ForeignVault
                        is SyncFailure.Damaged -> DeleteProblem.Damaged
                        is SyncFailure.Other, is SyncFailure.Busy -> DeleteProblem.Incomplete
                        else -> DeleteProblem.Failed
                    },
                )
            } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
                throw cancelled
            } catch (unexpected: Exception) {
                DeleteResult.Problem(DeleteProblem.Failed)
            }
        }

    private fun runNow(confirmReupload: Boolean): SyncResult {
        if (!settings.driveEnabled) return SyncResult.Problem(SyncProblem.Failed)
        val access = drive()
        if (!access.signedIn) return SyncResult.Problem(SyncProblem.SignIn)
        return try {
            val engine =
                SyncEngine(
                    repository.openStore(),
                    access.remote(),
                    access.syncState(),
                    WallClock,
                    repository.ownDeviceId(),
                )
            val report = engine.run(confirmReupload)
            SyncResult.Done(
                pulled = report.pulled.toInt(),
                pushed = report.pushed.toInt(),
                forked = SyncWarning.VAULT_JSON_FORK in report.warnings,
            )
        } catch (failure: SyncFailure) {
            SyncResult.Problem(
                when (failure) {
                    is SyncFailure.SignIn -> {
                        SyncProblem.SignIn
                    }

                    is SyncFailure.Offline, is SyncFailure.NotDownloaded -> {
                        SyncProblem.Offline
                    }

                    is SyncFailure.ForeignVault -> {
                        // Nothing was merged and a retry cannot change that. Stop, and sign this phone out of that Google
                        // account, so no sync, background run or Delete from Google Drive can touch the other vault.
                        enabled = false
                        access.signOut()
                        access.forgetSyncState()
                        SyncProblem.ForeignVault
                    }

                    is SyncFailure.RemoteLost -> {
                        SyncProblem.RemoteLost
                    }

                    is SyncFailure.Damaged -> {
                        SyncProblem.Damaged
                    }

                    else -> {
                        SyncProblem.Failed
                    }
                },
            )
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            SyncResult.Problem(SyncProblem.Failed)
        }
    }

    private companion object {
        /** One sync at a time in this process: the app's own and the background one never run together. */
        val RUNNING = Any()
    }
}
