package com.expensetracker.domain.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsNormalizerTest {

    @Test
    fun arabicIndicAndPersianDigitsBecomeAscii() {
        assertEquals(
            "مبلغ 123,456.78",
            SmsNormalizer.normalize("مبلغ ١٢٣٬٤٥٦٫٧٨"),
        )
        assertEquals(
            "1234567890",
            SmsNormalizer.normalize("۱۲۳۴۵۶۷۸۹۰"),
        )
    }

    @Test
    fun arabicCommaAndRepeatedWhitespaceAreCollapsed() {
        assertEquals(
            "تم الخصم, ثم الإرسال",
            SmsNormalizer.normalize("تم الخصم،   ثم    الإرسال"),
        )
        assertEquals(
            "PAYPAL SAMMELKARTE",
            SmsNormalizer.normalize("PAYPAL  SAMMELKARTE"),
        )
    }

    @Test
    fun currencyAliasesMapToIsoCodes() {
        assertEquals("EGP", SmsNormalizer.normalizeCurrencyAlias("جم"))
        assertEquals("EGP", SmsNormalizer.normalizeCurrencyAlias("ج.م"))
        assertEquals("EGP", SmsNormalizer.normalizeCurrencyAlias("egp"))
        assertEquals("EUR", SmsNormalizer.normalizeCurrencyAlias("EUR"))
        assertNull(SmsNormalizer.normalizeCurrencyAlias("pounds"))
        assertNull(SmsNormalizer.normalizeCurrencyAlias(""))

        assertEquals("200.00 EGP", SmsNormalizer.normalize("200.00 جم"))
        assertEquals("جمع", SmsNormalizer.normalize("جمع"))
    }

    @Test
    fun merchantNormalizationUppercasesAndPreservesDotsAndSlashes() {
        assertEquals(
            "APPLE.COM/BILL",
            SmsNormalizer.normalizeMerchant("  Apple.com/Bill "),
        )
        assertEquals(
            "PAYPAL SAMMELKARTE",
            SmsNormalizer.normalizeMerchant("PayPal   Sammelkarte"),
        )
        assertEquals(
            "FLASH TECHNOLOG",
            SmsNormalizer.normalizeMerchant("Flash Technolog"),
        )
    }

    @Test
    fun normalizationIsPureAndLeavesTheOriginalBodyAlone() {
        val raw = "PAYPAL  SAMMELKARTE ١٢٣"
        val normalized = SmsNormalizer.normalize(raw)
        assertEquals("PAYPAL SAMMELKARTE 123", normalized)
        assertEquals("PAYPAL  SAMMELKARTE ١٢٣", raw)
    }
}
