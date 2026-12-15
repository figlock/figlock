package com.figlock.android.vault

import com.figlock.android.auth.SecretSealer
import uniffi.figlock_ffi.DeviceKeysHandle
import java.io.File

/**
 * This phone's device keys and the vault's Secret Key, one sealed file each per vault in the no-backup folder
 * (ADR-0055 decision 7: tier 2 of ADR-0027, a Keystore key that reads without a prompt, so a password unlock never
 * shows a biometric sheet). Each blob is sealed with the vault id as associated data, so a file copied to another
 * vault's name does not open. A missing or unreadable file reads as "not kept"; the callers decide what that means.
 */
class KeyKeeper(
    private val folder: File,
    private val sealer: (purpose: String) -> SecretSealer,
) {
    fun saveDeviceKeys(
        keys: DeviceKeysHandle,
        vaultId: String,
    ) {
        write(file(vaultId, DEVICE), sealer(purposeOf(DEVICE, vaultId)).seal(keys.toBytes()))
    }

    fun deviceKeys(vaultId: String): DeviceKeysHandle? =
        read(file(vaultId, DEVICE), purposeOf(DEVICE, vaultId))
            ?.let { bytes -> runCatching { DeviceKeysHandle.fromBytes(bytes) }.getOrNull() }

    fun keep(
        secretKey: String,
        vaultId: String,
    ) {
        write(file(vaultId, SECRET), sealer(purposeOf(SECRET, vaultId)).seal(secretKey.toByteArray(Charsets.UTF_8)))
    }

    fun secretKey(vaultId: String): String? =
        read(file(vaultId, SECRET), purposeOf(SECRET, vaultId))?.toString(Charsets.UTF_8)

    /** Forget the Secret Key only, for a person who opts out of keeping it (ADR-0038). */
    fun forgetSecretKey(vaultId: String) {
        file(vaultId, SECRET).delete()
    }

    fun removeAll(vaultId: String) {
        file(vaultId, DEVICE).delete()
        file(vaultId, SECRET).delete()
    }

    /** Every sealed file, whatever vault it was for: this phone keeps one vault, and a damaged one has no readable id. */
    fun removeEverything(): Boolean {
        var removed = true
        for (file in folder.listFiles().orEmpty()) {
            if (!file.delete() && file.exists()) removed = false
        }
        return removed
    }

    private fun file(
        vaultId: String,
        kind: String,
    ) = File(folder, "$kind-${safe(vaultId)}.bin")

    private fun read(
        file: File,
        purpose: String,
    ): ByteArray? = runCatching { file.readBytes() }.getOrNull()?.let { sealer(purpose).open(it) }

    private fun write(
        file: File,
        sealed: ByteArray,
    ) {
        folder.mkdirs()
        val temp = File(folder, file.name + ".tmp")
        temp.writeBytes(sealed)
        check(temp.renameTo(file)) { "could not store ${file.name}" }
    }

    private fun purposeOf(
        kind: String,
        vaultId: String,
    ) = "$kind:$vaultId"

    /** A vault id is a UUID, but the name of a file never trusts that. */
    private fun safe(vaultId: String) = vaultId.filter { it.isLetterOrDigit() || it == '-' }

    private companion object {
        const val DEVICE = "device-keys"
        const val SECRET = "secret-key"
    }
}
