package com.expensetracker.ingest

import android.content.ComponentName
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SmsReceiverManifestTest {

    @Test
    fun receiverIsExportedButOnlyTheSystemCanBroadcast() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getReceiverInfo(
            ComponentName(context, SmsReceiver::class.java),
            PackageManager.GET_META_DATA,
        )

        assertTrue(info.exported)
        assertEquals("android.permission.BROADCAST_SMS", info.permission)
    }

    @Test
    fun receiveAndReadSmsAreRequested() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val permissions = info.requestedPermissions?.toSet().orEmpty()

        assertTrue("android.permission.RECEIVE_SMS" in permissions)
        // Optional inbox import: requested at runtime only when the user asks
        // to import existing messages.
        assertTrue("android.permission.READ_SMS" in permissions)
        assertFalse("android.permission.SEND_SMS" in permissions)
    }
}
