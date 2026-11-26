package com.expensetracker.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.BuildConfig
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.llm.remote.RemoteConnectionTestResult
import com.expensetracker.data.llm.remote.RemoteEndpointParser
import com.expensetracker.data.llm.remote.RemoteEndpointResult
import com.expensetracker.data.sync.SyncEndpointParser
import com.expensetracker.data.sync.SyncEndpointResult
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.theme.ExpensesTrackerTheme

/** All user intents from the setup screen, grouped for previews and tests. */
data class SettingsActions(
    val requestSmsPermission: () -> Unit = {},
    val openAppSettings: () -> Unit = {},
    val importOrRequestPermission: () -> Unit = {},
    val refreshStatus: () -> Unit = {},
    val selectParserType: (ParserType) -> Unit = {},
    val downloadModel: () -> Unit = {},
    val deleteModel: () -> Unit = {},
    val saveRemote: (String, String, StructuredOutputMode, Boolean, String) -> Unit =
        { _, _, _, _, _ -> },
    val testRemote: (String, String, StructuredOutputMode, Boolean, String) -> Unit =
        { _, _, _, _, _ -> },
    val clearApiKey: () -> Unit = {},
    val fetchModels: () -> Unit = {},
    val saveSync: (String, String) -> Unit = { _, _ -> },
    val clearSyncToken: () -> Unit = {},
    val syncNow: () -> Unit = {},
)

/**
 * The setup/settings page: a scrollable screen that holds no transaction data
 * and no secrets; the ViewModel state exposes secret presence as booleans only.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    title: String = SettingsText.SCREEN_TITLE,
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onSmsPermissionResult(granted) }
    val readPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onReadPermissionResult(granted) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onResume()
    }

    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbarHostState.showSnackbar(
                message = notice.message,
                withDismissAction = true,
            )
            viewModel.dismissNotice(notice.id)
        }
    }

    val actions = SettingsActions(
        requestSmsPermission = {
            viewModel.onSmsPermissionRequested()
            permissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
        },
        openAppSettings = { openAppSettings(context) },
        importOrRequestPermission = {
            if (state.readSmsPermissionGranted) {
                viewModel.importInbox()
            } else {
                viewModel.onReadPermissionRequested()
                readPermissionLauncher.launch(Manifest.permission.READ_SMS)
            }
        },
        refreshStatus = viewModel::refreshCounts,
        selectParserType = viewModel::selectParserType,
        downloadModel = viewModel::downloadModel,
        deleteModel = viewModel::deleteModel,
        saveRemote = viewModel::saveRemoteSettings,
        testRemote = viewModel::testRemoteConnection,
        clearApiKey = viewModel::clearRemoteApiKey,
        fetchModels = viewModel::fetchRemoteModels,
        saveSync = viewModel::saveSyncSettings,
        clearSyncToken = viewModel::clearSyncToken,
        syncNow = viewModel::syncNow,
    )

    SettingsContent(
        state = state,
        actions = actions,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
        title = title,
        onBack = onBack,
    )
}

@Composable
internal fun SettingsContent(
    state: SettingsUiState,
    actions: SettingsActions,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    title: String = SettingsText.SCREEN_TITLE,
    onBack: (() -> Unit)? = null,
) {
    // The app-level Scaffold already owns system-bar and bottom-dock insets, so
    // this page only supplies its own top app bar.
    Column(modifier = modifier.fillMaxSize()) {
        AppTopAppBar(
            title = title,
            navigationIcon = {
                if (onBack != null) {
                    AppBackButton(onBack = onBack)
                }
            },
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                SmsAccessSection(state = state, actions = actions)
                ImportSection(state = state, actions = actions)
                ParserSection(state = state, actions = actions)
                SyncSection(state = state, actions = actions)
                StatusSection(state = state, actions = actions)
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun SmsAccessSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    SettingsSection(
        title = SettingsText.SMS_SECTION_TITLE,
        supporting = SettingsText.SMS_DISCLOSURE,
        modifier = Modifier.testTag("section_sms"),
    ) {
        Text(
            text = if (state.smsPermissionGranted) {
                SettingsText.SMS_PERMISSION_GRANTED
            } else {
                SettingsText.SMS_PERMISSION_MISSING
            },
            style = MaterialTheme.typography.labelMedium,
            color = statusColor(state.smsPermissionGranted),
        )
        if (!state.smsPermissionGranted) {
            SettingsButtonRow {
                Button(
                    onClick = actions.requestSmsPermission,
                    modifier = Modifier.testTag("sms_request_permission"),
                ) {
                    Text("Allow SMS access")
                }
                OutlinedButton(
                    onClick = actions.openAppSettings,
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
}

@Composable
private fun ImportSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    SettingsSection(
        title = SettingsText.IMPORT_SECTION_TITLE,
        supporting = SettingsText.IMPORT_DISCLOSURE,
        modifier = Modifier.testTag("inbox_import_card"),
    ) {
        Text(
            text = if (state.readSmsPermissionGranted) {
                SettingsText.READ_PERMISSION_GRANTED
            } else {
                SettingsText.READ_PERMISSION_MISSING
            },
            style = MaterialTheme.typography.labelMedium,
            color = statusColor(state.readSmsPermissionGranted),
            modifier = Modifier.testTag("inbox_permission_status"),
        )
        if (state.readPermissionRequested && !state.readSmsPermissionGranted) {
            Text(
                text = SettingsText.READ_PERMISSION_DENIED,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsButtonRow {
            Button(
                onClick = actions.importOrRequestPermission,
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
                    onClick = actions.openAppSettings,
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParserSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    SettingsSection(
        title = SettingsText.PARSER_SECTION_TITLE,
        supporting = SettingsText.PARSER_SECTION_SUBTITLE,
        modifier = Modifier.testTag("section_parser"),
    ) {
        val options = listOf(
            ParserType.LOCAL to "On-device",
            ParserType.REMOTE to "API",
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (type, label) ->
                SegmentedButton(
                    selected = state.settings.parserType == type,
                    onClick = { actions.selectParserType(type) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = options.size,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(
                            if (type == ParserType.LOCAL) {
                                "parser_mode_local"
                            } else {
                                "parser_mode_remote"
                            },
                        ),
                    label = { Text(label) },
                )
            }
        }

        when (state.settings.parserType) {
            ParserType.LOCAL -> LocalParserContent(state = state, actions = actions)
            ParserType.REMOTE -> RemoteParserContent(state = state, actions = actions)
        }
    }
}

@Composable
private fun LocalParserContent(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    Text(
        text = SettingsText.deviceCapabilityText(state.deviceCapability),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "Model ${state.localModelId} (${SettingsText.formatBytes(state.localModelSizeBytes)})",
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        text = "Status: ${SettingsText.modelStatusSummary(state.modelStatus)}",
        style = MaterialTheme.typography.bodyMedium,
        color = modelStatusColor(state.modelStatus),
        modifier = Modifier.testTag("local_model_status"),
    )

    when (val status = state.modelStatus) {
        is LocalModelStatus.Downloading -> LinearProgressIndicator(
            progress = { status.progress },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("model_progress"),
        )

        LocalModelStatus.Verifying -> LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("model_progress"),
        )

        is LocalModelStatus.Error -> Text(
            text = SettingsText.modelErrorText(status.error),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )

        LocalModelStatus.NotDownloaded, LocalModelStatus.Ready -> Unit
    }

    val downloadingOrVerifying =
        state.modelStatus is LocalModelStatus.Downloading ||
            state.modelStatus is LocalModelStatus.Verifying
    SettingsButtonRow {
        Button(
            onClick = actions.downloadModel,
            enabled = !state.modelBusy &&
                !downloadingOrVerifying &&
                state.modelStatus != LocalModelStatus.Ready &&
                state.deviceCapability?.supported != false,
            modifier = Modifier.testTag("local_download_model"),
        ) {
            Text(
                if (state.modelStatus is LocalModelStatus.Error) {
                    "Retry download"
                } else {
                    "Download model"
                },
            )
        }
        OutlinedButton(
            onClick = actions.deleteModel,
            enabled = !state.modelBusy &&
                !downloadingOrVerifying &&
                state.modelStatus != LocalModelStatus.NotDownloaded,
            modifier = Modifier.testTag("local_delete_model"),
        ) {
            Text("Delete model")
        }
    }
    if (state.modelBusy) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
            )
            Text(
                text = "Working...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = SettingsText.LOCAL_MODE_NOTE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = SettingsText.MODEL_KEEP_OPEN_NOTE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RemoteParserContent(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    val saved = state.settings
    var baseUrl by rememberSaveable(saved.remoteBaseUrl) {
        mutableStateOf(saved.remoteBaseUrl)
    }
    var modelId by rememberSaveable(saved.remoteModelId) {
        mutableStateOf(saved.remoteModelId)
    }
    var mode by rememberSaveable(saved.structuredOutputMode) {
        mutableStateOf(saved.structuredOutputMode)
    }
    var consent by rememberSaveable(saved.remoteBaseUrl, saved.consentHost) {
        mutableStateOf(
            SettingsText.consentGrantedFor(saved.remoteBaseUrl, saved.consentHost),
        )
    }
    // Secrets are intentionally plain remember state: they are never restored
    // from storage and are cleared after a successful save.
    var apiKey by remember { mutableStateOf("") }
    var modelsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(state.remoteSaveVersion) {
        if (state.remoteSaveVersion > 0L) apiKey = ""
    }

    val parsed = remember(baseUrl) {
        RemoteEndpointParser.parse(baseUrl, BuildConfig.DEBUG)
    }
    val urlError = (parsed as? RemoteEndpointResult.Invalid)?.error
    val consentOrigin = (parsed as? RemoteEndpointResult.Valid)?.endpoint?.consentOrigin

    Text(
        text = SettingsText.API_MODE_NOTE,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    OutlinedTextField(
        value = baseUrl,
        onValueChange = {
            baseUrl = it
            // A different URL invalidates the previous consent origin.
            consent = false
        },
        label = { Text("Base URL") },
        placeholder = { Text("https://api.openai.com/v1") },
        singleLine = true,
        isError = urlError != null,
        supportingText = {
            if (urlError != null) {
                Text(SettingsText.remoteUrlError(urlError))
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("remote_base_url"),
    )

    OutlinedTextField(
        value = apiKey,
        onValueChange = { apiKey = it },
        label = { Text("API key") },
        placeholder = {
            Text(
                if (state.hasApiKey) {
                    "Saved - enter a new key to replace it"
                } else {
                    "Paste the provider API key"
                },
            )
        },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("remote_api_key"),
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (state.hasApiKey) "API key saved" else "No API key saved",
            style = MaterialTheme.typography.labelMedium,
            color = statusColor(state.hasApiKey),
            modifier = Modifier.weight(1f),
        )
        if (state.hasApiKey) {
            TextButton(
                onClick = actions.clearApiKey,
                modifier = Modifier.testTag("remote_clear_key"),
            ) {
                Text("Clear key")
            }
        }
    }
    Text(
        text = "The key is stored in Android Keystore-backed storage and is never shown again.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    OutlinedTextField(
        value = modelId,
        onValueChange = { modelId = it },
        label = { Text("Model ID") },
        placeholder = { Text("gpt-4.1-mini") },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("remote_model_id"),
    )
    SettingsButtonRow {
        OutlinedButton(
            onClick = actions.fetchModels,
            enabled = state.hasApiKey && !state.modelsLoading,
            modifier = Modifier.testTag("remote_fetch_models"),
        ) {
            Text(if (state.modelsLoading) "Fetching..." else "Fetch models")
        }
        Box {
            OutlinedButton(
                onClick = { modelsExpanded = true },
                enabled = state.models.isNotEmpty(),
                modifier = Modifier.testTag("remote_choose_model"),
            ) {
                Text("Choose (${state.models.size})")
            }
            DropdownMenu(
                expanded = modelsExpanded,
                onDismissRequest = { modelsExpanded = false },
            ) {
                state.models.forEach { fetched ->
                    DropdownMenuItem(
                        text = { Text(fetched) },
                        onClick = {
                            modelId = fetched
                            modelsExpanded = false
                        },
                    )
                }
            }
        }
    }

    Text(
        text = "Structured output",
        style = MaterialTheme.typography.titleSmall,
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StructuredOutputMode.entries.forEach { candidate ->
            FilterChip(
                selected = mode == candidate,
                onClick = { mode = candidate },
                label = { Text(SettingsText.structuredOutputModeLabel(candidate)) },
                modifier = Modifier.testTag("remote_mode_${candidate.name.lowercase()}"),
            )
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = consentOrigin != null) { consent = !consent },
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(
            checked = consent,
            onCheckedChange = { consent = it },
            enabled = consentOrigin != null,
            modifier = Modifier.testTag("remote_consent"),
        )
        Text(
            text = "I consent to sending bank message text to " +
                "${consentOrigin ?: "the configured host"} for parsing.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp, start = 4.dp),
        )
    }
    Text(
        text = SettingsText.CONSENT_NOTE,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    SettingsButtonRow {
        Button(
            onClick = { actions.saveRemote(baseUrl, modelId, mode, consent, apiKey) },
            enabled = !state.remoteBusy,
            modifier = Modifier.testTag("remote_save"),
        ) {
            Text("Save parser settings")
        }
        OutlinedButton(
            onClick = { actions.testRemote(baseUrl, modelId, mode, consent, apiKey) },
            enabled = !state.remoteBusy,
            modifier = Modifier.testTag("remote_test"),
        ) {
            Text("Test connection")
        }
    }

    state.remoteTest?.let { result ->
        Text(
            text = SettingsText.remoteTestText(result),
            style = MaterialTheme.typography.bodySmall,
            color = if (result is RemoteConnectionTestResult.Failure) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.testTag("remote_test_result"),
        )
    }
}

@Composable
private fun SyncSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    val saved = state.settings
    var baseUrl by rememberSaveable(saved.syncBaseUrl) {
        mutableStateOf(saved.syncBaseUrl)
    }
    var token by remember { mutableStateOf("") }

    LaunchedEffect(state.syncSaveVersion) {
        if (state.syncSaveVersion > 0L) token = ""
    }

    val parsed = remember(baseUrl) {
        if (baseUrl.isBlank()) null else SyncEndpointParser.parse(baseUrl, BuildConfig.DEBUG)
    }
    val urlError = (parsed as? SyncEndpointResult.Invalid)?.error
    val batchUrl = (parsed as? SyncEndpointResult.Valid)?.endpoint?.batchUrl
    val configured = SettingsText.syncReady(state.settings, state.hasSyncToken)

    SettingsSection(
        title = SettingsText.SYNC_SECTION_TITLE,
        supporting = SettingsText.SYNC_SECTION_SUBTITLE,
        modifier = Modifier.testTag("section_sync"),
    ) {
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Sync base URL") },
            placeholder = { Text("https://sync.example.com/v1") },
            singleLine = true,
            isError = urlError != null,
            supportingText = {
                Text(
                    text = urlError?.let(SettingsText::syncUrlError)
                        ?: "Leave blank to disable sync.",
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sync_base_url"),
        )

        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Sync token") },
            placeholder = {
                Text(
                    if (state.hasSyncToken) {
                        "Saved - enter a new token to replace it"
                    } else {
                        "Paste the sync API token"
                    },
                )
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sync_token"),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (state.hasSyncToken) "Sync token saved" else "No sync token saved",
                style = MaterialTheme.typography.labelMedium,
                color = statusColor(state.hasSyncToken),
                modifier = Modifier.weight(1f),
            )
            if (state.hasSyncToken) {
                TextButton(
                    onClick = actions.clearSyncToken,
                    modifier = Modifier.testTag("sync_clear_token"),
                ) {
                    Text("Clear token")
                }
            }
        }
        if (batchUrl != null) {
            Text(
                text = "Transactions upload to $batchUrl",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsButtonRow {
            Button(
                onClick = { actions.saveSync(baseUrl, token) },
                enabled = !state.syncBusy,
                modifier = Modifier.testTag("sync_save"),
            ) {
                Text("Save sync settings")
            }
            OutlinedButton(
                onClick = actions.syncNow,
                enabled = configured && !state.syncBusy,
                modifier = Modifier.testTag("sync_now"),
            ) {
                Text(if (state.syncBusy) "Working..." else "Sync now")
            }
        }
        if (!configured) {
            Text(
                text = SettingsText.SYNC_NOT_CONFIGURED,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    SettingsSection(
        title = SettingsText.STATUS_SECTION_TITLE,
        modifier = Modifier.testTag("section_status"),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusCount(
                label = "Transactions",
                value = state.counts.transactions,
                modifier = Modifier.testTag("status_transactions"),
            )
            StatusCount(
                label = "Raw SMS",
                value = state.counts.rawSms,
                modifier = Modifier.testTag("status_raw_sms"),
            )
            StatusCount(
                label = "Pending sync",
                value = state.counts.pending,
                modifier = Modifier.testTag("status_pending"),
            )
            StatusCount(
                label = "Synced",
                value = state.counts.synced,
                modifier = Modifier.testTag("status_synced"),
            )
            StatusCount(
                label = "Blocked",
                value = state.counts.blocked,
                modifier = Modifier.testTag("status_blocked"),
            )
        }

        Text(
            text = "Model: ${SettingsText.modelStatusSummary(state.modelStatus)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingsButtonRow {
            OutlinedButton(
                onClick = actions.refreshStatus,
                enabled = !state.countsLoading,
                modifier = Modifier.testTag("status_refresh"),
            ) {
                Text("Refresh status")
            }
            if (state.countsLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

@Composable
private fun StatusCount(
    label: String,
    value: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/**
 * Flat settings section: titleSmall heading, at most one supporting sentence,
 * 12 dp content rhythm, then a hairline divider with 24 dp separation.
 */
@Composable
private fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                )
                if (supporting != null) {
                    Text(
                        text = supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 24.dp),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

/** A wrapping button row so paired actions never overflow narrow screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsButtonRow(
    content: @Composable FlowRowScope.() -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Ready states use primary; an incomplete setup is a prompt, not a failure. */
@Composable
private fun statusColor(present: Boolean): Color =
    if (present) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary

/** Downloading and verifying are pending work, so they use tertiary. */
@Composable
private fun modelStatusColor(status: LocalModelStatus): Color = when (status) {
    LocalModelStatus.Ready -> MaterialTheme.colorScheme.primary
    is LocalModelStatus.Error -> MaterialTheme.colorScheme.error
    is LocalModelStatus.Downloading, LocalModelStatus.Verifying ->
        MaterialTheme.colorScheme.tertiary

    LocalModelStatus.NotDownloaded -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Preview(showBackground = true, heightDp = 1600)
@Composable
private fun SettingsContentPreview() {
    ExpensesTrackerTheme {
        SettingsContent(
            state = SettingsUiState(modelStatus = LocalModelStatus.Ready),
            actions = SettingsActions(),
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}
