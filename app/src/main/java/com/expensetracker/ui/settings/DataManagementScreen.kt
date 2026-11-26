package com.expensetracker.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Data management subpage. CSV import/export is withdrawn for v5; the only
 * action is deleting all local data behind a typed confirmation.
 */
@Composable
fun DataManagementScreen(
    viewModel: DataManagementViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsSubpage(
        title = SettingsDestination.DATA_MANAGEMENT.label,
        testTag = SettingsDestination.DATA_MANAGEMENT.screenTag,
        onBack = onBack,
        modifier = modifier,
    ) {
        DataManagementContent(
            state = state,
            onDelete = viewModel::openDialog,
        )

        if (state.dialogOpen) {
            DeleteAllDialog(
                state = state,
                onTextChange = viewModel::onConfirmationTextChange,
                onConfirm = viewModel::confirmDelete,
                onDismiss = viewModel::dismissDialog,
            )
        }
    }
}

/** Stateless body shared by the screen, previews, and UI tests. */
@Composable
internal fun DataManagementContent(
    state: DataManagementUiState,
    onDelete: () -> Unit,
) {
    SettingsSection(
        title = "Delete all data",
        supporting = "Removes message copies, transactions, review items, budgets, cards, " +
            "categories, settings, secret keys, and the downloaded local model.",
        modifier = Modifier.testTag("section_delete_all"),
    ) {
        Text(
            text = "Afterwards the app re-seeds the installed banks, the default categories, " +
                "and the Cash profile, exactly like a fresh install. This cannot be undone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onDelete,
            enabled = !state.deleting,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("data_delete_button"),
        ) {
            Text("Delete all data")
        }
        state.completedAt?.let { completedAt ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("data_delete_result"),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "All local data was deleted",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "Safe defaults were restored at " +
                            DataManagementText.formatTime(completedAt) +
                            ". Message batches and reviews start empty.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        state.error?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("data_delete_error"),
            )
        }
    }

    SettingsSection(
        title = "Import & export",
        supporting = "CSV import and export are not part of this version.",
        showDivider = false,
    ) {
        Text(
            text = "SMS inbox import lives under SMS access. A CSV file flow is deferred, so " +
                "this page has no file picker or share action.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun DeleteAllDialog(
    state: DataManagementUiState,
    onTextChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("data_delete_dialog"),
        title = { Text("Delete all local data?") },
        text = {
            Column {
                Text(
                    text = "This permanently removes every transaction, message copy, " +
                        "review item, budget, profile, category edit, and setting. " +
                        "Type ${DataManagementViewModel.CONFIRMATION_PHRASE} to confirm.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = state.confirmationText,
                    onValueChange = onTextChange,
                    label = { Text("Confirmation") },
                    placeholder = { Text(DataManagementViewModel.CONFIRMATION_PHRASE) },
                    singleLine = true,
                    enabled = !state.deleting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .testTag("data_delete_confirmation"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = state.confirmationMatches && !state.deleting,
                modifier = Modifier.testTag("data_delete_confirm"),
            ) {
                Text(
                    text = if (state.deleting) "Deleting..." else "Delete everything",
                    color = if (state.confirmationMatches) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.deleting,
                modifier = Modifier.testTag("data_delete_cancel"),
            ) {
                Text("Cancel")
            }
        },
    )
}

/** Pure timestamp copy for the completion band. */
object DataManagementText {
    private val formatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())

    fun formatTime(
        instant: java.time.Instant,
        zoneId: ZoneId = ZoneId.of("Africa/Cairo"),
    ): String = instant.atZone(zoneId).format(formatter)
}
