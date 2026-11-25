package com.expensetracker.ingest

import java.time.Instant

/**
 * A reassembled inbound SMS that is ready for allowlisting and storage.
 *
 * [body] is the exact concatenation of the PDU bodies and must never be
 * logged. Only this object (or the resulting raw row id) is passed around
 * outside the database.
 */
data class SmsPayload(
    val sender: String,
    val body: String,
    val receivedAt: Instant,
    val subscriptionId: Long? = null,
)

/**
 * One PDU's contribution. Kept separate from [android.telephony.SmsMessage] so
 * multipart reassembly can be tested without constructing PDUs.
 */
data class SmsMessagePart(
    val sender: String?,
    val body: String?,
    val timestampMillis: Long,
)

/**
 * Joins multipart SMS bodies in delivery order. Android splits one logical SMS
 * into consecutive PDU segments, so the bodies are concatenated without a
 * separator. The sender and timestamp come from the first segment that carries
 * them, as required by [docs/INGESTION.md].
 */
object SmsPayloadAssembler {

    fun assemble(
        parts: List<SmsMessagePart>,
        subscriptionId: Long? = null,
    ): SmsPayload? {
        if (parts.isEmpty()) return null

        val sender = parts.firstNotNullOfOrNull { part ->
            part.sender?.trim()?.takeIf { it.isNotEmpty() }
        } ?: return null

        val body = parts.mapNotNull { it.body }.joinToString(separator = "")
            .ifBlank { return null }

        val timestampMillis = parts.first().timestampMillis

        return SmsPayload(
            sender = sender,
            body = body,
            receivedAt = Instant.ofEpochMilli(timestampMillis),
            subscriptionId = subscriptionId,
        )
    }
}
