package com.expensetracker.ingest

import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenericFinancialGateTest {

    private val receivedAt: Instant = Instant.parse("2026-11-25T09:30:00Z")

    @Test
    fun aCompleteTransactionNotificationPasses() {
        assertTrue(
            GenericFinancialGate.passes(
                "Card ending 1234 was debited EGP 250.00 at CAFE ROSTA " +
                    "on 24/11/2026 18:45",
                receivedAt,
            ),
        )
    }

    @Test
    fun otpMarketingAndBalanceOnlyMessagesNeverPass() {
        val otp = "Your verification code is 4821 for EGP 200.00 on 24/11/2026. Do not share it."
        val marketing = "Exclusive offer: get EGP 100.00 cashback on 24/11/2026. Apply now!"
        val balanceOnly = "Your available balance is EGP 4,500.00 on 24/11/2026."

        assertFalse(GenericFinancialGate.passes(otp, receivedAt))
        assertFalse(GenericFinancialGate.passes(marketing, receivedAt))
        assertFalse(GenericFinancialGate.passes(balanceOnly, receivedAt))
    }

    @Test
    fun moneyAndDateWithoutAVerbOrDirectionIsTooWeak() {
        assertFalse(
            GenericFinancialGate.passes("EGP 100.00 on 24/11/2026", receivedAt),
        )
    }

    @Test
    fun amountWithoutACurrencyIsTooWeak() {
        assertFalse(
            GenericFinancialGate.passes("Card 1234 debited 100.00 on 24/11/2026", receivedAt),
        )
    }

    @Test
    fun aUsableDateIsRequired() {
        assertFalse(
            GenericFinancialGate.passes("Card ending 1234 was debited EGP 250.00 at CAFE", receivedAt),
        )
    }

    @Test
    fun arabicTransactionPasses() {
        assertTrue(
            GenericFinancialGate.passes(
                "تم خصم مبلغ 250.00 جم من بطاقة تنتهي بـ 1234 بتاريخ 24/11/2026 18:45",
                receivedAt,
            ),
        )
    }
}
