package com.expensetracker.notifications

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationEventTest {

    @Test
    fun budgetKeysIncludeKindAndPeriod() {
        val near = NotificationEvent.BudgetNearLimit(
            budgetId = "budget-1",
            periodKey = "2026-11",
            categoryName = "Groceries",
            spentMinor = 80_000,
            limitMinor = 100_000,
            currency = "EGP",
        )
        val exceeded = NotificationEvent.BudgetExceeded(
            budgetId = "budget-1",
            periodKey = "2026-11",
            categoryName = "Groceries",
            spentMinor = 120_000,
            limitMinor = 100_000,
            currency = "EGP",
        )

        assertEquals("budget-near:budget-1:2026-11", near.dedupeKey)
        assertEquals("budget-exceeded:budget-1:2026-11", exceeded.dedupeKey)
        assertEquals(NotificationDestination.BUDGET, near.destination)
        assertEquals("budget-1", near.entityId)

        val nextPeriod = near.copy(periodKey = "2026-12")
        assertFalse(near.dedupeKey == nextPeriod.dedupeKey)
    }

    @Test
    fun invoiceKeyUsesProfileDueDateAndOffset() {
        val threeDay = NotificationEvent.InvoiceDue(
            profileId = "profile-1",
            profileName = "CIB Credit",
            dueDate = LocalDate.of(2026, 12, 15),
            daysUntil = 3,
        )
        val oneDay = threeDay.copy(daysUntil = 1)
        val nextMonth = threeDay.copy(dueDate = LocalDate.of(2027, 1, 15))

        assertEquals("invoice-due:profile-1:2026-12-15:3", threeDay.dedupeKey)
        assertFalse(threeDay.dedupeKey == oneDay.dedupeKey)
        assertFalse(threeDay.dedupeKey == nextMonth.dedupeKey)
        assertEquals(NotificationDestination.INVOICE, threeDay.destination)
        assertEquals("profile-1", threeDay.entityId)
    }

    @Test
    fun reviewFailureAndNewCardHaveDistinctIdentities() {
        val review = NotificationEvent.ReviewAdded("review-1", merchantLabel = "Market")
        val failure = NotificationEvent.ParserFailure("review-1")
        val card = NotificationEvent.NewCardDetected("profile-1", "CIB Credit")

        assertEquals("review-added:review-1", review.dedupeKey)
        assertEquals("parser-failure:review-1", failure.dedupeKey)
        assertEquals("new-card:profile-1", card.dedupeKey)
        assertEquals(NotificationDestination.REVIEW, review.destination)
        assertEquals(NotificationDestination.REVIEW_FAILURE, failure.destination)
        assertEquals(NotificationDestination.NEW_CARD, card.destination)
    }

    @Test
    fun aggregateCountNeverDropsBelowOne() {
        assertEquals(1, NotificationEvent.ReviewAdded("r", pendingCount = 0).aggregateCount)
        assertEquals(3, NotificationEvent.ReviewAdded("r", pendingCount = 3).aggregateCount)
        assertEquals(1, NotificationEvent.ParserFailure("r", pendingCount = -4).aggregateCount)
        assertEquals(1, NotificationEvent.BudgetNearLimit(
            "b", "p", "Groceries", 1, 2, "EGP",
        ).aggregateCount)
    }

    @Test
    fun notificationIdIsStableAndNonNegative() {
        val first = NotificationIdentity.notificationId("budget-near:b:2026-11")
        val second = NotificationIdentity.notificationId("budget-near:b:2026-11")

        assertEquals(first, second)
        assertTrue(first >= 0)
        assertFalse(
            first == NotificationIdentity.notificationId("budget-near:b:2026-12"),
        )
    }

    @Test
    fun eventsExposeNoRawSmsOrSecretFields() {
        val events = listOf(
            NotificationEvent.BudgetNearLimit("b", "p", "Groceries", 1, 2, "EGP"),
            NotificationEvent.BudgetExceeded("b", "p", "Groceries", 3, 2, "EGP"),
            NotificationEvent.InvoiceDue(
                profileId = "p",
                profileName = "CIB Credit",
                dueDate = LocalDate.of(2026, 12, 15),
                daysUntil = 1,
            ),
            NotificationEvent.ReviewAdded("r"),
            NotificationEvent.ParserFailure("r"),
            NotificationEvent.NewCardDetected("p", "CIB Credit"),
        )
        val forbidden = listOf("body", "raw", "sms", "token", "apikey", "secret", "last4")

        events.forEach { event ->
            event.javaClass.declaredFields.forEach { field ->
                val name = field.name.lowercase()
                forbidden.forEach { fragment ->
                    assertFalse(
                        "${event.javaClass.simpleName}.$name must not carry $fragment",
                        name.contains(fragment),
                    )
                }
            }
        }
    }
}
