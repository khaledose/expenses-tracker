package com.expensetracker.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SyncSchedulerTest {

    private lateinit var context: Context
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: WorkManagerSyncScheduler

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build(),
        )
        workManager = WorkManager.getInstance(context)
        scheduler = WorkManagerSyncScheduler(context)
    }

    @Test
    fun nowRequestHasConnectedConstraintAndExponentialBackoff() {
        val request = scheduler.buildNowRequest()
        val spec = request.workSpec

        assertEquals(SyncWorker::class.java.name, spec.workerClassName)
        assertEquals(NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
        assertEquals(BackoffPolicy.EXPONENTIAL, spec.backoffPolicy)
        assertEquals(
            TimeUnit.SECONDS.toMillis(WorkManagerSyncScheduler.MIN_BACKOFF_SECONDS),
            spec.backoffDelayDuration,
        )
        assertTrue(spec.input.keyValueMap.isEmpty())
        assertTrue(request.tags.contains(WorkManagerSyncScheduler.TAG))
    }

    @Test
    fun scheduleNowAppendsFollowUpWorkWhenAlreadyScheduled() = runBlocking {
        scheduler.scheduleNow()
        scheduler.scheduleNow()

        val infos = workManager
            .getWorkInfosForUniqueWork(WorkManagerSyncScheduler.UNIQUE_NOW_WORK)
            .get()

        // A second transaction during an in-flight sync must not be dropped.
        assertEquals(2, infos.size)
    }

    @Test
    fun periodicRequestIsFifteenMinutesWithConnectedConstraint() {
        val request = scheduler.buildPeriodicRequest()
        val spec = request.workSpec

        assertEquals(SyncWorker::class.java.name, spec.workerClassName)
        assertEquals(NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
        assertEquals(
            TimeUnit.MINUTES.toMillis(WorkManagerSyncScheduler.PERIODIC_INTERVAL_MINUTES),
            spec.intervalDuration,
        )
        assertTrue(spec.input.keyValueMap.isEmpty())
    }

    @Test
    fun ensurePeriodicIsUniqueAcrossAppStarts() {
        scheduler.ensurePeriodic()
        scheduler.ensurePeriodic()

        val infos = workManager
            .getWorkInfosForUniqueWork(WorkManagerSyncScheduler.UNIQUE_PERIODIC_WORK)
            .get()

        assertEquals(1, infos.size)
    }

    @Test
    fun nowAndPeriodicHaveDistinctUniqueNames() {
        scheduler.ensurePeriodic()
        runBlocking { scheduler.scheduleNow() }

        assertEquals(
            1,
            workManager.getWorkInfosForUniqueWork(WorkManagerSyncScheduler.UNIQUE_NOW_WORK).get().size,
        )
        assertEquals(
            1,
            workManager.getWorkInfosForUniqueWork(
                WorkManagerSyncScheduler.UNIQUE_PERIODIC_WORK,
            ).get().size,
        )
    }
}
