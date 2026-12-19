package com.figlock.android.vault

import uniffi.figlock_ffi.ApprovalFiles
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.FigLockException
import uniffi.figlock_ffi.InviteHandle
import uniffi.figlock_ffi.InviteStart
import uniffi.figlock_ffi.StoreFailure
import uniffi.figlock_ffi.VaultSession
import uniffi.figlock_ffi.qrModules
import java.util.concurrent.atomic.AtomicBoolean

/** Why adding a device did not work. None of them names a password, a key or a path. */
enum class InviteFailure {
    /** The invite ran out (10 minutes). Make a new one. */
    Expired,

    /** This phone keeps no Secret Key and none was typed (or it is not well formed). */
    SecretKeyNeeded,

    /** This device was removed from the vault, or the vault is locked. */
    NotAllowed,

    /** The storage could not be reached, or refused the write. */
    Storage,

    /** The vault refused: the invite expired, or the device is already in it. */
    Failed,

    /** The device is in the vault but its record or answer has not reached the storage yet. */
    UploadPending,
}

class InviteException(
    val failure: InviteFailure,
) : Exception(failure.name)

/** What the person is asked to approve. The fingerprint is shown on the new device too. */
data class InviteAsk(
    val deviceName: String,
    val fingerprint: String,
)

/**
 * The trusted side of pairing on this phone (`pairing-recovery.md` 3.2): open an invite in the vault's storage, show its
 * code, wait for the new device's request and approve it. The invite secret lives inside the Rust handle; this class
 * holds only the text to draw and the storage to talk to. The same steps as `DeviceInvite` on the iPhone.
 *
 * Every call waits on the network: call from a background thread.
 */
class DeviceInvite private constructor(
    private val start: InviteStart,
    val qrRows: List<String>,
    private val session: VaultSession,
    private val remote: BlobStoreFfi,
    private val local: BlobStoreFfi?,
    private val release: () -> Unit,
    private val clock: () -> Long,
) {
    /** `XXXX-XXXX-XXXX-XXXX-XXXX`, as text and as the QR code. Held only while the invite is open. */
    val code: String = start.code
    val expiresAtMs: Long = start.expiresMs.toLong()

    private val handle: InviteHandle = start.handle
    private val released = AtomicBoolean(false)
    private var opened: InviteAsk? = null
    private var pending: ApprovalFiles? = null

    val isExpired: Boolean get() = clock() >= expiresAtMs

    /**
     * The new device's request, or null while there is none. A file that does not open under this invite is deleted
     * (anyone can write to the inbox). Once a request has opened it is returned again by every call.
     */
    fun checkForRequest(): InviteAsk? {
        opened?.let { return it }
        if (isExpired) throw InviteException(InviteFailure.Expired)
        val bytes =
            try {
                remote.get(handle.requestPath())
            } catch (_: StoreFailure.NotFound) {
                return null
            } catch (_: StoreFailure) {
                throw InviteException(InviteFailure.Storage)
            }
        return try {
            val shown = handle.openRequest(bytes, clock().toULong())
            if (shown == null) {
                runCatching { remote.delete(handle.requestPath()) }
                null
            } else {
                InviteAsk(shown.deviceName, shown.fingerprint).also { opened = it }
            }
        } catch (_: FigLockException) {
            throw InviteException(InviteFailure.Failed)
        }
    }

    /**
     * Approve the opened request: the signed record first, then the sealed answer, then the inbox files go.
     * [secretKey] is the vault's. The invite ends afterwards. When an upload fails after the vault accepted the device
     * this throws [InviteFailure.UploadPending] and the invite stays open: calling it again repeats only the uploads.
     */
    fun approve(secretKey: String) {
        pending?.let { return upload(it) }
        if (opened == null) throw InviteException(InviteFailure.Failed)
        val files =
            try {
                handle.approve(session, secretKey, clock().toULong())
            } catch (_: FigLockException.InvalidInput) {
                throw InviteException(InviteFailure.SecretKeyNeeded)
            } catch (_: FigLockException.Locked) {
                throw InviteException(InviteFailure.NotAllowed)
            } catch (_: FigLockException.DeviceRemoved) {
                throw InviteException(InviteFailure.NotAllowed)
            } catch (_: FigLockException) {
                throw InviteException(InviteFailure.Failed)
            }
        pending = files
        upload(files)
    }

    private fun upload(files: ApprovalFiles) {
        try {
            remote.putReplace(files.record.path, files.record.bytes)
            local?.putReplace(files.record.path, files.record.bytes)
            try {
                remote.putNew(files.response.path, files.response.bytes)
            } catch (_: StoreFailure.Exists) {
                // Written by an earlier try.
            }
        } catch (_: StoreFailure) {
            throw InviteException(InviteFailure.UploadPending)
        }
        pending = null
        files.remove.forEach { runCatching { remote.delete(it) } }
        finish()
    }

    /** The person cancelled, declined, or the invite ran out: take its files out of the inbox. */
    fun end() {
        handle.cleanupPaths().forEach { runCatching { remote.delete(it) } }
        finish()
    }

    private fun finish() {
        if (released.compareAndSet(false, true)) release()
    }

    companion object {
        /**
         * Open an invite and store its `.inv` in [remote], where the new device finds it. [local] also receives the new
         * device's record, so this phone's copy has it before the next sync. [release] runs when the invite ends.
         */
        fun open(
            session: VaultSession,
            remote: BlobStoreFfi,
            local: BlobStoreFfi? = null,
            release: () -> Unit = {},
            clock: () -> Long = System::currentTimeMillis,
        ): DeviceInvite {
            val start =
                try {
                    session.createInvite(clock().toULong())
                } catch (_: FigLockException.Locked) {
                    throw InviteException(InviteFailure.NotAllowed)
                } catch (_: FigLockException.DeviceRemoved) {
                    throw InviteException(InviteFailure.NotAllowed)
                } catch (_: FigLockException) {
                    throw InviteException(InviteFailure.Failed)
                }
            try {
                remote.putNew(start.inv.path, start.inv.bytes)
                return DeviceInvite(start, qrModules(start.code), session, remote, local, release, clock)
            } catch (e: StoreFailure) {
                runCatching { remote.delete(start.inv.path) }
                throw InviteException(InviteFailure.Storage)
            } catch (_: FigLockException) {
                runCatching { remote.delete(start.inv.path) }
                throw InviteException(InviteFailure.Failed)
            }
        }
    }
}
