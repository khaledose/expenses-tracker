package com.expensetracker.ingest

import android.database.MatrixCursor
import android.provider.Telephony
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmsInboxReaderTest {

    private val columns = arrayOf(
        Telephony.Sms._ID,
        Telephony.Sms.ADDRESS,
        Telephony.Sms.BODY,
        Telephony.Sms.DATE,
        Telephony.Sms.SUBSCRIPTION_ID,
    )

    @Test
    fun mapsOnlyAllowlistedSendersAndTrimsTheirAddress() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(1L, "OTHERBANK", "ignored body", 1_000L, 1L))
        cursor.addRow(arrayOf<Any?>(2L, " hsbc ", "body-hsbc", 2_000L, 3L))
        cursor.addRow(arrayOf<Any?>(3L, "Cib", "body-cib", 3_000L, null))
        cursor.addRow(arrayOf<Any?>(4L, "CIB", "   ", 4_000L, 5L))

        val result = readInboxCursor(cursor, listOf("CIB", "HSBC"), limit = 10)

        assertFalse(result.truncated)
        assertEquals(2, result.messages.size)

        val hsbc = result.messages[0]
        assertEquals(2L, hsbc.providerId)
        assertEquals("hsbc", hsbc.sender)
        assertEquals("body-hsbc", hsbc.body)
        assertEquals(Instant.ofEpochMilli(2_000L), hsbc.receivedAt)
        assertEquals(3L, hsbc.subscriptionId)

        val cib = result.messages[1]
        assertEquals("Cib", cib.sender)
        assertNull(cib.subscriptionId)
    }

    @Test
    fun reportsTruncationWhenMoreMatchesExistThanTheLimit() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(1L, "CIB", "one", 1_000L, null))
        cursor.addRow(arrayOf<Any?>(2L, "CIB", "two", 2_000L, null))
        cursor.addRow(arrayOf<Any?>(3L, "HSBC", "three", 3_000L, null))

        val result = readInboxCursor(cursor, listOf("CIB", "HSBC"), limit = 2)

        assertEquals(listOf("one", "two"), result.messages.map { it.body })
        assertTrue(result.truncated)
    }

    @Test
    fun exactLimitWithoutExtraMatchesIsNotTruncated() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(1L, "CIB", "one", 1_000L, null))
        cursor.addRow(arrayOf<Any?>(2L, "OTHER", "ignored", 2_000L, null))
        cursor.addRow(arrayOf<Any?>(3L, "HSBC", "two", 3_000L, null))

        val result = readInboxCursor(cursor, listOf("CIB", "HSBC"), limit = 2)

        assertEquals(2, result.messages.size)
        assertFalse(result.truncated)
    }

    @Test
    fun dateWindowDropsOlderAllowlistedMessagesBeforeReadingTheBody() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(1L, "CIB", "old body", 1_000L, null))
        cursor.addRow(arrayOf<Any?>(2L, "CIB", "boundary body", 5_000L, null))
        cursor.addRow(arrayOf<Any?>(3L, "HSBC", "new body", 9_000L, null))

        val result = readInboxCursor(
            cursor,
            listOf("CIB", "HSBC"),
            limit = 10,
            from = Instant.ofEpochMilli(5_000L),
        )

        assertEquals(listOf("boundary body", "new body"), result.messages.map { it.body })
    }

    @Test
    fun upperBoundIsExclusiveSoTheChosenEndDayIsKept() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(1L, "CIB", "too old", 900L, null))
        cursor.addRow(arrayOf<Any?>(2L, "CIB", "first", 1_000L, null))
        cursor.addRow(arrayOf<Any?>(3L, "CIB", "end day", 1_999L, null))
        cursor.addRow(arrayOf<Any?>(4L, "CIB", "after", 2_000L, null))

        val result = readInboxCursor(
            cursor,
            listOf("CIB"),
            limit = 10,
            from = Instant.ofEpochMilli(1_000L),
            toExclusive = Instant.ofEpochMilli(2_000L),
        )

        assertEquals(listOf("first", "end day"), result.messages.map { it.body })
    }

    @Test
    fun unknownSendersAreOnlyIncludedWhenRequestedAndOnlyWhenFinancial() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(1L, "CIB", "known body", 5_000L, null))
        cursor.addRow(
            arrayOf<Any?>(
                2L,
                "NBE",
                "Card ending 1234 was debited EGP 250.00 at CAFE on 24/11/2026 18:45",
                4_000L,
                null,
            ),
        )
        cursor.addRow(
            arrayOf<Any?>(
                3L,
                "OTP-SENDER",
                "Your verification code is 4821 for EGP 200.00 on 24/11/2026",
                3_000L,
                null,
            ),
        )
        cursor.addRow(
            arrayOf<Any?>(
                4L,
                "PROMO",
                "Exclusive offer: get EGP 100.00 cashback on 24/11/2026. Apply now!",
                2_000L,
                null,
            ),
        )
        cursor.addRow(
            arrayOf<Any?>(5L, "BALANCE", "Your available balance is EGP 4,500.00", 1_000L, null),
        )

        val knownOnly = readInboxCursor(cursor, listOf("CIB"), limit = 10)
        assertEquals(listOf("known body"), knownOnly.messages.map { it.body })

        cursor.moveToPosition(-1)
        val withUnknown = readInboxCursor(
            cursor,
            listOf("CIB"),
            limit = 10,
            includeUnknownSenders = true,
        )
        assertEquals(
            listOf("known body", "Card ending 1234 was debited EGP 250.00 at CAFE on 24/11/2026 18:45"),
            withUnknown.messages.map { it.body },
        )
    }

    @Test
    fun unknownCandidatesCountTowardTheScanLimit() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(
            arrayOf<Any?>(
                1L,
                "NBE",
                "Card 1234 debited EGP 10.00 at CAFE on 24/11/2026",
                2_000L,
                null,
            ),
        )
        cursor.addRow(
            arrayOf<Any?>(
                2L,
                "BANK2",
                "Card 5678 debited EGP 20.00 at SHOP on 24/11/2026",
                1_000L,
                null,
            ),
        )

        val result = readInboxCursor(
            cursor,
            emptyList(),
            limit = 1,
            includeUnknownSenders = true,
        )

        assertEquals(1, result.messages.size)
        assertTrue(result.truncated)
    }

    @Test
    fun blankOrNonPositiveInputsReadNothing() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(1L, "CIB", "one", 1_000L, null))

        assertTrue(readInboxCursor(cursor, listOf("CIB"), limit = 0).messages.isEmpty())
        assertTrue(
            readInboxCursor(cursor, emptyList(), limit = 10).messages.isEmpty(),
        )
    }
}
