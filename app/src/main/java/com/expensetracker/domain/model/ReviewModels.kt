package com.expensetracker.domain.model

import java.time.Instant

/**
 * A raw SMS awaiting human approval. `rawSmsId` is unique so double-taps and
 * duplicate deliveries cannot open two review items for the same message.
 * [parsedJson] is the optional serialized draft; it never contains the raw
 * body in logs or sync payloads.
 */
data class ReviewItem(
    val id: String,
    val rawSmsId: Long,
    val reason: ReviewReason,
    val confidence: Double,
    val parsedJson: String?,
    val createdAt: Instant,
)

/**
 * Tombstone for a rejected message. Only the SHA-256(sender + body) hash and
 * the rejection time are stored; the message can never be viewed or restored.
 */
data class RejectedMessage(
    val id: String,
    val messageHash: String,
    val createdAt: Instant,
)
