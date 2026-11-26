package com.expensetracker.notifications

import android.content.Context
import com.expensetracker.data.notifications.DataStoreNotificationDedupeStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NotificationCoordinatorTest {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var dedupeStore: DataStoreNotificationDedupeStore
    private lateinit var notifier: RecordingNotifier
    private lateinit var permissionChecker: FakeNotificationPermissionChecker
    private lateinit var coordinator: NotificationCoordinator

    @Before
    fun setUp() {
        settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
        dedupeStore = DataStoreNotificationDedupeStore(InMemoryPreferencesDataStore())
        notifier = RecordingNotifier()
        permissionChecker = FakeNotificationPermissionChecker(granted = true)
        coordinator = NotificationCoordinator(
            settingsRepository = settingsRepository,
            dedupeStore = dedupeStore,
            notifier = notifier,
            permissionChecker = permissionChecker,
            contentFactory = NotificationContentFactory(
                RuntimeEnvironment.getApplication() as Context,
            ),
        )
    }

    @Test
    fun disabledToggleSuppressesPostAndDoesNotConsumeDedupe() = runBlocking {
        settingsRepository.setBudgetNearLimitEnabled(false)

        val posted = coordinator.notifyBudgetNearLimit(
            budgetId = "budget-1",
            periodKey = "2026-11",
            categoryName = "Groceries",
            spentMinor = 8_200,
            limitMinor = 10_000,
            currency = "EGP",
        )

        assertFalse(posted)
        assertTrue(notifier.posted.isEmpty())
        assertFalse(dedupeStore.isFired("budget-near:budget-1:2026-11"))

        settingsRepository.setBudgetNearLimitEnabled(true)
        assertTrue(
            coordinator.notifyBudgetNearLimit(
                "budget-1", "2026-11", "Groceries", 8_200, 10_000, "EGP",
            ),
        )
    }

    @Test
    fun everyTypeHonoursItsOwnToggle() = runBlocking {
        settingsRepository.setBudgetNearLimitEnabled(false)
        settingsRepository.setBudgetExceededEnabled(false)
        settingsRepository.setInvoiceDueEnabled(false)
        settingsRepository.setReviewAddedEnabled(false)
        settingsRepository.setParserFailureEnabled(false)
        settingsRepository.setNewCardEnabled(false)

        assertFalse(
            coordinator.notifyBudgetNearLimit("b", "p", "Groceries", 1, 2, "EGP"),
        )
        assertFalse(
            coordinator.notifyBudgetExceeded("b", "p", "Groceries", 3, 2, "EGP"),
        )
        assertFalse(
            coordinator.notifyInvoiceDue("p", "CIB Credit", LocalDate.of(2026, 12, 15), 1),
        )
        assertFalse(coordinator.notifyReviewAdded("r"))
        assertFalse(coordinator.notifyParserFailure("r"))
        assertFalse(coordinator.notifyNewCardDetected("p", "CIB Credit"))
        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun dedupeFiresOncePerIdentityAndResetsForNewPeriod() = runBlocking {
        val first = coordinator.notifyBudgetNearLimit(
            "budget-1", "2026-11", "Groceries", 8_200, 10_000, "EGP",
        )
        val duplicate = coordinator.notifyBudgetNearLimit(
            "budget-1", "2026-11", "Groceries", 8_500, 10_000, "EGP",
        )
        val nextPeriod = coordinator.notifyBudgetNearLimit(
            "budget-1", "2026-12", "Groceries", 8_900, 10_000, "EGP",
        )
        val differentKind = coordinator.notifyBudgetExceeded(
            "budget-1", "2026-11", "Groceries", 10_500, 10_000, "EGP",
        )

        assertTrue(first)
        assertFalse(duplicate)
        assertTrue(nextPeriod)
        assertTrue(differentKind)
        assertEquals(3, notifier.posted.size)
    }

    @Test
    fun invoiceDedupeSeparatesOffsets() = runBlocking {
        val dueDate = LocalDate.of(2026, 12, 15)
        assertTrue(coordinator.notifyInvoiceDue("p", "CIB Credit", dueDate, 3))
        assertTrue(coordinator.notifyInvoiceDue("p", "CIB Credit", dueDate, 1))
        assertFalse(coordinator.notifyInvoiceDue("p", "CIB Credit", dueDate, 3))
        assertEquals(2, notifier.posted.size)
    }

    @Test
    fun permissionDeniedDoesNotPostOrConsumeTheIdentity() = runBlocking {
        permissionChecker.granted = false

        assertFalse(coordinator.notifyReviewAdded("review-1", "Market"))
        assertTrue(notifier.posted.isEmpty())
        assertFalse(dedupeStore.isFired("review-added:review-1"))

        permissionChecker.granted = true
        assertTrue(coordinator.notifyReviewAdded("review-1", "Market"))
        assertEquals(1, notifier.posted.size)
    }

    @Test
    fun typedMethodsReachTheNotifierWithDestinationAndEntity() = runBlocking {
        coordinator.notifyReviewAdded("review-1", "Market")
        coordinator.notifyParserFailure("review-2")
        coordinator.notifyNewCardDetected("profile-1", "CIB Credit")
        coordinator.notifyInvoiceDue("profile-2", "HSBC Credit", LocalDate.of(2026, 12, 15), 3)
        coordinator.notifyBudgetNearLimit("budget-1", "2026-11", "Groceries", 1, 2, "EGP")
        coordinator.notifyBudgetExceeded("budget-2", "2026-11", "Dining", 3, 2, "EGP")

        assertEquals(6, notifier.posted.size)
        assertEquals(
            listOf(
                NotificationDestination.REVIEW to "review-1",
                NotificationDestination.REVIEW_FAILURE to "review-2",
                NotificationDestination.NEW_CARD to "profile-1",
                NotificationDestination.INVOICE to "profile-2",
                NotificationDestination.BUDGET to "budget-1",
                NotificationDestination.BUDGET to "budget-2",
            ),
            notifier.posted.map { it.destination to it.entityId },
        )
        assertEquals(
            NotificationType.entries.toSet(),
            notifier.posted.map { it.type }.toSet(),
        )
    }

    @Test
    fun resetDedupeAllowsTheSameEventAgain() = runBlocking {
        assertTrue(coordinator.notifyParserFailure("review-1"))
        assertFalse(coordinator.notifyParserFailure("review-1"))

        coordinator.resetDedupe()

        assertTrue(coordinator.notifyParserFailure("review-1"))
        assertEquals(2, notifier.posted.size)
    }

    @Test
    fun dedupeStorageFailureNeverCrashesTheCaller() = runBlocking {
        val resilient = NotificationCoordinator(
            settingsRepository = settingsRepository,
            dedupeStore = ThrowingNotificationDedupeStore(),
            notifier = notifier,
            permissionChecker = permissionChecker,
            contentFactory = NotificationContentFactory(
                RuntimeEnvironment.getApplication() as Context,
            ),
        )

        assertFalse(resilient.notifyReviewAdded("review-1"))
        assertTrue(notifier.posted.isEmpty())
    }
}
