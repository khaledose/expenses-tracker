package com.expensetracker.notifications

import java.time.LocalDate

/**
 * Typed notification payload. Every event is built from parsed fields and local
 * ids only; there is deliberately no field for a raw SMS body, sender, sync
 * token, API key, or card last-4.
 *
 * Feature tasks construct these through [NotificationCoordinator]'s typed
 * methods instead of formatting notifications themselves. Evaluation (budget
 * math, invoice dates, review routing, auto-created cards) belongs to
 * T13/T14/T06/T05; this layer only decides whether to show and how to deep-link.
 *
 * [dedupeKey] is the identity used by [com.expensetracker.data.notifications.NotificationDedupeStore].
 * It includes the period/offset so the same budget or invoice can notify again
 * in the next period, while a re-evaluation in the same period is suppressed.
 */
sealed interface NotificationEvent {

    val type: NotificationType
    val destination: NotificationDestination
    val entityId: String
    val dedupeKey: String

    /** Number of items folded into an aggregated review/failure notification. */
    val aggregateCount: Int get() = 1

    /**
     * Budget crossed its near-limit threshold. [spentMinor] and [limitMinor] are
     * minor units in [currency]; T13 owns the period math and threshold check.
     */
    data class BudgetNearLimit(
        val budgetId: String,
        val periodKey: String,
        val categoryName: String,
        val spentMinor: Long,
        val limitMinor: Long,
        val currency: String,
    ) : NotificationEvent {
        override val type: NotificationType = NotificationType.BUDGET_NEAR_LIMIT
        override val destination: NotificationDestination = NotificationDestination.BUDGET
        override val entityId: String get() = budgetId
        override val dedupeKey: String get() = "budget-near:$budgetId:$periodKey"
    }

    /** Budget spend is above its amount. T13 supplies [periodKey]. */
    data class BudgetExceeded(
        val budgetId: String,
        val periodKey: String,
        val categoryName: String,
        val spentMinor: Long,
        val limitMinor: Long,
        val currency: String,
    ) : NotificationEvent {
        override val type: NotificationType = NotificationType.BUDGET_EXCEEDED
        override val destination: NotificationDestination = NotificationDestination.BUDGET
        override val entityId: String get() = budgetId
        override val dedupeKey: String get() = "budget-exceeded:$budgetId:$periodKey"
    }

    /**
     * Credit-card invoice reminder. Dedupe uses profile + due date + offset so a
     * 3-day reminder and a 1-day reminder are distinct, while repeated daily
     * evaluations for the same offset are suppressed.
     *
     * [outstandingMinor] is optional because T14 may not know a server-side
     * bill amount; the notification then omits the amount.
     */
    data class InvoiceDue(
        val profileId: String,
        val profileName: String,
        val dueDate: LocalDate,
        val daysUntil: Int,
        val outstandingMinor: Long? = null,
        val currency: String? = null,
    ) : NotificationEvent {
        override val type: NotificationType = NotificationType.INVOICE_DUE
        override val destination: NotificationDestination = NotificationDestination.INVOICE
        override val entityId: String get() = profileId
        override val dedupeKey: String get() = "invoice-due:$profileId:$dueDate:$daysUntil"
    }

    /**
     * One or more items entered the review queue. T06 may aggregate an import by
     * reusing a batch id as [reviewItemId] and setting [pendingCount].
     */
    data class ReviewAdded(
        val reviewItemId: String,
        val merchantLabel: String? = null,
        val pendingCount: Int = 1,
    ) : NotificationEvent {
        override val type: NotificationType = NotificationType.REVIEW_ADDED
        override val destination: NotificationDestination = NotificationDestination.REVIEW
        override val entityId: String get() = reviewItemId
        override val dedupeKey: String get() = "review-added:$reviewItemId"
        override val aggregateCount: Int get() = pendingCount.coerceAtLeast(1)
    }

    /** Parsing failed and the message needs manual review. */
    data class ParserFailure(
        val reviewItemId: String,
        val pendingCount: Int = 1,
    ) : NotificationEvent {
        override val type: NotificationType = NotificationType.PARSER_FAILURE
        override val destination: NotificationDestination =
            NotificationDestination.REVIEW_FAILURE
        override val entityId: String get() = reviewItemId
        override val dedupeKey: String get() = "parser-failure:$reviewItemId"
        override val aggregateCount: Int get() = pendingCount.coerceAtLeast(1)
    }

    /**
     * A card/profile was auto-created. [profileName] is the user-facing name
     * chosen by T05; last-4 is intentionally not part of this payload.
     */
    data class NewCardDetected(
        val profileId: String,
        val profileName: String,
        val bankName: String? = null,
    ) : NotificationEvent {
        override val type: NotificationType = NotificationType.NEW_CARD
        override val destination: NotificationDestination = NotificationDestination.NEW_CARD
        override val entityId: String get() = profileId
        override val dedupeKey: String get() = "new-card:$profileId"
    }
}

/**
 * Stable notification ids. Using the dedupe identity means a re-evaluation
 * replaces the existing notification instead of stacking duplicates, and a new
 * period gets a new id.
 */
object NotificationIdentity {

    fun notificationId(dedupeKey: String): Int = dedupeKey.hashCode() and 0x7fffffff
}
