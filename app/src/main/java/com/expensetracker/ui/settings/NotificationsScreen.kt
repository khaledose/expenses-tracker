package com.expensetracker.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.domain.model.ParserSettings
import kotlin.math.roundToInt

/**
 * Notifications subpage: per-type toggles, the default near-limit threshold,
 * the POST_NOTIFICATIONS request, and a direct link to the system settings.
 * Every notification is built from parsed fields; this screen has no SMS text.
 */
@Composable
fun NotificationsScreen(
    viewModel: NotificationsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onPermissionResult(granted) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermission()
    }

    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbarHostState.showSnackbar(notice.message, withDismissAction = true)
            viewModel.dismissNotice(notice.id)
        }
    }

    SettingsSubpage(
        title = SettingsDestination.NOTIFICATIONS.label,
        testTag = SettingsDestination.NOTIFICATIONS.screenTag,
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    ) {
        NotificationsContent(
            state = state,
            onRequestPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openNotificationSettings(context)
                }
            },
            onOpenSystemSettings = { openNotificationSettings(context) },
            onToggle = viewModel::setToggle,
            onThreshold = viewModel::setThresholdPercent,
        )
    }
}

/** Toggles are keyed by a stable id so the screen and tests share one list. */
enum class NotificationToggle(val key: String, val label: String, val supporting: String) {
    BUDGET_NEAR(
        key = "budget_near",
        label = "Budget near limit",
        supporting = "When spending reaches the warning threshold.",
    ),
    BUDGET_EXCEEDED(
        key = "budget_exceeded",
        label = "Budget exceeded",
        supporting = "When a category passes its limit.",
    ),
    INVOICE_DUE(
        key = "invoice_due",
        label = "Credit-card invoice due",
        supporting = "Three days and one day before the due date.",
    ),
    REVIEW_ADDED(
        key = "review_added",
        label = "New review items",
        supporting = "Aggregated after a parse or import run.",
    ),
    PARSER_FAILURE(
        key = "parser_failure",
        label = "Parser failures",
        supporting = "Aggregated when messages cannot be read.",
    ),
    NEW_CARD(
        key = "new_card",
        label = "New cards detected",
        supporting = "When an auto-created card appears.",
    ),
    DAILY_CHECK(
        key = "daily_check",
        label = "Daily budget and invoice check",
        supporting = "Runs once a day even when the app is closed.",
    ),
}

/** Stateless notification body shared by the screen, previews, and UI tests. */
@Composable
internal fun NotificationsContent(
    state: NotificationsUiState,
    onRequestPermission: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onToggle: (NotificationToggle, Boolean) -> Unit,
    onThreshold: (Int) -> Unit,
) {
    val settings = state.settings
    SettingsSection(
        title = "Permission",
        supporting = "Android 13 and later ask before the app may post notifications.",
        modifier = Modifier.testTag("section_notification_permission"),
    ) {
        SettingsStatusLine(
            text = if (state.permissionGranted) {
                "Notifications allowed"
            } else {
                "Notifications blocked"
            },
            present = state.permissionGranted,
            modifier = Modifier.testTag("notification_permission_status"),
        )
        SettingsButtonRow {
            if (!state.permissionGranted) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.testTag("notification_request_permission"),
                ) {
                    Text("Allow notifications")
                }
            }
            OutlinedButton(
                onClick = onOpenSystemSettings,
                modifier = Modifier.testTag("notification_open_settings"),
            ) {
                Text("System notification settings")
            }
        }
        if (!state.permissionGranted) {
            Text(
                text = "With notifications off, review items, budget warnings, and invoice " +
                    "reminders still appear in the app; nothing is posted.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SettingsSection(
        title = "Alert types",
        supporting = "Turn off any type you do not want. Content never includes message text.",
        modifier = Modifier.testTag("section_notification_types"),
    ) {
        NotificationToggle.entries
            .filter { it != NotificationToggle.DAILY_CHECK }
            .forEach { toggle ->
                ToggleRow(
                    label = toggle.label,
                    supporting = toggle.supporting,
                    checked = settings.isEnabled(toggle),
                    testTag = "notification_toggle_${toggle.key}",
                    onCheckedChange = { onToggle(toggle, it) },
                )
            }
        val daily = NotificationToggle.DAILY_CHECK
        ToggleRow(
            label = daily.label,
            supporting = daily.supporting,
            checked = settings.isEnabled(daily),
            testTag = "notification_toggle_${daily.key}",
            onCheckedChange = { onToggle(daily, it) },
        )
    }

    SettingsSection(title = "Threshold", showDivider = false) {
        ThresholdControl(
            percent = settings.notificationThresholdPercent,
            onThreshold = onThreshold,
        )
        Text(
            text = "The default for new budgets is " +
                "${settings.defaultBudgetThresholdPercent}% and is editable per budget.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun ParserSettings.isEnabled(toggle: NotificationToggle): Boolean = when (toggle) {
    NotificationToggle.BUDGET_NEAR -> budgetNearLimitEnabled
    NotificationToggle.BUDGET_EXCEEDED -> budgetExceededEnabled
    NotificationToggle.INVOICE_DUE -> invoiceDueEnabled
    NotificationToggle.REVIEW_ADDED -> reviewAddedEnabled
    NotificationToggle.PARSER_FAILURE -> parserFailureEnabled
    NotificationToggle.NEW_CARD -> newCardEnabled
    NotificationToggle.DAILY_CHECK -> dailyCheckEnabled
}

@Composable
private fun ToggleRow(
    label: String,
    supporting: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.titleMedium)
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier
                .padding(start = 12.dp)
                .testTag(testTag),
        )
    }
}

@Composable
private fun ThresholdControl(percent: Int, onThreshold: (Int) -> Unit) {
    var draft by remember(percent) { mutableFloatStateOf(percent.toFloat()) }
    val value = draft.roundToInt()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Warn at",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$value%",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("notification_threshold_value"),
            )
        }
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onThreshold(value) },
            valueRange = ParserSettings.MIN_THRESHOLD_PERCENT.toFloat()..
                ParserSettings.MAX_THRESHOLD_PERCENT.toFloat(),
            steps = 9,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("notification_threshold"),
        )
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
