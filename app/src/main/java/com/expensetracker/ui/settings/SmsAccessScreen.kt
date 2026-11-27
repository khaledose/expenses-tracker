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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.ingest.SmsImportRange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * SMS access subpage: permission status and grant, then a bounded inbox import
 * with a short prominent disclosure, one range row, an optional custom start
 * date, progress, and a summary. The screen never renders message text; the
 * summary counts only.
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
            onCustomDateSelected = viewModel::setCustomImportDate,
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
    onCustomDateSelected: (LocalDate) -> Unit,
    onImport: () -> Unit,
) {
    var showHelp by remember { mutableStateOf(false) }
    var showCustomDatePicker by remember { mutableStateOf(false) }

    SettingsSection(
        title = "Permission",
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
                TextButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier.testTag("sms_open_settings"),
                ) {
                    Text("Open app settings")
                }
            }
        }
    }

    SettingsSection(
        title = SettingsText.IMPORT_SECTION_TITLE,
        supporting = SettingsText.SMS_ACCESS_DISCLOSURE,
        supportingTag = "read_sms_disclosure",
        modifier = Modifier.testTag("inbox_import_card"),
        showDivider = false,
    ) {
        SettingsStatusLine(
            text = if (state.readSmsPermissionGranted) {
                SettingsText.READ_PERMISSION_GRANTED
            } else {
                SettingsText.READ_PERMISSION_MISSING
            },
            present = state.readSmsPermissionGranted,
            modifier = Modifier.testTag("inbox_permission_status"),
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
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("inbox_import_range_${range.name.lowercase()}"),
                )
            }
        }

        if (state.importRange == SmsImportRange.CUSTOM) {
            SmsCustomDateField(
                date = state.customImportDate,
                enabled = !state.importing,
                onClick = { showCustomDatePicker = true },
            )
        }

        SettingsButtonRow {
            Button(
                onClick = {
                    if (state.importRange == SmsImportRange.CUSTOM &&
                        state.customImportDate == null
                    ) {
                        showCustomDatePicker = true
                    } else {
                        onImport()
                    }
                },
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

        TextButton(
            onClick = { showHelp = true },
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
            modifier = Modifier.testTag("sms_access_help"),
        ) {
            Text(SettingsText.SMS_ACCESS_HELP_ACTION)
        }
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            modifier = Modifier.testTag("sms_access_help_dialog"),
            title = { Text(SettingsText.SMS_ACCESS_HELP_ACTION) },
            text = {
                Text(
                    text = SettingsText.SMS_ACCESS_HELP_BODY,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { showHelp = false },
                    modifier = Modifier.testTag("sms_access_help_close"),
                ) {
                    Text(SettingsText.HELP_DIALOG_CLOSE)
                }
            },
        )
    }

    if (showCustomDatePicker) {
        SmsCustomDatePickerDialog(
            initialDate = state.customImportDate
                ?: LocalDate.now(ZoneId.of(SmsImportRange.BANK_ZONE)),
            onDismiss = { showCustomDatePicker = false },
            onPick = { date ->
                showCustomDatePicker = false
                onCustomDateSelected(date)
            },
        )
    }
}

/** Compact field that names the chosen inclusive start date for a custom import. */
@Composable
private fun SmsCustomDateField(
    date: LocalDate?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag("inbox_custom_date"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = SettingsText.CUSTOM_DATE_LABEL,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = date?.let(SettingsText::formatImportDate)
                    ?: SettingsText.CUSTOM_DATE_PLACEHOLDER,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_calendar),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Material single-date dialog labelled "Import from"; picker values are UTC midnights. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmsCustomDatePickerDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialDate
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        onPick(
                            Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate(),
                        )
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("inbox_custom_date_confirm"),
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    ) {
        DatePicker(
            state = state,
            modifier = Modifier.testTag("inbox_custom_date_picker"),
            title = {
                Text(
                    text = SettingsText.CUSTOM_DATE_LABEL,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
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
