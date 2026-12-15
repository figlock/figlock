package com.figlock.android.vault

import uniffi.figlock_ffi.DeviceEntry

/** One device in the Devices list: what the vault calls it, the name this phone gave it, and who it is. */
data class DeviceRow(
    val id: String,
    val vaultName: String?,
    val nickname: String?,
    val fingerprint: String,
    val addedMs: Long?,
    val isThisDevice: Boolean,
) {
    /** The name this phone gave the device, else the name the vault has for it. */
    val displayName: String get() =
        nickname?.takeIf { it.isNotBlank() } ?: vaultName?.takeIf { it.isNotBlank() }
            ?: UNNAMED

    companion object {
        const val UNNAMED = "Device"
    }
}

/** What the Devices list shows, the same rules as the iPhone: live devices only, this phone first, then by name. */
object DeviceList {
    fun rows(
        entries: List<DeviceEntry>,
        nicknames: Map<String, String>,
    ): List<DeviceRow> =
        entries
            .filter { it.revokedMs == null && it.replacedBy == null }
            .map {
                DeviceRow(
                    id = it.id,
                    vaultName = it.name,
                    nickname = nicknames[it.id],
                    fingerprint = it.fingerprint,
                    addedMs = it.addedMs?.toLong(),
                    isThisDevice = it.isThisDevice,
                )
            }.sortedWith(
                compareByDescending<DeviceRow> { it.isThisDevice }.thenBy(
                    String.CASE_INSENSITIVE_ORDER,
                ) { it.displayName },
            )
}
