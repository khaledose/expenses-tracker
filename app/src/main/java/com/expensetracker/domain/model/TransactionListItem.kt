package com.expensetracker.domain.model

import java.time.Instant

/**
 * A persisted transaction together with the few read-only fields the
 * transactions page needs to explain where it came from and whether it has
 * been uploaded.
 *
 * The raw SMS body is deliberately absent: the list renders parsed transaction
 * fields only, never message text.
 */
data class TransactionListItem(
    val transaction: Transaction,
    /** Allowlisted sender stored with the raw SMS; null after retention purge. */
    val sender: String?,
    /** Null only in the defensive case where the outbox row is missing. */
    val syncState: OutboxState?,
    val syncAttemptCount: Int,
    val syncLastError: String?,
    val syncNextAttemptAt: Instant?,
    /** Display name joined from `profiles`; null means Unassigned. */
    val profileName: String? = null,
    /** Display name joined from `categories`; null falls back to the enum label. */
    val categoryName: String? = null,
    /** Local merchant row name; null when no mapping is attached. */
    val merchantName: String? = null,
    /** Preferred merchant display name; wins over the raw transaction text. */
    val merchantAlias: String? = null,
)
