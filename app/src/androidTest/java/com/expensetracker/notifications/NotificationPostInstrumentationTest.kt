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
 * Device smoke for T08: channels are created idempotently, the runtime
 * permission is observable, and a notification can actually be posted through
 * the real `Notifier`. The test grants `POST_NOTIFICATIONS` itself so the
 * emulator smoke does not depend on a UI flow (T16 owns the settings screen).
 *
 * `activeNotifications` is not guaranteed to reflect a post synchronously on a
 * software-rendered emulator, so the assertion polls briefly before failing.
 */
@RunWith(AndroidJUnit4::class)
class NotificationPostInstrumentationTest {

    @Test
    fun channelPermissionAndPostWorkOnDevice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }

        NotificationChannels.createAll(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        NotificationType.entries.forEach { type ->
            assertNotNull(
                "missing channel ${type.channelId}",
                manager.getNotificationChannel(type.channelId),
            )
        }

        val checker = AndroidNotificationPermissionChecker(context)
        assertTrue(checker.isGranted())

        val content = NotificationContent(
            type = NotificationType.BUDGET_EXCEEDED,
            title = "Budget exceeded",
            body = "EGP 1,200.00 of EGP 1,000.00 used.",
            destination = NotificationDestination.BUDGET,
            entityId = "budget-instrumentation",
            notificationId = 4242,
        )
        val notifier = AndroidNotifier(context, checker)

        try {
            assertTrue(notifier.post(content))
            if (!awaitNotification(manager, content.notificationId)) {
                val channel = manager.getNotificationChannel(content.type.channelId)
                fail(
                    buildString {
                        append("notification ${content.notificationId} not active after 3s; ")
                        append("permissionGranted=${checker.isGranted()}, ")
                        append(
                            "appNotificationsEnabled=" +
                                NotificationManagerCompat.from(context)
                                    .areNotificationsEnabled() + ", ",
                        )
                        append("channel=${content.type.channelId}, ")
                        append("channelImportance=${channel?.importance}, ")
                        append("channelBlocked=${channel?.importance == NotificationManager.IMPORTANCE_NONE}, ")
                        append("activeIds=${manager.activeNotifications.map { it.id }}")
                    },
                )
            }
        } finally {
            manager.cancel(content.notificationId)
        }
    }

    /**
     * Polls for up to 25 x 120 ms (~3 s) because the notification service may
     * publish asynchronously on slow/emulated devices. The first check is
     * immediate, so a healthy device still finishes the assertion instantly.
     */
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
