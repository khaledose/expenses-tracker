package com.expensetracker.notifications

import android.app.NotificationManager
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NotificationChannelsTest {

    private lateinit var context: Context
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        manager = context.getSystemService(NotificationManager::class.java)
    }

    @Test
    fun everyTypeGetsADefaultImportanceChannelWithNameAndDescription() {
        NotificationChannels.createAll(context)

        NotificationType.entries.forEach { type ->
            val channel = manager.getNotificationChannel(type.channelId)
            assertNotNull("missing channel ${type.channelId}", channel)
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
            assertTrue(channel.name.toString().isNotBlank())
            assertTrue(channel.description.toString().isNotBlank())
            assertTrue(channel.canShowBadge())
        }
    }

    @Test
    fun channelIdsAreUniqueAndStable() {
        assertEquals(
            NotificationType.entries.size,
            NotificationType.entries.map { it.channelId }.toSet().size,
        )
        assertEquals("budget_near_limit", NotificationType.BUDGET_NEAR_LIMIT.channelId)
        assertEquals("budget_exceeded", NotificationType.BUDGET_EXCEEDED.channelId)
        assertEquals("invoice_due", NotificationType.INVOICE_DUE.channelId)
        assertEquals("review_added", NotificationType.REVIEW_ADDED.channelId)
        assertEquals("parser_failure", NotificationType.PARSER_FAILURE.channelId)
        assertEquals("new_card", NotificationType.NEW_CARD.channelId)
    }

    @Test
    fun creationIsIdempotent() {
        NotificationChannels.createAll(context)
        NotificationChannels.createAll(context)

        assertEquals(
            NotificationType.entries.size,
            manager.notificationChannels.size,
        )
    }
}
