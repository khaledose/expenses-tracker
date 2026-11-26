package com.expensetracker.ui.review

import com.expensetracker.data.repository.ReviewQueueEntry
import com.expensetracker.domain.model.ReviewReason
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewTextTest {

    @Test
    fun queueCountCopyHandlesZeroOneAndMany() {
        assertEquals("No messages waiting", ReviewText.queueCountLabel(0))
        assertEquals("1 message needs review", ReviewText.queueCountLabel(1))
        assertEquals("4 messages need review", ReviewText.queueCountLabel(4))
    }

    @Test
    fun reasonAndConfidenceAreTextual() {
        assertEquals("Low confidence", ReviewText.reasonLabel(ReviewReason.LOW_CONFIDENCE))
        assertEquals("Parse failure", ReviewText.reasonLabel(ReviewReason.PARSE_FAILURE))
        assertEquals("60% confidence", ReviewText.confidenceLabel(0.6))
        assertEquals("0% confidence", ReviewText.confidenceLabel(Double.NaN))
        assertEquals("100% confidence", ReviewText.confidenceLabel(4.0))
    }

    @Test
    fun receivedLabelUsesCairoLocalTime() {
        val entry = ReviewQueueEntry(
            reviewItemId = "r1",
            rawSmsId = 1L,
            reason = ReviewReason.PARSE_FAILURE,
            confidence = 0.0,
            sender = "CIB",
            receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
            merchant = null,
            createdAt = Instant.parse("2026-11-25T09:05:00Z"),
        )

        assertEquals("25 Nov 2026, 11:05", ReviewText.receivedLabel(entry))
    }
}
