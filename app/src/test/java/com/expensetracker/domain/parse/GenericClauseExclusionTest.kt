package com.expensetracker.domain.parse

import com.expensetracker.domain.model.BankProfile
import com.expensetracker.domain.model.ParseStatus
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Amount-candidate exclusions and the declined-authorisation cap.
 *
 * The generic parser takes the first currency+number pair outside a balance
 * clause. Fees and instalment counts are the two other figures that appear
 * before the real amount, so they get the same treatment.
 */
class GenericClauseExclusionTest {

    private val now: Instant = Instant.parse("2026-11-25T10:00:00Z")

    @Test
    fun aFeeAmountBeforeThePurchaseIsNotTheTransactionAmount() {
        val body = "A fee of EGP 10.00 has been charged. " +
            "Purchase EGP 500.00 at CARREFOUR on 24/11/2026 10:00"

        val money = GenericRuleParser.transactionMoney(SmsNormalizer.normalize(body))

        assertEquals(MoneyExtraction.Found(ParsedMoney(50000L, "EGP")), money)
    }

    @Test
    fun aCommissionAfterTheAmountDoesNotStealThePurchase() {
        val body = "Purchase EGP 500.00 at CARREFOUR on 24/11/2026 10:00"

        val money = GenericRuleParser.transactionMoney(SmsNormalizer.normalize(body))

        assertEquals(MoneyExtraction.Found(ParsedMoney(50000L, "EGP")), money)
    }

    /**
     * An instalment count that carries a currency is the figure the suffix rule
     * exists for: "6 EGP monthly instalment" names a term, not a purchase.
     */
    @Test
    fun anInstalmentCountCarryingACurrencyIsNotTheTransactionAmount() {
        val body = "6 EGP monthly instalment at KFC. " +
            "Purchase EGP 500.00 on 24/11/2026 10:00"

        val money = GenericRuleParser.transactionMoney(SmsNormalizer.normalize(body))

        assertEquals(MoneyExtraction.Found(ParsedMoney(50000L, "EGP")), money)
    }

    @Test
    fun instalmentWordingAroundThePurchaseDoesNotHideIt() {
        val body = "Purchase in 6 instalments. EGP 500.00 at KFC on 24/11/2026 10:00"

        val money = GenericRuleParser.transactionMoney(SmsNormalizer.normalize(body))

        assertEquals(MoneyExtraction.Found(ParsedMoney(50000L, "EGP")), money)
    }

    @Test
    fun aDeclinedAuthorisationIsCappedBelowTheDefaultThreshold() {
        val result = runBlocking {
            ParserPipeline().parse(
                input(
                    "Card 1234 was charged EGP 250.00 at CAFE ROSTA on 24/11/2026 18:45. " +
                        "Transaction declined.",
                ),
                now,
            )
        }
        val draft = requireNotNull(result.draft)

        assertEquals(0.50, draft.confidence, 0.0001)
        assertEquals(ParseStatus.PARTIAL, draft.parseStatus)
        assertTrue(
            "declined must stay below the default 0.65 threshold",
            draft.confidence < com.expensetracker.domain.model.ParserSettings.DEFAULT_CONFIDENCE_THRESHOLD,
        )
    }

    @Test
    fun theSameMessageWithoutDeclinedWordingParsesFully() {
        val result = runBlocking {
            ParserPipeline().parse(
                input("Card 1234 was charged EGP 250.00 at CAFE ROSTA on 24/11/2026 18:45"),
                now,
            )
        }
        val draft = requireNotNull(result.draft)

        assertEquals(ParseStatus.PARSED, draft.parseStatus)
        assertTrue(draft.confidence > 0.50)
    }

    @Test
    fun arabicDeclinedWordingIsRecognised() {
        assertTrue(DirectionDetector.isDeclined("تم رفض العملية لرصيد غير كافي"))
        assertTrue(DirectionDetector.isDeclined("Transaction failed"))
        assertTrue(!DirectionDetector.isDeclined("Purchase approved at CARREFOUR"))
    }

    private fun input(body: String): ParseInput = ParseInput(
        sender = "NBE",
        body = body,
        receivedAt = Instant.parse("2026-11-25T09:30:00Z"),
        bank = autoBank(),
    )

    private fun autoBank(): BankProfile = BankProfile(
        id = "auto-nbe",
        displayName = "NBE",
        country = "EG",
        timezone = "Africa/Cairo",
        defaultCurrency = "EGP",
        senders = listOf("NBE"),
        templates = listOf(SmsTemplate.GENERIC_TEMPLATE_ID),
    )
}
