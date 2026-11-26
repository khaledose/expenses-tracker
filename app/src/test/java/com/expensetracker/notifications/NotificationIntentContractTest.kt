package com.expensetracker.notifications

import android.content.Context
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NotificationIntentContractTest {

    @Test
    fun intentRoundTripsDestinationAndEntity() {
        val context = RuntimeEnvironment.getApplication() as Context
        val intent = NotificationIntentContract.createIntent(
            context = context,
            destination = NotificationDestination.REVIEW_FAILURE,
            entityId = "review-9",
        )

        assertEquals(
            NotificationTarget(NotificationDestination.REVIEW_FAILURE, "review-9"),
            NotificationIntentContract.readTarget(intent),
        )
        assertEquals(NotificationIntentContract.ACTION_OPEN_NOTIFICATION, intent.action)
    }

    @Test
    fun pendingIntentKeepsTheTarget() {
        val context = RuntimeEnvironment.getApplication() as Context
        val pending = NotificationIntentContract.createPendingIntent(
            context = context,
            destination = NotificationDestination.INVOICE,
            entityId = "profile-3",
            requestCode = 77,
        )

        val saved = shadowOf(pending).savedIntent
        assertEquals(
            NotificationTarget(NotificationDestination.INVOICE, "profile-3"),
            NotificationIntentContract.readTarget(saved),
        )
    }

    @Test
    fun unknownOrMissingDestinationIsIgnored() {
        assertNull(NotificationIntentContract.readTarget(null))
        assertNull(NotificationIntentContract.readTarget(Intent()))

        val stale = Intent().apply {
            putExtra(NotificationIntentContract.EXTRA_DESTINATION, "REMOVED_DESTINATION")
            putExtra(NotificationIntentContract.EXTRA_ENTITY_ID, "x")
        }
        assertNull(NotificationIntentContract.readTarget(stale))
    }

    @Test
    fun blankEntityIdIsDroppedInsteadOfCrashing() {
        val intent = Intent().apply {
            putExtra(NotificationIntentContract.EXTRA_DESTINATION, "BUDGET")
            putExtra(NotificationIntentContract.EXTRA_ENTITY_ID, "   ")
        }

        assertEquals(
            NotificationTarget(NotificationDestination.BUDGET, entityId = null),
            NotificationIntentContract.readTarget(intent),
        )
    }
}
