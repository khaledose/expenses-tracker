package com.expensetracker.domain.parse

import com.expensetracker.domain.model.BankProfile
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Generic rule path for senders/banks without a locked template. */
class GenericParsingTest {

    private val now: Instant = Instant.parse("2026-11-25T10:00:00Z")

    @Test
    fun genericCardMessageExtractsMoneyDateDirectionMerchantAndLast4() {
        val body = "Dear customer, card ending 1234 was debited EGP 250.00 at CAFE ROSTA " +
            "on 24/11/2026 18:45. Available balance EGP 4,500.00. Thanks, NBE"

        val draft = requireNotNull(parse(body).draft)

        assertEquals(25000L, draft.amountMinor)
        assertEquals("EGP", draft.currency)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(LocalDate.of(2026, 11, 24), draft.occurredOn)
        assertEquals(LocalTime.of(18, 45), draft.occurredTime)
        assertEquals(TimePrecision.EXACT, draft.timePrecision)
        assertEquals("CAFE ROSTA", draft.merchant)
        assertEquals("CAFE ROSTA", draft.merchantNormalized)
        assertEquals("1234", draft.instrumentLast4)
        assertEquals(Channel.CARD, draft.channel)
        // This pipeline falls back to CategoryRules.DEFAULT (structural and
        // legacy rules only); the shipped asset would file a cafe under DINING,
        // which CategoryRulesAssetTest asserts separately.
        assertEquals(Category.OTHER, draft.category)
        assertEquals(ParseStatus.PARSED, draft.parseStatus)
        assertEquals(ParserMode.RULES, draft.parserMode)
        assertEquals(ParserVersions.GENERIC, draft.parserVersion)
        assertTrue("generic confidence must be below a locked template", draft.confidence < 0.95)
        assertTrue(draft.confidence in 0.55..0.75)
        // Available balance must never become the transaction amount.
        assertFalse(draft.amountMinor == 450_000L)
    }

    @Test
    fun balanceAndLimitFiguresAreNeverUsedAsTheAmount() {
        val balanceOnly = "Your available balance is EGP 4,500.00. Card limit EGP 20,000.00."

        val money = GenericRuleParser.transactionMoney(SmsNormalizer.normalize(balanceOnly))

        assertFalse(money is MoneyExtraction.Found)
    }

    @Test
    fun aBalanceBeforeTheTransactionIsAlsoSkipped() {
        val body = "Balance: EGP 4,500.00. Card ending 1234 was debited EGP 250.00 at CAFE " +
            "on 24/11/2026 12:00"

        val money = GenericRuleParser.transactionMoney(SmsNormalizer.normalize(body))

        assertEquals(MoneyExtraction.Found(ParsedMoney(25000L, "EGP")), money)
    }

    @Test
    fun amountBeforeTheBalanceClauseWins() {
        val body = "Card was charged EGP 99.50 at BOOKSTORE. Available limit is EGP 5,000.00."

        val money = GenericRuleParser.transactionMoney(SmsNormalizer.normalize(body))

        assertEquals(MoneyExtraction.Found(ParsedMoney(9950L, "EGP")), money)
    }

    @Test
    fun instaPayGenericBodyHasNoMerchantAndIsAnAccountTransfer() {
        val body = "تم تحويل لحظي بمبلغ 150.00 جم من حسابك بتاريخ 20-11-2026 10:15"

        val draft = requireNotNull(parse(body).draft)

        assertEquals(15000L, draft.amountMinor)
        assertEquals("EGP", draft.currency)
        assertEquals(Channel.INSTAPAY, draft.channel)
        assertEquals(InstrumentType.ACCOUNT, draft.instrumentType)
        assertEquals(Direction.DEBIT, draft.direction)
        assertEquals(Category.TRANSFER, draft.category)
        assertNull(draft.merchant)
        assertNull(draft.merchantNormalized)
        assertEquals(ParseStatus.PARSED, draft.parseStatus)
    }

    @Test
    fun creditAndDebitKeywordsChooseTheInstrumentType() {
        val credit = requireNotNull(
            parse("Credit card ending 1111 was charged EGP 10.00 at SHOP on 24/11/2026 10:00")
                .draft,
        )
        assertEquals(InstrumentType.CREDIT_CARD, credit.instrumentType)

        val debit = requireNotNull(
            parse("Debit card ending 2222 was charged EGP 10.00 at SHOP on 24/11/2026 10:00")
                .draft,
        )
        assertEquals(InstrumentType.DEBIT_CARD, debit.instrumentType)
    }

    @Test
    fun aCardWithoutACreditDebitKeywordStaysAmbiguous() {
        val draft = requireNotNull(
            parse("Card ending 3333 was charged EGP 10.00 at SHOP on 24/11/2026 10:00").draft,
        )

        assertEquals(Channel.CARD, draft.channel)
        assertEquals(InstrumentType.ACCOUNT, draft.instrumentType)
    }

    @Test
    fun isoDatesAreSupportedAndDateOnlyUsesReceivedTime() {
        val exact = requireNotNull(
            parse("Card 4444 was debited EGP 12.00 at CAFE on 2026-11-23 09:15").draft,
        )
        assertEquals(LocalDate.of(2026, 11, 23), exact.occurredOn)
        assertEquals(LocalTime.of(9, 15), exact.occurredTime)
        assertEquals(TimePrecision.EXACT, exact.timePrecision)

        val dateOnly = requireNotNull(
            parse("Card 4444 was debited EGP 12.00 at CAFE on 23/11/2026").draft,
        )
        assertEquals(LocalDate.of(2026, 11, 23), dateOnly.occurredOn)
        assertEquals(TimePrecision.RECEIVED_TIME, dateOnly.timePrecision)
    }

    @Test
    fun aMissingDateFallsBackToTheReceivedTimestamp() {
        val receivedAt = Instant.parse("2026-11-25T09:30:00Z")
        val result = runBlocking {
            ParserPipeline().parse(
                input = ParseInput(
                    sender = "NBE",
                    body = "Card 5555 was debited EGP 12.00 at CAFE",
                    receivedAt = receivedAt,
                    bank = autoBank(),
                ),
                now = now,
            )
        }

        val draft = requireNotNull(result.draft)
        assertEquals(TimePrecision.RECEIVED_TIMESTAMP, draft.timePrecision)
        assertEquals(receivedAt, draft.occurredAt)
    }

    @Test
    fun anUnknownDirectionProducesPartialAndLowerConfidence() {
        val body = "تحويل لحظي بمبلغ 150.00 جم لحساب بتاريخ 20-11-2026 10:15"

        val draft = requireNotNull(parse(body).draft)

        assertEquals(Direction.UNKNOWN, draft.direction)
        assertEquals(ParseStatus.PARTIAL, draft.parseStatus)
        assertTrue(draft.confidence in 0.55..0.75)
    }

    private fun autoBank(): BankProfile = BankProfile(
        id = "auto-nbe",
        displayName = "NBE",
        country = "EG",
        timezone = "Africa/Cairo",
        defaultCurrency = "EGP",
        senders = listOf("NBE"),
        templates = listOf(SmsTemplate.GENERIC_TEMPLATE_ID),
    )

    private fun parse(body: String): ParserResult = runBlocking {
        ParserPipeline().parse(
            input = ParseInput(
                sender = "NBE",
                body = body,
                receivedAt = Instant.parse("2026-11-25T09:30:00Z"),
                bank = autoBank(),
            ),
            now = now,
        )
    }
}
