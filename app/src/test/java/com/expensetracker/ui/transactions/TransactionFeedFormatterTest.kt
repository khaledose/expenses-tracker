package com.expensetracker.ui.transactions

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.domain.model.TransactionSort
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionFeedFormatterTest {

    private val today = LocalDate.of(2026, 11, 25)

    @Test
    fun groupsByDateWhilePreservingNewestFirstOrder() {
        val first = item(date = today)
        val second = item(date = today)
        val third = item(date = today.minusDays(1))

        val feed = TransactionFeedFormatter.build(listOf(first, second, third), today = today)

        assertEquals(5, feed.size)
        assertTrue(feed[0] is TransactionFeedEntry.DateHeader)
        assertEquals("Today", (feed[0] as TransactionFeedEntry.DateHeader).label)
        assertEquals("row-${first.transaction.id}", feed[1].key)
        assertEquals("row-${second.transaction.id}", feed[2].key)
        assertEquals("Yesterday", (feed[3] as TransactionFeedEntry.DateHeader).label)
        assertEquals("row-${third.transaction.id}", feed[4].key)
    }

    @Test
    fun headerKeysAreStablePerDate() {
        val feed = TransactionFeedFormatter.build(
            listOf(item(date = today), item(date = today.minusDays(2))),
            today = today,
        )

        assertEquals("header-2026-11-25", feed[0].key)
        assertEquals("header-2026-11-23", feed[2].key)
        assertEquals("2026-11-23", (feed[2] as TransactionFeedEntry.DateHeader).date.toString())
    }

    @Test
    fun dateHeadersUseTodayYesterdayThenAbsoluteDate() {
        val feed = TransactionFeedFormatter.build(
            listOf(
                item(date = today),
                item(date = today.minusDays(1)),
                item(date = today.minusDays(5)),
            ),
            today = today,
        )

        val labels = feed.filterIsInstance<TransactionFeedEntry.DateHeader>().map { it.label }
        assertEquals(listOf("Today", "Yesterday", "20 November 2026"), labels)
    }

    @Test
    fun statusPriorityIsBlockedThenReviewThenPendingThenNone() {
        val blocked = item(
            syncState = OutboxState.BLOCKED,
            parseStatus = ParseStatus.FAILED,
            confidence = 0.1,
        )
        val reviewOverPending = item(
            syncState = OutboxState.PENDING,
            parseStatus = ParseStatus.PARTIAL,
            confidence = 0.9,
        )
        val lowConfidence = item(
            syncState = OutboxState.SYNCED,
            parseStatus = ParseStatus.PARSED,
            confidence = 0.59,
        )
        val pending = item(
            syncState = OutboxState.PENDING,
            parseStatus = ParseStatus.PARSED,
            confidence = 0.75,
        )
        val synced = item(
            syncState = OutboxState.SYNCED,
            parseStatus = ParseStatus.PARSED,
            confidence = 0.75,
        )

        assertEquals(TransactionRowStatus.BLOCKED, TransactionFeedFormatter.statusOf(blocked))
        assertEquals(TransactionRowStatus.REVIEW, TransactionFeedFormatter.statusOf(reviewOverPending))
        assertEquals(TransactionRowStatus.REVIEW, TransactionFeedFormatter.statusOf(lowConfidence))
        assertEquals(TransactionRowStatus.PENDING, TransactionFeedFormatter.statusOf(pending))
        assertEquals(TransactionRowStatus.NONE, TransactionFeedFormatter.statusOf(synced))
    }

    @Test
    fun creditAndDebitClassificationFollowsDirection() {
        assertTrue(TransactionFeedFormatter.display(item(direction = Direction.CREDIT)).isCredit)
        assertFalse(TransactionFeedFormatter.display(item(direction = Direction.DEBIT)).isCredit)
        assertFalse(TransactionFeedFormatter.display(item(direction = Direction.UNKNOWN)).isCredit)
    }

    @Test
    fun inferredTimeGetsTildeAndExactTimeDoesNot() {
        val inferred = TransactionFeedFormatter.display(
            item(timePrecision = TimePrecision.RECEIVED_TIME),
        )
        val exact = TransactionFeedFormatter.display(item(timePrecision = TimePrecision.EXACT))

        assertEquals("~11:02", inferred.time)
        assertTrue(inferred.timePrecisionInferred)
        assertEquals("11:02", exact.time)
        assertFalse(exact.timePrecisionInferred)
    }

    @Test
    fun amountIsFormattedFromMinorUnits() {
        assertEquals(
            "-EGP 87.21",
            TransactionFeedFormatter.display(
                item(direction = Direction.DEBIT, amountMinor = 8721),
            ).amount,
        )
        assertEquals(
            "+EGP 2.00",
            TransactionFeedFormatter.display(
                item(direction = Direction.CREDIT, amountMinor = 200),
            ).amount,
        )
    }

    @Test
    fun merchantAndDetailArePreformatted() {
        val display = TransactionFeedFormatter.display(item())

        assertEquals("Flash Technolog", display.merchant)
        assertEquals("Shopping · Unassigned · SMS", display.detail)
    }

    @Test
    fun detailUsesJoinedProfileAndCategoryNames() {
        val display = TransactionFeedFormatter.display(
            item(profileName = "CIB 4017", categoryName = "Groceries"),
        )

        assertEquals("Groceries · CIB 4017 · SMS", display.detail)
    }

    @Test
    fun manualRowsRenderOriginWithoutABankOrProfile() {
        val display = TransactionFeedFormatter.display(
            item(
                origin = TransactionOrigin.MANUAL,
                bankId = null,
                profileName = "Cash",
                categoryName = "Dining",
                merchant = null,
                category = Category.DINING,
            ),
        )

        assertEquals("Dining", display.merchant)
        assertEquals("Dining · Cash · Manual", display.detail)
        assertTrue(display.detail.contains(TransactionsText.ORIGIN_MANUAL))
    }

    @Test
    fun merchantFallsBackToCategoryWhenMissing() {
        val display = TransactionFeedFormatter.display(
            item(merchant = null, category = Category.TRANSFER),
        )

        assertEquals("Transfer", display.merchant)
        assertEquals("Transfer · Unassigned · SMS", display.detail)
    }

    @Test
    fun emptyInputProducesAnEmptyFeed() {
        assertTrue(TransactionFeedFormatter.build(emptyList(), today = today).isEmpty())
    }

    @Test
    fun onlyDateSortsProduceDateHeaders() {
        val items = listOf(
            item(date = today),
            item(date = today.minusDays(1)),
        )

        listOf(TransactionSort.NEWEST, TransactionSort.OLDEST).forEach { sort ->
            val feed = TransactionFeedFormatter.build(items, sort = sort, today = today)
            assertTrue(
                "$sort keeps date headers",
                feed.any { it is TransactionFeedEntry.DateHeader },
            )
        }

        listOf(
            TransactionSort.AMOUNT_DESC,
            TransactionSort.AMOUNT_ASC,
            TransactionSort.MERCHANT_ASC,
        ).forEach { sort ->
            val feed = TransactionFeedFormatter.build(items, sort = sort, today = today)
            assertEquals("$sort renders a flat list", 2, feed.size)
            assertTrue(
                "$sort never repeats a date header",
                feed.none { it is TransactionFeedEntry.DateHeader },
            )
            assertTrue(feed.all { it is TransactionFeedEntry.Row })
        }
    }

    @Test
    fun oldestStillGroupsContiguousDates() {
        val first = item(date = today.minusDays(2))
        val second = item(date = today.minusDays(1))
        val third = item(date = today.minusDays(1))

        val feed = TransactionFeedFormatter.build(
            listOf(first, second, third),
            sort = TransactionSort.OLDEST,
            today = today,
        )

        assertEquals(5, feed.size)
        assertTrue(feed[0] is TransactionFeedEntry.DateHeader)
        assertEquals("row-${first.transaction.id}", feed[1].key)
        assertTrue(feed[2] is TransactionFeedEntry.DateHeader)
        assertEquals("row-${second.transaction.id}", feed[3].key)
        assertEquals("row-${third.transaction.id}", feed[4].key)
    }

    private fun item(
        date: LocalDate = today,
        direction: Direction = Direction.DEBIT,
        amountMinor: Long = 8721,
        merchant: String? = "Flash Technolog",
        category: Category = Category.SHOPPING,
        syncState: OutboxState? = OutboxState.PENDING,
        parseStatus: ParseStatus = ParseStatus.PARSED,
        confidence: Double = 0.75,
        timePrecision: TimePrecision = TimePrecision.EXACT,
        origin: TransactionOrigin = TransactionOrigin.SMS,
        bankId: String? = "CIB",
        profileName: String? = null,
        categoryName: String? = null,
    ): TransactionListItem = TransactionListItem(
        transaction = Transaction(
            id = UUID.randomUUID(),
            rawSmsId = if (origin == TransactionOrigin.SMS) 1L else null,
            bankId = bankId,
            occurredAt = date.atTime(9, 2).toInstant(java.time.ZoneOffset.UTC),
            occurredOn = date,
            occurredTime = LocalTime.of(11, 2),
            timePrecision = timePrecision,
            receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
            amountMinor = amountMinor,
            currency = "EGP",
            direction = direction,
            merchant = merchant,
            merchantNormalized = merchant?.uppercase(),
            category = category,
            channel = Channel.CARD,
            instrumentType = InstrumentType.CREDIT_CARD,
            instrumentLast4 = "4017",
            reference = null,
            parseStatus = parseStatus,
            confidence = confidence,
            parserMode = ParserMode.RULES,
            parserVersion = "rules-1",
            llmProvider = null,
            llmModel = null,
            promptVersion = null,
            serverId = null,
            origin = origin,
            createdAt = Instant.parse("2026-11-25T09:05:00Z"),
            updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
        ),
        sender = bankId,
        syncState = syncState,
        syncAttemptCount = 0,
        syncLastError = null,
        syncNextAttemptAt = null,
        profileName = profileName,
        categoryName = categoryName,
    )
}
