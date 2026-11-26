package com.expensetracker.ingest

import android.database.MatrixCursor
import android.provider.Telephony
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The sender picker must work from a cursor that has no BODY column. Every test
 * below builds that projection, which is the privacy invariant of this reader.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmsSenderDirectoryTest {

    private val columns = arrayOf(
        Telephony.Sms.ADDRESS,
        Telephony.Sms.DATE,
    )

    @Test
    fun aggregatesCountsAndLatestDatesWithoutReadingBodies() = runTest {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>("CIB", 3_000L))
        cursor.addRow(arrayOf<Any?>(" cib ", 1_000L))
        cursor.addRow(arrayOf<Any?>("HSBC", 2_000L))

        val result = readChannelCursor(cursor, limit = 10)

        assertEquals(3, result.scanned)
        assertFalse(result.truncated)
        assertEquals(listOf("CIB", "HSBC"), result.channels.map { it.address })

        val cib = result.channels.first()
        assertEquals("CIB", cib.normalizedAddress)
        assertEquals(2, cib.messageCount)
        assertEquals(Instant.ofEpochMilli(3_000L), cib.lastReceivedAt)

        val hsbc = result.channels.last()
        assertEquals(1, hsbc.messageCount)
        assertEquals(Instant.ofEpochMilli(2_000L), hsbc.lastReceivedAt)
    }

    @Test
    fun keepsTheNewestSpellingForTheSameNormalizedSender() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>("Cib", 1_000L))
        cursor.addRow(arrayOf<Any?>("CIB", 5_000L))

        val channels = readChannelCursor(cursor, limit = 10).channels

        assertEquals(1, channels.size)
        assertEquals("CIB", channels.single().address)
        assertEquals(2, channels.single().messageCount)
    }

    @Test
    fun skipsBlankAddressesAndRowsOlderThanTheWindow() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>(null, 9_000L))
        cursor.addRow(arrayOf<Any?>("   ", 8_000L))
        cursor.addRow(arrayOf<Any?>("OLD", 1_000L))
        cursor.addRow(arrayOf<Any?>("NEW", 6_000L))

        val result = readChannelCursor(
            cursor,
            limit = 10,
            since = Instant.ofEpochMilli(5_000L),
        )

        assertEquals(listOf("NEW"), result.channels.map { it.address })
        assertEquals(1, result.scanned)
    }

    @Test
    fun reportsTruncationWhenMoreRowsExistThanTheLimit() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>("A", 3_000L))
        cursor.addRow(arrayOf<Any?>("B", 2_000L))
        cursor.addRow(arrayOf<Any?>("C", 1_000L))

        val result = readChannelCursor(cursor, limit = 2)

        assertEquals(listOf("A", "B"), result.channels.map { it.address })
        assertEquals(2, result.scanned)
        assertTrue(result.truncated)
    }

    @Test
    fun exactLimitWithoutAnExtraRowIsNotTruncated() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>("A", 2_000L))
        cursor.addRow(arrayOf<Any?>("B", 1_000L))

        val result = readChannelCursor(cursor, limit = 2)

        assertEquals(2, result.channels.size)
        assertFalse(result.truncated)
    }

    @Test
    fun nonPositiveLimitReadsNothing() {
        val cursor = MatrixCursor(columns)
        cursor.addRow(arrayOf<Any?>("CIB", 1_000L))

        val result = readChannelCursor(cursor, limit = 0)

        assertTrue(result.channels.isEmpty())
        assertEquals(0, result.scanned)
        assertFalse(result.truncated)
    }
}
