package com.expensetracker.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.ingest.SmsImportRange

/**
 * SMS access subpage: RECEIVE_SMS status and grant, READ_SMS import behind a
 * prominent disclosure, a bounded date range, progress, and a summary. The
 * screen never renders message text; the summary counts only.
 */
@Composable
fun SmsAccessScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val receiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onSmsPermissionResult(granted) }
    val readLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onReadPermissionResult(granted) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onResume()
    }

    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbarHostState.showSnackbar(notice.message, withDismissAction = true)
            viewModel.dismissNotice(notice.id)
        }
    }

    SettingsSubpage(
        title = SettingsDestination.SMS_ACCESS.label,
        testTag = SettingsDestination.SMS_ACCESS.screenTag,
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    ) {
        SmsAccessContent(
            state = state,
            onRequestReceivePermission = {
                viewModel.onSmsPermissionRequested()
                receiveLauncher.launch(Manifest.permission.RECEIVE_SMS)
            },
            onOpenAppSettings = { openAppSettings(context) },
            onSelectRange = viewModel::selectImportRange,
            onImport = {
                if (state.readSmsPermissionGranted) {
                    viewModel.importInbox()
                } else {
                    viewModel.onReadPermissionRequested()
                    readLauncher.launch(Manifest.permission.READ_SMS)
                }
            },
        )
    }
}

/** Stateless body so Compose tests and previews can drive every permission state. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmsAccessContent(
    state: SettingsUiState,
    onRequestReceivePermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onSelectRange: (SmsImportRange) -> Unit,
    onImport: () -> Unit,
) {
    SettingsSection(
        title = "Message permission",
        supporting = SettingsText.SMS_DISCLOSURE,
        modifier = Modifier.testTag("section_sms"),
    ) {
        SettingsStatusLine(
            text = if (state.smsPermissionGranted) {
                SettingsText.SMS_PERMISSION_GRANTED
            } else {
                SettingsText.SMS_PERMISSION_MISSING
            },
            present = state.smsPermissionGranted,
            modifier = Modifier.testTag("sms_permission_status"),
        )
        if (!state.smsPermissionGranted) {
            SettingsButtonRow {
                Button(
                    onClick = onRequestReceivePermission,
                    modifier = Modifier.testTag("sms_request_permission"),
                ) {
                    Text("Allow SMS access")
                }
                OutlinedButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier.testTag("sms_open_settings"),
                ) {
                    Text("Open app settings")
                }
            }
            if (state.smsPermissionRequested) {
                Text(
                    text = SettingsText.SMS_PERMANENT_DENIAL,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    SettingsSection(
        title = "Import existing messages",
        supporting = SettingsText.IMPORT_DISCLOSURE,
        modifier = Modifier.testTag("inbox_import_card"),
        showDivider = false,
    ) {
        Text(
            text = SettingsText.READ_SMS_PROMINENT_DISCLOSURE,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("read_sms_disclosure"),
        )
        SettingsStatusLine(
            text = if (state.readSmsPermissionGranted) {
                SettingsText.READ_PERMISSION_GRANTED
            } else {
                SettingsText.READ_PERMISSION_MISSING
            },
            present = state.readSmsPermissionGranted,
            modifier = Modifier.testTag("inbox_permission_status"),
        )
        if (state.readPermissionRequested && !state.readSmsPermissionGranted) {
            Text(
                text = SettingsText.READ_PERMISSION_DENIED,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text(
            text = "Date range",
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SmsImportRange.entries.forEach { range ->
                FilterChip(
                    selected = state.importRange == range,
                    onClick = { onSelectRange(range) },
                    label = { Text(range.label) },
                    enabled = !state.importing,
                    modifier = Modifier.testTag(
                        "inbox_import_range_${range.name.lowercase()}",
                    ),
                )
            }
        }

        SettingsButtonRow {
            Button(
                onClick = onImport,
                enabled = !state.importing,
                modifier = Modifier.testTag("inbox_import_button"),
            ) {
                Text(
                    if (state.readSmsPermissionGranted) {
                        SettingsText.IMPORT_BUTTON
                    } else {
                        SettingsText.READ_PERMISSION_BUTTON
                    },
                )
            }
            if (!state.readSmsPermissionGranted) {
                TextButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier.testTag("inbox_open_settings"),
                ) {
                    Text("Open app settings")
                }
            }
            if (state.importing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
            }
        }

        if (state.importing) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("inbox_import_progress"),
            )
            Text(
                text = SettingsText.IMPORT_IN_PROGRESS,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.importResult?.let { result ->
            Text(
                text = SettingsText.importSummary(result),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("inbox_import_result"),
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Parsing continues in the background. Progress and failures are " +
                "listed under Processing & sync status.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
