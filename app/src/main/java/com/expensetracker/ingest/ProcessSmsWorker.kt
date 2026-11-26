package com.expensetracker.ingest

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Processes one already-stored raw SMS row.
 *
 * The input is only the row id. All outcomes except transient failures are
 * reported as success:
 * - already processed / raw row gone: no-op;
 * - parse failure: raw row stays for a future reparse, but retrying
 *   immediately would loop forever;
 * - transient database errors: `Result.retry()` with WorkManager backoff.
 */
@HiltWorker
class ProcessSmsWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val processor: SmsProcessor,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val rawSmsId = inputData.getLong(KEY_RAW_SMS_ID, INVALID_RAW_SMS_ID)
        if (rawSmsId == INVALID_RAW_SMS_ID) return Result.failure()

        return try {
            when (processor.process(rawSmsId)) {
                is SmsProcessResult.Persisted,
                is SmsProcessResult.AlreadyProcessed,
                is SmsProcessResult.RawSmsMissing,
                is SmsProcessResult.ParseFailed,
                is SmsProcessResult.QueuedForReview,
                is SmsProcessResult.SkippedRejected,
                -> Result.success()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Database/IO failure. Safe to retry: persistence is idempotent and
            // the raw row is still encrypted at rest.
            Result.retry()
        }
    }

    companion object {
        const val KEY_RAW_SMS_ID: String = "raw_sms_id"
        const val INVALID_RAW_SMS_ID: Long = -1L
    }
}
