package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The system clipboard, as far as copying a secret needs it. */
interface ClipboardPort {
    /** Replace the clipboard with [text], marked sensitive so the system hides it from previews. */
    fun set(text: String)

    fun clear()

    /** Call [listener] whenever the clipboard changes, whoever changed it. */
    fun onChanged(listener: () -> Unit)
}

/**
 * Copies a value and clears it again 30 seconds later, unless something else was copied in between (ADR-0055
 * decision 7). Android has no clipboard change count, so a change this class did not make is noticed through the
 * system's change listener and leaves the newer copy alone.
 */
class ClipboardCopier(
    private val port: ClipboardPort,
    private val scheduler: Scheduler = MainScheduler,
) {
    /** Which field is on the clipboard now, for the "Copied" caption. Cleared with the clipboard. */
    var copiedKey by mutableStateOf<String?>(null)
        private set

    private var cancelClear: (() -> Unit)? = null
    private var expectingOwnChange = false
    private var someoneElseCopied = false

    init {
        port.onChanged {
            if (expectingOwnChange) expectingOwnChange = false else someoneElseCopied = true
        }
    }

    /** Put [text] on the clipboard. [key] names the field for the caption. */
    fun copy(
        text: String,
        key: String,
    ) {
        cancelClear?.invoke()
        someoneElseCopied = false
        expectingOwnChange = true
        port.set(text)
        copiedKey = key
        cancelClear = scheduler.after(CLEAR_AFTER_MS) { clearNow() }
    }

    /** Clear our copy now (when the time is up, or the vault locks), unless the person copied something else since. */
    fun clearNow() {
        cancelClear?.invoke()
        cancelClear = null
        if (copiedKey != null && !someoneElseCopied) port.clear()
        copiedKey = null
        someoneElseCopied = false
    }

    companion object {
        const val CLEAR_AFTER_MS = 30_000L
    }
}
