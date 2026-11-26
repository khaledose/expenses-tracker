package com.expensetracker.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.BuildConfig
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.llm.remote.RemoteConnectionTestResult
import com.expensetracker.data.llm.remote.RemoteEndpointParser
import com.expensetracker.data.llm.remote.RemoteEndpointResult
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import kotlin.math.roundToInt

/**
 * Parser subpage: On-device/API mode, local model management, remote endpoint
 * with consent and a connection test, the confidence threshold, and the
 * auto-create toggle.
 *
 * Secret drafts live in plain `remember` state, are never seeded from storage,
 * and are cleared after a successful save. The state only exposes booleans.
 */
@Composable
fun ParserScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbarHostState.showSnackbar(notice.message, withDismissAction = true)
            viewModel.dismissNotice(notice.id)
        }
    }

    SettingsSubpage(
        title = SettingsDestination.PARSER.label,
        testTag = SettingsDestination.PARSER.screenTag,
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    ) {
        ParserContent(
            state = state,
            onSelectParserType = viewModel::selectParserType,
            onDownloadModel = viewModel::downloadModel,
            onDeleteModel = viewModel::deleteModel,
            onSaveRemote = viewModel::saveRemoteSettings,
            onTestRemote = viewModel::testRemoteConnection,
            onClearApiKey = viewModel::clearRemoteApiKey,
            onFetchModels = viewModel::fetchRemoteModels,
            onConfidenceThreshold = viewModel::setConfidenceThreshold,
            onAutoCreate = viewModel::setAutoCreateEnabled,
        )
    }
}

/** Stateless parser body shared by the screen, previews, and UI tests. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ParserContent(
    state: SettingsUiState,
    onSelectParserType: (ParserType) -> Unit,
    onDownloadModel: () -> Unit,
    onDeleteModel: () -> Unit,
    onSaveRemote: (String, String, StructuredOutputMode, Boolean, String) -> Unit,
    onTestRemote: (String, String, StructuredOutputMode, Boolean, String) -> Unit,
    onClearApiKey: () -> Unit,
    onFetchModels: () -> Unit,
    onConfidenceThreshold: (Double) -> Unit,
    onAutoCreate: (Boolean) -> Unit,
) {
    SettingsSection(
        title = "Parser mode",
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
                    onClick = { onSelectParserType(type) },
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
            ParserType.LOCAL -> LocalParserContent(
                state = state,
                onDownloadModel = onDownloadModel,
                onDeleteModel = onDeleteModel,
            )

            ParserType.REMOTE -> RemoteParserContent(
                state = state,
                onSaveRemote = onSaveRemote,
                onTestRemote = onTestRemote,
                onClearApiKey = onClearApiKey,
                onFetchModels = onFetchModels,
            )
        }
    }

    SettingsSection(
        title = "Parsing rules",
        supporting = "Rules always run first. These controls decide what reaches review.",
        showDivider = false,
    ) {
        ConfidenceThresholdControl(
            threshold = state.settings.confidenceThreshold,
            onThreshold = onConfidenceThreshold,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onAutoCreate(!state.settings.autoCreateEnabled) }
                .testTag("parser_auto_create_row"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Create banks from unknown senders",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "When off, only configured bank senders are parsed and unknown " +
                        "cards stay Unassigned.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.settings.autoCreateEnabled,
                onCheckedChange = onAutoCreate,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .testTag("parser_auto_create"),
            )
        }
    }
}

@Composable
private fun ConfidenceThresholdControl(
    threshold: Double,
    onThreshold: (Double) -> Unit,
) {
    var draft by remember(threshold) { mutableFloatStateOf(threshold.toFloat()) }
    val percent = (draft * 100).roundToInt()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Confidence threshold",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("parser_confidence_value"),
            )
        }
        Text(
            text = "Parses below this score go to review instead of the ledger.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onThreshold(draft.toDouble()) },
            valueRange = ParserSettings.MIN_CONFIDENCE_THRESHOLD.toFloat()..
                ParserSettings.MAX_CONFIDENCE_THRESHOLD.toFloat(),
            steps = 19,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("parser_confidence"),
        )
    }
}

@Composable
private fun LocalParserContent(
    state: SettingsUiState,
    onDownloadModel: () -> Unit,
    onDeleteModel: () -> Unit,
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
            onClick = onDownloadModel,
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
            onClick = onDeleteModel,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteParserContent(
    state: SettingsUiState,
    onSaveRemote: (String, String, StructuredOutputMode, Boolean, String) -> Unit,
    onTestRemote: (String, String, StructuredOutputMode, Boolean, String) -> Unit,
    onClearApiKey: () -> Unit,
    onFetchModels: () -> Unit,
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
            color = settingsStatusColor(state.hasApiKey),
            modifier = Modifier.weight(1f),
        )
        if (state.hasApiKey) {
            TextButton(
                onClick = onClearApiKey,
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
            onClick = onFetchModels,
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
            onClick = { onSaveRemote(baseUrl, modelId, mode, consent, apiKey) },
            enabled = !state.remoteBusy,
            modifier = Modifier.testTag("remote_save"),
        ) {
            Text("Save parser settings")
        }
        OutlinedButton(
            onClick = { onTestRemote(baseUrl, modelId, mode, consent, apiKey) },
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
private fun modelStatusColor(status: LocalModelStatus) = when (status) {
    LocalModelStatus.Ready -> MaterialTheme.colorScheme.primary
    is LocalModelStatus.Error -> MaterialTheme.colorScheme.error
    is LocalModelStatus.Downloading, LocalModelStatus.Verifying ->
        MaterialTheme.colorScheme.tertiary

    LocalModelStatus.NotDownloaded -> MaterialTheme.colorScheme.onSurfaceVariant
}
