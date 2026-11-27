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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionsTextTest {

    @Test
    fun amountUsesMinorUnitsAndDirectionSign() {
        assertEquals(
            "-EGP 87.21",
            TransactionsText.formatAmount(8721, "EGP", Direction.DEBIT),
        )
        assertEquals(
            "+EGP 2.00",
            TransactionsText.formatAmount(200, "EGP", Direction.CREDIT),
        )
        assertEquals(
            "EUR 261.16",
            TransactionsText.formatAmount(26116, "EUR", Direction.UNKNOWN),
        )
        // KWD has three minor digits.
        assertEquals(
            "-KWD 1.234",
            TransactionsText.formatAmount(1234, "KWD", Direction.DEBIT),
        )
    }

    @Test
    fun monthNameAndTimeAreStable() {
        assertEquals("25 Nov 2026, 11:02", TransactionsText.dateTime(item()))
    }

    @Test
    fun instrumentIncludesMaskedLastFourOnlyWhenPresent() {
        assertEquals("Credit card ****4017", TransactionsText.instrument(item()))
        assertEquals(
            "Account",
            TransactionsText.instrument(
                item(
                    transaction = baseTransaction().copy(
                        instrumentType = InstrumentType.ACCOUNT,
                        instrumentLast4 = null,
                    ),
                ),
            ),
        )
    }

    @Test
    fun merchantFallsBackToCategory() {
        assertEquals("Flash Technolog", TransactionsText.merchantOrCategory(item()))
        assertEquals(
            "Transfer",
            TransactionsText.merchantOrCategory(
                item(transaction = baseTransaction().copy(merchant = null, category = Category.TRANSFER)),
            ),
        )
        assertEquals("Cash withdrawal", TransactionsText.categoryLabel(Category.CASH_WITHDRAWAL))
    }

    @Test
    fun merchantAliasWinsOverTheRawSpelling() {
        val withAlias = item(merchantAlias = "Flash", merchantName = "Flash Technolog")
        assertEquals("Flash", TransactionsText.merchantOrCategory(withAlias))
        assertEquals("Flash", TransactionsText.merchantDisplayName(withAlias))

        val joinedOnly = item(
            transaction = baseTransaction().copy(merchant = null),
            merchantName = "Flash Technolog",
        )
        assertEquals("Flash Technolog", TransactionsText.merchantOrCategory(joinedOnly))

        val blank = item(
            transaction = baseTransaction().copy(merchant = null, category = Category.OTHER),
            merchantAlias = "  ",
            merchantName = "  ",
        )
        assertEquals("Other", TransactionsText.merchantOrCategory(blank))
    }

    @Test
    fun labelsCoverEveryStatus() {
        assertEquals("Pending", TransactionsText.syncLabel(OutboxState.PENDING))
        assertEquals("Synced", TransactionsText.syncLabel(OutboxState.SYNCED))
        assertEquals("Blocked", TransactionsText.syncLabel(OutboxState.BLOCKED))
        assertEquals("Not queued", TransactionsText.syncLabel(null))

        assertEquals("Parsed", TransactionsText.parseLabel(ParseStatus.PARSED))
        assertEquals("Partial", TransactionsText.parseLabel(ParseStatus.PARTIAL))
        assertEquals("Failed", TransactionsText.parseLabel(ParseStatus.FAILED))
    }

    @Test
    fun timeNoteOnlyExplainsNonExactPrecision() {
        assertNull(TransactionsText.timeNote(TimePrecision.EXACT))
        assertEquals(
            "time from SMS receipt",
            TransactionsText.timeNote(TimePrecision.RECEIVED_TIME),
        )
        assertEquals(
            "timestamp from SMS receipt",
            TransactionsText.timeNote(TimePrecision.RECEIVED_TIMESTAMP),
        )
    }

    @Test
    fun confidenceIsRoundedAndClamped() {
        assertEquals("76%", TransactionsText.confidenceLabel(0.756))
        assertEquals("0%", TransactionsText.confidenceLabel(-1.0))
        assertEquals("0%", TransactionsText.confidenceLabel(Double.NaN))
        assertEquals("100%", TransactionsText.confidenceLabel(2.0))
    }

    @Test
    fun showingLabelReflectsPagination() {
        assertEquals("No transactions", TransactionsText.showingLabel(0, 0))
        assertEquals("Showing 50 of 412 transaction(s)", TransactionsText.showingLabel(50, 412))
        assertEquals("Showing all 50 transaction(s)", TransactionsText.showingLabel(50, 50))
    }

    @Test
    fun dateRangeLabelCoversOpenAndClosedRanges() {
        assertEquals(
            "All time",
            TransactionsText.dateRangeLabel(null, null),
        )
        assertEquals(
            "25 Nov 2026",
            TransactionsText.dateRangeLabel(
                LocalDate.of(2026, 11, 25),
                LocalDate.of(2026, 11, 25),
            ),
        )
        assertEquals(
            "1 Nov 2026 - 25 Nov 2026",
            TransactionsText.dateRangeLabel(
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 25),
            ),
        )
        assertEquals(
            "From 1 Nov 2026",
            TransactionsText.dateRangeLabel(LocalDate.of(2026, 11, 1), null),
        )
        assertEquals(
            "Until 25 Nov 2026",
            TransactionsText.dateRangeLabel(null, LocalDate.of(2026, 11, 25)),
        )
    }

    @Test
    fun countHeaderAndTimeHelpersAreStable() {
        assertEquals("No transactions", TransactionsText.countLabel(0))
        assertEquals("No matches", TransactionsText.countLabel(0, filtered = true))
        assertEquals("1 transaction", TransactionsText.countLabel(1))
        assertEquals("31 transactions", TransactionsText.countLabel(31))
        assertEquals(
            "0 transactions this month",
            TransactionsText.defaultMonthCountLabel(0),
        )
        assertEquals("1 transaction this month", TransactionsText.defaultMonthCountLabel(1))
        assertEquals("31 transactions this month", TransactionsText.defaultMonthCountLabel(31))

        assertEquals(
            "Today",
            TransactionsText.headerLabel(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 25)),
        )
        assertEquals(
            "Yesterday",
            TransactionsText.headerLabel(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 25)),
        )
        assertEquals(
            "25 November 2026",
            TransactionsText.headerLabel(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 20)),
        )

        assertEquals(
            "11:02",
            TransactionsText.shortTime(LocalTime.of(11, 2), TimePrecision.EXACT),
        )
        assertEquals(
            "~11:02",
            TransactionsText.shortTime(LocalTime.of(11, 2), TimePrecision.RECEIVED_TIMESTAMP),
        )
    }

    @Test
    fun directionAndInstrumentLabelsAreHumanReadable() {
        assertEquals("Expense", TransactionsText.directionLabel(Direction.DEBIT))
        assertEquals("Income", TransactionsText.directionLabel(Direction.CREDIT))
        // UNKNOWN is a parser outcome, never an editor option.
        assertEquals("Expense", TransactionsText.directionLabel(Direction.UNKNOWN))
        assertEquals(Direction.DEBIT, TransactionsText.editorDirection(Direction.UNKNOWN))
        assertEquals(Direction.CREDIT, TransactionsText.editorDirection(Direction.CREDIT))
        assertEquals("Credit card", TransactionsText.instrumentTypeLabel(InstrumentType.CREDIT_CARD))
        assertEquals("Debit card", TransactionsText.instrumentTypeLabel(InstrumentType.DEBIT_CARD))
        assertEquals("Account", TransactionsText.instrumentTypeLabel(InstrumentType.ACCOUNT))
    }

    @Test
    fun joinedNamesAndOriginShapeTheRowDetail() {
        assertEquals(
            "Shopping · CIB 4017 · SMS",
            TransactionsText.feedDetail(item(profileName = "CIB 4017")),
        )
        assertEquals(
            "Groceries · Cash · Manual",
            TransactionsText.feedDetail(
                item(
                    profileName = "Cash",
                    categoryName = "Groceries",
                    origin = TransactionOrigin.MANUAL,
                ),
            ),
        )
        assertEquals("Unassigned", TransactionsText.profileLabel(null))
        assertEquals("Unassigned", TransactionsText.profileLabel("  "))
        assertEquals("Cash", TransactionsText.profileLabel("Cash"))
    }

    @Test
    fun originLabelsAreExplicit() {
        assertEquals("SMS", TransactionsText.originLabel(TransactionOrigin.SMS))
        assertEquals("Manual", TransactionsText.originLabel(TransactionOrigin.MANUAL))
    }

    @Test
    fun reviewBannerCopyIsOneLineAndCountAware() {
        assertEquals("", TransactionsText.reviewBannerLabel(0))
        assertEquals("1 message needs review", TransactionsText.reviewBannerLabel(1))
        assertEquals("3 messages need review", TransactionsText.reviewBannerLabel(3))
    }

    @Test
    fun filterChipLabelsNameTheirSection() {
        assertEquals("Wallet: Unassigned", TransactionsText.walletChipLabel(null))
        assertEquals("Wallet: CIB 4017", TransactionsText.walletChipLabel("CIB 4017"))
        assertEquals("Category: Shopping", TransactionsText.categoryChipLabel("Shopping"))
        assertEquals("Category", TransactionsText.categoryChipLabel(null))
        assertEquals("Merchant: Uber", TransactionsText.merchantChipLabel("Uber"))
        assertEquals("Merchant", TransactionsText.merchantChipLabel(null))
        assertEquals("Sync status: Pending", TransactionsText.syncChipLabel(OutboxState.PENDING))
        assertEquals("Sync status: Blocked", TransactionsText.syncChipLabel(OutboxState.BLOCKED))
        assertEquals(
            "Invoice period: 21 Oct - 20 Nov",
            TransactionsText.invoiceChipLabel("21 Oct - 20 Nov"),
        )
    }

    @Test
    fun amountChipUsesTabularMoneyRanges() {
        assertEquals(
            "Amount: EGP 50.00 - EGP 500.00",
            TransactionsText.amountChipLabel(5_000, 50_000),
        )
        assertEquals("Amount: At least EGP 50.00", TransactionsText.amountChipLabel(5_000, null))
        assertEquals("Amount: Up to EGP 500.00", TransactionsText.amountChipLabel(null, 50_000))
        assertEquals("Amount", TransactionsText.amountChipLabel(null, null))
    }

    @Test
    fun sortLabelsCoverAllFiveOrders() {
        assertEquals("Newest first", TransactionsText.sortLabel(TransactionSort.NEWEST))
        assertEquals("Oldest first", TransactionsText.sortLabel(TransactionSort.OLDEST))
        assertEquals("Highest amount", TransactionsText.sortLabel(TransactionSort.AMOUNT_DESC))
        assertEquals("Lowest amount", TransactionsText.sortLabel(TransactionSort.AMOUNT_ASC))
        assertEquals("Merchant A–Z", TransactionsText.sortLabel(TransactionSort.MERCHANT_ASC))
    }

    @Test
    fun filteredEmptyCopyNamesTheWalletNotABank() {
        assertTrue(TransactionsText.EMPTY_FILTERED_MESSAGE.contains("wallet"))
        assertFalse(TransactionsText.EMPTY_FILTERED_MESSAGE.contains("bank", ignoreCase = true))
    }

    private fun item(
        transaction: Transaction = baseTransaction(),
        syncState: OutboxState? = OutboxState.PENDING,
        profileName: String? = null,
        categoryName: String? = null,
        merchantName: String? = null,
        merchantAlias: String? = null,
        origin: TransactionOrigin = TransactionOrigin.SMS,
    ): TransactionListItem = TransactionListItem(
        transaction = transaction.copy(origin = origin),
        sender = "CIB",
        syncState = syncState,
        syncAttemptCount = 0,
        syncLastError = null,
        syncNextAttemptAt = null,
        profileName = profileName,
        categoryName = categoryName,
        merchantName = merchantName,
        merchantAlias = merchantAlias,
    )

    private fun baseTransaction(): Transaction = Transaction(
        id = UUID.randomUUID(),
        rawSmsId = 1L,
        bankId = "CIB",
        occurredAt = Instant.parse("2026-11-25T09:02:00Z"),
        occurredOn = LocalDate.of(2026, 11, 25),
        occurredTime = LocalTime.of(11, 2),
        timePrecision = TimePrecision.EXACT,
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        amountMinor = 8721,
        currency = "EGP",
        direction = Direction.DEBIT,
        merchant = "Flash Technolog",
        merchantNormalized = "FLASH TECHNOLOG",
        category = Category.SHOPPING,
        channel = Channel.CARD,
        instrumentType = InstrumentType.CREDIT_CARD,
        instrumentLast4 = "4017",
        reference = null,
        parseStatus = ParseStatus.PARSED,
        confidence = 0.75,
        parserMode = ParserMode.RULES,
        parserVersion = "rules-1",
        llmProvider = null,
        llmModel = null,
        promptVersion = null,
        serverId = null,
        createdAt = Instant.parse("2026-11-25T09:05:00Z"),
        updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
    )
}
