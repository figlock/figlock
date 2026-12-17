package com.figlock.android.vault

import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.DeviceKeysHandle
import uniffi.figlock_ffi.FigLockException
import uniffi.figlock_ffi.JoinHandle
import uniffi.figlock_ffi.StoreFailure
import uniffi.figlock_ffi.SyncStateStore

/**
 * A join waiting for the trusted device (`pairing-recovery.md` 3.2). Holds the invite keys and the new device keys in
 * memory only; this phone saves nothing until [finish] has worked.
 */
class Pairing internal constructor(
    private val handle: JoinHandle,
    private val keys: DeviceKeysHandle,
    private val remote: BlobStoreFfi,
    private val state: SyncStateStore,
    private val repository: VaultRepository,
) {
    /** The words both devices show, for the person to compare before approving. */
    val fingerprint: String = handle.fingerprint()

    /**
     * Whether the trusted device has answered. The answer and this device's record are two files and storage can
     * show one first, so an answer only counts once both are there.
     */
    fun answered(): Boolean {
        for (path in listOf(handle.responsePath(), handle.recordPath())) {
            try {
                remote.get(path)
            } catch (_: StoreFailure.NotFound) {
                return false
            } catch (_: StoreFailure.Unauthorized) {
                throw OpenException(OpenFailure.SignIn)
            } catch (_: StoreFailure.Unavailable) {
                throw OpenException(OpenFailure.Offline)
            }
        }
        return true
    }

    /**
     * Open the answer with the password and store the vault on this phone, with the Secret Key that came in the
     * answer. Argon2id runs here: call from a background thread.
     */
    fun finish(password: String) {
        val outcome =
            try {
                val response = remote.get(handle.responsePath())
                val vaultJson = remote.get("vault.json")
                val records = remote.list("devices/").mapNotNull { runCatching { remote.get(it.path) }.getOrNull() }
                handle.finish(response, vaultJson, records, password, System.currentTimeMillis().toULong())
            } catch (_: FigLockException.WrongPassword) {
                throw OpenException(OpenFailure.WrongPassword)
            } catch (_: FigLockException) {
                throw OpenException(OpenFailure.JoinFailed)
            } catch (_: StoreFailure.Unauthorized) {
                throw OpenException(OpenFailure.SignIn)
            } catch (_: StoreFailure.Unavailable) {
                throw OpenException(OpenFailure.Offline)
            } catch (_: StoreFailure) {
                throw OpenException(OpenFailure.Failed)
            }
        outcome.session.lock()
        repository.adopt(remote, state, keys, outcome.secretKeyText)
    }
}
