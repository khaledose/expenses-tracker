package com.expensetracker.notifications

import com.expensetracker.domain.events.ProfileCreatedEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationProfileEventSinkTest {

    @Test
    fun profileEventMapsToNewCardNotification() = runBlocking {
        val notifier = RecordingNewCardNotifier()
        val sink = NotificationProfileEventSink(notifier)

        sink.onProfileCreated(
            ProfileCreatedEvent(
                profileId = "profile-1",
                bankId = "auto-bank",
                bankName = "OTHERBANK",
                profileName = "OTHERBANK 4017",
                autoCreatedBank = true,
            ),
        )

        assertEquals(
            RecordedCard(
                profileId = "profile-1",
                profileName = "OTHERBANK 4017",
                bankName = "OTHERBANK",
            ),
            notifier.calls.single(),
        )
    }

    @Test
    fun payloadDoesNotCarrySmsFields() {
        val event = ProfileCreatedEvent(
            profileId = "profile-1",
            bankId = null,
            bankName = "CIB",
            profileName = "CIB 4017",
            autoCreatedBank = false,
        )
        // The event type has no body/sender/last4 fields; this guard documents
        // the privacy contract and fails if someone adds one later.
        assertEquals(
            listOf("autoCreatedBank", "bankId", "bankName", "profileId", "profileName"),
            event::class.java.declaredFields
                .filterNot { it.isSynthetic || it.name.startsWith("$") }
                .map { it.name }
                .sorted(),
        )
        assertNull(event.bankId)
    }

    private data class RecordedCard(
        val profileId: String,
        val profileName: String,
        val bankName: String?,
    )

    private class RecordingNewCardNotifier : NewCardNotifier {
        val calls = mutableListOf<RecordedCard>()

        override suspend fun notifyNewCardDetected(
            profileId: String,
            profileName: String,
            bankName: String?,
        ): Boolean {
            calls += RecordedCard(profileId, profileName, bankName)
            return true
        }
    }
}
