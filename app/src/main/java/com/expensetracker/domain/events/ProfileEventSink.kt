package com.expensetracker.domain.events

/**
 * Notification seam for profile lifecycle events. T08 binds channels and
 * permission handling later; ingestion only emits the event.
 *
 * The payload deliberately contains no SMS body, sender id, or raw address so
 * an event can never leak message content into logs or notifications.
 */
interface ProfileEventSink {
    suspend fun onProfileCreated(event: ProfileCreatedEvent)
}

/** A card/account profile was auto-created during ingestion. */
data class ProfileCreatedEvent(
    val profileId: String,
    val bankId: String?,
    val bankName: String,
    val profileName: String,
    val autoCreatedBank: Boolean,
)

/** Default binding until T08 installs real notification delivery. */
object NoOpProfileEventSink : ProfileEventSink {
    override suspend fun onProfileCreated(event: ProfileCreatedEvent) = Unit
}
