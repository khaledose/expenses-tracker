package com.expensetracker.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs one outbox drain. The worker carries no payload: all work state lives in
 * the encrypted outbox, so WorkManager's unencrypted database never holds
 * transaction data.
 *
 * Result mapping:
 * - `Completed` -> success;
 * - `NotConfigured` / `AuthFailure` -> success; auth failures wait for the
 *   periodic worker or a manual retry instead of hot-looping;
 * - `Transient` / `HasMore` -> retry with WorkManager's exponential backoff;
 * - any unexpected exception -> retry (the engine is idempotent).
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val engine: SyncEngine,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        when (engine.syncOnce()) {
            SyncRunResult.Completed,
            SyncRunResult.NotConfigured,
            SyncRunResult.AuthFailure,
            -> Result.success()

            SyncRunResult.Transient,
            SyncRunResult.HasMore,
            -> Result.retry()
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        // Database/IO failure. Safe to retry: every transition is keyed by the
        // transaction UUID and the server upserts on clientId.
        Result.retry()
    }
}
