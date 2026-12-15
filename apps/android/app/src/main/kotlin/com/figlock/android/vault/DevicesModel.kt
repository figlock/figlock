package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.DeviceEntry
import uniffi.figlock_ffi.VaultSession

/** What the last revocation did, for the notice on the Devices page. */
sealed interface RevokeNotice {
    data class Revoked(
        val name: String,
    ) : RevokeNotice
}

/**
 * Settings > Devices: the devices of the vault, the names this phone gave them, and revoking another one. Reads and
 * writes run off the main thread; the list is read again after each change so it always shows what the core knows.
 */
class DevicesModel(
    private val session: VaultSession,
    private val nicknames: DeviceNicknames,
    private val revoker: DeviceRevoker,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    /** Called after a revocation was stored, so the sync engine can carry it to Drive. */
    private val onRevoked: () -> Unit = {},
) {
    var rows by mutableStateOf<List<DeviceRow>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set

    /** The device whose sheet is open, by id. */
    var openId by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<RevokeNotice?>(null)
        private set

    /** Why the last revocation did not happen; null while none failed. */
    var failure by mutableStateOf<RevokeFailure?>(null)
        private set

    private var entries = emptyList<DeviceEntry>()

    val open: DeviceRow? get() = rows.firstOrNull { it.id == openId }

    /** True when the revocation has to ask for the Secret Key because this phone does not keep it. */
    var needsSecretKey by mutableStateOf(false)
        private set

    suspend fun reload(keepsSecretKey: Boolean) {
        needsSecretKey = !keepsSecretKey
        try {
            entries = withContext(worker) { session.devices() }
            rows = DeviceList.rows(entries, nicknames.all())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A locked session: keep what is shown.
        } finally {
            loaded = true
        }
        if (openId != null && open == null) openId = null
    }

    fun open(id: String?) {
        openId = id
        failure = null
    }

    fun clearNotice() {
        notice = null
    }

    fun clearFailure() {
        failure = null
    }

    /** Name a device on this phone; an empty name takes the nickname away. */
    fun rename(
        id: String,
        name: String,
    ) {
        nicknames.set(id, name)
        rows = DeviceList.rows(entries, nicknames.all())
    }

    /** Revoke [id]. Returns true when the vault stored it. */
    suspend fun revoke(
        id: String,
        password: String,
        typedSecretKey: String?,
    ): Boolean {
        val name = rows.firstOrNull { it.id == id }?.displayName ?: DeviceRow.UNNAMED
        busy = true
        failure = null
        try {
            withContext(worker) { revoker.revoke(id, password, typedSecretKey) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RevokeException) {
            failure = e.failure
            return false
        } catch (_: Exception) {
            failure = RevokeFailure.Failed
            return false
        } finally {
            busy = false
        }
        notice = RevokeNotice.Revoked(name)
        onRevoked()
        reload(!needsSecretKey)
        return true
    }
}
