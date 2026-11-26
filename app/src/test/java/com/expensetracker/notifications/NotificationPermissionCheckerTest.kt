package com.expensetracker.notifications

import android.Manifest
import android.app.Application
import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationPermissionCheckerTest {

    @Test
    fun deniedWhenPostNotificationsHasNotBeenGranted() {
        val context = RuntimeEnvironment.getApplication()
        assertFalse(AndroidNotificationPermissionChecker(context).isGranted())
    }

    @Test
    fun grantedWhenPostNotificationsIsGranted() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context as Application).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS,
        )

        assertTrue(AndroidNotificationPermissionChecker(context).isGranted())
    }

    @Test
    @Config(sdk = [32])
    fun preAndroid13NeedsNoRuntimePermission() {
        val context = RuntimeEnvironment.getApplication()
        assertTrue(AndroidNotificationPermissionChecker(context).isGranted())
    }

    @Test
    fun deniedWhenAppNotificationsAreBlockedEvenIfPermissionExists() {
        val context = RuntimeEnvironment.getApplication() as Application
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(false)

        assertFalse(AndroidNotificationPermissionChecker(context).isGranted())
    }
}
