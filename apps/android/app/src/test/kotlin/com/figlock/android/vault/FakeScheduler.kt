package com.figlock.android.vault

/** A clock the test moves by hand: tasks run when [advance] reaches them, in time order, and cancelled ones never run. */
class FakeScheduler : Scheduler {
    private class Task(
        val at: Long,
        val block: () -> Unit,
    ) {
        var cancelled = false
    }

    private var now = 0L
    private val tasks = mutableListOf<Task>()

    override fun after(
        delayMs: Long,
        block: () -> Unit,
    ): () -> Unit {
        val task = Task(now + delayMs, block)
        tasks += task
        return { task.cancelled = true }
    }

    fun advance(ms: Long) {
        val until = now + ms
        while (true) {
            val next = tasks.filter { !it.cancelled && it.at <= until }.minByOrNull { it.at } ?: break
            tasks.remove(next)
            now = next.at
            next.block()
        }
        now = until
    }
}
