package com.figlock.android.vault

import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.CreatedVault
import uniffi.figlock_ffi.DeviceKeysHandle
import uniffi.figlock_ffi.FigLockException
import uniffi.figlock_ffi.FolderStore
import uniffi.figlock_ffi.KdfSettings
import uniffi.figlock_ffi.StoreFailure
import uniffi.figlock_ffi.SyncEngine
import uniffi.figlock_ffi.SyncFailure
import uniffi.figlock_ffi.SyncStateStore
import uniffi.figlock_ffi.UnlockKey
import uniffi.figlock_ffi.VaultIdentity
import uniffi.figlock_ffi.VaultSession
import uniffi.figlock_ffi.createVault
import uniffi.figlock_ffi.defaultKdfSettings
import uniffi.figlock_ffi.deriveUnlockKey
import uniffi.figlock_ffi.inviteCodeIsValid
import uniffi.figlock_ffi.invitePath
import uniffi.figlock_ffi.renderEmergencyKit
import uniffi.figlock_ffi.startJoin
import uniffi.figlock_ffi.unlockVaultWithKey
import uniffi.figlock_ffi.vaultHasRecoveryKey
import uniffi.figlock_ffi.vaultIdentity
import java.io.File

/** Where this phone's vault stands. */
sealed interface VaultStatus {
    data object NoVault : VaultStatus

    data class Ready(
        val vaultId: String,
    ) : VaultStatus
}

/** An open vault and the unlock key that opened it. */
class Unlocked(
    val session: VaultSession,
    val key: UnlockKey,
)

/** Why an unlock did not open the vault. */
enum class UnlockFailure {
    /** No vault, or this phone's keys are gone. */
    NotSetUp,

    /** The password or Secret Key is wrong, or the file was changed. The core does not say which. */
    WrongCredentials,

    /** A stored file could not be read. */
    Unreadable,
}

/** Why opening a vault from storage did not work. The screens word each case. */
enum class OpenFailure {
    /** The storage holds no FigLock vault. */
    NoVault,

    /** Google refused the token, or the person has to sign in again. */
    SignIn,

    /** The storage could not be reached. */
    Offline,

    /** The vault file is damaged. */
    Damaged,

    /** This phone already has a vault; opening does not replace it. */
    AlreadyHasVault,

    /** The pairing code is malformed, expired, or belongs to another vault: one case for all of them. */
    InvalidCode,

    /** Someone already answered that code. */
    AlreadyAnswered,

    /** The trusted device refused, the answer is not valid, or the password is wrong. */
    JoinFailed,

    Failed,
}

class OpenException(
    val failure: OpenFailure,
) : Exception(failure.name)

class UnlockException(
    val failure: UnlockFailure,
) : Exception(failure.name)

/** A vault made in memory and not stored yet. The Secret Key is shown to the person before [VaultRepository.commit]. */
class PendingVault internal constructor(
    internal val created: CreatedVault,
    internal val deviceName: String,
) {
    /** The Secret Key for the "write this down" step. */
    fun secretKeyText(): String = created.secretKeyText()

    /** The forced check that the Secret Key was saved: the last two groups of the key. */
    fun verify(typed: String): Boolean = runCatching { created.verifyKitGroups(typed) }.getOrDefault(false)
}

/**
 * The phone's local vault (ADR-0055 decision 2): a folder in the app's private files, the same layout every
 * app uses (`vault.json`, `devices/`, `log/`). The Rust core does the cryptography and makes the bytes; this class
 * only stores them, in the order that makes a half finished create harmless, and rolls back when a step fails.
 */
class VaultRepository(
    private val folder: File,
    private val keeper: KeyKeeper,
    private val deviceName: String,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The Argon2id cost for a new vault. Tests pass the core's minimum; the app uses the real profile. */
    private val kdf: () -> KdfSettings = ::defaultKdfSettings,
    /** Fingerprint unlock files, dropped with the keys when the vault goes. Null in tests that do not use it. */
    private val quick: QuickUnlock? = null,
) {
    fun status(): VaultStatus {
        val json = runCatching { openStore().get(VAULT_JSON) }.getOrNull() ?: return VaultStatus.NoVault
        return runCatching { VaultStatus.Ready(vaultIdentity(json).vaultId) }.getOrDefault(VaultStatus.NoVault)
    }

    /** Make a vault from a new password. Argon2id at the real cost takes a moment: call from a background thread. */
    fun startCreation(password: String): PendingVault =
        PendingVault(createVault(password, deviceName, kdf(), clock().toULong()), deviceName)

    /**
     * Store a verified vault and return the open session the core made with it, so the first unlock does not run
     * Argon2id a second time. Keys first: a vault file without keys is a phone that cannot unlock it.
     */
    fun commit(pending: PendingVault): VaultSession {
        check(!File(folder, VAULT_JSON).exists()) { "this phone already has a vault" }
        val created = pending.created
        val vaultJson = created.vaultJson()
        val vaultId = vaultIdentity(vaultJson).vaultId
        val written = mutableListOf<File>()
        try {
            val keys = created.deviceKeys()
            keeper.saveDeviceKeys(keys, vaultId)
            keeper.keep(created.secretKeyText(), vaultId)
            val store = openStore()
            val deviceRecord = "$DEVICES${keys.deviceId()}.json"
            store.putNew(VAULT_JSON, vaultJson)
            written += File(folder, VAULT_JSON)
            store.putNew(deviceRecord, created.deviceRecord())
            written += File(folder, deviceRecord)
        } catch (failure: Exception) {
            keeper.removeAll(vaultId)
            written.forEach { it.delete() }
            throw failure
        }
        return created.takeSession()
    }

    /** The editor for an open [session]: its changes are written to this phone's vault folder. */
    fun editor(
        session: VaultSession,
        onWritten: (String) -> Unit,
    ): VaultEditor = VaultEditor(session, openStore(), clock, onWritten)

    /** Revokes devices of the open [session]; the new files are written to this phone's vault folder. */
    fun revoker(session: VaultSession): DeviceRevoker = DeviceRevoker(session, openStore(), ::keptSecretKey, clock)

    /** The op files and device records stored beside the vault, for the session to read. */
    fun log(): VaultLog = VaultLog(openStore())

    /** True when the vault has a Recovery Key turned on, read from `vault.json`. False when there is no vault. */
    fun hasRecoveryKey(): Boolean {
        val json = runCatching { openStore().get(VAULT_JSON) }.getOrNull() ?: return false
        return runCatching { vaultHasRecoveryKey(json) }.getOrDefault(false)
    }

    /**
     * Forget the vault on this phone: its files, its device keys and the Secret Key it kept. Copies in Google Drive or
     * on other devices are not touched. The vault can be opened here again with the Secret Key and the password.
     */
    fun removeFromThisPhone() {
        val keysGone = keeper.removeEverything()
        val filesGone = folder.deleteRecursively()
        check(keysGone && filesGone) { "could not remove the vault from this phone" }
    }

    /** True while this phone still keeps the Secret Key, so the unlock screen does not ask for it. */
    fun keepsSecretKey(): Boolean {
        val ready = status() as? VaultStatus.Ready ?: return false
        return keeper.secretKey(ready.vaultId) != null
    }

    /** The Secret Key this phone keeps, or null when it keeps none. Only the reveal in Settings asks for it. */
    fun keptSecretKey(): String? {
        val ready = status() as? VaultStatus.Ready ?: return null
        return keeper.secretKey(ready.vaultId)
    }

    /**
     * The Secret Key as a one page PDF, for saving or printing again (ADR-0055 decision 7). Null when this phone no
     * longer keeps the Secret Key (ADR-0038): there is then nothing to print. [storage] says where the vault is kept
     * and [created] is the date of this copy, `YYYY-MM-DD`. The bytes hold the Secret Key: the caller writes them
     * only where the person chose and never copies, logs or uploads them.
     */
    fun secretKeyKit(
        storage: String,
        created: String,
    ): ByteArray? {
        val ready = status() as? VaultStatus.Ready ?: return null
        val key = keeper.secretKey(ready.vaultId) ?: return null
        return renderEmergencyKit(key, KIT_VAULT_NAME, storage, created)
    }

    /**
     * Open the vault with the password. The Secret Key is the typed one, or the kept one. Call from a background
     * thread: Argon2id is memory hard.
     */
    fun unlock(
        password: String,
        typedSecretKey: String? = null,
    ): VaultSession {
        val unlocked = unlockKeeping(password, typedSecretKey)
        unlocked.key.close()
        return unlocked.session
    }

    /** [unlock] that also hands back the unlock key, for the offer to turn quick unlock on. The caller closes it. */
    fun unlockKeeping(
        password: String,
        typedSecretKey: String? = null,
    ): Unlocked {
        val ready = status() as? VaultStatus.Ready ?: throw UnlockException(UnlockFailure.NotSetUp)
        val secretKey =
            typedSecretKey?.takeIf { it.isNotEmpty() } ?: keeper.secretKey(ready.vaultId)
                ?: throw UnlockException(UnlockFailure.WrongCredentials)
        val (vaultJson, _) = readVault()
        val key =
            try {
                deriveUnlockKey(vaultJson, password, secretKey)
            } catch (_: FigLockException) {
                throw UnlockException(UnlockFailure.WrongCredentials)
            }
        val session =
            try {
                open(ready.vaultId, key)
            } catch (failure: UnlockException) {
                key.close()
                throw failure
            }
        if (!typedSecretKey.isNullOrEmpty()) {
            try {
                keeper.keep(secretKey, ready.vaultId)
            } catch (
                _: Exception,
            ) {
            }
        }
        return Unlocked(session, key)
    }

    /** Open the vault with the unlock key quick unlock gave back. Call from a background thread. */
    fun unlockWith(key: UnlockKey): VaultSession {
        val ready = status() as? VaultStatus.Ready ?: throw UnlockException(UnlockFailure.NotSetUp)
        return open(ready.vaultId, key)
    }

    /** The id of the vault and of this phone in it, for the quick unlock files; null before there is a vault. */
    fun quickUnlockIds(): Pair<String, String>? {
        val ready = status() as? VaultStatus.Ready ?: return null
        val device = keeper.deviceKeys(ready.vaultId)?.deviceId() ?: return null
        return ready.vaultId to device
    }

    private fun forgetKeys() {
        keeper.removeEverything()
        quick?.clear()
    }

    private fun readVault(): Pair<ByteArray, List<ByteArray>> {
        val store = openStore()
        return try {
            store.get(VAULT_JSON) to
                store.list(DEVICES).mapNotNull { runCatching { store.get(it.path) }.getOrNull() }
        } catch (_: StoreFailure) {
            throw UnlockException(UnlockFailure.Unreadable)
        }
    }

    private fun open(
        vaultId: String,
        key: UnlockKey,
    ): VaultSession {
        val keys = keeper.deviceKeys(vaultId) ?: throw UnlockException(UnlockFailure.NotSetUp)
        val (vaultJson, records) = readVault()
        val outcome =
            try {
                unlockVaultWithKey(vaultJson, key, keys, deviceName, records, clock().toULong())
            } catch (_: FigLockException) {
                throw UnlockException(UnlockFailure.WrongCredentials)
            }
        // Best effort: the vault is open either way, and the next unlock tries again.
        outcome.newDeviceRecord?.let {
            try {
                openStore().putNew("$DEVICES${keys.deviceId()}.json", it)
            } catch (
                _: Exception,
            ) {
            }
        }
        return outcome.session
    }

    /**
     * Ask to join the vault in [remote] with the invite [code] shown on a trusted device: stores a request in the
     * remote's `inbox/`. Nothing is kept on this phone until [Pairing.finish] has worked. Call from a background
     * thread.
     */
    fun beginPairing(
        code: String,
        remote: BlobStoreFfi,
        state: SyncStateStore,
    ): Pairing {
        if (status() is VaultStatus.Ready) throw OpenException(OpenFailure.AlreadyHasVault)
        if (!inviteCodeIsValid(code)) throw OpenException(OpenFailure.InvalidCode)
        val vaultJson =
            try {
                remote.get(VAULT_JSON)
            } catch (_: StoreFailure.NotFound) {
                throw OpenException(OpenFailure.NoVault)
            } catch (failure: StoreFailure) {
                throw OpenException(failureOf(failure))
            }
        val invite =
            try {
                remote.get(invitePath(code, vaultJson))
            } catch (_: StoreFailure.NotFound) {
                throw OpenException(OpenFailure.InvalidCode)
            } catch (failure: StoreFailure) {
                throw OpenException(failureOf(failure))
            } catch (_: FigLockException) {
                throw OpenException(OpenFailure.InvalidCode)
            }
        val keys = DeviceKeysHandle.generate()
        val start =
            try {
                startJoin(code, invite, keys, deviceName, clock().toULong())
            } catch (_: FigLockException) {
                throw OpenException(OpenFailure.InvalidCode)
            }
        try {
            remote.putNew(start.request.path, start.request.bytes)
        } catch (_: StoreFailure.Exists) {
            throw OpenException(OpenFailure.AlreadyAnswered)
        } catch (failure: StoreFailure) {
            throw OpenException(failureOf(failure))
        }
        return Pairing(start.handle, keys, remote, state, this)
    }

    private fun failureOf(failure: StoreFailure): OpenFailure =
        when (failure) {
            is StoreFailure.Unauthorized -> OpenFailure.SignIn
            is StoreFailure.Unavailable -> OpenFailure.Offline
            else -> OpenFailure.Failed
        }

    /** Store what a finished join produced: the vault files, this phone's keys and the Secret Key. All or nothing. */
    internal fun adopt(
        remote: BlobStoreFfi,
        state: SyncStateStore,
        keys: DeviceKeysHandle,
        secretKey: String,
    ) {
        var stored = false
        try {
            val expected = vaultIdentity(remote.get(VAULT_JSON)).vaultId
            SyncEngine(openStore(), remote, state, WallClock, null).openFromRemote()
            val ready = status() as? VaultStatus.Ready
            if (ready == null || ready.vaultId != expected) throw OpenException(OpenFailure.Failed)
            keeper.saveDeviceKeys(keys, ready.vaultId)
            keeper.keep(secretKey, ready.vaultId)
            stored = true
        } catch (failure: Exception) {
            throw failure as? OpenException ?: OpenException(OpenFailure.Failed)
        } finally {
            if (!stored) {
                forgetKeys()
                folder.deleteRecursively()
            }
        }
    }

    /** This phone's device id in the vault, once it has keys for it. */
    fun ownDeviceId(): String? {
        val ready = status() as? VaultStatus.Ready ?: return null
        return keeper.deviceKeys(ready.vaultId)?.deviceId()
    }

    /** The vault in [remote], or null when it holds none. */
    fun inspect(remote: BlobStoreFfi): VaultIdentity? =
        try {
            vaultIdentity(remote.get(VAULT_JSON))
        } catch (_: StoreFailure.NotFound) {
            null
        } catch (_: StoreFailure.Unauthorized) {
            throw OpenException(OpenFailure.SignIn)
        } catch (_: StoreFailure.Unavailable) {
            throw OpenException(OpenFailure.Offline)
        } catch (_: SyncFailure.Damaged) {
            throw OpenException(OpenFailure.Damaged)
        } catch (_: StoreFailure) {
            throw OpenException(OpenFailure.Failed)
        } catch (_: SyncFailure) {
            throw OpenException(OpenFailure.Failed)
        }

    /**
     * Download the vault in [remote] into this phone and give the phone its own device keys. The person then unlocks
     * with the password and the Secret Key; that unlock adds this device's record. Nothing stays behind when a step
     * fails. Call from a background thread.
     */
    fun openFromRemote(
        remote: BlobStoreFfi,
        state: SyncStateStore,
    ) {
        if (status() is VaultStatus.Ready) throw OpenException(OpenFailure.AlreadyHasVault)
        val found = inspect(remote) ?: throw OpenException(OpenFailure.NoVault)
        var stored = false
        try {
            SyncEngine(openStore(), remote, state, WallClock, null).openFromRemote()
            val ready = status() as? VaultStatus.Ready
            if (ready == null || ready.vaultId != found.vaultId) throw OpenException(OpenFailure.Failed)
            keeper.saveDeviceKeys(DeviceKeysHandle.generate(), ready.vaultId)
            stored = true
        } catch (failure: Exception) {
            throw when (failure) {
                is OpenException -> failure
                is SyncFailure.SignIn -> OpenException(OpenFailure.SignIn)
                is SyncFailure.Offline -> OpenException(OpenFailure.Offline)
                is SyncFailure.Damaged -> OpenException(OpenFailure.Damaged)
                else -> OpenException(OpenFailure.Failed)
            }
        } finally {
            if (!stored) {
                forgetKeys()
                folder.deleteRecursively()
            }
        }
    }

    /** Remove the vault and this phone's keys for it (sign out of the vault, or an undone onboarding). */
    fun remove() {
        forgetKeys()
        folder.deleteRecursively()
    }

    internal fun openStore(): BlobStoreFfi {
        folder.mkdirs()
        return FolderStore.open(folder.path)
    }

    private companion object {
        const val VAULT_JSON = "vault.json"
        const val DEVICES = "devices/"

        /** The name printed on the Secret Key PDF; every vault is called this, as on the iPhone. */
        const val KIT_VAULT_NAME = "My vault"
    }
}
