package com.expensetracker.ingest

import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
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
class SmsWorkSchedulerTest {

    private lateinit var context: Context
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: WorkManagerSmsWorkScheduler

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build(),
        )
        workManager = WorkManager.getInstance(context)
        scheduler = WorkManagerSmsWorkScheduler(context)
    }

    @Test
    fun workInputCarriesOnlyTheRawRowId() {
        val request = scheduler.buildRequest(42L)
        val input = request.workSpec.input

        assertEquals(
            setOf(ProcessSmsWorker.KEY_RAW_SMS_ID),
            input.keyValueMap.keys,
        )
        assertEquals(42L, input.getLong(ProcessSmsWorker.KEY_RAW_SMS_ID, -1L))
        assertTrue(request.workSpec.expedited)
        assertEquals(ProcessSmsWorker::class.java.name, request.workSpec.workerClassName)
    }

    @Test
    fun uniqueWorkKeepsOneRequestPerRawRow() {
        scheduler.enqueue(42L)
        scheduler.enqueue(42L)

        val infos = workManager
            .getWorkInfosForUniqueWork(WorkManagerSmsWorkScheduler.uniqueWorkName(42L))
            .get()

        assertEquals(1, infos.size)
    }

    @Test
    fun differentRowsGetDistinctUniqueWork() {
        scheduler.enqueue(1L)
        scheduler.enqueue(2L)

        assertEquals(
            1,
            workManager
                .getWorkInfosForUniqueWork(WorkManagerSmsWorkScheduler.uniqueWorkName(1L))
                .get()
                .size,
        )
        assertEquals(
            1,
            workManager
                .getWorkInfosForUniqueWork(WorkManagerSmsWorkScheduler.uniqueWorkName(2L))
                .get()
                .size,
        )
    }
}
