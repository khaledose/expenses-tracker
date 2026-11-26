package com.expensetracker.notifications

import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import com.expensetracker.MainActivity

/**
 * Screens a notification tap can open. The app shell (T07) owns the actual
 * navigation; T08 only writes these values into the launching intent.
 *
 * A later task reads the target with [NotificationIntentContract.readTarget]
 * from `MainActivity.onCreate` / `onNewIntent` and routes:
 *
 * - [NEW_CARD] -> the profile editor for `entityId` (profile id)
 * - [REVIEW] -> the review detail for `entityId` (review item id)
 * - [REVIEW_FAILURE] -> the review failure list/detail for `entityId`
 * - [BUDGET] -> the budget detail for `entityId` (budget id)
 * - [INVOICE] -> the invoice/profile surface for `entityId` (profile id)
 *
 * [entityId] is always a local, non-secret identifier. No raw SMS text, sender,
 * amount, or last-4 ever crosses this contract.
 */
enum class NotificationDestination {
    NEW_CARD,
    REVIEW,
    REVIEW_FAILURE,
    BUDGET,
    INVOICE,
}

/** Parsed deep-link target returned by [NotificationIntentContract.readTarget]. */
data class NotificationTarget(
    val destination: NotificationDestination,
    val entityId: String?,
)

/**
 * The intent-extras contract shared by [AndroidNotifier] and the app shell.
 *
 * Use [createIntent] from the notification builder and [readTarget] from the
 * activity. [readTarget] tolerates null intents, missing extras, and unknown
 * destination names by returning `null`, so an old pending intent created by a
 * previous app version can never crash the shell.
 */
object NotificationIntentContract {

    const val ACTION_OPEN_NOTIFICATION: String =
        "com.expensetracker.action.OPEN_NOTIFICATION"

    const val EXTRA_DESTINATION: String =
        "com.expensetracker.extra.NOTIFICATION_DESTINATION"

    const val EXTRA_ENTITY_ID: String =
        "com.expensetracker.extra.NOTIFICATION_ENTITY_ID"

    fun createIntent(
        context: Context,
        destination: NotificationDestination,
        entityId: String,
    ): Intent = Intent(context, MainActivity::class.java).apply {
        action = ACTION_OPEN_NOTIFICATION
        // SINGLE_TOP + CLEAR_TOP deliver the tap to an existing activity through
        // onNewIntent instead of stacking duplicate activities.
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_DESTINATION, destination.name)
        putExtra(EXTRA_ENTITY_ID, entityId)
    }

    fun createPendingIntent(
        context: Context,
        destination: NotificationDestination,
        entityId: String,
        requestCode: Int,
    ): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        createIntent(context, destination, entityId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun readTarget(intent: Intent?): NotificationTarget? {
        val rawDestination = intent?.getStringExtra(EXTRA_DESTINATION) ?: return null
        val destination = NotificationDestination.entries.firstOrNull {
            it.name == rawDestination
        } ?: return null
        val entityId = intent.getStringExtra(EXTRA_ENTITY_ID)?.takeIf { it.isNotBlank() }
        return NotificationTarget(destination = destination, entityId = entityId)
    }
}
