package com.figlock.android.vault

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.figlock.android.FigLockApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Syncing with Google Drive while the app is not open (ADR-0055 decision 5). The sync needs only the vault folder and
 * the Google token, never the password or a secret, so it runs from the background. A problem that needs the person
 * (sign in again, a different vault in Drive) is not retried: the status line says so the next time the app opens.
 */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = (applicationContext as FigLockApp).sync
        if (!sync.enabled) return Result.success()
        val result = withContext(Dispatchers.IO) { sync.run() }
        return when (result) {
            is SyncResult.Done -> Result.success()
            is SyncResult.Problem -> if (result.problem.isTransient) Result.retry() else Result.success()
        }
    }
}

private val SyncProblem.isTransient: Boolean get() = this == SyncProblem.Offline || this == SyncProblem.Failed

/** Schedules [SyncWorker]: a push soon after a change, and a periodic sync every 15 minutes. */
class SyncScheduler(
    private val context: Context,
) {
    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private fun manager() = WorkManager.getInstance(context)

    /** The periodic sync, kept as it is when already scheduled. */
    fun ensurePeriodic() {
        val request =
            PeriodicWorkRequestBuilder<SyncWorker>(PERIOD_MINUTES, TimeUnit.MINUTES)
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build()
        manager().enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /**
     * Push a change soon, even when the app is closed before its own sync finishes. Expedited, and ordinary work when
     * the quota is used up. A change saved while a push runs queues one more push behind it.
     */
    fun pushSoon() {
        val request =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(connected)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        manager().enqueueUniqueWork(PUSH, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Sync was turned off: nothing is left scheduled. */
    fun cancel() {
        manager().cancelUniqueWork(PERIODIC)
        manager().cancelUniqueWork(PUSH)
    }

    companion object {
        const val PERIODIC = "figlock-sync-periodic"
        const val PUSH = "figlock-sync-push"
        private const val PERIOD_MINUTES = 15L
        private const val BACKOFF_MINUTES = 5L
    }
}
