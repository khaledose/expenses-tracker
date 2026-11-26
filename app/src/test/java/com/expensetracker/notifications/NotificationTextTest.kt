package com.expensetracker.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTextTest {

    @Test
    fun moneyUsesCurrencyExponentAndGrouping() {
        assertEquals("EGP 82.00", NotificationText.formatMoney(8_200, "EGP"))
        assertEquals("EGP 1,234.56", NotificationText.formatMoney(123_456, "EGP"))
        assertEquals("USD 5.00", NotificationText.formatMoney(500, "USD"))
    }

    @Test
    fun usedPercentIsIntegerAndSafeForZeroLimit() {
        assertEquals(82, NotificationText.usedPercent(8_200, 10_000))
        assertEquals(100, NotificationText.usedPercent(10_000, 10_000))
        assertEquals(120, NotificationText.usedPercent(12_000, 10_000))
        assertEquals(0, NotificationText.usedPercent(12_000, 0))
        assertEquals(0, NotificationText.usedPercent(-4, 100))
    }
}
