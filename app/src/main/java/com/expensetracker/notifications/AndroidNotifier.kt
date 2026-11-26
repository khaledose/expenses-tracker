package com.expensetracker.notifications

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.expensetracker.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `NotificationCompat` poster. No custom RemoteViews, no foreground service.
 *
 * Permission is checked twice: [NotificationCoordinator] checks before consuming
 * a dedupe key, and this class checks again defensively and converts a
 * `SecurityException` into `false`. A denied permission therefore never crashes
 * ingestion or the daily worker.
 */
@Singleton
class AndroidNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionChecker: NotificationPermissionChecker,
) : Notifier {

    private val manager = NotificationManagerCompat.from(context)

    override fun post(content: NotificationContent): Boolean {
        if (!permissionChecker.isGranted()) return false
        return try {
            manager.notify(content.notificationId, buildNotification(content))
            true
        } catch (_: SecurityException) {
            // Permission revoked between the check and notify(), or a vendor
            // policy blocks the channel. Never crash the caller.
            false
        }
    }

    internal fun buildNotification(content: NotificationContent): Notification {
        val contentIntent = NotificationIntentContract.createPendingIntent(
            context = context,
            destination = content.destination,
            entityId = content.entityId,
            requestCode = content.notificationId,
        )
        return NotificationCompat.Builder(context, content.type.channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.body))
            .setCategory(categoryFor(content.type))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun categoryFor(type: NotificationType): String = when (type) {
        NotificationType.BUDGET_NEAR_LIMIT,
        NotificationType.BUDGET_EXCEEDED,
        NotificationType.NEW_CARD,
        -> NotificationCompat.CATEGORY_STATUS

        NotificationType.INVOICE_DUE -> NotificationCompat.CATEGORY_REMINDER

        NotificationType.REVIEW_ADDED -> NotificationCompat.CATEGORY_MESSAGE

        NotificationType.PARSER_FAILURE -> NotificationCompat.CATEGORY_ERROR
    }
}
