package com.figlock.android.vault

import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.FigLockException
import uniffi.figlock_ffi.RevocationFiles
import uniffi.figlock_ffi.StoreFailure
import uniffi.figlock_ffi.VaultSession

/** Why a revocation did not happen. None of them names a password or a key. */
enum class RevokeFailure {
    /** The password or the Secret Key is not the vault's. */
    WrongCredentials,

    /** The Secret Key is not kept on this phone and the typed one is not a Secret Key. */
    SecretKeyNeeded,

    /** This phone itself, a device that is gone already, or one the vault does not know. */
    NotAllowed,

    /** Anything else; nothing was changed. */
    Failed,
}

class RevokeException(
    val failure: RevokeFailure,
) : Exception(failure.name)

/**
 * Takes another device's access away (`pairing-recovery.md` 4, ADR-0018). The core checks the password and the Secret
 * Key and makes the new snapshot, records and `vault.json`; this writes them to the phone's vault folder in the order
 * the same flow uses on the iPhone, `vault.json` last, so a device that sees the new epoch finds the rest. The sync
 * engine then carries them to Drive.
 */
class DeviceRevoker(
    private val session: VaultSession,
    private val store: BlobStoreFfi,
    private val keptSecretKey: () -> String?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun revoke(
        deviceId: String,
        password: String,
        typedSecretKey: String?,
    ) {
        val target = session.devices().firstOrNull { it.id == deviceId }
        if (target == null || target.revokedMs != null ||
            target.isThisDevice
        ) {
            throw RevokeException(RevokeFailure.NotAllowed)
        }
        val secretKey =
            typedSecretKey?.trim()?.takeIf { it.isNotEmpty() } ?: keptSecretKey()
                ?: throw RevokeException(RevokeFailure.SecretKeyNeeded)
        val files =
            try {
                // Edits not yet stored go first: a revocation needs a clean log.
                if (session.hasPending()) session.commit()?.let { store.putNew(it.path, it.bytes) }
                session.revokeDevice(deviceId, password, secretKey, clock().toULong())
            } catch (_: FigLockException.InvalidInput) {
                throw RevokeException(RevokeFailure.SecretKeyNeeded)
            } catch (_: FigLockException.Failed) {
                throw RevokeException(RevokeFailure.WrongCredentials)
            } catch (_: Exception) {
                throw RevokeException(RevokeFailure.Failed)
            }
        try {
            write(files)
        } catch (_: Exception) {
            throw RevokeException(RevokeFailure.Failed)
        }
    }

    private fun write(files: RevocationFiles) {
        try {
            store.putNew(files.snapshot.path, files.snapshot.bytes)
        } catch (_: StoreFailure.Exists) {
            // Already there from an earlier try.
        }
        files.records.forEach { store.putReplace(it.path, it.bytes) }
        files.remove.forEach { store.delete(it) }
        store.putReplace("vault.json", files.vaultJson)
    }
}
