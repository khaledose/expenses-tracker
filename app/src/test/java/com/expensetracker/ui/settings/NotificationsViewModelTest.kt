package com.expensetracker.ui.settings

import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.notifications.NotificationPermissionChecker
import com.expensetracker.testing.InMemoryPreferencesDataStore
import com.expensetracker.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var settings: SettingsRepository
    private lateinit var permission: FakeNotificationPermission

    @Before
    fun setUp() {
        settings = SettingsRepository(InMemoryPreferencesDataStore())
        permission = FakeNotificationPermission(granted = false)
    }

    private fun viewModel() = NotificationsViewModel(
        settingsRepository = settings,
        permissionChecker = permission,
        ioDispatcher = mainDispatcherRule.testDispatcher,
    )

    @Test
    fun permissionStateIsReadAndDenialIsReportedWithoutBlockingToggles() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            permission.granted = true
            val vm = viewModel()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.permissionGranted)

            vm.onPermissionResult(granted = false)
            assertFalse(vm.uiState.value.permissionGranted)
            assertNotNull(vm.uiState.value.notice)

            vm.setBudgetNearLimit(false)
            advanceUntilIdle()
            assertFalse(settings.settings.first().budgetNearLimitEnabled)
        }

    @Test
    fun everyToggleWritesItsOwnKeyAndOthersStayUntouched() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val vm = viewModel()
            advanceUntilIdle()

            vm.setToggle(NotificationToggle.BUDGET_EXCEEDED, false)
            vm.setToggle(NotificationToggle.INVOICE_DUE, false)
            vm.setToggle(NotificationToggle.REVIEW_ADDED, false)
            vm.setToggle(NotificationToggle.PARSER_FAILURE, false)
            vm.setToggle(NotificationToggle.NEW_CARD, false)
            vm.setToggle(NotificationToggle.DAILY_CHECK, false)
            advanceUntilIdle()

            val saved = settings.settings.first()
            assertTrue(saved.budgetNearLimitEnabled)
            assertFalse(saved.budgetExceededEnabled)
            assertFalse(saved.invoiceDueEnabled)
            assertFalse(saved.reviewAddedEnabled)
            assertFalse(saved.parserFailureEnabled)
            assertFalse(saved.newCardEnabled)
            assertFalse(saved.dailyCheckEnabled)
        }

    @Test
    fun thresholdIsClampedIntoTheDocumentedRange() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val vm = viewModel()
            advanceUntilIdle()

            vm.setThresholdPercent(70)
            advanceUntilIdle()
            assertEquals(70, settings.settings.first().notificationThresholdPercent)

            vm.setThresholdPercent(500)
            advanceUntilIdle()
            assertEquals(100, settings.settings.first().notificationThresholdPercent)

            vm.setThresholdPercent(-5)
            advanceUntilIdle()
            assertEquals(1, settings.settings.first().notificationThresholdPercent)
        }
}

private class FakeNotificationPermission(var granted: Boolean) : NotificationPermissionChecker {
    override fun isGranted(): Boolean = granted
}
