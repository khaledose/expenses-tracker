package com.expensetracker.data.sync

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SyncWorkerTest {

    @Test
    fun completedNotConfiguredAndAuthFailureSucceed() {
        listOf(
            SyncRunResult.Completed,
            SyncRunResult.NotConfigured,
            SyncRunResult.AuthFailure,
        ).forEach { result ->
            assertTrue(
                "$result must not hot-loop",
                runWorker(fixedEngine(result)) is ListenableWorker.Result.Success,
            )
        }
    }

    @Test
    fun transientAndHasMoreRetry() {
        listOf(SyncRunResult.Transient, SyncRunResult.HasMore).forEach { result ->
            assertTrue(
                "$result must retry",
                runWorker(fixedEngine(result)) is ListenableWorker.Result.Retry,
            )
        }
    }

    @Test
    fun unexpectedExceptionRetries() {
        val engine = object : SyncEngine {
            override suspend fun syncOnce(): SyncRunResult =
                throw IllegalStateException("database temporarily unavailable")
        }

        assertTrue(runWorker(engine) is ListenableWorker.Result.Retry)
    }

    private fun fixedEngine(result: SyncRunResult): SyncEngine = object : SyncEngine {
        override suspend fun syncOnce(): SyncRunResult = result
    }

    private fun runWorker(engine: SyncEngine): ListenableWorker.Result {
        val worker = buildWorker(engine)
        return runBlocking { worker.doWork() }
    }

    private fun buildWorker(engine: SyncEngine): SyncWorker {
        val context: Context = RuntimeEnvironment.getApplication()
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? = if (workerClassName == SyncWorker::class.java.name) {
                SyncWorker(appContext, workerParameters, engine)
            } else {
                null
            }
        }

        return TestListenableWorkerBuilder<SyncWorker>(context)
            .setWorkerFactory(factory)
            .build()
    }
}
