package com.expensetracker.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class AndroidNotifierTest {

    private lateinit var context: Context
    private lateinit var manager: NotificationManager
    private lateinit var permissionChecker: FakeNotificationPermissionChecker

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        manager = context.getSystemService(NotificationManager::class.java)
        permissionChecker = FakeNotificationPermissionChecker(granted = true)
    }

    @Test
    fun postsOnTheEventChannelWithParsedCopy() {
        val notifier = AndroidNotifier(context, permissionChecker)
        val content = content(type = NotificationType.BUDGET_EXCEEDED)

        assertTrue(notifier.post(content))

        val active = manager.activeNotifications.single { it.id == content.notificationId }
        assertEquals(NotificationType.BUDGET_EXCEEDED.channelId, active.notification.channelId)
        assertEquals(content.title, active.notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(content.body, active.notification.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(active.notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertNotNull(active.notification.contentIntent)
    }

    @Test
    fun deniedPermissionReturnsFalseAndPostsNothing() {
        permissionChecker.granted = false
        val notifier = AndroidNotifier(context, permissionChecker)

        assertFalse(notifier.post(content(type = NotificationType.REVIEW_ADDED)))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun deepLinkExtrasCarryDestinationAndEntityOnly() {
        val notifier = AndroidNotifier(context, permissionChecker)
        val content = content(
            type = NotificationType.NEW_CARD,
            destination = NotificationDestination.NEW_CARD,
            entityId = "profile-42",
        )

        notifier.post(content)

        val active = manager.activeNotifications.single { it.id == content.notificationId }
        val savedIntent = org.robolectric.Shadows.shadowOf(active.notification.contentIntent).savedIntent
        val target = NotificationIntentContract.readTarget(savedIntent)
        assertEquals(NotificationTarget(NotificationDestination.NEW_CARD, "profile-42"), target)
        assertEquals(
            setOf(
                NotificationIntentContract.EXTRA_DESTINATION,
                NotificationIntentContract.EXTRA_ENTITY_ID,
            ),
            savedIntent.extras?.keySet().orEmpty(),
        )
    }

    @Test
    fun notificationUsesMonochromeSmallIcon() {
        val notifier = AndroidNotifier(context, permissionChecker)
        val notification = notifier.buildNotification(content(type = NotificationType.INVOICE_DUE))

        assertEquals(com.expensetracker.R.drawable.ic_notification, notification.smallIcon.resId)
    }

    private fun content(
        type: NotificationType,
        destination: NotificationDestination = NotificationDestination.BUDGET,
        entityId: String = "entity-1",
    ): NotificationContent = NotificationContent(
        type = type,
        title = "Parsed title",
        body = "Parsed body with EGP 82.00",
        destination = destination,
        entityId = entityId,
        notificationId = NotificationIdentity.notificationId("$type:$entityId"),
    )
}
