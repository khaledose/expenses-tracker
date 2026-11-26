package com.expensetracker.domain.model

import java.time.Instant

/**
 * A bank known to the app. Seeded CIB/HSBC rows come from
 * `assets/banks.json`; later phases may auto-create banks from unknown
 * senders, which is why [autoCreated] and [needsSetup] exist.
 *
 * `deletedAt` is a tombstone: deletes must survive local removal so they can
 * be propagated by sync.
 */
data class Bank(
    val id: String,
    val name: String,
    val autoCreated: Boolean,
    val needsSetup: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
)

/**
 * A sender id bound to a bank. [normalizedSender] is the comparison key
 * (trimmed, uppercased) and is unique across banks.
 */
data class BankSender(
    val id: Long = 0,
    val bankId: String,
    val sender: String,
    val normalizedSender: String,
)
