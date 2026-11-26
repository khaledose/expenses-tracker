package com.expensetracker.notifications

import android.content.Context
import android.content.pm.PackageManager
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NotificationManifestTest {

    @Test
    fun postNotificationsIsDeclaredForAndroid13() {
        val context = RuntimeEnvironment.getApplication() as Context
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val permissions = info.requestedPermissions?.toSet().orEmpty()

        assertTrue("android.permission.POST_NOTIFICATIONS" in permissions)
    }
}
