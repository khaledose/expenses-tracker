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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import com.expensetracker.ui.theme.ExpensesTrackerTheme

/** All user intents from the setup screen, grouped for previews and tests. */
data class SettingsActions(
    val requestSmsPermission: () -> Unit = {},
    val openAppSettings: () -> Unit = {},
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
 * The only frontend surface: a scrollable setup/settings screen. It holds no
 * transaction data and no secrets; the ViewModel state exposes secret presence
 * as booleans only.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onSmsPermissionResult(granted) }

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
    )
}

@Composable
internal fun SettingsContent(
    state: SettingsUiState,
    actions: SettingsActions,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Text(
                    text = SettingsText.TITLE,
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = SettingsText.SUBTITLE,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            SmsAccessSection(state = state, actions = actions)
            ParserSection(state = state, actions = actions)
            SyncSection(state = state, actions = actions)
            StatusSection(state = state, actions = actions)
        }
    }
}

@Composable
private fun SmsAccessSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    SectionCard(
        title = SettingsText.SMS_SECTION_TITLE,
        modifier = Modifier.testTag("section_sms"),
    ) {
        Text(
            text = SettingsText.SMS_DISCLOSURE,
            style = MaterialTheme.typography.bodyMedium,
        )
        HorizontalDivider()
        Text(
            text = if (state.smsPermissionGranted) {
                SettingsText.SMS_PERMISSION_GRANTED
            } else {
                SettingsText.SMS_PERMISSION_MISSING
            },
            style = MaterialTheme.typography.titleSmall,
            color = if (state.smsPermissionGranted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
        )
        if (state.smsPermissionGranted) {
            Text(
                text = "Only CIB and HSBC senders are allowlisted. Unknown senders are ignored.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Button(
                onClick = actions.requestSmsPermission,
                modifier = Modifier.testTag("sms_request_permission"),
            ) {
                Text("Allow SMS access")
            }
            if (state.smsPermissionRequested) {
                Text(
                    text = SettingsText.SMS_PERMANENT_DENIAL,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = actions.openAppSettings,
                modifier = Modifier.testTag("sms_open_settings"),
            ) {
                Text("Open app settings")
            }
        }
    }
}

@Composable
private fun ParserSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    SectionCard(
        title = SettingsText.PARSER_SECTION_TITLE,
        subtitle = SettingsText.PARSER_SECTION_SUBTITLE,
        modifier = Modifier.testTag("section_parser"),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.settings.parserType == ParserType.LOCAL,
                onClick = { actions.selectParserType(ParserType.LOCAL) },
                label = { Text("On-device") },
                modifier = Modifier.testTag("parser_mode_local"),
            )
            FilterChip(
                selected = state.settings.parserType == ParserType.REMOTE,
                onClick = { actions.selectParserType(ParserType.REMOTE) },
                label = { Text("API") },
                modifier = Modifier.testTag("parser_mode_remote"),
            )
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
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        text = "Model ${state.localModelId} (${SettingsText.formatBytes(state.localModelSizeBytes)})",
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        text = "Status: ${SettingsText.modelStatusSummary(state.modelStatus)}",
        style = MaterialTheme.typography.bodyMedium,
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
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Text("Working...", style = MaterialTheme.typography.bodySmall)
        }
    }
    Text(
        text = SettingsText.MODEL_KEEP_OPEN_NOTE,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = SettingsText.LOCAL_MODE_NOTE,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
            Text(
                text = urlError?.let(SettingsText::remoteUrlError)
                    ?: "The /chat/completions and /models paths are derived automatically.",
            )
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
            color = if (state.hasApiKey) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
            modifier = Modifier.weight(1f),
        )
        if (state.hasApiKey) {
            TextButton(
                onClick = actions.clearApiKey,
                modifier = Modifier.testTag("remote_clear_key"),
            ) {
                Text("Clear saved key")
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
        supportingText = { Text("You can type an ID manually or choose a fetched model.") },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("remote_model_id"),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
        text = "Fetching uses the saved base URL and saved API key. Save first if you just changed them.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Text("Structured output", style = MaterialTheme.typography.titleSmall)
    StructuredOutputMode.entries.forEach { candidate ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { mode = candidate }
                .padding(vertical = 2.dp)
                .testTag("remote_mode_${candidate.name.lowercase()}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = mode == candidate, onClick = null)
            Text(
                text = SettingsText.structuredOutputModeLabel(candidate),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 4.dp),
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

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

    Text(
        text = SettingsText.HTTP_DEBUG_NOTE,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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

    SectionCard(
        title = SettingsText.SYNC_SECTION_TITLE,
        subtitle = SettingsText.SYNC_SECTION_SUBTITLE,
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
                color = if (state.hasSyncToken) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.weight(1f),
            )
            if (state.hasSyncToken) {
                TextButton(
                    onClick = actions.clearSyncToken,
                    modifier = Modifier.testTag("sync_clear_token"),
                ) {
                    Text("Clear saved token")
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

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        Text(
            text = SettingsText.SYNC_QUEUE_NOTE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    SectionCard(
        title = SettingsText.STATUS_SECTION_TITLE,
        modifier = Modifier.testTag("section_status"),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CountBlock(
                label = "Transactions",
                value = state.counts.transactions,
                modifier = Modifier.weight(1f).testTag("status_transactions"),
            )
            CountBlock(
                label = "Raw SMS",
                value = state.counts.rawSms,
                modifier = Modifier.weight(1f).testTag("status_raw_sms"),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CountBlock(
                label = "Pending sync",
                value = state.counts.pending,
                modifier = Modifier.weight(1f).testTag("status_pending"),
            )
            CountBlock(
                label = "Synced",
                value = state.counts.synced,
                modifier = Modifier.weight(1f).testTag("status_synced"),
            )
        }
        CountBlock(
            label = "Blocked",
            value = state.counts.blocked,
            modifier = Modifier.testTag("status_blocked"),
        )
        HorizontalDivider()
        Text(
            text = "Model: ${SettingsText.modelStatusSummary(state.modelStatus)}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
        Text(
            text = SettingsText.STATUS_NO_CONTENT_NOTE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CountBlock(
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
            style = MaterialTheme.typography.titleLarge,
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            content()
        }
    }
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
