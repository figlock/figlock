package com.figlock.android.vault

import uniffi.figlock_ffi.SyncClock
import uniffi.figlock_ffi.SyncStateStore
import java.io.File
import java.util.Properties

/** The time for the sync engine. */
object WallClock : SyncClock {
    override fun nowMs(): ULong = System.currentTimeMillis().toULong()
}

/**
 * What this phone remembers about syncing with one remote: whether it synced before, when, and whether the sign-in
 * was refused. One small properties file in the no-backup folder; nothing in it is secret.
 */
class FileSyncState(
    private val file: File,
) : SyncStateStore {
    private val lock = Any()

    private fun read(): Properties =
        Properties().also { props ->
            try {
                if (file.exists()) file.inputStream().use(props::load)
            } catch (_: java.io.IOException) {
                props.clear()
            }
        }

    private fun update(change: (Properties) -> Unit) =
        synchronized(lock) {
            val props = read()
            change(props)
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".tmp")
            temp.outputStream().use { props.store(it, null) }
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }

    override fun syncedBefore(): Boolean = synchronized(lock) { read().getProperty(SYNCED) == "1" }

    override fun lastSyncMs(): ULong? = synchronized(lock) { read().getProperty(LAST)?.toULongOrNull() }

    override fun signInRefused(): Boolean = synchronized(lock) { read().getProperty(REFUSED) == "1" }

    override fun markSynced(nowMs: ULong) =
        update {
            it.setProperty(SYNCED, "1")
            it.setProperty(LAST, nowMs.toString())
        }

    override fun markSignInRefused() = update { it.setProperty(REFUSED, "1") }

    override fun clearSignInRefused() = update { it.remove(REFUSED) }

    override fun forget() =
        update {
            it.remove(SYNCED)
            it.remove(LAST)
        }

    private companion object {
        const val SYNCED = "synced"
        const val LAST = "last"
        const val REFUSED = "refused"
    }
}
