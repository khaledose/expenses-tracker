package com.expensetracker.notifications

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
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
 * Schedules the daily budget/invoice evaluation. There is no foreground service
 * and no network constraint: evaluation reads local data and posts local
 * notifications.
 *
 * Unique periodic work with `KEEP` means process restarts do not reset the
 * interval or duplicate the worker. Disabling the `dailyCheckEnabled` setting
 * cancels the unique work; `NotificationStartup` observes the setting so the
 * schedule follows the toggle without requiring a restart. [runNow] is the
 * unique one-time variant for an out-of-band pass.
 */
interface DailyNotificationScheduler {
    fun ensureScheduled(enabled: Boolean)
    fun cancel()

    /**
     * Enqueues one immediate daily pass under a unique name. `KEEP` makes
     * repeated calls idempotent and restart-safe: a pending/running request is
     * never duplicated, and process death does not lose the scheduled job.
     */
    fun runNow()
}

@Singleton
class WorkManagerDailyNotificationScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : DailyNotificationScheduler {

    override fun ensureScheduled(enabled: Boolean) {
        if (!enabled) {
            cancel()
            return
        }
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_DAILY_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            buildRequest(),
        )
    }

    override fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_DAILY_WORK)
    }

    override fun runNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_NOW_WORK,
            ExistingWorkPolicy.KEEP,
            buildNowRequest(),
        )
    }

    internal fun buildRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<DailyNotificationWorker>(1, TimeUnit.DAYS)
            .addTag(TAG)
            .build()

    internal fun buildNowRequest(): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<DailyNotificationWorker>()
            .addTag(TAG)
            .build()

    companion object {
        const val TAG: String = "notifications-daily"
        const val UNIQUE_DAILY_WORK: String = "notifications-daily-check"
        const val UNIQUE_NOW_WORK: String = "notifications-daily-now"
        const val INTERVAL_DAYS: Long = 1
    }
}
