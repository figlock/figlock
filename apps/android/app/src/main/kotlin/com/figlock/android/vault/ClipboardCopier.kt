package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The system clipboard, as far as copying a secret needs it. */
interface ClipboardPort {
    /** Replace the clipboard with [text], marked sensitive so the system hides it from previews, labelled [tag]. */
    fun set(
        text: String,
        tag: String,
    )

    fun clear()

    /** Whose clip is on the clipboard now, for the copy made with [tag]. */
    fun owner(tag: String): ClipOwner
}

enum class ClipOwner { Ours, SomeoneElse, Unknown }

/**
 * Copies a value and clears it again 30 seconds later, unless something else was copied in between (ADR-0055
 * decision 7). Android has no clipboard change count, so each copy carries a unique tag in the clip label and the
 * clear checks it: a readable clip that is not ours is the person's newer copy and is left alone. Android 10 and
 * later block reading the clipboard while the app is not focused, so an unreadable clipboard (owner Unknown) is
 * cleared anyway, because a secret left on the clipboard is worse than a lost newer copy.
 */
class ClipboardCopier(
    private val port: ClipboardPort,
    private val scheduler: Scheduler = MainScheduler,
) {
    /** Which field is on the clipboard now, for the "Copied" caption. Cleared with the clipboard. */
    var copiedKey by mutableStateOf<String?>(null)
        private set

    private var cancelClear: (() -> Unit)? = null
    private var ourTag: String? = null
    private var counter = 0L

    /** Put [text] on the clipboard. [key] names the field for the caption. */
    fun copy(
        text: String,
        key: String,
    ) {
        cancelClear?.invoke()
        val tag = "figlock-${++counter}"
        ourTag = tag
        port.set(text, tag)
        copiedKey = key
        cancelClear = scheduler.after(CLEAR_AFTER_MS) { clearNow() }
    }

    /** Clear our copy now (when the time is up, or the vault locks), unless the person copied something else since. */
    fun clearNow() {
        cancelClear?.invoke()
        cancelClear = null
        val tag = ourTag
        if (tag != null) {
            if (port.owner(tag) != ClipOwner.SomeoneElse) port.clear()
        }
        ourTag = null
        copiedKey = null
    }

    companion object {
        const val CLEAR_AFTER_MS = 30_000L
    }
}
