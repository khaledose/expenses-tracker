package com.expensetracker.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.expensetracker.ui.components.AppListRow
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.PlaceholderScreen
import com.expensetracker.ui.theme.AppDimens

/**
 * The nine destinations behind Settings, in display order. The lists users edit
 * most (Profiles, Categories, Merchants) lead; the setup surfaces follow. Labels
 * are sentence case to match the rest of the app; each carries its own stable
 * interaction and screen tag. Every destination is a real subpage.
 *
 * Profiles and Merchants are siblings: a Profile is a cash/bank/wallet group
 * with its cards, while a Merchant is a transaction-derived payee alias.
 */
enum class SettingsDestination(
    val label: String,
    val supporting: String,
    val itemTag: String,
    val screenTag: String,
) {
    PROFILES(
        label = "Profiles",
        supporting = "Cash, banks, wallets, and their cards.",
        itemTag = "settings_item_profiles",
        screenTag = "screen_profiles",
    ),
    CATEGORIES(
        label = "Categories",
        supporting = "Names, icons, and colors for spending.",
        itemTag = "settings_item_categories",
        screenTag = "screen_categories",
    ),
    MERCHANTS(
        label = "Merchants",
        supporting = "Aliases and default categories for merchants.",
        itemTag = "settings_item_merchants",
        screenTag = "screen_merchants",
    ),
    PARSER(
        label = "Parser",
        supporting = "On-device or API parsing and its setup.",
        itemTag = "settings_item_parser",
        screenTag = "screen_parser",
    ),
    SYNC_SERVER(
        label = "Sync server",
        supporting = "Endpoint, token, and connection test.",
        itemTag = "settings_item_sync_server",
        screenTag = "screen_sync_server",
    ),
    PROCESSING_STATUS(
        label = "Sync status",
        supporting = "Queue counts and the rows behind each one.",
        itemTag = "settings_item_processing_status",
        screenTag = "screen_processing_status",
    ),
    NOTIFICATIONS(
        label = "Notifications",
        supporting = "Budget, invoice, review, and card alerts.",
        itemTag = "settings_item_notifications",
        screenTag = "screen_notifications",
    ),
    SMS_ACCESS(
        label = "SMS access",
        supporting = "Permission, inbox import, and message filtering.",
        itemTag = "settings_item_sms_access",
        screenTag = "screen_sms_access",
    ),
    DATA_MANAGEMENT(
        label = "Data management",
        supporting = "Delete local data and restore safe defaults.",
        itemTag = "settings_item_data_management",
        screenTag = "screen_data_management",
    ),
}

/** Settings root: one flat list of destinations, no nested cards. */
@Composable
internal fun SettingsHubScreen(
    onOpenDestination: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_settings_hub"),
    ) {
        AppTopAppBar(title = "Settings")

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsDestination.entries.forEachIndexed { index, destination ->
                AppListRow(
                    title = destination.label,
                    onClick = { onOpenDestination(destination) },
                    onClickLabel = "Open ${destination.label}",
                    minHeight = AppDimens.rowMin,
                    testTag = destination.itemTag,
                )
                if (index != SettingsDestination.entries.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
    }
}

/**
 * Placeholder for a Settings destination that is not wired in a shell test.
 * Every destination has a real screen in the app; the default keeps AppShell
 * composable tests independent of the feature ViewModels.
 */
@Composable
internal fun SettingsSubpagePlaceholder(
    destination: SettingsDestination,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlaceholderScreen(
        title = destination.label,
        explanation = destination.supporting,
        testTag = destination.screenTag,
        onBack = onBack,
        modifier = modifier,
    )
}
