package com.figlock.android.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.FigLockException
import uniffi.figlock_ffi.UnlockKey
import uniffi.figlock_ffi.newQuickUnlockWrapKey
import uniffi.figlock_ffi.openQuickUnlockWrapped
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/** What a fingerprint prompt came back with. */
sealed interface GateResult {
    /** The person authenticated; [cipher] is the one the system released for this use. */
    class Passed(
        val cipher: Cipher,
    ) : GateResult

    /** The person closed the prompt, or the app went to the background. */
    data object Cancelled : GateResult

    /** Too many wrong fingers: the system locked the sensor (ADR-0055: quick unlock ends). */
    data object LockedOut : GateResult

    data object Failed : GateResult
}

/** The system fingerprint prompt, tied to one [Cipher] so the Keystore key is used only for what it approves. */
interface BiometricGate {
    /** True when the phone has a Class 3 (strong) biometric enrolled. No PIN, pattern or password fallback. */
    fun available(): Boolean

    suspend fun authenticate(cipher: Cipher): GateResult
}

/** Why quick unlock turned itself off. */
enum class QuickEnd { BiometricsChanged, TooManyFailures, Damaged }

sealed interface QuickOpen {
    class Opened(
        val key: UnlockKey,
    ) : QuickOpen

    data object Cancelled : QuickOpen

    data object NotOn : QuickOpen

    class Ended(
        val why: QuickEnd,
    ) : QuickOpen
}

enum class QuickOn { Done, Cancelled, NotHardware, Failed }

/**
 * Quick unlock with a fingerprint (ADR-0055 amendment, FIG-182). A Keystore AES-256-GCM key `QK` that needs a Class 3
 * biometric prompt for every use seals a random wrap key `QW`; `QW` seals the Account Unlock Key in the `crypto.md` 8
 * software-key blob, made and opened by the Rust core, so the unlock key never reaches Kotlin. Two files per vault in
 * the no-backup folder: the blob and the Keystore-sealed `QW`. The key is invalidated by a new fingerprint, is never
 * a software key, and there is no idle, age or restart limit (ADR-0054). [authRequired] is false only in tests, which
 * cannot touch a sensor.
 */
class QuickUnlock(
    private val folder: File,
    private val alias: String = ALIAS,
    private val authRequired: Boolean = true,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    fun isOn(vaultId: String): Boolean = blobFile(vaultId).isFile && wrapFile(vaultId).isFile

    /** The person said "not now" to the offer after a password unlock; Settings can still turn it on. */
    fun declined(vaultId: String): Boolean = declinedFile(vaultId).isFile

    fun decline(vaultId: String) {
        folder.mkdirs()
        declinedFile(vaultId).writeBytes(ByteArray(0))
    }

    /**
     * Turn quick unlock on for [vaultId] on this phone: one prompt, because the key needs the fingerprint to seal
     * as well as to open. [key] is the unlock key of a password unlock.
     */
    suspend fun turnOn(
        gate: BiometricGate,
        key: UnlockKey,
        vaultId: String,
        deviceId: String,
    ): QuickOn {
        if (!gate.available()) return QuickOn.Failed
        val wrap = newQuickUnlockWrapKey()
        return try {
            val prepared =
                withContext(io) {
                    val blob = key.sealForQuickUnlockWrapped(wrap, vaultId, deviceId)
                    val secretKey = freshKey() ?: return@withContext null
                    blob to Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, secretKey) }
                } ?: return QuickOn.NotHardware
            val (blob, cipher) = prepared
            when (val passed = gate.authenticate(cipher)) {
                is GateResult.Passed -> {
                    withContext(io) {
                        val sealed = passed.cipher.iv + passed.cipher.doFinal(wrap)
                        folder.mkdirs()
                        // The wrap first: a blob with no wrap is "off", never a half state that opens.
                        write(wrapFile(vaultId), sealed)
                        write(blobFile(vaultId), blob)
                        declinedFile(vaultId).delete()
                        QuickOn.Done
                    }
                }

                GateResult.Cancelled -> {
                    withContext(io) { deleteKey() }
                    QuickOn.Cancelled
                }

                else -> {
                    withContext(io) { deleteKey() }
                    QuickOn.Failed
                }
            }
        } catch (_: GeneralSecurityException) {
            withContext(io) { deleteKey() }
            QuickOn.Failed
        } catch (_: FigLockException) {
            withContext(io) { deleteKey() }
            QuickOn.Failed
        } finally {
            wrap.fill(0)
        }
    }

    /** Ask for the fingerprint and return the unlock key. The caller opens the vault with it and closes it. */
    suspend fun open(
        gate: BiometricGate,
        vaultId: String,
        deviceId: String,
    ): QuickOpen {
        val prepared = withContext(io) { prepare(vaultId) }
        if (prepared !is Prepared.Ready) return (prepared as Prepared.Stop).result
        return when (val passed = gate.authenticate(prepared.cipher)) {
            is GateResult.Passed -> {
                withContext(io) { openWith(passed.cipher, prepared.sealed, prepared.blob, vaultId, deviceId) }
            }

            GateResult.Cancelled -> {
                QuickOpen.Cancelled
            }

            GateResult.LockedOut -> {
                ended(vaultId, QuickEnd.TooManyFailures)
            }

            GateResult.Failed -> {
                QuickOpen.Cancelled
            }
        }
    }

    private sealed interface Prepared {
        class Ready(
            val sealed: ByteArray,
            val blob: ByteArray,
            val cipher: Cipher,
        ) : Prepared

        class Stop(
            val result: QuickOpen,
        ) : Prepared
    }

    private fun prepare(vaultId: String): Prepared {
        if (!isOn(vaultId)) return Prepared.Stop(QuickOpen.NotOn)
        val sealed = runCatching { wrapFile(vaultId).readBytes() }.getOrNull()
        val blob = runCatching { blobFile(vaultId).readBytes() }.getOrNull()
        if (sealed == null || blob == null || sealed.size <= NONCE_BYTES) {
            return Prepared.Stop(ended(vaultId, QuickEnd.Damaged))
        }
        return try {
            val secretKey = existingKey() ?: return Prepared.Stop(ended(vaultId, QuickEnd.BiometricsChanged))
            val cipher =
                Cipher.getInstance(TRANSFORM).apply {
                    init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
                }
            Prepared.Ready(sealed, blob, cipher)
        } catch (_: KeyPermanentlyInvalidatedException) {
            Prepared.Stop(ended(vaultId, QuickEnd.BiometricsChanged))
        } catch (_: GeneralSecurityException) {
            Prepared.Stop(ended(vaultId, QuickEnd.Damaged))
        }
    }

    private fun openWith(
        cipher: Cipher,
        sealed: ByteArray,
        blob: ByteArray,
        vaultId: String,
        deviceId: String,
    ): QuickOpen {
        var wrap: ByteArray? = null
        return try {
            wrap = cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
            QuickOpen.Opened(openQuickUnlockWrapped(blob, wrap, vaultId, deviceId))
        } catch (_: GeneralSecurityException) {
            ended(vaultId, QuickEnd.Damaged)
        } catch (_: FigLockException) {
            // The blob no longer opens: the password or Secret Key changed, or the file was damaged.
            ended(vaultId, QuickEnd.Damaged)
        } finally {
            wrap?.fill(0)
        }
    }

    /** Quick unlock off: the key and both files are deleted. The password path is unaffected. */
    fun turnOff(vaultId: String) {
        blobFile(vaultId).delete()
        wrapFile(vaultId).delete()
        deleteKey()
    }

    /** Forget everything, for a phone that no longer has a vault. */
    fun clear() {
        folder.listFiles()?.forEach { it.delete() }
        deleteKey()
    }

    private fun ended(
        vaultId: String,
        why: QuickEnd,
    ): QuickOpen {
        turnOff(vaultId)
        return QuickOpen.Ended(why)
    }

    private fun store() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = store().getKey(alias, null) as? SecretKey

    private fun deleteKey() {
        runCatching { store().deleteEntry(alias) }
    }

    /** A new key, in StrongBox when the phone has it, and only if it is hardware backed. Null when it is not. */
    private fun freshKey(): SecretKey? {
        deleteKey()
        val key =
            try {
                generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                generate(strongBox = false)
            }
        if (authRequired && !hardwareBacked(key)) {
            deleteKey()
            return null
        }
        return key
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec =
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .setIsStrongBoxBacked(strongBox)
                .apply {
                    if (authRequired) {
                        setUserAuthenticationRequired(true)
                        // Zero seconds: a prompt for every use, tied to the Cipher, not a timed window.
                        setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                        setInvalidatedByBiometricEnrollment(true)
                    }
                }.build()
        val generator = javax.crypto.KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    private fun hardwareBacked(key: SecretKey): Boolean =
        try {
            val info =
                SecretKeyFactory
                    .getInstance(
                        key.algorithm,
                        ANDROID_KEYSTORE,
                    ).getKeySpec(key, KeyInfo::class.java)
            (info as KeyInfo).securityLevel >= KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT
        } catch (_: GeneralSecurityException) {
            false
        }

    private fun blobFile(vaultId: String) = File(folder, "qu-blob-${safe(vaultId)}.bin")

    private fun wrapFile(vaultId: String) = File(folder, "qu-wrap-${safe(vaultId)}.bin")

    private fun declinedFile(vaultId: String) = File(folder, "qu-declined-${safe(vaultId)}")

    private fun write(
        file: File,
        bytes: ByteArray,
    ) {
        val temp = File(folder, file.name + ".tmp")
        temp.writeBytes(bytes)
        check(temp.renameTo(file)) { "could not store ${file.name}" }
    }

    private fun safe(vaultId: String) = vaultId.filter { it.isLetterOrDigit() || it == '-' }

    companion object {
        const val ALIAS = "figlock-quick-unlock"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val KEY_BITS = 256
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
    }
}
