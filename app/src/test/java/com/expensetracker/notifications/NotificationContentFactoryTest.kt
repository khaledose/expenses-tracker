package com.expensetracker.notifications

import android.content.Context
import java.time.LocalDate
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
class NotificationContentFactoryTest {

    private lateinit var factory: NotificationContentFactory

    @Before
    fun setUp() {
        factory = NotificationContentFactory(RuntimeEnvironment.getApplication() as Context)
    }

    @Test
    fun budgetNearLimitCopyIncludesCategoryAndPercent() {
        val content = factory.create(
            NotificationEvent.BudgetNearLimit(
                budgetId = "budget-1",
                periodKey = "2026-11",
                categoryName = "Groceries",
                spentMinor = 8_200,
                limitMinor = 10_000,
                currency = "EGP",
            ),
        )

        assertEquals(NotificationType.BUDGET_NEAR_LIMIT, content.type)
        assertEquals(NotificationDestination.BUDGET, content.destination)
        assertEquals("budget-1", content.entityId)
        assertTrue(content.title.contains("Groceries"))
        assertTrue(content.body.contains("EGP 82.00"))
        assertTrue(content.body.contains("EGP 100.00"))
        assertTrue(content.body.contains("82%"))
        assertEquals(NotificationIdentity.notificationId("budget-near:budget-1:2026-11"), content.notificationId)
    }

    @Test
    fun budgetExceededCopyUsesParsedAmounts() {
        val content = factory.create(
            NotificationEvent.BudgetExceeded(
                budgetId = "budget-1",
                periodKey = "2026-11",
                categoryName = "Dining",
                spentMinor = 120_000,
                limitMinor = 100_000,
                currency = "EGP",
            ),
        )

        assertEquals(NotificationType.BUDGET_EXCEEDED, content.type)
        assertTrue(content.title.contains("Dining"))
        assertTrue(content.body.contains("EGP 1,200.00"))
        assertTrue(content.body.contains("EGP 1,000.00"))
    }

    @Test
    fun invoiceCopyHandlesOffsetAndOptionalAmount() {
        val withAmount = factory.create(
            NotificationEvent.InvoiceDue(
                profileId = "profile-1",
                profileName = "CIB Credit",
                dueDate = LocalDate.of(2026, 12, 15),
                daysUntil = 3,
                outstandingMinor = 250_000,
                currency = "EGP",
            ),
        )
        assertEquals(NotificationType.INVOICE_DUE, withAmount.type)
        assertEquals(NotificationDestination.INVOICE, withAmount.destination)
        assertTrue(withAmount.title.contains("3 days"))
        assertTrue(withAmount.body.contains("CIB Credit"))
        assertTrue(withAmount.body.contains("15 Dec 2026"))
        assertTrue(withAmount.body.contains("EGP 2,500.00"))

        val withoutAmount = factory.create(
            NotificationEvent.InvoiceDue(
                profileId = "profile-1",
                profileName = "CIB Credit",
                dueDate = LocalDate.of(2026, 12, 15),
                daysUntil = 1,
            ),
        )
        assertTrue(withoutAmount.title.contains("1 day"))
        assertFalse(withoutAmount.body.contains("Amount due"))
    }

    @Test
    fun reviewCopyAggregatesCounts() {
        val single = factory.create(
            NotificationEvent.ReviewAdded("review-1", merchantLabel = "Market"),
        )
        assertTrue(single.body.contains("Market"))
        assertEquals(NotificationDestination.REVIEW, single.destination)

        val batch = factory.create(
            NotificationEvent.ReviewAdded("batch-1", pendingCount = 3),
        )
        assertTrue(batch.title.contains("3"))
        assertTrue(batch.body.contains("3"))
    }

    @Test
    fun parserFailureAndNewCardCopyStayGeneric() {
        val failure = factory.create(
            NotificationEvent.ParserFailure("review-2", pendingCount = 2),
        )
        assertEquals(NotificationDestination.REVIEW_FAILURE, failure.destination)
        assertEquals("review-2", failure.entityId)
        assertTrue(failure.title.contains("2"))
        assertFalse(failure.title.contains("EGP"))

        val card = factory.create(
            NotificationEvent.NewCardDetected("profile-2", "HSBC Credit"),
        )
        assertEquals(NotificationDestination.NEW_CARD, card.destination)
        assertEquals("profile-2", card.entityId)
        assertTrue(card.body.contains("HSBC Credit"))
    }

    @Test
    fun notificationCopyNeverContainsRawSmsText() {
        // A characteristic slice of a bank SMS body. Nothing in the event or the
        // formatted copy may echo it; only parsed fields are interpolated.
        val rawBodySlice = "Purchase of EGP 1234.56 at SENSITIVE MERCHANT on 15-12"

        val contents = listOf(
            NotificationEvent.BudgetNearLimit("b", "p", "Groceries", 1, 2, "EGP"),
            NotificationEvent.BudgetExceeded("b", "p", "Groceries", 3, 2, "EGP"),
            NotificationEvent.InvoiceDue(
                "p", "CIB Credit", LocalDate.of(2026, 12, 15), 3,
            ),
            NotificationEvent.ReviewAdded("r", merchantLabel = "Market"),
            NotificationEvent.ParserFailure("r"),
            NotificationEvent.NewCardDetected("p", "CIB Credit"),
        ).map(factory::create)

        contents.forEach { content ->
            assertFalse(content.title.contains(rawBodySlice))
            assertFalse(content.body.contains(rawBodySlice))
            assertFalse(content.title.contains("SENSITIVE MERCHANT"))
            assertFalse(content.body.contains("SENSITIVE MERCHANT"))
        }
    }
}
