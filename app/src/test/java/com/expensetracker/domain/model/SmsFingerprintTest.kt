package com.expensetracker.domain.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsFingerprintTest {

    private val receivedAt = Instant.parse("2026-11-23T12:15:00Z")
    private val body = "Your Credit Card ending with *** 9701 has been used"

    @Test
    fun fingerprintIsStableAndHexEncoded() {
        val first = SmsFingerprint.compute("HSBC", receivedAt, body)
        val second = SmsFingerprint.compute("HSBC", receivedAt, body)

        assertEquals(first, second)
        assertEquals(64, first.length)
        assertTrue(first.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun senderMatchingForFingerprintIsTrimmedAndCaseInsensitive() {
        assertEquals(
            SmsFingerprint.compute("HSBC", receivedAt, body),
            SmsFingerprint.compute("  hsbc ", receivedAt, body),
        )
    }

    @Test
    fun differentBodyTimestampOrSenderProduceDifferentFingerprints() {
        val baseline = SmsFingerprint.compute("HSBC", receivedAt, body)

        assertNotEquals(baseline, SmsFingerprint.compute("HSBC", receivedAt, "$body!"))
        assertNotEquals(baseline, SmsFingerprint.compute("HSBC", receivedAt.plusSeconds(1), body))
        assertNotEquals(baseline, SmsFingerprint.compute("CIB", receivedAt, body))
    }
}
