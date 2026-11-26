package com.expensetracker.notifications

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device check for the T14 invoice payload: the invoice channel exists and the
 * real notifier can post parsed profile/date fields. No SMS body, sender, or
 * card last-4 is part of the content.
 */
@RunWith(AndroidJUnit4::class)
class InvoiceNotificationPostInstrumentationTest {

    @Test
    fun invoiceChannelAndReminderPostWorkOnDevice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }

        NotificationChannels.createAll(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        assertNotNull(
            "missing invoice channel",
            manager.getNotificationChannel(NotificationType.INVOICE_DUE.channelId),
        )

        val content = NotificationContent(
            type = NotificationType.INVOICE_DUE,
            title = "Invoice due in 3 days",
            body = "CIB Credit is due on 15 Dec 2026.",
            destination = NotificationDestination.INVOICE,
            entityId = "profile-instrumentation",
            notificationId = 4343,
        )
        val notifier = AndroidNotifier(
            context,
            AndroidNotificationPermissionChecker(context),
        )

        try {
            assertTrue(notifier.post(content))
            if (!awaitNotification(manager, content.notificationId)) {
                fail(
                    buildString {
                        append("invoice notification ${content.notificationId} not active; ")
                        append(
                            "channelBlocked=" +
                                (manager.getNotificationChannel(
                                    NotificationType.INVOICE_DUE.channelId,
                                )?.importance == NotificationManager.IMPORTANCE_NONE) + ", ",
                        )
                        append(
                            "appNotificationsEnabled=" +
                                NotificationManagerCompat.from(context)
                                    .areNotificationsEnabled(),
                        )
                    },
                )
            }
        } finally {
            manager.cancel(content.notificationId)
        }
    }

    private fun awaitNotification(
        manager: NotificationManager,
        notificationId: Int,
        timeoutMs: Long = 3_000,
        intervalMs: Long = 120,
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        do {
            if (manager.activeNotifications.any { it.id == notificationId }) return true
            Thread.sleep(intervalMs)
        } while (SystemClock.elapsedRealtime() < deadline)
        return manager.activeNotifications.any { it.id == notificationId }
    }
}
