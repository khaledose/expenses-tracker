package com.expensetracker.ui.profiles

import com.expensetracker.domain.model.ProfileGroupType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Copy for the Profiles surface, kept in one place for tests. */
object ProfilesText {
    const val TITLE: String = "Profiles"
    const val ADD_PROFILE: String = "Add profile"
    const val ADD_WALLET: String = "Add wallet"
    const val EDIT_PROFILE: String = "Edit profile"
    const val EDIT_WALLET: String = "Edit wallet"
    const val EDIT: String = "Edit"
    const val AUTO_CREATED: String = "Auto-created"
    const val NEEDS_SETUP: String = "Needs setup"
    const val NO_PROFILES_TITLE: String = "No profiles yet"
    const val NO_PROFILES: String =
        "Create a profile to group the cards and wallets you use."
    const val NO_WALLETS: String =
        "No wallets yet. Use + to add the first card or wallet."
    const val NO_SENDER: String = "No sender ID"
    const val NOT_USED_FOR_CASH: String = "Not used for Cash"
    const val CASH_LOCKED: String = "Cash is built in. Its type cannot be changed."
    const val CASH_WALLET_LOCKED: String = "Cash wallets are always Cash."

    // Detail value rows, in the fixed order the surface uses.
    const val PROFILE_NAME_LABEL: String = "Profile name"
    const val PROFILE_TYPE_LABEL: String = "Type"
    const val SENDER_ID_LABEL: String = "Sender ID"
    const val SENDER_SUPPORT: String =
        "One sender ID per profile. It must be unique across profiles and wallet overrides."

    const val GROUP_NAME_LABEL: String = "Profile name"
    const val GROUP_TYPE_LABEL: String = "Type"
    const val WALLET_NAME_LABEL: String = "Wallet name"
    const val WALLET_TYPE_LABEL: String = "Type"
    const val WALLET_TYPE_SUPPORT: String = "Filtered by the profile this wallet belongs to."
    const val PROFILE_LAST4_LABEL: String = "Last 4 digits"
    const val PROFILE_LAST4_SUPPORT: String = "Optional. Four digits, shown as •••• 1234."
    const val CYCLE_START_LABEL: String = "Cycle start day"
    const val CYCLE_START_SUPPORT: String = "1–31. Short months use their last day."
    const val CYCLE_LENGTH_LABEL: String = "Cycle length (days)"
    const val CYCLE_LENGTH_SUPPORT: String = "1–60 days."
    const val BILLING_SECTION: String = "Billing cycle"
    const val BILLING_SUPPORT: String =
        "The cycle starts monthly from this day. Its end date is the due date."
    const val CYCLE_START_REQUIRED: String = "Enter a cycle start day from 1 to 31."
    const val CYCLE_LENGTH_REQUIRED: String = "Enter a cycle length from 1 to 60 days."
    const val NOT_SET: String = "Not set"
    const val SENDER_INPUT_LABEL: String = "Add a sender ID"
    const val ADD_SENDER: String = "Add"
    const val CHOOSE_FROM_INBOX: String = "Choose from inbox"
    const val OVERRIDE_SECTION: String = "Sender override"
    const val OVERRIDE_SUPPORT: String =
        "Optional. This wallet's sender wins over the profile's sender ID."
    const val OVERRIDE_INPUT_LABEL: String = "Add an override sender"
    const val REMOVE: String = "Remove"
    const val SAVE: String = "Save changes"
    const val SAVING: String = "Saving…"
    const val DELETE_PROFILE: String = "Delete profile"
    const val DELETE_WALLET: String = "Delete wallet"
    const val MERGE_WALLET: String = "Merge into another wallet"
    const val CANCEL: String = "Cancel"
    const val DELETE: String = "Delete"
    const val MERGE: String = "Merge"
    const val DELETE_PROFILE_TITLE: String = "Delete this profile?"
    const val DELETE_PROFILE_MESSAGE: String =
        "This removes the profile and stops routing its sender ID. " +
            "Delete or move its wallets first."
    const val DELETE_WALLET_TITLE: String = "Delete this wallet?"
    const val DELETE_WALLET_MESSAGE: String =
        "Transactions on this wallet move to Unassigned and are queued for sync. " +
            "This cannot be undone."
    const val MERGE_TITLE: String = "Merge this wallet?"
    const val NO_MERGE_TARGETS: String =
        "Add another wallet to this profile first, then merge into it."

    // Inbox sender picker. The copy intentionally says only sender IDs and
    // dates are read, because the scan never projects the SMS body column.
    const val PICKER_TITLE: String = "Choose a sender"
    const val PICKER_OVERRIDE_TITLE: String = "Choose an override sender"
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
    const val PICKER_ALREADY_ADDED: String = "Already added"
    const val PICKER_REFRESH: String = "Refresh senders"

    fun profileGroupTypeLabel(type: ProfileGroupType): String = when (type) {
        ProfileGroupType.CASH -> "Cash"
        ProfileGroupType.BANK -> "Bank"
        ProfileGroupType.MOBILE_WALLET -> "Mobile wallet"
        ProfileGroupType.OTHER -> "Other"
    }

    fun walletCountLabel(count: Int): String = when (count) {
        0 -> "No wallets"
        1 -> "1 wallet"
        else -> "$count wallets"
    }

    fun walletsHeading(count: Int): String = "Wallets · $count"

    fun transactionCountLabel(count: Int): String = when (count) {
        0 -> "No transactions"
        1 -> "1 transaction"
        else -> "$count transactions"
    }

    fun pickerAddLabel(count: Int): String = when (count) {
        0 -> "Add sender"
        1 -> "Add 1 sender"
        else -> "Add $count senders"
    }

    fun pickerUsedBy(ownerName: String): String = "Used by $ownerName"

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

    fun groupDeleteBlocked(count: Int): String = if (count == 1) {
        "This profile has 1 wallet. Delete or move it before deleting the profile."
    } else {
        "This profile has $count wallets. Delete or move them before deleting the profile."
    }

    fun mergeMessage(sourceName: String): String =
        "Transactions move to the chosen wallet and are queued for sync. " +
            "$sourceName is removed."
}
