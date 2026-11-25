package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.parse.llm.LlmDescriptor
import com.expensetracker.domain.parse.llm.LlmParseRequest
import com.expensetracker.domain.parse.llm.LlmParser
import com.expensetracker.domain.parse.llm.PromptBuilder
import com.expensetracker.domain.parse.llm.RawLlmResult
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserPipelineLlmTest {

    private val now: Instant = Instant.parse("2026-11-25T10:00:00Z")

    @Test
    fun rulesWinAmountCurrencyDateDirectionAndInstrumentWhileLlmFillsCategory() {
        val fake = FakeLlmParser(
            """{"isTransaction":true,"merchant":"PayPal","amount":"999.99","currency":"USD",
                "direction":"CREDIT","category":"DINING","date":"2020-01-01","time":"01:00",
                "instrumentLast4":"9999","reference":"zzz"}""",
        )
        val result = parse(fake, Fixtures.CIB_DEBIT_CARD)
        val draft = requireNotNull(result.draft)

        assertEquals(26116L, draft.amountMinor)
        assertEquals("EUR", draft.currency)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(LocalDate.of(2026, 11, 21), draft.occurredOn)
        assertEquals(LocalTime.of(13, 45), draft.occurredTime)
        assertEquals(TimePrecision.EXACT, draft.timePrecision)
        assertEquals("CIB", draft.bankId)
        assertEquals(Channel.CARD, draft.channel)
        assertEquals(InstrumentType.DEBIT_CARD, draft.instrumentType)
        assertEquals("4816", draft.instrumentLast4)
        assertEquals("PAYPAL SAMMELKARTE", draft.merchant)
        assertEquals("PAYPAL SAMMELKARTE", draft.merchantNormalized)
        assertEquals(Category.DINING, draft.category)
        assertNull("LLM must not invent a reference when rules found none", draft.reference)

        assertEquals(ParserMode.LOCAL_LLM, draft.parserMode)
        assertEquals("rules-1.0", draft.parserVersion)
        assertEquals("fake-provider", draft.llmProvider)
        assertEquals("fake-model", draft.llmModel)
        assertEquals(PromptBuilder.PROMPT_VERSION, draft.promptVersion)
        assertTrue(result.metadata.llmUsed)
        assertTrue(result.metadata.llmAttempted)
        assertEquals(1, fake.calls)
        assertNull(result.failure)
    }

    @Test
    fun llmFillsAMissingCardMerchantButRulesKeepMoneyAndTime() {
        val body = "Your credit card ending with#4017 was charged for EGP 87.21 on 25/11/26 " +
            "at 11:02. Card available limit is EGP 160498.61. For more details, " +
            "please visit https://cib.eg/mb"
        val input = ParseInput(
            sender = "CIB",
            body = body,
            receivedAt = Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD),
            bank = Fixtures.bank("CIB"),
        )
        val fake = FakeLlmParser(
            """{"isTransaction":true,"merchant":"Carrefour","amount":"87.21","currency":"EGP",
                "direction":"DEBIT","category":"GROCERIES"}""",
        )

        val result = runBlocking { ParserPipeline(fake).parse(input, now) }
        val draft = requireNotNull(result.draft)

        assertEquals("Carrefour", draft.merchant)
        assertEquals("CARREFOUR", draft.merchantNormalized)
        assertEquals(Category.GROCERIES, draft.category)
        assertEquals(8721L, draft.amountMinor)
        assertEquals(LocalTime.of(11, 2), draft.occurredTime)
        assertEquals(ParseStatus.PARSED, draft.parseStatus)
        assertEquals(ParserMode.LOCAL_LLM, draft.parserMode)
        assertEquals(1, fake.calls)
    }

    @Test
    fun llmFailureLeavesTheRulesResultIntact() {
        val fake = FakeLlmParser(response = { throw IllegalStateException("engine unavailable") })
        val result = parse(fake, Fixtures.CIB_DEBIT_CARD)
        val draft = requireNotNull(result.draft)

        assertEquals(26116L, draft.amountMinor)
        assertEquals("EUR", draft.currency)
        assertEquals("PAYPAL SAMMELKARTE", draft.merchant)
        assertEquals(Category.OTHER, draft.category)
        assertEquals(ParserMode.RULES_FALLBACK, draft.parserMode)
        assertEquals("rules-1.0", draft.parserVersion)
        assertNull(draft.llmProvider)
        assertEquals(LlmFailureReason.UNAVAILABLE, result.llmFailure)
        assertEquals(ParserMode.RULES_FALLBACK, result.metadata.parserMode)
        assertTrue(result.metadata.llmAttempted)
        assertTrue(!result.metadata.llmUsed)
        assertNull(result.failure)
    }

    @Test
    fun invalidLlmJsonLeavesTheRulesResultIntact() {
        val fake = FakeLlmParser("not a json object")
        val result = parse(fake, Fixtures.CIB_DEBIT_CARD)
        val draft = requireNotNull(result.draft)

        assertEquals(26116L, draft.amountMinor)
        assertEquals(Category.OTHER, draft.category)
        assertEquals(ParserMode.RULES_FALLBACK, draft.parserMode)
        assertEquals(LlmFailureReason.INVALID_RESPONSE, result.llmFailure)
    }

    @Test
    fun llmSayingNotATransactionKeepsARulesMatchedTransaction() {
        val fake = FakeLlmParser("""{"isTransaction":false}""")
        val result = parse(fake, Fixtures.CIB_DEBIT_CARD)
        val draft = requireNotNull(result.draft)

        assertEquals(26116L, draft.amountMinor)
        assertEquals(ParserMode.RULES, draft.parserMode)
        assertEquals(Category.OTHER, draft.category)
        assertEquals(LlmFailureReason.NOT_A_TRANSACTION, result.llmFailure)
        assertNull(draft.llmProvider)
        assertTrue(result.metadata.llmAttempted)
        assertTrue(!result.metadata.llmUsed)
    }

    @Test
    fun llmOnlyResultIsUsedWhenRulesCannotDetectATemplate() {
        val input = ParseInput(
            sender = "CIB",
            body = "Payment of EGP 50.00 to Carrefour on 24/11/2026",
            receivedAt = Instant.parse("2026-11-24T13:00:00Z"),
            bank = Fixtures.bank("CIB"),
        )
        val fake = FakeLlmParser(
            """{"isTransaction":true,"merchant":"Carrefour","amount":"50.00","currency":"EGP",
                "direction":"DEBIT","category":"GROCERIES","date":"2026-11-24","time":null,
                "instrumentLast4":null,"reference":null}""",
        )

        val result = runBlocking { ParserPipeline(fake).parse(input, now) }
        val draft = requireNotNull(result.draft)

        assertEquals(5000L, draft.amountMinor)
        assertEquals("EGP", draft.currency)
        assertEquals("CIB", draft.bankId)
        assertEquals("Carrefour", draft.merchant)
        assertEquals(Category.GROCERIES, draft.category)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(LocalDate.of(2026, 11, 24), draft.occurredOn)
        assertEquals(LocalTime.of(15, 0), draft.occurredTime)
        assertEquals(TimePrecision.RECEIVED_TIME, draft.timePrecision)
        assertEquals(Channel.CARD, draft.channel)
        assertEquals(ParseStatus.PARTIAL, draft.parseStatus)
        assertEquals(ParserMode.LOCAL_LLM, draft.parserMode)
        assertEquals("llm-1.0", draft.parserVersion)
        assertNotNull(draft.llmProvider)
        assertNull(result.failure)
    }

    @Test
    fun deterministicFixturesDoNotCallTheLlm() {
        listOf(Fixtures.HSBC_CREDIT_CARD, Fixtures.CIB_INSTAPAY).forEach { id ->
            val fake = FakeLlmParser(response = { error("LLM must not be called") })
            val result = runBlocking { ParserPipeline(fake).parse(Fixtures.input(id), now) }
            assertEquals("fixture $id should stay rules-only", 0, fake.calls)
            assertEquals(ParserMode.RULES, requireNotNull(result.draft).parserMode)
        }
    }

    private fun parse(fake: LlmParser, fixtureId: String): ParserResult = runBlocking {
        ParserPipeline(fake).parse(Fixtures.input(fixtureId), now)
    }

    private class FakeLlmParser(
        private val response: () -> String,
    ) : LlmParser {

        constructor(response: String) : this({ response })

        override val descriptor: LlmDescriptor = LlmDescriptor(
            provider = "fake-provider",
            model = "fake-model",
            promptVersion = PromptBuilder.PROMPT_VERSION,
            parserMode = ParserMode.LOCAL_LLM,
        )

        var calls: Int = 0
            private set

        override suspend fun parse(request: LlmParseRequest): RawLlmResult {
            calls++
            return RawLlmResult(response())
        }
    }
}
