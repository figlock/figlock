package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.VaultSession
import uniffi.figlock_ffi.secretKeyIsValid

/** Asks the person to prove it is them (fingerprint, face or screen lock) before [deviceName] is let into the vault. */
fun interface PresenceCheck {
    suspend fun confirm(deviceName: String): Boolean
}

/** Where the add-a-device sheet is. */
sealed interface AddPhase {
    data object Preparing : AddPhase

    /** The code is on screen and no request has come. */
    data object Showing : AddPhase

    /** A request opened: compare the fingerprint, then approve or decline. */
    data class Asking(
        val ask: InviteAsk,
    ) : AddPhase

    data object Approving : AddPhase

    data class Added(
        val name: String,
    ) : AddPhase

    data object Expired : AddPhase

    data class Failed(
        val reason: AddFailure,
    ) : AddPhase

    /** The device is in the vault but its answer has not reached the storage yet. */
    data class UploadFailed(
        val name: String,
    ) : AddPhase
}

/** Why the sheet shows a problem. The screen words each case. */
enum class AddFailure {
    /** Sync is off or signed out: the new device has nowhere to find the vault. */
    NeedsSync,

    /** The place the vault is kept could not be opened. */
    NoStorage,
    Invite,
    Storage,
    NotAllowed,
    Failed,
}

/**
 * Settings > Devices > Add device: the invite code and QR for the new device, then approval of what it asks
 * (`pairing-recovery.md` 3.2). Reads and writes run off the main thread. Mirrors `AddDeviceModel` on the iPhone.
 */
class AddDeviceModel(
    private val scope: CoroutineScope,
    private val session: VaultSession,
    /** The place the new device finds the invite (Google Drive), or null when this phone does not sync to one. */
    private val openRemote: () -> BlobStoreFfi?,
    /** This phone's own copy of the vault, so the new device's record is here before the next sync. */
    private val local: () -> BlobStoreFfi?,
    private val keptSecretKey: () -> String?,
    private val presence: () -> PresenceCheck?,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val pollMs: Long = 2_000,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Called once a device was added, so the sync engine can carry the new record to Drive. */
    private val onAdded: () -> Unit = {},
) {
    var phase by mutableStateOf<AddPhase>(AddPhase.Preparing)
        private set
    var invite by mutableStateOf<DeviceInvite?>(null)
        private set
    var typedSecretKey by mutableStateOf("")
    var approvalError by mutableStateOf<ApprovalError?>(null)
        private set

    /** True when the vault's Secret Key is not kept on this phone, so approving needs it typed. */
    val needsSecretKey: Boolean get() = keptSecretKey() == null

    private var watching: Job? = null

    enum class ApprovalError { SecretKeyNeeded, NotYou }

    /** Make a new invite and start looking for the new device. */
    suspend fun start() {
        end()
        phase = AddPhase.Preparing
        approvalError = null
        val remote = openRemote()
        if (remote == null) {
            phase = AddPhase.Failed(AddFailure.NeedsSync)
            return
        }
        try {
            invite = withContext(worker) { DeviceInvite.open(session, remote, local(), clock = clock) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InviteException) {
            phase = AddPhase.Failed(words(e.failure))
            return
        } catch (_: Exception) {
            phase = AddPhase.Failed(AddFailure.Failed)
            return
        }
        phase = AddPhase.Showing
        watch()
    }

    private fun watch() {
        watching?.cancel()
        watching =
            scope.launch {
                while (true) {
                    val current = invite ?: return@launch
                    try {
                        val ask = withContext(worker) { current.checkForRequest() }
                        if (ask != null) {
                            phase = AddPhase.Asking(ask)
                            return@launch
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: InviteException) {
                        if (e.failure == InviteFailure.Expired) {
                            finishInvite()
                            phase = AddPhase.Expired
                            return@launch
                        }
                        if (e.failure != InviteFailure.Storage) {
                            finishInvite()
                            phase = AddPhase.Failed(words(e.failure))
                            return@launch
                        }
                        // A passing network problem: look again.
                    } catch (_: Exception) {
                        // Look again.
                    }
                    delay(pollMs)
                }
            }
    }

    /** Approve the request on screen after the person proved it is them. */
    suspend fun approve() {
        val current = invite ?: return
        val asking = phase as? AddPhase.Asking ?: return
        approvalError = null
        val secretKey = keptSecretKey() ?: typedSecretKey.trim().uppercase()
        if (!secretKeyIsValid(secretKey)) {
            approvalError = ApprovalError.SecretKeyNeeded
            return
        }
        val check = presence()
        if (check == null || !check.confirm(asking.ask.deviceName)) {
            approvalError = ApprovalError.NotYou
            return
        }
        phase = AddPhase.Approving
        try {
            withContext(worker) { current.approve(secretKey) }
            done(asking.ask.deviceName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InviteException) {
            when (e.failure) {
                InviteFailure.SecretKeyNeeded -> {
                    phase = asking
                    approvalError = ApprovalError.SecretKeyNeeded
                }

                InviteFailure.UploadPending -> {
                    phase = AddPhase.UploadFailed(asking.ask.deviceName)
                }

                else -> {
                    finishInvite()
                    phase = AddPhase.Failed(words(e.failure))
                }
            }
        } catch (_: Exception) {
            finishInvite()
            phase = AddPhase.Failed(AddFailure.Failed)
        }
    }

    /** Repeat only the uploads after the device was added; the request is not approved a second time. */
    suspend fun retryUploads() {
        val current = invite ?: return
        val failed = phase as? AddPhase.UploadFailed ?: return
        phase = AddPhase.Approving
        try {
            withContext(worker) { current.approve("") }
            done(failed.name)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            phase = failed
        }
    }

    private fun done(name: String) {
        typedSecretKey = ""
        invite = null
        phase = AddPhase.Added(name)
        onAdded()
    }

    fun decline() = end()

    /** Leave the sheet: take the invite's files out of the inbox. */
    fun end() {
        watching?.cancel()
        watching = null
        finishInvite()
    }

    private fun finishInvite() {
        val ended = invite ?: return
        invite = null
        // Deleting waits on the network; the sheet does not.
        scope.launch(worker) { runCatching { ended.end() } }
    }

    private fun words(failure: InviteFailure): AddFailure =
        when (failure) {
            InviteFailure.NotAllowed -> AddFailure.NotAllowed
            InviteFailure.Storage -> AddFailure.Storage
            else -> AddFailure.Invite
        }
}
