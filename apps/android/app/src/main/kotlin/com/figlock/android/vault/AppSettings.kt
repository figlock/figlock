package com.figlock.android.vault

import android.content.SharedPreferences
import androidx.core.content.edit

/** Which colors the app uses: the phone's own choice, or always light or dark. */
enum class Appearance(
    val stored: String,
) {
    System("system"),
    Light("light"),
    Dark("dark"),
    ;

    companion object {
        fun of(stored: String?): Appearance = entries.firstOrNull { it.stored == stored } ?: System
    }
}

/** How long the app may stay out of sight before the vault locks. */
enum class AutoLock(
    val stored: String,
    val delayMs: Long,
) {
    Immediately("immediately", 0L),
    OneMinute("1m", 60_000L),
    FiveMinutes("5m", 300_000L),
    FifteenMinutes("15m", 900_000L),
    ;

    /**
     * True when the app left the screen at [leftAtMs] and is back at [nowMs] and the vault must lock. A clock that went
     * backwards locks too: the time away cannot be known, so the safe answer wins.
     */
    fun locksAfter(
        leftAtMs: Long,
        nowMs: Long,
    ): Boolean {
        val away = nowMs - leftAtMs
        return away < 0 || away >= delayMs
    }

    companion object {
        val DEFAULT = FiveMinutes

        fun of(stored: String?): AutoLock = entries.firstOrNull { it.stored == stored } ?: DEFAULT
    }
}

/** The two choices of Settings > General. They live on this phone only and say nothing about the vault. */
interface AppSettings {
    var appearance: Appearance
    var autoLock: AutoLock

    /** Nothing kept: for tests and previews. */
    class InMemory(
        override var appearance: Appearance = Appearance.System,
        override var autoLock: AutoLock = AutoLock.DEFAULT,
    ) : AppSettings

    class Preferences(
        private val prefs: SharedPreferences,
    ) : AppSettings {
        override var appearance: Appearance
            get() = Appearance.of(prefs.getString(APPEARANCE, null))
            set(value) = prefs.edit { putString(APPEARANCE, value.stored) }

        override var autoLock: AutoLock
            get() = AutoLock.of(prefs.getString(AUTO_LOCK, null))
            set(value) = prefs.edit { putString(AUTO_LOCK, value.stored) }

        private companion object {
            const val APPEARANCE = "appearance"
            const val AUTO_LOCK = "auto-lock"
        }
    }
}
