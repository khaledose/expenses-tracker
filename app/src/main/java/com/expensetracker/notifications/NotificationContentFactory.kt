package com.expensetracker.notifications

import android.content.Context
import com.expensetracker.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns a typed [NotificationEvent] into channel-appropriate copy. All strings
 * come from resources, and only parsed fields (category/profile names, amounts,
 * dates, ids) are interpolated. There is no raw SMS body anywhere in the input
 * type or in this factory.
 */
@Singleton
class NotificationContentFactory @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun create(event: NotificationEvent): NotificationContent {
        val resources = context.resources
        val (title, body) = when (event) {
            is NotificationEvent.BudgetNearLimit -> {
                resources.getString(
                    R.string.notification_budget_near_limit_title,
                    event.categoryName,
                ) to resources.getString(
                    R.string.notification_budget_near_limit_body,
                    NotificationText.formatMoney(event.spentMinor, event.currency),
                    NotificationText.formatMoney(event.limitMinor, event.currency),
                    NotificationText.usedPercent(event.spentMinor, event.limitMinor),
                )
            }

            is NotificationEvent.BudgetExceeded -> {
                resources.getString(
                    R.string.notification_budget_exceeded_title,
                    event.categoryName,
                ) to resources.getString(
                    R.string.notification_budget_exceeded_body,
                    NotificationText.formatMoney(event.spentMinor, event.currency),
                    NotificationText.formatMoney(event.limitMinor, event.currency),
                )
            }

            is NotificationEvent.InvoiceDue -> {
                val title = resources.getQuantityString(
                    R.plurals.notification_invoice_due_title,
                    event.daysUntil,
                    event.daysUntil,
                )
                val date = NotificationText.formatDate(event.dueDate)
                val currency = event.currency
                val outstanding = event.outstandingMinor
                val body = if (outstanding != null && !currency.isNullOrBlank()) {
                    resources.getString(
                        R.string.notification_invoice_due_body_amount,
                        event.profileName,
                        date,
                        NotificationText.formatMoney(outstanding, currency),
                    )
                } else {
                    resources.getString(
                        R.string.notification_invoice_due_body,
                        event.profileName,
                        date,
                    )
                }
                title to body
            }

            is NotificationEvent.ReviewAdded -> {
                val count = event.aggregateCount
                val title = resources.getQuantityString(
                    R.plurals.notification_review_added_title,
                    count,
                    count,
                )
                val body = when {
                    count > 1 -> resources.getQuantityString(
                        R.plurals.notification_review_added_body,
                        count,
                        count,
                    )

                    !event.merchantLabel.isNullOrBlank() -> resources.getString(
                        R.string.notification_review_added_body_merchant,
                        event.merchantLabel,
                    )

                    else -> resources.getString(R.string.notification_review_added_body)
                }
                title to body
            }

            is NotificationEvent.ParserFailure -> {
                val count = event.aggregateCount
                resources.getQuantityString(
                    R.plurals.notification_parser_failure_title,
                    count,
                    count,
                ) to resources.getString(R.string.notification_parser_failure_body)
            }

            is NotificationEvent.NewCardDetected -> {
                resources.getString(R.string.notification_new_card_title) to resources.getString(
                    R.string.notification_new_card_body,
                    event.profileName,
                )
            }
        }

        return NotificationContent(
            type = event.type,
            title = title,
            body = body,
            destination = event.destination,
            entityId = event.entityId,
            notificationId = NotificationIdentity.notificationId(event.dedupeKey),
        )
    }
}
