package com.figlock.android.vault

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * The names this phone gave to devices. They live on this phone only, never in the vault, so a name cannot leak to
 * the storage provider or change on another device. An empty name takes the nickname away.
 */
interface DeviceNicknames {
    fun all(): Map<String, String>

    fun set(
        deviceId: String,
        name: String,
    )

    /** Nothing kept: for tests and previews. */
    class InMemory : DeviceNicknames {
        private val names = mutableMapOf<String, String>()

        override fun all(): Map<String, String> = names.toMap()

        override fun set(
            deviceId: String,
            name: String,
        ) {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) names.remove(deviceId) else names[deviceId] = trimmed
        }
    }

    class Preferences(
        private val prefs: SharedPreferences,
    ) : DeviceNicknames {
        override fun all(): Map<String, String> =
            prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()

        override fun set(
            deviceId: String,
            name: String,
        ) {
            val trimmed = name.trim()
            prefs.edit { if (trimmed.isEmpty()) remove(deviceId) else putString(deviceId, trimmed) }
        }
    }
}
