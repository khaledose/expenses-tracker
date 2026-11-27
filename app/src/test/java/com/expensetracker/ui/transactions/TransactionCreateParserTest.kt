package com.expensetracker.ui.transactions

import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionCreateParserTest {

    private val today = LocalDate.of(2026, 11, 26)

    private fun options(): TransactionEditorOptions = TransactionEditorOptions(
        profiles = listOf(
            profile("cash", ProfileType.CASH, "Cash"),
            profile("wallet", ProfileType.WALLET, "Wallet"),
        ),
        categories = listOf(
            category("cat-groceries", Category.GROCERIES, "Groceries"),
            category("cat-custom", null, "Garden"),
        ),
    )

    @Test
    fun validDraftProducesMinorUnitsAndManualDefaults() {
        val draft = TransactionCreateDraft.initial(
            today = today,
            time = LocalTime.of(9, 5),
            cashProfileId = "cash",
        ).copy(
            amount = "450.75",
            currency = " usd ",
            direction = Direction.CREDIT,
            merchant = "  Corner   Shop ",
            categoryId = "cat-groceries",
            notes = "  Weekly   shop ",
            reference = "  Ref   8842 ",
        )

        val result = TransactionCreateParser.parse(draft, options(), today)

        assertTrue(result is TransactionCreateParseResult.Valid)
        val manual = (result as TransactionCreateParseResult.Valid).manual
        assertEquals(45075, manual.amountMinor)
        assertEquals("USD", manual.currency)
        assertEquals(Direction.CREDIT, manual.direction)
        assertEquals(LocalDate.of(2026, 11, 26), manual.occurredOn)
        assertEquals(LocalTime.of(9, 5), manual.occurredTime)
        assertEquals("Corner Shop", manual.merchant)
        assertEquals(Category.GROCERIES, manual.category)
        assertEquals("cat-groceries", manual.categoryId)
        assertEquals("cash", manual.profileId)
        assertEquals("Weekly shop", manual.notes)
        assertEquals("Ref 8842", manual.reference)
        assertEquals(InstrumentType.ACCOUNT, manual.instrumentType)
    }

    @Test
    fun expenseAndIncomeMapToDebitAndCredit() {
        fun parseWith(direction: Direction): ManualTransaction {
            val draft = TransactionCreateDraft.initial(today = today, cashProfileId = "cash")
                .copy(
                    amount = "10",
                    categoryId = "cat-groceries",
                    direction = direction,
                )
            return (TransactionCreateParser.parse(draft, options(), today) as
                TransactionCreateParseResult.Valid).manual
        }

        assertEquals(Direction.DEBIT, parseWith(Direction.DEBIT).direction)
        assertEquals(Direction.CREDIT, parseWith(Direction.CREDIT).direction)
    }

    @Test
    fun initialDraftDefaultsToCashAndTheCurrentTime() {
        val draft = TransactionCreateDraft.initial(
            today = today,
            time = LocalTime.of(16, 30),
            cashProfileId = "cash",
        )

        assertEquals("2026-11-26", draft.date)
        assertEquals("16:30", draft.time)
        assertEquals("cash", draft.profileId)
        assertEquals("EGP", draft.currency)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals("", draft.reference)
    }

    @Test
    fun customProfileDerivesTheInstrumentType() {
        val draft = TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
            amount = "10",
            categoryId = "cat-groceries",
            profileId = "wallet",
        )

        val manual = (TransactionCreateParser.parse(draft, options(), today) as
            TransactionCreateParseResult.Valid).manual

        assertEquals("wallet", manual.profileId)
        assertEquals(InstrumentType.ACCOUNT, manual.instrumentType)
    }

    @Test
    fun userCategoryWithoutASystemKeyFallsBackToOther() {
        val draft = TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
            amount = "10",
            categoryId = "cat-custom",
        )

        val manual = (TransactionCreateParser.parse(draft, options(), today) as
            TransactionCreateParseResult.Valid).manual

        assertEquals(Category.OTHER, manual.category)
        assertEquals("cat-custom", manual.categoryId)
    }

    @Test
    fun unassignedProfileIsAValidChoice() {
        val draft = TransactionCreateDraft.initial(today = today).copy(
            amount = "10",
            categoryId = "cat-groceries",
            profileId = null,
        )

        val manual = (TransactionCreateParser.parse(draft, options(), today) as
            TransactionCreateParseResult.Valid).manual

        assertNull(manual.profileId)
    }

    @Test
    fun zeroOrNegativeAmountsAreRejected() {
        val zero = TransactionCreateParser.parse(
            TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
                amount = "0",
                categoryId = "cat-groceries",
            ),
            options(),
            today,
        )

        assertTrue((zero as TransactionCreateParseResult.Invalid).errors.amount != null)

        val negative = TransactionCreateParser.parse(
            TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
                amount = "-5",
                categoryId = "cat-groceries",
            ),
            options(),
            today,
        )

        assertTrue((negative as TransactionCreateParseResult.Invalid).errors.amount != null)
    }

    @Test
    fun unknownCurrencyAndTooManyDecimalsAreRejected() {
        val result = TransactionCreateParser.parse(
            TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
                amount = "1.234",
                currency = "POUNDS",
                categoryId = "cat-groceries",
            ),
            options(),
            today,
        )

        val errors = (result as TransactionCreateParseResult.Invalid).errors
        assertTrue(errors.currency != null)
        assertTrue(errors.amount != null)
    }

    @Test
    fun categoryIsRequired() {
        val result = TransactionCreateParser.parse(
            TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
                amount = "10",
            ),
            options(),
            today,
        )

        assertTrue((result as TransactionCreateParseResult.Invalid).errors.category != null)
    }

    @Test
    fun futureAndAncientDatesAreRejected() {
        val future = TransactionCreateParser.parse(
            TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
                amount = "10",
                categoryId = "cat-groceries",
                date = today.plusDays(2).toString(),
            ),
            options(),
            today,
        )
        assertTrue((future as TransactionCreateParseResult.Invalid).errors.date != null)

        val ancient = TransactionCreateParser.parse(
            TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
                amount = "10",
                categoryId = "cat-groceries",
                date = "1999-12-31",
            ),
            options(),
            today,
        )
        assertTrue((ancient as TransactionCreateParseResult.Invalid).errors.date != null)
    }

    @Test
    fun notesAndMerchantRespectTheirLengthLimits() {
        val result = TransactionCreateParser.parse(
            TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
                amount = "10",
                categoryId = "cat-groceries",
                notes = "x".repeat(ManualTransaction.NOTES_MAX_LENGTH + 1),
                merchant = "m".repeat(ManualTransaction.MERCHANT_MAX_LENGTH + 1),
                reference = "r".repeat(ManualTransaction.REFERENCE_MAX_LENGTH + 1),
            ),
            options(),
            today,
        )

        val errors = (result as TransactionCreateParseResult.Invalid).errors
        assertTrue(errors.notes != null)
        assertTrue(errors.merchant != null)
        assertTrue(errors.reference != null)
    }

    @Test
    fun blankReferenceBecomesNull() {
        val draft = TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
            amount = "10",
            categoryId = "cat-groceries",
            reference = "   ",
        )

        val manual = (TransactionCreateParser.parse(draft, options(), today) as
            TransactionCreateParseResult.Valid).manual

        assertNull(manual.reference)
    }

    @Test
    fun blankMerchantAndNotesBecomeNull() {
        val draft = TransactionCreateDraft.initial(today = today, cashProfileId = "cash").copy(
            amount = "10",
            categoryId = "cat-groceries",
            merchant = "   ",
            notes = " ",
        )

        val manual = (TransactionCreateParser.parse(draft, options(), today) as
            TransactionCreateParseResult.Valid).manual

        assertNull(manual.merchant)
        assertNull(manual.notes)
    }

    private fun profile(id: String, type: ProfileType, name: String): Profile = Profile(
        id = id,
        groupId = "profile-group-cash",
        type = type,
        name = name,
        bankId = null,
        last4 = null,
        billingStartDay = null,
        billingCycleDays = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = FIXED_INSTANT,
        updatedAt = FIXED_INSTANT,
    )

    private fun category(id: String, systemKey: Category?, name: String): CategoryRecord =
        CategoryRecord(
            id = id,
            systemKey = systemKey?.name,
            name = name,
            icon = "basket",
            color = "#4CAF50",
            createdAt = FIXED_INSTANT,
            updatedAt = FIXED_INSTANT,
        )

    private companion object {
        val FIXED_INSTANT: java.time.Instant = java.time.Instant.parse("2026-11-25T09:05:00Z")
    }
}
