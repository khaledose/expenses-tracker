package com.expensetracker.notifications

/**
 * Everything [Notifier] needs to post one notification. Built by
 * [NotificationContentFactory] from a [NotificationEvent], so the Android layer
 * never sees raw SMS text or settings.
 */
data class NotificationContent(
    val type: NotificationType,
    val title: String,
    val body: String,
    val destination: NotificationDestination,
    val entityId: String,
    val notificationId: Int,
)

/**
 * Posts a notification. Implementations must be safe to call when the user has
 * denied `POST_NOTIFICATIONS` or disabled app notifications: they return
 * `false` instead of throwing or crashing.
 */
interface Notifier {
    fun post(content: NotificationContent): Boolean
}
