package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FixtureParsingTest {

    private val now: Instant = Instant.parse("2026-11-25T10:00:00Z")

    @Test
    fun cibCreditCardFixtureProducesExactCanonicalRecord() {
        val result = parse(Fixtures.CIB_CREDIT_CARD)
        val draft = requireNotNull(result.draft)

        assertEquals("CIB", draft.bankId)
        assertEquals(Channel.CARD, draft.channel)
        assertEquals(InstrumentType.CREDIT_CARD, draft.instrumentType)
        assertEquals("4017", draft.instrumentLast4)
        assertEquals(8721L, draft.amountMinor)
        assertEquals("EGP", draft.currency)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(LocalDate.of(2026, 11, 25), draft.occurredOn)
        assertEquals(LocalTime.of(11, 2), draft.occurredTime)
        assertEquals(TimePrecision.EXACT, draft.timePrecision)
        assertEquals(
            ZonedDateTime.of(
                LocalDate.of(2026, 11, 25),
                LocalTime.of(11, 2),
                Fixtures.bank("CIB").zoneId(),
            ).toInstant(),
            draft.occurredAt,
        )
        assertEquals(Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD), draft.receivedAt)
        assertEquals("Flash Technolog", draft.merchant)
        assertEquals("FLASH TECHNOLOG", draft.merchantNormalized)
        assertEquals(Category.SHOPPING, draft.category)
        assertEquals(ParseStatus.PARSED, draft.parseStatus)
        assertEquals(ParserMode.RULES, draft.parserMode)
        assertEquals("rules-1.0", draft.parserVersion)
        assertNull(draft.llmProvider)
        assertNull(draft.llmModel)
        assertNull(draft.promptVersion)
        assertTrue("Flash category is intentionally low confidence", draft.confidence < 0.9)
        assertNull(result.failure)
        assertFalse(result.metadata.llmUsed)
        assertFalse(result.metadata.llmAttempted)
        assertEquals("cib_credit_card_charge_en", result.metadata.templateId)
        // Available limit must never become the transaction amount.
        assertTrue(draft.amountMinor != 16049861L)
    }

    @Test
    fun cibInstaPayFixtureProducesExactCanonicalRecord() {
        val result = parse(Fixtures.CIB_INSTAPAY)
        val draft = requireNotNull(result.draft)

        assertEquals("CIB", draft.bankId)
        assertEquals(Channel.INSTAPAY, draft.channel)
        assertEquals(InstrumentType.ACCOUNT, draft.instrumentType)
        assertEquals("3248", draft.instrumentLast4)
        assertEquals(20000L, draft.amountMinor)
        assertEquals("EGP", draft.currency)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(LocalDate.of(2026, 11, 19), draft.occurredOn)
        assertEquals(LocalTime.of(15, 26), draft.occurredTime)
        assertEquals(TimePrecision.EXACT, draft.timePrecision)
        assertNull(draft.merchant)
        assertNull(draft.merchantNormalized)
        assertEquals(Category.TRANSFER, draft.category)
        assertEquals("5c762bc4", draft.reference)
        assertEquals(ParseStatus.PARSED, draft.parseStatus)
        assertTrue(draft.confidence >= 0.9)
        assertNull(result.failure)
    }

    @Test
    fun cibDebitCardKeepsEurTransactionAndIgnoresUsdBalance() {
        val result = parse(Fixtures.CIB_DEBIT_CARD)
        val draft = requireNotNull(result.draft)

        assertEquals("CIB", draft.bankId)
        assertEquals(Channel.CARD, draft.channel)
        assertEquals(InstrumentType.DEBIT_CARD, draft.instrumentType)
        assertEquals("4816", draft.instrumentLast4)
        assertEquals(26116L, draft.amountMinor)
        assertEquals("EUR", draft.currency)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(LocalDate.of(2026, 11, 21), draft.occurredOn)
        assertEquals(LocalTime.of(13, 45), draft.occurredTime)
        assertEquals(TimePrecision.EXACT, draft.timePrecision)
        assertEquals("PAYPAL SAMMELKARTE", draft.merchant)
        assertEquals("PAYPAL SAMMELKARTE", draft.merchantNormalized)
        assertEquals(Category.OTHER, draft.category)
        assertEquals(ParseStatus.PARSED, draft.parseStatus)
        assertTrue(draft.confidence < 0.9)
        assertTrue(draft.amountMinor != 491219L)
        assertEquals("USD balance must not replace the transaction currency", "EUR", draft.currency)
        assertNull(result.failure)
    }

    @Test
    fun hsbcDateOnlyFixtureUsesReceivedTimeAndKeepsFullMerchant() {
        val result = parse(Fixtures.HSBC_CREDIT_CARD)
        val draft = requireNotNull(result.draft)

        assertEquals("HSBC", draft.bankId)
        assertEquals(Channel.CARD, draft.channel)
        assertEquals(InstrumentType.CREDIT_CARD, draft.instrumentType)
        assertEquals("9701", draft.instrumentLast4)
        assertEquals(17999L, draft.amountMinor)
        assertEquals("EGP", draft.currency)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(LocalDate.of(2026, 11, 23), draft.occurredOn)
        assertEquals(LocalTime.of(14, 15), draft.occurredTime)
        assertEquals(TimePrecision.RECEIVED_TIME, draft.timePrecision)
        assertEquals(
            ZonedDateTime.of(
                LocalDate.of(2026, 11, 23),
                LocalTime.of(14, 15),
                Fixtures.bank("HSBC").zoneId(),
            ).toInstant(),
            draft.occurredAt,
        )
        assertEquals("APPLE.COM/BILL", draft.merchant)
        assertEquals("APPLE.COM/BILL", draft.merchantNormalized)
        assertEquals(Category.SUBSCRIPTIONS, draft.category)
        assertEquals(ParseStatus.PARSED, draft.parseStatus)
        assertTrue(draft.confidence >= 0.9)
        assertTrue(draft.amountMinor != 2046252L)
        assertNull(result.failure)
    }

    @Test
    fun allRuleOnlyFixturesUseRulesModeWithoutLlmMetadata() {
        Fixtures.allIds.forEach { id ->
            val result = parse(id)
            val draft = requireNotNull(result.draft) { "fixture $id failed: ${result.failure}" }
            assertEquals(ParserMode.RULES, draft.parserMode)
            assertEquals("rules-1.0", draft.parserVersion)
            assertNull(draft.llmProvider)
            assertNull(draft.llmModel)
            assertNull(draft.promptVersion)
            assertFalse(result.metadata.llmUsed)
            assertFalse(result.metadata.llmAttempted)
        }
    }

    private fun parse(id: String): ParserResult = runBlocking {
        ParserPipeline().parse(Fixtures.input(id), now)
    }
}
