package com.expensetracker.notifications

/**
 * Narrow seam between ingestion's profile events and the notification layer.
 *
 * Keeping this interface separate from [NotificationCoordinator] lets
 * [com.expensetracker.notifications.NotificationProfileEventSink] be tested
 * without a live DataStore, permission checker, or Android notifier.
 */
interface NewCardNotifier {
    suspend fun notifyNewCardDetected(
        profileId: String,
        profileName: String,
        bankName: String? = null,
    ): Boolean
}
