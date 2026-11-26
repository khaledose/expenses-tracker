package com.expensetracker.notifications

import com.expensetracker.domain.events.ProfileCreatedEvent
import com.expensetracker.domain.events.ProfileEventSink
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges an auto-created profile event to the "New card detected"
 * notification. The payload contains only the profile/bank display names and
 * ids; ingestion never passes the SMS body, sender, or last-4 here.
 *
 * Notification failures are already swallowed by the coordinator, and the
 * ingestion call site additionally treats this sink as best-effort.
 */
@Singleton
class NotificationProfileEventSink @Inject constructor(
    private val notifier: NewCardNotifier,
) : ProfileEventSink {

    override suspend fun onProfileCreated(event: ProfileCreatedEvent) {
        notifier.notifyNewCardDetected(
            profileId = event.profileId,
            profileName = event.profileName,
            bankName = event.bankName,
        )
    }
}
