package com.expensetracker.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.BuildConfig
import com.expensetracker.data.sync.SyncEndpointParser
import com.expensetracker.data.sync.SyncEndpointResult
import com.expensetracker.data.sync.SyncRunResult

/**
 * Sync server subpage: base URL, masked token, save, test connection, manual
 * sync, and the configured/not-configured state. The token field is never
 * seeded from storage; only "saved" exists as state.
 */
@Composable
fun SyncServerScreen(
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
        title = SettingsDestination.SYNC_SERVER.label,
        testTag = SettingsDestination.SYNC_SERVER.screenTag,
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    ) {
        SyncServerContent(
            state = state,
            onSave = viewModel::saveSyncSettings,
            onClearToken = viewModel::clearSyncToken,
            onTest = viewModel::testSyncConnection,
            onSyncNow = viewModel::syncNow,
        )
    }
}

/** Stateless sync body shared by the screen, previews, and UI tests. */
@Composable
internal fun SyncServerContent(
    state: SettingsUiState,
    onSave: (String, String) -> Unit,
    onClearToken: () -> Unit,
    onTest: () -> Unit,
    onSyncNow: () -> Unit,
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
    val configured = SettingsText.syncReady(saved, state.hasSyncToken)

    SettingsSection(
        title = SettingsText.SYNC_SECTION_TITLE,
        supporting = SettingsText.SYNC_SECTION_SUBTITLE,
        modifier = Modifier.testTag("section_sync"),
    ) {
        SettingsStatusLine(
            text = if (configured) "Configured" else "Not configured",
            present = configured,
            modifier = Modifier.testTag("sync_status"),
        )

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
                color = settingsStatusColor(state.hasSyncToken),
                modifier = Modifier.weight(1f),
            )
            if (state.hasSyncToken) {
                TextButton(
                    onClick = onClearToken,
                    modifier = Modifier.testTag("sync_clear_token"),
                ) {
                    Text("Clear token")
                }
            }
        }
        if (batchUrl != null) {
            Text(
                text = "Rows upload to $batchUrl",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsButtonRow {
            Button(
                onClick = { onSave(baseUrl, token) },
                enabled = !state.syncBusy,
                modifier = Modifier.testTag("sync_save"),
            ) {
                Text("Save sync settings")
            }
            OutlinedButton(
                onClick = onTest,
                enabled = configured && !state.syncTestRunning,
                modifier = Modifier.testTag("sync_test"),
            ) {
                Text(if (state.syncTestRunning) "Testing..." else "Test connection")
            }
            OutlinedButton(
                onClick = onSyncNow,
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

        state.syncTestResult?.let { result ->
            Text(
                text = SettingsText.syncTestText(result),
                style = MaterialTheme.typography.bodySmall,
                color = if (result is SyncRunResult.Completed || result is SyncRunResult.HasMore) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.testTag("sync_test_result"),
            )
        }
    }

    SettingsSection(
        title = "Queue",
        supporting = "Counts include transactions, profiles, and categories.",
        showDivider = false,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "${state.counts.pending} pending",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "${state.counts.synced} synced",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "${state.counts.blocked} blocked by the server",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            text = "Full queue details are under Processing & sync status.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
