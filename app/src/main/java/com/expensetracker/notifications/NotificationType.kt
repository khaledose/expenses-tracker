package com.expensetracker.notifications

import androidx.annotation.StringRes
import com.expensetracker.R

/**
 * One Android notification channel per user-visible event type. The channel
 * ids are stable: renaming them would create duplicate channels on upgrade and
 * lose the user's per-channel settings.
 *
 * [channelNameRes] and [channelDescriptionRes] are also read by the channel
 * configuration test so every type has a human-readable name and description.
 */
enum class NotificationType(
    val channelId: String,
    @StringRes val channelNameRes: Int,
    @StringRes val channelDescriptionRes: Int,
) {
    BUDGET_NEAR_LIMIT(
        channelId = "budget_near_limit",
        channelNameRes = R.string.notification_channel_budget_near_limit_name,
        channelDescriptionRes = R.string.notification_channel_budget_near_limit_description,
    ),
    BUDGET_EXCEEDED(
        channelId = "budget_exceeded",
        channelNameRes = R.string.notification_channel_budget_exceeded_name,
        channelDescriptionRes = R.string.notification_channel_budget_exceeded_description,
    ),
    INVOICE_DUE(
        channelId = "invoice_due",
        channelNameRes = R.string.notification_channel_invoice_due_name,
        channelDescriptionRes = R.string.notification_channel_invoice_due_description,
    ),
    REVIEW_ADDED(
        channelId = "review_added",
        channelNameRes = R.string.notification_channel_review_added_name,
        channelDescriptionRes = R.string.notification_channel_review_added_description,
    ),
    PARSER_FAILURE(
        channelId = "parser_failure",
        channelNameRes = R.string.notification_channel_parser_failure_name,
        channelDescriptionRes = R.string.notification_channel_parser_failure_description,
    ),
    NEW_CARD(
        channelId = "new_card",
        channelNameRes = R.string.notification_channel_new_card_name,
        channelDescriptionRes = R.string.notification_channel_new_card_description,
    ),
}
