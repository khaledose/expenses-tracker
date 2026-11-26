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
        addProfile(id = "credit-1", name = "CIB Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = LocalDate.of(2026, 12, 15))

        evaluator.evaluateAll(LocalDate.of(2026, 12, 12))
        assertEquals(1, notifier.posted.size)
        assertEquals(NotificationType.INVOICE_DUE, notifier.posted.single().type)
        assertEquals("Invoice due in 3 days", notifier.posted.single().title)
        assertEquals("CIB Credit is due on 15 Dec 2026.", notifier.posted.single().body)
        assertEquals(NotificationDestination.INVOICE, notifier.posted.single().destination)

        // Repeated evaluation on the same day is suppressed by the coordinator.
        evaluator.evaluateAll(LocalDate.of(2026, 12, 12))
        assertEquals(1, notifier.posted.size)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 14))
        assertEquals(2, notifier.posted.size)
        assertEquals("Invoice due in 1 day", notifier.posted.last().title)

        evaluator.evaluateAll(LocalDate.of(2026, 12, 14))
        assertEquals(2, notifier.posted.size)
    }

    @Test
    fun dueAfterClosingUsesTheLastClosedCycle() = runBlocking {
        // Closing 20 / due 25: the invoice that closed 20 Nov is due 25 Nov,
        // while 22 Nov sits inside the next statement period.
        addProfile(id = "credit-2", name = "HSBC Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = LocalDate.of(2026, 11, 25))

        evaluator.evaluateAll(LocalDate.of(2026, 11, 22))

        assertEquals(1, notifier.posted.size)
        assertEquals("Invoice due in 3 days", notifier.posted.single().title)
        assertEquals("HSBC Credit is due on 25 Nov 2026.", notifier.posted.single().body)
    }

    @Test
    fun dueImmediatelyAfterClosingRemindsBeforeTheClose() = runBlocking {
        // Closing 20 / due 21: the 3-day window is 18 Nov, inside the current
        // statement period rather than after the close.
        addProfile(id = "credit-10", name = "CIB Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = LocalDate.of(2026, 11, 21))

        evaluator.evaluateAll(LocalDate.of(2026, 11, 18))

        assertEquals(1, notifier.posted.size)
        assertEquals("Invoice due in 3 days", notifier.posted.single().title)
        assertEquals("CIB Credit is due on 21 Nov 2026.", notifier.posted.single().body)
    }

    @Test
    fun nonReminderDaysPostNothing() = runBlocking {
        addProfile(id = "credit-3", name = "CIB Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = LocalDate.of(2026, 12, 15))

        evaluator.evaluateAll(LocalDate.of(2026, 12, 13))
        evaluator.evaluateAll(LocalDate.of(2026, 12, 15))

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun invoiceToggleOffSuppressesThePost() = runBlocking {
        settingsRepository.setInvoiceDueEnabled(false)
        addProfile(id = "credit-4", name = "CIB Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = LocalDate.of(2026, 12, 15))

        evaluator.evaluateAll(LocalDate.of(2026, 12, 12))

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun creditProfileWithoutBothDaysDoesNotNotify() = runBlocking {
        addProfile(id = "credit-5", name = "CIB Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = null)
        addProfile(id = "credit-6", name = "HSBC Credit", closingDate = null, dueDate = LocalDate.of(2026, 12, 15))

        evaluator.evaluateAll(LocalDate.of(2026, 12, 12))

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun nonCreditProfilesAreNeverEvaluated() = runBlocking {
        addProfile(
            id = "debit-1",
            name = "CIB Debit",
            type = ProfileType.DEBIT,
            closingDate = LocalDate.of(2026, 11, 20),
            dueDate = LocalDate.of(2026, 12, 15),
        )
        addProfile(
            id = "wallet-1",
            name = "Wallet",
            type = ProfileType.WALLET,
            closingDate = LocalDate.of(2026, 11, 20),
            dueDate = LocalDate.of(2026, 12, 15),
        )

        evaluator.evaluateAll(LocalDate.of(2026, 12, 12))

        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun dailyEvaluatorCoversEveryEligibleProfile() = runBlocking {
        addProfile(id = "credit-7", name = "CIB Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = LocalDate.of(2026, 12, 15))
        addProfile(id = "credit-8", name = "HSBC Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = LocalDate.of(2026, 12, 15))

        DailyInvoiceReminderEvaluator(evaluator).evaluate(LocalDate.of(2026, 12, 12))

        assertEquals(2, notifier.posted.size)
        assertTrue(notifier.posted.all { it.type == NotificationType.INVOICE_DUE })
        assertEquals(
            setOf("credit-7", "credit-8"),
            notifier.posted.map { it.entityId }.toSet(),
        )
    }

    @Test
    fun payloadCarriesOnlyParsedProfileFields() = runBlocking {
        addProfile(id = "credit-9", name = "CIB Credit", closingDate = LocalDate.of(2026, 11, 20), dueDate = LocalDate.of(2026, 12, 15))

        evaluator.evaluateAll(LocalDate.of(2026, 12, 12))

        val content = notifier.posted.single()
        assertFalse(content.body.contains("synthetic body", ignoreCase = true))
        assertTrue(content.body.contains("CIB Credit"))
        assertTrue(content.body.contains("15 Dec 2026"))
    }

    private suspend fun addProfile(
        id: String,
        name: String,
        type: ProfileType = ProfileType.CREDIT,
        closingDate: LocalDate?,
        dueDate: LocalDate?,
    ) {
        database.profileDao().insert(
            ProfileEntity(
                id = id,
                groupId = "profile-group-cash",
                type = type,
                name = name,
                bankId = null,
                last4 = null,
                closingDate = closingDate,
                dueDate = dueDate,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
    }
}
