package com.figlock.android.autofill

import com.figlock.android.vault.VaultBrowser
import com.figlock.android.vault.VaultEditor
import uniffi.figlock_ffi.VaultSession

/**
 * The vault the app has open right now, if any, for the autofill service to read (ADR-0055 decision 7: the service runs
 * in the app's process and shares its session). Null while the vault is locked. The service never keeps what it reads.
 */
class LiveVault(
    private val clock: () -> Long = System::currentTimeMillis,
    /** Runs [action] after the delay. The default posts to the main thread. */
    private val later: (Long, () -> Unit) -> Unit = { delay, action ->
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(action, delay)
    },
) {
    @Volatile
    var browser: VaultBrowser? = null

    /** Writes to the open vault, so a login saved from a form shows in the list and syncs. Null while locked. */
    @Volatile
    var editor: VaultEditor? = null

    private var offered: PendingSave? = null
    private var offeredAtMs = 0L

    /** Hold a login the person submitted until the confirm screen takes it. A newer one replaces an older one. */
    @Synchronized
    fun offerSave(save: PendingSave) {
        offered = save
        offeredAtMs = clock()
    }

    /** The submitted login, once: it is gone after this call, and after [SAVE_WINDOW_MS] it is gone unasked. */
    @Synchronized
    fun takeSave(): PendingSave? {
        val save = offered
        offered = null
        return save?.takeIf { clock() - offeredAtMs <= SAVE_WINDOW_MS }
    }

    /** A vault the Credential Manager unlock screen opened, kept for the one tap that picks the login. */
    class Handoff(
        val session: VaultSession,
        val browser: VaultBrowser,
    )

    private var handed: Handoff? = null

    /**
     * The credential sheet unlocks in one screen and answers in another: the person unlocks once, picks a login, and
     * the second screen needs the open vault without a second fingerprint prompt. The vault is handed over here, for
     * [HANDOFF_WINDOW_MS] at most, and closed if nobody takes it. Handing over a new one closes the old one.
     */
    @Synchronized
    fun hand(handoff: Handoff) {
        closeHanded()
        handed = handoff
        later(HANDOFF_WINDOW_MS) {
            synchronized(this) { if (handed === handoff) closeHanded() }
        }
    }

    /** The handed vault, once. The caller closes it when the answer is given. */
    @Synchronized
    fun takeHandoff(): Handoff? {
        val handoff = handed
        handed = null
        return handoff
    }

    private fun closeHanded() {
        handed?.session?.let {
            runCatching { it.lock() }
            runCatching { it.close() }
        }
        handed = null
    }

    companion object {
        const val SAVE_WINDOW_MS = 5 * 60 * 1000L
        const val HANDOFF_WINDOW_MS = 60 * 1000L
    }
}
