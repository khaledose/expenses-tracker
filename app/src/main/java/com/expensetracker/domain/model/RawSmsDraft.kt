package com.expensetracker.domain.model

import java.time.Instant

/**
 * An inbound SMS before processing. [fingerprint] is derived from sender +
 * received timestamp + body hash; the database enforces uniqueness on it.
 */
data class RawSmsDraft(
    val fingerprint: String,
    val sender: String,
    val body: String,
    val receivedAt: Instant,
    val subscriptionId: Long? = null,
    val bankId: String? = null,
)
