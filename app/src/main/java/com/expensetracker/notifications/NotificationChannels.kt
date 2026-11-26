package com.expensetracker.notifications

import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import android.content.Context

/**
 * Creates every notification channel declared in [NotificationType].
 *
 * `createNotificationChannel` is idempotent, so this runs on every process
 * start without resetting user choices. Channel importance is deliberately
 * `DEFAULT` (not `HIGH`): these are reminders and status updates, not alarms.
 */
object NotificationChannels {

    fun createAll(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        NotificationType.entries.forEach { type ->
            manager.createNotificationChannel(channelFor(context, type))
        }
    }

    fun channelFor(context: Context, type: NotificationType): NotificationChannelCompat =
        NotificationChannelCompat.Builder(
            type.channelId,
            NotificationManagerCompat.IMPORTANCE_DEFAULT,
        )
            .setName(context.getString(type.channelNameRes))
            .setDescription(context.getString(type.channelDescriptionRes))
            .setShowBadge(true)
            .build()
}
