package com.figlock.android.vault

import kotlin.math.max
import kotlin.math.min

/**
 * Pauses password entry after wrong guesses: it stops someone holding an unlocked phone from guessing at the screen,
 * the same policy as iOS (`PasswordThrottle`). Three wrong passwords in a row are free, the third pauses entry for a
 * minute and each further one doubles the pause, up to an hour. After a pause one more try is allowed. [ThrottleStore]
 * keeps it across restarts, so killing the app does not reset the count. Times are epoch milliseconds.
 */
data class PasswordThrottle(
    val failures: Int = 0,
    val pausedUntilMs: Long? = null,
) {
    fun isPaused(nowMs: Long): Boolean = pausedUntilMs?.let { nowMs < it } ?: false

    /** Tries left before entry pauses, or null while it is paused. */
    fun triesLeft(nowMs: Long): Int? = if (isPaused(nowMs)) null else max(FREE_ATTEMPTS - failures, 1)

    fun recordFailure(nowMs: Long): PasswordThrottle {
        val count = failures + 1
        if (count < FREE_ATTEMPTS) return copy(failures = count)
        val doublings = min(count - FREE_ATTEMPTS, MAX_DOUBLINGS)
        val pause = min(FIRST_PAUSE_MS shl doublings, LONGEST_PAUSE_MS)
        return PasswordThrottle(count, nowMs + pause)
    }

    fun recordSuccess(): PasswordThrottle = PasswordThrottle()

    companion object {
        const val FREE_ATTEMPTS = 3
        const val FIRST_PAUSE_MS = 60_000L
        const val LONGEST_PAUSE_MS = 3_600_000L
        private const val MAX_DOUBLINGS = 6
    }
}
