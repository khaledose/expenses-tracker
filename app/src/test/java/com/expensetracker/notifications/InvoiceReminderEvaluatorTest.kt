package com.expensetracker.notifications

import android.content.Context
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.notifications.DataStoreNotificationDedupeStore
import com.expensetracker.data.repository.RoomInvoiceRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Credit-card reminder pass. Uses the real profile table and the real
 * coordinator so dedupe, toggles, permission, and copy are exercised together
 * rather than mocked away.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class InvoiceReminderEvaluatorTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var notifier: RecordingNotifier
    private lateinit var evaluator: InvoiceReminderEvaluator

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
        notifier = RecordingNotifier()
        val coordinator = NotificationCoordinator(
            settingsRepository = settingsRepository,
            dedupeStore = DataStoreNotificationDedupeStore(InMemoryPreferencesDataStore()),
            notifier = notifier,
            permissionChecker = FakeNotificationPermissionChecker(granted = true),
            contentFactory = NotificationContentFactory(
                RuntimeEnvironment.getApplication() as Context,
            ),
        )
        evaluator = InvoiceReminderEvaluator(
            invoiceRepository = RoomInvoiceRepository(database.profileDao()),
            coordinator = coordinator,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun threeDayAndOneDayRemindersFireOncePerOffset() = runBlocking {
        addProfile(id = "credit-1", name = "CIB Credit", billingStartDay = 21, billingCycleDays = 31)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 18))
        assertEquals(1, notifier.posted.size)
        assertEquals(NotificationType.INVOICE_DUE, notifier.posted.single().type)
        assertEquals("Invoice due in 3 days", notifier.posted.single().title)
        assertEquals("CIB Credit is due on 21 Dec 2026.", notifier.posted.single().body)
        assertEquals(NotificationDestination.INVOICE, notifier.posted.single().destination)

        // Repeated evaluation on the same day is suppressed by the coordinator.
        evaluator.evaluateAll(LocalDate.of(2026, 12, 18))
        assertEquals(1, notifier.posted.size)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 20))
        assertEquals(2, notifier.posted.size)
        assertEquals("Invoice due in 1 day", notifier.posted.last().title)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 20))
        assertEquals(2, notifier.posted.size)
    }

    @Test
    fun reminderUsesTheCycleEndAsTheDueDate() = runBlocking {
        // A ten-day cycle starting on the 1st ends, and is therefore due, on
        // the 10th.
        addProfile(id = "credit-2", name = "HSBC Credit", billingStartDay = 1, billingCycleDays = 10)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 7))

        assertEquals(1, notifier.posted.size)
        assertEquals("Invoice due in 3 days", notifier.posted.single().title)
        assertEquals("HSBC Credit is due on 10 Dec 2026.", notifier.posted.single().body)
    }

    @Test
    fun shortCycleRemindsInsideTheGapBeforeTheNextStart() = runBlocking {
        // Start 1 / length 2: the cycle ends on the 2nd, so the 3-day window
        // falls on 29 Nov, before the next cycle starts.
        addProfile(id = "credit-10", name = "CIB Credit", billingStartDay = 1, billingCycleDays = 2)

        evaluator.evaluateAll(LocalDate.of(2026, 11, 29))

        assertEquals(1, notifier.posted.size)
        assertEquals("Invoice due in 3 days", notifier.posted.single().title)
        assertEquals("CIB Credit is due on 2 Dec 2026.", notifier.posted.single().body)
    }

    @Test
    fun nonReminderDaysPostNothing() = runBlocking {
        addProfile(id = "credit-3", name = "CIB Credit", billingStartDay = 21, billingCycleDays = 31)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 19))
        evaluator.evaluateAll(LocalDate.of(2026, 12, 21))

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun invoiceToggleOffSuppressesThePost() = runBlocking {
        settingsRepository.setInvoiceDueEnabled(false)
        addProfile(id = "credit-4", name = "CIB Credit", billingStartDay = 21, billingCycleDays = 31)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 18))

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun creditProfileWithoutBothCycleInputsDoesNotNotify() = runBlocking {
        addProfile(id = "credit-5", name = "CIB Credit", billingStartDay = 21)
        addProfile(id = "credit-6", name = "HSBC Credit", billingCycleDays = 31)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 18))

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun nonCreditProfilesAreNeverEvaluated() = runBlocking {
        addProfile(
            id = "debit-1",
            name = "CIB Debit",
            type = ProfileType.DEBIT,
            billingStartDay = 21,
            billingCycleDays = 31,
        )
        addProfile(
            id = "wallet-1",
            name = "Wallet",
            type = ProfileType.WALLET,
            billingStartDay = 21,
            billingCycleDays = 31,
        )

        evaluator.evaluateAll(LocalDate.of(2026, 12, 18))

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun dailyEvaluatorCoversEveryEligibleProfile() = runBlocking {
        addProfile(id = "credit-7", name = "CIB Credit", billingStartDay = 21, billingCycleDays = 31)
        addProfile(id = "credit-8", name = "HSBC Credit", billingStartDay = 21, billingCycleDays = 31)

        DailyInvoiceReminderEvaluator(evaluator).evaluate(LocalDate.of(2026, 12, 18))

        assertEquals(2, notifier.posted.size)
        assertTrue(notifier.posted.all { it.type == NotificationType.INVOICE_DUE })
        assertEquals(
            setOf("credit-7", "credit-8"),
            notifier.posted.map { it.entityId }.toSet(),
        )
    }

    @Test
    fun payloadCarriesOnlyParsedProfileFields() = runBlocking {
        addProfile(id = "credit-9", name = "CIB Credit", billingStartDay = 21, billingCycleDays = 31)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 18))

        val content = notifier.posted.single()
        assertFalse(content.body.contains("synthetic body", ignoreCase = true))
        assertTrue(content.body.contains("CIB Credit"))
        assertTrue(content.body.contains("21 Dec 2026"))
    }

    private suspend fun addProfile(
        id: String,
        name: String,
        type: ProfileType = ProfileType.CREDIT,
        billingStartDay: Int? = null,
        billingCycleDays: Int? = null,
    ) {
        database.profileDao().insert(
            ProfileEntity(
                id = id,
                groupId = "profile-group-cash",
                type = type,
                name = name,
                bankId = null,
                last4 = null,
                billingStartDay = billingStartDay,
                billingCycleDays = billingCycleDays,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
    }
}
