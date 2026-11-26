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
    fun blankOrNonPositiveInputsReadNothing() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(1L, "CIB", "one", 1_000L, null))

        assertTrue(readInboxCursor(cursor, listOf("CIB"), limit = 0).messages.isEmpty())
        assertTrue(
            readInboxCursor(cursor, emptyList(), limit = 10).messages.isEmpty(),
        )
    }
}
