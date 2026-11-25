package com.expensetracker.ingest

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Enqueues processing for a raw SMS row. Kept as an interface for tests. */
interface SmsWorkScheduler {
    fun enqueue(rawSmsId: Long)
}

@Singleton
class WorkManagerSmsWorkScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : SmsWorkScheduler {

    override fun enqueue(rawSmsId: Long) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueWorkName(rawSmsId),
            ExistingWorkPolicy.KEEP,
            buildRequest(rawSmsId),
        )
    }

    internal fun buildRequest(rawSmsId: Long): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<ProcessSmsWorker>()
            // Only the raw row id crosses into WorkManager's unencrypted
            // database. The message body stays exclusively in SQLCipher.
            .setInputData(workDataOf(ProcessSmsWorker.KEY_RAW_SMS_ID to rawSmsId))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(TAG)
            .build()

    companion object {
        const val TAG: String = "process-sms"

        fun uniqueWorkName(rawSmsId: Long): String = "process-sms-$rawSmsId"
    }
}
