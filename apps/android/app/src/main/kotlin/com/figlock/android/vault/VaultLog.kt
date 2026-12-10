package com.figlock.android.vault

import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.VaultSession

/**
 * Reads the op files of the local vault into an unlocked session (`sync.md` 2: `log/<device>/<seq>.op`). Files are
 * applied in order per device and only once. A file that fails to apply is counted, never skipped silently, and the
 * later files of that device are not applied past the gap. The same rules as the iOS `VaultLog`.
 */
class VaultLog(
    private val store: BlobStoreFfi,
) {
    /** What one [apply] did. */
    data class Report(
        val applied: Int,
        /** Files that could not be applied, by path. */
        val failed: List<String>,
    )

    /** The stored `vault.json`, for the session to see whether it removes this device. */
    fun vaultJson(): ByteArray? = runCatching { store.get("vault.json") }.getOrNull()

    /**
     * Show the session every device record in `devices/`, so a device that joined on another device appears in this
     * one's list. A record the session already knows, or one that does not verify, is skipped without a word.
     */
    fun learnDevices(session: VaultSession) {
        val entries = runCatching { store.list("devices/") }.getOrNull() ?: return
        for (entry in entries) {
            val bytes = runCatching { store.get(entry.path) }.getOrNull() ?: continue
            bestEffort { session.addDeviceRecord(bytes) }
        }
    }

    /**
     * Apply every file not yet applied. [applied] maps a device id to the highest sequence number already in the
     * session, and is updated.
     */
    fun apply(
        session: VaultSession,
        applied: MutableMap<String, Long>,
        clock: () -> Long = System::currentTimeMillis,
    ): Report {
        val byDevice = mutableMapOf<String, MutableList<Pair<Long, String>>>()
        for (entry in store.list("log/")) {
            if (!entry.available) continue
            val (device, seq) = parse(entry.path) ?: continue
            byDevice.getOrPut(device) { mutableListOf() } += seq to entry.path
        }
        var count = 0
        val failed = mutableListOf<String>()
        for ((device, files) in byDevice) {
            for ((seq, path) in files.sortedBy { it.first }) {
                if (seq <= (applied[device] ?: 0L)) continue
                try {
                    // The clock is read for each file: the vault's hybrid clock counts ops that share one instant.
                    session.applyFile(store.get(path), device, seq.toULong(), clock().toULong())
                    applied[device] = seq
                    count++
                } catch (_: Exception) {
                    failed += path
                    break
                }
            }
        }
        return Report(count, failed)
    }

    companion object {
        private val PATH = Regex("""log/([0-9a-f]{32})/(\d+)\.op""")

        /** `log/<32 hex device id>/<8 digit seq>.op` to the device id and the sequence number. */
        fun parse(path: String): Pair<String, Long>? {
            val match = PATH.matchEntire(path) ?: return null
            val seq = match.groupValues[2].toLongOrNull() ?: return null
            return match.groupValues[1] to seq
        }
    }
}

/** Runs [block] and ignores any failure: for steps whose failure leaves the vault as it was and is tried again later. */
internal inline fun bestEffort(block: () -> Unit) {
    try {
        block()
    } catch (_: Exception) {
        // Deliberately silent: see above.
    }
}
