package com.expensetracker.notifications

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Runtime notification permission probe.
 *
 * Android 13 (API 33) introduced the `POST_NOTIFICATIONS` runtime permission.
 * Before that the permission is install-time, but the user can still block the
 * app's notifications in system settings, which
 * `NotificationManagerCompat.areNotificationsEnabled()` reports.
 *
 * The actual permission request UI belongs to the Notifications settings page
 * (T16). T08 only declares the permission and refuses to post when it is denied.
 */
interface NotificationPermissionChecker {
    fun isGranted(): Boolean
}

class AndroidNotificationPermissionChecker @Inject constructor(
    @ApplicationContext context: Context,
) : NotificationPermissionChecker {

    private val appContext = context.applicationContext

    override fun isGranted(): Boolean {
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
            return false
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }
}
