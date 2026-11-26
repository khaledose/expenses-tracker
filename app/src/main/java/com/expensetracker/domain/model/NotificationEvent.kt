package com.expensetracker.domain.model

import java.time.Instant

/**
 * Dedupe record for a notification that must fire once per logical event
 * (budget + period + kind, invoice + due date + offset, and so on).
 */
data class NotificationEvent(
    val key: String,
    val firedAt: Instant,
)
