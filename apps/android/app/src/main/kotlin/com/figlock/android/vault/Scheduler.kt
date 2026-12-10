package com.figlock.android.vault

import android.os.Handler
import android.os.Looper

/** Runs something later and lets the caller cancel it. Tests pass a fake, so no timer waits in real time. */
fun interface Scheduler {
    /** Run [block] after [delayMs]; the returned function cancels it. */
    fun after(
        delayMs: Long,
        block: () -> Unit,
    ): () -> Unit
}

/** The main thread's timer. */
object MainScheduler : Scheduler {
    private val handler = Handler(Looper.getMainLooper())

    override fun after(
        delayMs: Long,
        block: () -> Unit,
    ): () -> Unit {
        val task = Runnable(block)
        handler.postDelayed(task, delayMs)
        return { handler.removeCallbacks(task) }
    }
}
