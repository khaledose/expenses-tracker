package com.expensetracker.ui.profiles

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Copy for the Banks & profiles surface, kept in one place for tests. */
object ProfilesText {
    const val TITLE: String = "Banks & profiles"
    const val ADD_PROFILE: String = "Add profile"
    const val SUPPORT: String =
        "Sender IDs route bank SMS. Profiles group the cards and accounts they belong to."
    const val AUTO_CREATED: String = "Auto-created"
    const val NEEDS_SETUP: String = "Needs setup"
    const val UNASSIGNED: String = "Unassigned"
    const val NO_BANKS: String =
        "No banks yet. A bank appears when a financial SMS from it is recognized."
    const val NO_SENDERS: String = "No sender IDs"
    const val NO_BANK: String = "No bank"
    const val CASH_SUPPORT: String = "Built-in profile"
    const val CASH_LOCKED: String = "Cash is built in. Only its name can be changed."
    const val PROFILE_NAME_LABEL: String = "Name"
    const val PROFILE_TYPE_LABEL: String = "Type"
    const val PROFILE_BANK_LABEL: String = "Bank"
    const val PROFILE_LAST4_LABEL: String = "Last 4 digits"
    const val CLOSING_DAY_LABEL: String = "Closing day"
    const val DUE_DAY_LABEL: String = "Due day"
    const val BANK_NAME_LABEL: String = "Bank name"
    const val SENDER_LABEL: String = "Sender ID"
    const val SENDER_INPUT_LABEL: String = "Add a sender ID"
    const val ADD_SENDER: String = "Add"
    const val CHOOSE_FROM_INBOX: String = "Choose from inbox"
    const val SENDERS_SECTION: String = "SMS sender IDs"
    const val SENDERS_SUPPORT: String =
        "Matched to this bank; unique across banks."
    const val SAVE: String = "Save changes"
    const val SAVING: String = "Saving…"
    const val DELETE_PROFILE: String = "Delete profile"
    const val MERGE_PROFILE: String = "Merge into another profile"
    const val DELETE_BANK: String = "Delete bank"
    const val CANCEL: String = "Cancel"
    const val DELETE: String = "Delete"
    const val MERGE: String = "Merge"
    const val DELETE_PROFILE_TITLE: String = "Delete this profile?"
    const val DELETE_PROFILE_MESSAGE: String =
        "Transactions on this profile move to Unassigned and are queued for sync. " +
            "This cannot be undone."
    const val MERGE_TITLE: String = "Merge this profile?"
    const val MERGE_CONFIRM: String = "Merge profile"
    const val DELETE_BANK_TITLE: String = "Delete this bank?"
    const val DELETE_BANK_MESSAGE: String =
        "Its sender IDs stop routing SMS and the bank is removed. This cannot be undone."

    // Inbox sender picker. The copy intentionally says only sender IDs and
    // dates are read, because the scan never projects the SMS body column.
    const val PICKER_TITLE: String = "Choose a sender"
    const val PICKER_SUPPORT: String =
        "Sender IDs and dates from your SMS inbox. Message text is not read."
    const val PICKER_SEARCH_LABEL: String = "Search senders"
    const val PICKER_EMPTY: String = "No messages in this inbox yet."
    const val PICKER_EMPTY_SUPPORT: String = "Type the sender ID instead."
    const val PICKER_NO_MATCHES: String = "No senders match this search."
    const val PICKER_PERMISSION_DENIED: String =
        "Inbox access wasn't granted. Allow it in app settings, or type the sender ID instead."
    const val PICKER_ERROR: String =
        "Couldn't read the SMS inbox. Type the sender ID instead."
    const val PICKER_PERMISSION_TITLE: String = "Allow inbox access?"
    const val PICKER_PERMISSION_DENIED_TITLE: String = "Inbox access needed"
    const val PICKER_PERMISSION_MESSAGE: String =
        "To list sender IDs, Expenses Tracker reads sender IDs and dates from your " +
            "SMS inbox. It does not read, show, or store message text in this step. " +
            "Nothing leaves your device."
    const val PICKER_ALLOW: String = "Allow inbox access"
    const val PICKER_NOT_NOW: String = "Not now"
    const val PICKER_OPEN_SETTINGS: String = "Open app settings"
    const val PICKER_RETRY: String = "Try again"
    const val PICKER_ALREADY_ADDED: String = "Already in this bank"
    const val PICKER_REFRESH: String = "Refresh senders"

    fun pickerAddLabel(count: Int): String = when (count) {
        0 -> "Add senders"
        1 -> "Add 1 sender"
        else -> "Add $count senders"
    }

    fun pickerUsedBy(bankName: String): String = "Used by $bankName"

    fun pickerTruncated(limit: Int): String =
        "Based on the most recent ${limitLabel(limit)} messages."

    fun channelSummary(count: Int, lastReceivedAt: Instant): String {
        val messages = if (count == 1) "1 message" else "$count messages"
        val date = lastReceivedAt.atZone(PICKER_ZONE).format(PICKER_DATE)
        return "$messages · last $date"
    }

    private fun limitLabel(limit: Int): String =
        String.format(Locale.US, "%,d", limit)

    private val PICKER_ZONE: ZoneId = ZoneId.of("Africa/Cairo")
    private val PICKER_DATE: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    fun unassignedSummary(count: Int): String = if (count == 1) {

        "1 transaction without a profile"
    } else {
        "$count transactions without a profile"
    }

    fun bankProfileCount(count: Int): String = if (count == 1) {
        "1 profile uses this bank."
    } else {
        "$count profiles use this bank."
    }

    fun bankDeleteBlocked(count: Int): String = if (count == 1) {
        "This bank has 1 profile. Move or delete that profile before deleting the bank."
    } else {
        "This bank has $count profiles. Move or delete them before deleting the bank."
    }

    fun mergeMessage(sourceName: String): String =
        "Transactions move to the chosen profile and are queued for sync. " +
            "$sourceName is removed."
}
