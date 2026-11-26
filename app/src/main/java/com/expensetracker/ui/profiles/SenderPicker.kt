package com.expensetracker.ui.profiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.expensetracker.R
import com.expensetracker.ingest.SmsSenderDirectory
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState

/**
 * Full-screen inbox channel picker for the bank editor.
 *
 * The list shows sender IDs, message counts, and dates only. Message text is
 * never read by the scanner, so there is nothing to preview here. Selection is
 * multi-select because one bank can own several sender IDs.
 */
@Composable
internal fun SenderPickerDialog(
    state: SenderPickerState,
    onClose: () -> Unit,
    onQuery: (String) -> Unit,
    onToggle: (String) -> Unit,
    onAdd: () -> Unit,
    onRequestPermission: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showDisclosure by remember { mutableStateOf(state.needsPermission) }

    LaunchedEffect(state.needsPermission) {
        if (state.needsPermission) showDisclosure = true
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = modifier
                .fillMaxSize()
                .testTag("sender_picker"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Scaffold(
                topBar = {
                    AppTopAppBar(
                        title = if (state.singleSelect) {
                            ProfilesText.PICKER_OVERRIDE_TITLE
                        } else {
                            ProfilesText.PICKER_TITLE
                        },
                        navigationIcon = { AppBackButton(onBack = onClose) },
                    )
                },
                bottomBar = {
                    if (state.channels.isNotEmpty()) {
                        AddSendersBar(
                            selectedCount = state.selectedCount,
                            onAdd = onAdd,
                        )
                    }
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    Text(
                        text = ProfilesText.PICKER_SUPPORT,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    )

                    if (state.channels.isNotEmpty() || state.query.isNotEmpty()) {
                        OutlinedTextField(
                            value = state.query,
                            onValueChange = onQuery,
                            label = { Text(ProfilesText.PICKER_SEARCH_LABEL) },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_search),
                                    contentDescription = null,
                                )
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("sender_picker_search"),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 8.dp),
                    ) {
                        when {
                            state.loading -> CircularProgressIndicator(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(32.dp)
                                    .testTag("sender_picker_loading"),
                            )

                            state.permissionDenied -> EmptyState(
                                title = ProfilesText.PICKER_PERMISSION_DENIED_TITLE,
                                message = ProfilesText.PICKER_PERMISSION_DENIED,
                                actionLabel = ProfilesText.PICKER_OPEN_SETTINGS,
                                onAction = { openAppSettings(context) },
                                modifier = Modifier.testTag("sender_picker_permission_denied"),
                            )

                            state.error != null -> EmptyState(
                                title = ProfilesText.PICKER_TITLE,
                                message = state.error,
                                actionLabel = ProfilesText.PICKER_RETRY,
                                onAction = onRetry,
                                showIcon = false,
                                modifier = Modifier.testTag("sender_picker_error"),
                            )

                            state.channels.isEmpty() -> EmptyState(
                                title = ProfilesText.PICKER_EMPTY,
                                message = ProfilesText.PICKER_EMPTY_SUPPORT,
                                modifier = Modifier.testTag("sender_picker_empty"),
                            )

                            state.visibleChannels.isEmpty() -> Text(
                                text = ProfilesText.PICKER_NO_MATCHES,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 16.dp)
                                    .testTag("sender_picker_no_matches"),
                            )

                            else -> LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("sender_picker_list"),
                                contentPadding = PaddingValues(bottom = 16.dp),
                            ) {
                                items(
                                    items = state.visibleChannels,
                                    key = { channel -> channel.normalizedAddress },
                                ) { channel ->
                                    SenderChannelRow(
                                        channel = channel,
                                        selected = channel.normalizedAddress in state.selected,
                                        singleSelect = state.singleSelect,
                                        onToggle = onToggle,
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        thickness = 1.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                    )
                                }
                                if (state.truncated) {
                                    item(key = "truncated") {
                                        Text(
                                            text = ProfilesText.pickerTruncated(
                                                SmsSenderDirectory.DEFAULT_LIMIT,
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp)
                                                .testTag("sender_picker_truncated"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDisclosure) {
        AlertDialog(
            onDismissRequest = {
                showDisclosure = false
                onClose()
            },
            title = { Text(ProfilesText.PICKER_PERMISSION_TITLE) },
            text = { Text(ProfilesText.PICKER_PERMISSION_MESSAGE) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisclosure = false
                        onRequestPermission()
                    },
                    modifier = Modifier.testTag("sender_picker_permission_allow"),
                ) {
                    Text(ProfilesText.PICKER_ALLOW)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDisclosure = false
                        onClose()
                    },
                    modifier = Modifier.testTag("sender_picker_permission_dismiss"),
                ) {
                    Text(ProfilesText.PICKER_NOT_NOW)
                }
            },
        )
    }
}

@Composable
private fun SenderChannelRow(
    channel: SenderChannelOption,
    selected: Boolean,
    singleSelect: Boolean,
    onToggle: (String) -> Unit,
) {
    val enabled = channel.selectable
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag("sender_picker_row_${channel.normalizedAddress}")
            .clickable(
                enabled = enabled,
                onClickLabel = "Select sender ${channel.address}",
                role = if (singleSelect) Role.RadioButton else Role.Checkbox,
            ) { onToggle(channel.normalizedAddress) }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (singleSelect) {
            RadioButton(
                selected = channel.alreadyAdded || selected,
                onClick = null,
                enabled = enabled,
            )
        } else {
            Checkbox(
                checked = channel.alreadyAdded || selected,
                onCheckedChange = null,
                enabled = enabled,
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = channel.address,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = ProfilesText.channelSummary(
                    count = channel.messageCount,
                    lastReceivedAt = channel.lastReceivedAt,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                channel.alreadyAdded -> Text(
                    text = ProfilesText.PICKER_ALREADY_ADDED,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                channel.ownedByName != null -> Text(
                    text = ProfilesText.pickerUsedBy(channel.ownedByName),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}

@Composable
private fun AddSendersBar(
    selectedCount: Int,
    onAdd: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Button(
                onClick = onAdd,
                enabled = selectedCount > 0,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("sender_picker_add"),
            ) {
                Text(ProfilesText.pickerAddLabel(selectedCount))
            }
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
