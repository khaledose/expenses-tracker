package com.expensetracker.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 5 scheduling seam. Successful SMS processing calls [scheduleNow];
 * [ensurePeriodic] installs the durable 15-minute safety net and is safe to
 * call on every process start.
 *
 * [ensurePeriodic] has a default no-op so Phase 4 fakes remain valid.
 */
interface SyncScheduler {
    suspend fun scheduleNow()

    fun ensurePeriodic() = Unit

    /**
     * Cancels one-time and periodic sync work. Used by the Data management
     * reset; the caller re-arms the periodic safety net afterwards.
     */
    fun cancelAll() = Unit
}

/**
 * WorkManager-backed implementation. Work carries no transaction payload.
 *
 * - one-time work is unique (`sync-now`), `APPEND_OR_REPLACE`, network-connected,
 *   with exponential backoff. Appending means a transaction inserted while a
 *   sync is already running gets a follow-up run instead of waiting for the
 *   periodic worker;
 * - periodic work is unique (`sync-periodic`), 15 minutes, network-connected,
 *   `KEEP`, so repeated app starts do not reset the schedule.
 */
@Singleton
class WorkManagerSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : SyncScheduler {

    override suspend fun scheduleNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_NOW_WORK,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            buildNowRequest(),
        )
    }

    override fun ensurePeriodic() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            buildPeriodicRequest(),
        )
    }

    override fun cancelAll() {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NOW_WORK)
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC_WORK)
    }

    internal fun buildNowRequest(): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraints())
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                MIN_BACKOFF_SECONDS,
                TimeUnit.SECONDS,
            )
            .addTag(TAG)
            .build()

    internal fun buildPeriodicRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<SyncWorker>(PERIODIC_INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(networkConstraints())
            .addTag(TAG)
            .build()

    internal fun networkConstraints(): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

    companion object {
        const val TAG: String = "sync"
        const val UNIQUE_NOW_WORK: String = "sync-now"
        const val UNIQUE_PERIODIC_WORK: String = "sync-periodic"

        const val PERIODIC_INTERVAL_MINUTES: Long = 15
        const val MIN_BACKOFF_SECONDS: Long = 10
    }
}
