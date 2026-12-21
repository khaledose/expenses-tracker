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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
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
import com.expensetracker.ui.components.AppButton
import com.expensetracker.ui.components.AppOutlinedButton
import java.time.Instant
import java.time.LocalDate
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
            onCustomRangeSelected = viewModel::setCustomImportRange,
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
    onCustomRangeSelected: (LocalDate, LocalDate) -> Unit,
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
                AppButton(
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
                        .testTag("inbox_import_range_${range.name.lowercase()}"),
                )
            }
        }

        if (state.importRange == SmsImportRange.CUSTOM) {
            SmsCustomDateField(
                from = state.customImportFrom,
                to = state.customImportTo,
                enabled = !state.importing,
                onClick = { showCustomDatePicker = true },
            )
        }

        SettingsButtonRow {
            AppButton(
                onClick = {
                    if (state.importRange == SmsImportRange.CUSTOM &&
                        (state.customImportFrom == null || state.customImportTo == null)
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
        SmsCustomRangePickerDialog(
            initialFrom = state.customImportFrom,
            initialTo = state.customImportTo,
            onDismiss = { showCustomDatePicker = false },
            onPick = { from, to ->
                showCustomDatePicker = false
                onCustomRangeSelected(from, to)
            },
        )
    }
}

/** Compact field that names the chosen inclusive start and end for a custom import. */
@Composable
private fun SmsCustomDateField(
    from: LocalDate?,
    to: LocalDate?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    AppOutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag("inbox_custom_date"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = SettingsText.CUSTOM_DATE_LABEL,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = customRangeLabel(from, to),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_calendar),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }
}

internal fun customRangeLabel(from: LocalDate?, to: LocalDate?): String {
    if (from == null || to == null) return SettingsText.CUSTOM_DATE_PLACEHOLDER
    return SettingsText.formatImportDate(from) +
        SettingsText.CUSTOM_RANGE_SEPARATOR +
        SettingsText.formatImportDate(to)
}

/**
 * Material date-range dialog for Custom: both bounds are picked in the same
 * surface. Picker values are UTC midnights, the stored values are local dates.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmsCustomRangePickerDialog(
    initialFrom: LocalDate?,
    initialTo: LocalDate?,
    onDismiss: () -> Unit,
    onPick: (LocalDate, LocalDate) -> Unit,
) {
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialFrom?.toPickerMillis(),
        initialSelectedEndDateMillis = initialTo?.toPickerMillis(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val start = state.selectedStartDateMillis
                    val end = state.selectedEndDateMillis
                    if (start != null && end != null) {
                        onPick(start.toLocalDate(), end.toLocalDate())
                    } else {
                        onDismiss()
                    }
                },
                enabled = state.selectedStartDateMillis != null &&
                    state.selectedEndDateMillis != null,
                modifier = Modifier.testTag("inbox_custom_date_confirm"),
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    ) {
        DateRangePicker(
            state = state,
            modifier = Modifier
                .height(460.dp)
                .testTag("inbox_custom_date_picker"),
            title = {
                Text(
                    text = SettingsText.CUSTOM_DATE_LABEL,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            showModeToggle = false,
        )
    }
}

private fun LocalDate.toPickerMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
