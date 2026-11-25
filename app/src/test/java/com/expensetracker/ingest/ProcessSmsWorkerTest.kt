package com.expensetracker.ingest

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ProcessSmsWorkerTest {

    @Test
    fun persistedProcessingSucceeds() {
        val result = runWorker(
            rawSmsId = 7L,
            processor = fixedProcessor(
                SmsProcessResult.Persisted(7L, UUID.randomUUID()),
            ),
        )

        assertTrue(result is ListenableWorker.Result.Success)
    }

    @Test
    fun alreadyProcessedAndMissingRowsAreSuccess() {
        assertTrue(
            runWorker(
                rawSmsId = 7L,
                processor = fixedProcessor(
                    SmsProcessResult.AlreadyProcessed(7L, UUID.randomUUID()),
                ),
            ) is ListenableWorker.Result.Success,
        )
        assertTrue(
            runWorker(
                rawSmsId = 7L,
                processor = fixedProcessor(SmsProcessResult.RawSmsMissing(7L)),
            ) is ListenableWorker.Result.Success,
        )
    }

    @Test
    fun parseFailureDoesNotRetry() {
        val result = runWorker(
            rawSmsId = 7L,
            processor = fixedProcessor(SmsProcessResult.ParseFailed(7L, failure = null)),
        )

        assertTrue(result is ListenableWorker.Result.Success)
    }

    @Test
    fun transientFailureRetries() {
        val processor = object : SmsProcessor {
            override suspend fun process(rawSmsId: Long): SmsProcessResult {
                throw IllegalStateException("database is temporarily unavailable")
            }
        }

        val result = runWorker(rawSmsId = 7L, processor = processor)

        assertTrue(result is ListenableWorker.Result.Retry)
    }

    @Test
    fun missingRawIdInputFails() {
        val worker = buildWorker(
            rawSmsId = null,
            processor = fixedProcessor(SmsProcessResult.RawSmsMissing(0L)),
        )

        val result = runBlocking { worker.doWork() }

        assertTrue(result is ListenableWorker.Result.Failure)
    }

    private fun runWorker(rawSmsId: Long, processor: SmsProcessor): ListenableWorker.Result {
        val worker = buildWorker(rawSmsId, processor)
        return runBlocking { worker.doWork() }
    }

    private fun buildWorker(rawSmsId: Long?, processor: SmsProcessor): ProcessSmsWorker {
        val context: Context = RuntimeEnvironment.getApplication()
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? = if (workerClassName == ProcessSmsWorker::class.java.name) {
                ProcessSmsWorker(appContext, workerParameters, processor)
            } else {
                null
            }
        }

        val input = if (rawSmsId == null) {
            workDataOf()
        } else {
            workDataOf(ProcessSmsWorker.KEY_RAW_SMS_ID to rawSmsId)
        }

        return TestListenableWorkerBuilder<ProcessSmsWorker>(context)
            .setWorkerFactory(factory)
            .setInputData(input)
            .build()
    }

    private fun fixedProcessor(result: SmsProcessResult): SmsProcessor = object : SmsProcessor {
        override suspend fun process(rawSmsId: Long): SmsProcessResult = result
    }
}
