package com.expensetracker.data.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ConnectivityMonitorTest {

    private lateinit var scheduler: RecordingScheduler
    private lateinit var monitor: ConnectivityMonitor

    @Before
    fun setUp() {
        scheduler = RecordingScheduler()
        monitor = ConnectivityMonitor(RuntimeEnvironment.getApplication(), scheduler)
        // Scheduling becomes synchronous so assertions are deterministic.
        monitor.scope = CoroutineScope(UnconfinedTestDispatcher())
    }

    @Test
    fun validatedInternetSchedulesImmediately() {
        monitor.handleNetworkState(hasInternet = true, isValidated = true)

        assertEquals(1, scheduler.calls)
    }

    @Test
    fun unvalidatedNetworkDoesNotSchedule() {
        monitor.handleNetworkState(hasInternet = true, isValidated = false)

        assertEquals(0, scheduler.calls)
    }

    @Test
    fun networkWithoutInternetCapabilityDoesNotSchedule() {
        monitor.handleNetworkState(hasInternet = false, isValidated = true)

        assertEquals(0, scheduler.calls)
    }

    @Test
    fun absentCapabilitiesDoNotSchedule() {
        monitor.handleCapabilities(null)

        assertEquals(0, scheduler.calls)
    }

    private class RecordingScheduler : SyncScheduler {
        var calls: Int = 0
            private set

        override suspend fun scheduleNow() {
            calls += 1
        }
    }
}
