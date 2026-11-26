package com.expensetracker.notifications

import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DailyNotificationSchedulerTest {

    private lateinit var context: Context
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: WorkManagerDailyNotificationScheduler

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build(),
        )
        workManager = WorkManager.getInstance(context)
        scheduler = WorkManagerDailyNotificationScheduler(context)
    }

    @Test
    fun requestIsDailyAndCarriesNoPayload() {
        val request = scheduler.buildRequest()
        val spec = request.workSpec

        assertEquals(DailyNotificationWorker::class.java.name, spec.workerClassName)
        assertEquals(
            TimeUnit.DAYS.toMillis(WorkManagerDailyNotificationScheduler.INTERVAL_DAYS),
            spec.intervalDuration,
        )
        assertTrue(spec.input.keyValueMap.isEmpty())
        assertTrue(request.tags.contains(WorkManagerDailyNotificationScheduler.TAG))
    }

    @Test
    fun enabledSchedulingIsUniqueAcrossProcessStarts() {
        scheduler.ensureScheduled(true)
        scheduler.ensureScheduled(true)
        scheduler.ensureScheduled(true)

        val infos = workManager
            .getWorkInfosForUniqueWork(WorkManagerDailyNotificationScheduler.UNIQUE_DAILY_WORK)
            .get()

        assertEquals(1, infos.size)
        assertNotNull(
            infos.singleOrNull { it.state == WorkInfo.State.ENQUEUED },
        )
    }

    @Test
    fun disablingTheSettingCancelsTheUniqueWork() {
        scheduler.ensureScheduled(true)
        scheduler.ensureScheduled(false)

        val infos = workManager
            .getWorkInfosForUniqueWork(WorkManagerDailyNotificationScheduler.UNIQUE_DAILY_WORK)
            .get()

        assertTrue(infos.none { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test
    fun disabledSettingDoesNotCreateWorkOnAFreshInstall() {
        scheduler.ensureScheduled(false)

        val infos = workManager
            .getWorkInfosForUniqueWork(WorkManagerDailyNotificationScheduler.UNIQUE_DAILY_WORK)
            .get()

        assertTrue(infos.none { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test
    fun runNowRequestIsPayloadFree() {
        val request = scheduler.buildNowRequest()

        assertEquals(DailyNotificationWorker::class.java.name, request.workSpec.workerClassName)
        assertTrue(request.workSpec.input.keyValueMap.isEmpty())
        assertTrue(request.tags.contains(WorkManagerDailyNotificationScheduler.TAG))
    }

    @Test
    fun runNowIsUniqueAcrossCalls() {
        scheduler.runNow()
        scheduler.runNow()

        val infos = workManager
            .getWorkInfosForUniqueWork(WorkManagerDailyNotificationScheduler.UNIQUE_NOW_WORK)
            .get()

        assertEquals(1, infos.size)
    }
}
