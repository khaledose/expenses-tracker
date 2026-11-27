package com.expensetracker.ui.transactions

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionEdit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionEditParserTest {

    @Test
    fun validDraftProducesMinorUnitsAndNormalizedText() {
        val result = TransactionEditParser.parse(
            draft(
                amount = "1234.50",
                currency = " egp ",
                merchant = "  New   Merchant ",
                last4 = " 0042 ",
                reference = "  ref-1 ",
            ),
        )

        assertTrue(result is TransactionEditParseResult.Valid)
        val edit = (result as TransactionEditParseResult.Valid).edit
        assertEquals(123450, edit.amountMinor)
        assertEquals("EGP", edit.currency)
        assertEquals(Direction.CREDIT, edit.direction)
        assertEquals(LocalDate.of(2026, 11, 26), edit.occurredOn)
        assertEquals(LocalTime.of(9, 5), edit.occurredTime)
        assertEquals("New   Merchant", edit.merchant)
        assertEquals("0042", edit.instrumentLast4)
        assertEquals("ref-1", edit.reference)
    }

    @Test
    fun blankOptionalTextBecomesNull() {
        val result = TransactionEditParser.parse(
            draft(merchant = "  ", last4 = "", reference = " "),
        )

        val edit = (result as TransactionEditParseResult.Valid).edit
        assertNull(edit.merchant)
        assertNull(edit.instrumentLast4)
        assertNull(edit.reference)
    }

    @Test
    fun invalidAmountAndCurrencyAreReportedTogether() {
        val result = TransactionEditParser.parse(
            draft(amount = "0", currency = "POUNDS"),
        )

        val errors = (result as TransactionEditParseResult.Invalid).errors
        assertTrue(errors.amount != null)
        assertTrue(errors.currency != null)
    }

    @Test
    fun tooManyMinorDigitsIsRejected() {
        val result = TransactionEditParser.parse(draft(amount = "1.234"))

        val errors = (result as TransactionEditParseResult.Invalid).errors
        assertTrue(errors.amount != null)
    }

    @Test
    fun invalidDateAndTimeUseIsoHints() {
        val result = TransactionEditParser.parse(
            draft(date = "25/11/2026", time = "11-02"),
        )

        val errors = (result as TransactionEditParseResult.Invalid).errors
        assertTrue(errors.date!!.contains("yyyy-mm-dd"))
        assertTrue(errors.time!!.contains("HH:mm"))
    }

    @Test
    fun cardLastFourMustBeExactlyFourDigits() {
        val result = TransactionEditParser.parse(draft(last4 = "12a4"))

        val errors = (result as TransactionEditParseResult.Invalid).errors
        assertTrue(errors.instrumentLast4 != null)
    }

    @Test
    fun anUnknownDirectionSavesAsExpense() {
        val result = TransactionEditParser.parse(draft(direction = Direction.UNKNOWN))

        val edit = (result as TransactionEditParseResult.Valid).edit
        assertEquals(Direction.DEBIT, edit.direction)
    }

    @Test
    fun aCreditRowKeepsCreditUnlessTheUserChangesIt() {
        val result = TransactionEditParser.parse(draft(direction = Direction.CREDIT))

        val edit = (result as TransactionEditParseResult.Valid).edit
        assertEquals(Direction.CREDIT, edit.direction)
    }

    @Test
    fun instrumentProvenanceSurvivesAnEditThatNeverShowsIt() {
        val transaction = transaction()

        // The editor no longer has instrument controls; the draft still carries
        // the parsed instrument so a save cannot erase provenance.
        val draft = TransactionEditDraft.from(transaction)
        assertEquals(InstrumentType.CREDIT_CARD, draft.instrumentType)
        assertEquals("4017", draft.instrumentLast4)

        val edit = (TransactionEditParser.parse(draft) as
            TransactionEditParseResult.Valid).edit
        assertEquals(InstrumentType.CREDIT_CARD, edit.instrumentType)
        assertEquals("4017", edit.instrumentLast4)
        val updated = edit.applyTo(transaction)
        assertEquals(InstrumentType.CREDIT_CARD, updated.instrumentType)
        assertEquals("4017", updated.instrumentLast4)
    }

    @Test
    fun theTransactionEditorDoesNotBlockOnAStoredLast4ItCannotShow() {
        // The review form still validates; the transaction editor passes the
        // stored value through because that field is no longer displayed.
        val relaxed = TransactionEditParser.parse(
            draft(last4 = "4017x"),
            validateInstrumentLast4 = false,
        ) as TransactionEditParseResult.Valid
        assertEquals("4017x", relaxed.edit.instrumentLast4)

        val strict = TransactionEditParser.parse(draft(last4 = "4017x"))
        assertTrue((strict as TransactionEditParseResult.Invalid).errors.instrumentLast4 != null)
    }

    @Test
    fun draftRoundTripsTheStoredTransaction() {
        val transaction = transaction()

        val result = TransactionEditParser.parse(TransactionEditDraft.from(transaction))

        val edit = (result as TransactionEditParseResult.Valid).edit
        assertEquals(transaction.amountMinor, edit.amountMinor)
        assertEquals(transaction.currency, edit.currency)
        assertEquals(transaction.direction, edit.direction)
        assertEquals(transaction.occurredOn, edit.occurredOn)
        assertEquals(transaction.occurredTime, edit.occurredTime)
        assertEquals(transaction.merchant, edit.merchant)
        assertEquals(transaction.category, edit.category)
        assertEquals(transaction.instrumentType, edit.instrumentType)
        assertEquals(transaction.instrumentLast4, edit.instrumentLast4)
    }

    @Test
    fun applyingAnEditRecomputesInstantAndMarksTheRowCorrected() {
        val now = Instant.parse("2026-11-25T12:00:00Z")
        val edit = (TransactionEditParser.parse(
            draft(date = "2026-11-26", time = "10:30", amount = "50.00"),
        ) as TransactionEditParseResult.Valid).edit

        val updated = edit.applyTo(transaction(), now)

        // Cairo is UTC+2 in November.
        assertEquals(Instant.parse("2026-11-26T08:30:00Z"), updated.occurredAt)
        assertEquals(TimePrecision.EXACT, updated.timePrecision)
        assertEquals(ParseStatus.PARSED, updated.parseStatus)
        assertEquals(1.0, updated.confidence, 0.0)
        assertEquals(now, updated.updatedAt)
        assertEquals(BANK_ID, updated.bankId)
        assertEquals(SMS_ID, updated.rawSmsId)
    }

    @Test
    fun anEditWithoutAProfileSelectionPreservesTheExistingProfile() {
        val edit = TransactionEdit(
            amountMinor = 8721,
            currency = "EGP",
            direction = Direction.DEBIT,
            occurredOn = LocalDate.of(2026, 11, 25),
            occurredTime = LocalTime.of(11, 2),
            merchant = "Flash Technolog",
            category = Category.SHOPPING,
            instrumentType = InstrumentType.CREDIT_CARD,
            instrumentLast4 = "4017",
            reference = null,
        )

        val updated = edit.applyTo(transaction().copy(profileId = "cash", categoryId = "cat-food"))

        assertEquals("cash", updated.profileId)
        assertEquals("cat-food", updated.categoryId)
        assertNull(updated.notes)
    }

    @Test
    fun theEditorCanExplicitlyMoveARowToUnassigned() {
        val edit = (TransactionEditParser.parse(
            draft(),
        ) as TransactionEditParseResult.Valid).edit.copy(
            profileId = null,
            profileChanged = true,
        )

        val updated = edit.applyTo(transaction().copy(profileId = "cash"))

        assertNull(updated.profileId)
    }

    @Test
    fun formattingMinorUnitsUsesTheCurrencyExponent() {
        assertEquals("87.21", TransactionEditParser.formatAmountMinor(8721, "EGP"))
        assertEquals("1.234", TransactionEditParser.formatAmountMinor(1234, "KWD"))
        assertEquals("5", TransactionEditParser.formatAmountMinor(5, "JPY"))
    }

    private fun draft(
        amount: String = "87.21",
        currency: String = "EGP",
        direction: Direction = Direction.CREDIT,
        date: String = "2026-11-26",
        time: String = "9:05",
        merchant: String = "Merchant",
        last4: String = "4017",
        reference: String = "",
    ): TransactionEditDraft = TransactionEditDraft(
        amount = amount,
        currency = currency,
        direction = direction,
        date = date,
        time = time,
        merchant = merchant,
        category = Category.SHOPPING,
        instrumentType = InstrumentType.CREDIT_CARD,
        instrumentLast4 = last4,
        reference = reference,
    )

    private fun transaction(): Transaction = Transaction(
        id = UUID.randomUUID(),
        rawSmsId = SMS_ID,
        bankId = BANK_ID,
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
        parseStatus = ParseStatus.PARTIAL,
        confidence = 0.5,
        parserMode = ParserMode.RULES,
        parserVersion = "rules-1",
        llmProvider = null,
        llmModel = null,
        promptVersion = null,
        serverId = null,
        createdAt = Instant.parse("2026-11-25T09:05:00Z"),
        updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
    )

    private companion object {
        const val BANK_ID = "CIB"
        const val SMS_ID = 42L
    }
}
