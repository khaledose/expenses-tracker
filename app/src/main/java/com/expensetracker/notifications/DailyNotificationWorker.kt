package com.expensetracker.notifications

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Daily local evaluation for budget and invoice reminders. The worker carries no
 * input payload and opens no network connection; feature evaluators call
 * [NotificationCoordinator] for the actual posts.
 *
 * Results:
 * - disabled setting or a completed pass -> success;
 * - unexpected database/IO failure -> retry with WorkManager's backoff.
 */
@HiltWorker
class DailyNotificationWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val runner: DailyNotificationRunner,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        runner.run()
        Result.success()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        Result.retry()
    }
}
