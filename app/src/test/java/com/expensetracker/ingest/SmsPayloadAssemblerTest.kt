package com.expensetracker.ingest

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsPayloadAssemblerTest {

    @Test
    fun multipartBodiesAreJoinedInOrderWithTheFirstSenderAndTimestamp() {
        val timestamp = 1_763_000_000_000L
        val payload = SmsPayloadAssembler.assemble(
            parts = listOf(
                SmsMessagePart(sender = "CIB", body = "Your credit card ", timestampMillis = timestamp),
                SmsMessagePart(sender = "CIB", body = "ending with#4017 ", timestampMillis = timestamp + 5),
                SmsMessagePart(sender = "CIB", body = "was charged for EGP 87.21", timestampMillis = timestamp + 10),
            ),
            subscriptionId = 2L,
        )

        assertEquals("CIB", payload!!.sender)
        assertEquals(
            "Your credit card ending with#4017 was charged for EGP 87.21",
            payload.body,
        )
        assertEquals(Instant.ofEpochMilli(timestamp), payload.receivedAt)
        assertEquals(2L, payload.subscriptionId)
    }

    @Test
    fun displayAddressWinsAndTheFirstNonNullSenderIsUsed() {
        val payload = SmsPayloadAssembler.assemble(
            parts = listOf(
                SmsMessagePart(sender = null, body = "a", timestampMillis = 1_000L),
                SmsMessagePart(sender = " HSBC ", body = "b", timestampMillis = 2_000L),
            ),
        )

        assertEquals("HSBC", payload!!.sender)
        assertEquals("ab", payload.body)
    }

    @Test
    fun missingOrBlankPartsProduceNoPayload() {
        assertNull(SmsPayloadAssembler.assemble(emptyList()))
        assertNull(
            SmsPayloadAssembler.assemble(
                listOf(SmsMessagePart(sender = null, body = "body", timestampMillis = 1_000L)),
            ),
        )
        assertNull(
            SmsPayloadAssembler.assemble(
                listOf(SmsMessagePart(sender = "CIB", body = null, timestampMillis = 1_000L)),
            ),
        )
        assertNull(
            SmsPayloadAssembler.assemble(
                listOf(SmsMessagePart(sender = "CIB", body = "   ", timestampMillis = 1_000L)),
            ),
        )
    }

    @Test
    fun nullSegmentsAreSkippedWithoutBreakingValidOnes() {
        val payload = SmsPayloadAssembler.assemble(
            listOf(
                SmsMessagePart(sender = "CIB", body = "first ", timestampMillis = 10L),
                SmsMessagePart(sender = "CIB", body = null, timestampMillis = 10L),
                SmsMessagePart(sender = "CIB", body = "second", timestampMillis = 10L),
            ),
        )

        assertEquals("first second", payload!!.body)
        assertEquals(Instant.ofEpochMilli(10L), payload.receivedAt)
        assertNull(payload.subscriptionId)
    }
}
