package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Showing the secrets of one item: masked by default, shown for 10 seconds when the person taps Show, then masked
 * again (`DESIGN.md` 8). The vault is already unlocked, so Show asks for nothing, as on iOS (FIG-340). Only this type
 * asks for a secret value, and it forgets the value when it masks again. [read] returns the value of a field.
 */
class SecretReveal(
    private val read: (String) -> String?,
    private val scheduler: Scheduler = MainScheduler,
) {
    private var shown by mutableStateOf<Map<String, String>>(emptyMap())
    private val timers = mutableMapOf<String, () -> Unit>()

    /** Fields whose value could not be read. */
    var failed by mutableStateOf<Set<String>>(emptySet())
        private set

    fun isShown(field: String): Boolean = field in shown

    /** The value to draw while [field] is shown, else null. */
    fun valueOf(field: String): String? = shown[field]

    /** Show [field]. Returns whether it is shown now. */
    fun show(field: String): Boolean {
        failed -= field
        val value = runCatching { read(field) }.getOrNull()
        if (value == null) {
            failed += field
            return false
        }
        shown = shown + (field to value)
        timers.remove(field)?.invoke()
        timers[field] = scheduler.after(VISIBLE_FOR_MS) { hide(field) }
        return true
    }

    fun hide(field: String) {
        timers.remove(field)?.invoke()
        shown = shown - field
    }

    fun hideAll() {
        timers.values.forEach { it() }
        timers.clear()
        shown = emptyMap()
    }

    /** The value for copying, read without showing it. */
    fun valueForCopy(field: String): String? = runCatching { read(field) }.getOrNull()

    companion object {
        const val VISIBLE_FOR_MS = 10_000L
    }
}
