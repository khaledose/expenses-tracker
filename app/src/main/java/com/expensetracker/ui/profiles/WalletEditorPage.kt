package com.expensetracker.ui.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.components.SectionHeader
import com.expensetracker.ui.components.profileTypeLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Full-screen wallet editor. Order: name, type, last-4, sender override,
 * credit billing dates, merge/delete, and a sticky save. Cash hides last-4,
 * override, and merge, but its wallets stay deletable.
 */
@Composable
internal fun WalletEditorPage(
    form: WalletFormState,
    wallets: List<Profile>,
    saving: Boolean,
    actions: ProfilesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDelete by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }
    var showClosingPicker by remember { mutableStateOf(false) }
    var showDuePicker by remember { mutableStateOf(false) }

    EditorPage(
        title = form.title,
        screenTag = "screen_wallet_editor",
        onBack = { if (!saving) onBack() },
        saveTag = "wallet_editor_save",
        saving = saving,
        onSave = actions.onSaveWallet,
        modifier = modifier,
    ) {
        form.generalError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("wallet_editor_error"),
            )
        }

        OutlinedTextField(
            value = form.name,
            onValueChange = actions.onWalletName,
            label = { Text(ProfilesText.WALLET_NAME_LABEL) },
            singleLine = true,
            isError = form.nameError != null,
            supportingText = form.nameError?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("wallet_editor_name"),
        )

        if (form.isCashGroup) {
            ProfileValueRow(
                label = ProfilesText.WALLET_TYPE_LABEL,
                value = profileTypeLabel(ProfileType.CASH),
                supporting = ProfilesText.CASH_WALLET_LOCKED,
                modifier = Modifier.testTag("wallet_editor_cash_type"),
            )
        } else {
            PickerField(
                label = ProfilesText.WALLET_TYPE_LABEL,
                value = profileTypeLabel(form.type),
                options = form.allowedTypes.map { type ->
                    PickerOption(
                        key = type.name,
                        label = profileTypeLabel(type),
                    )
                },
                onSelect = { key ->
                    key?.let { name ->
                        ProfileType.entries
                            .firstOrNull { it.name == name }
                            ?.let(actions.onWalletType)
                    }
                },
                testTag = "wallet_editor_type",
            )

            OutlinedTextField(
                value = form.last4,
                onValueChange = actions.onWalletLast4,
                label = { Text(ProfilesText.PROFILE_LAST4_LABEL) },
                singleLine = true,
                isError = form.last4Error != null,
                supportingText = { Text(form.last4Error ?: ProfilesText.PROFILE_LAST4_SUPPORT) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wallet_editor_last4"),
            )
        }

        if (form.supportsOverride) {
            SectionHeader(
                title = ProfilesText.OVERRIDE_SECTION,
                supporting = ProfilesText.OVERRIDE_SUPPORT,
            )

            form.overrideSender?.let { sender ->
                SenderValueRow(
                    sender = sender,
                    enabled = !saving,
                    onRemove = actions.onClearOverride,
                    rowTag = "wallet_editor_override_row",
                    removeTag = "wallet_editor_remove_override",
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = form.overrideInput,
                    onValueChange = actions.onOverrideInput,
                    label = { Text(ProfilesText.OVERRIDE_INPUT_LABEL) },
                    singleLine = true,
                    isError = form.overrideError != null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("wallet_editor_override_input"),
                )
                OutlinedButton(
                    onClick = actions.onApplyOverride,
                    enabled = !saving,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("wallet_editor_add_override"),
                ) {
                    Text(ProfilesText.ADD_SENDER)
                }
            }

            form.overrideError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("wallet_editor_override_error"),
                )
            }

            ChooseFromInboxButton(
                onClick = actions.onOpenWalletSenderPicker,
                enabled = !saving,
                testTag = "wallet_editor_pick_sender",
            )
        }

        if (form.showsBillingDates) {
            SectionHeader(
                title = ProfilesText.BILLING_SECTION,
                supporting = ProfilesText.BILLING_SUPPORT,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                WalletDateField(
                    label = ProfilesText.CLOSING_DATE_LABEL,
                    value = form.closingDate,
                    error = form.closingDateError,
                    testTag = "wallet_editor_closing",
                    onClick = { showClosingPicker = true },
                    modifier = Modifier.weight(1f),
                )
                WalletDateField(
                    label = ProfilesText.DUE_DATE_LABEL,
                    value = form.dueDate,
                    error = form.dueDateError,
                    testTag = "wallet_editor_due",
                    onClick = { showDuePicker = true },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (form.isEditing) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            if (!form.isCashGroup) {
                TextButton(
                    onClick = { showMerge = true },
                    enabled = !saving,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("wallet_editor_merge"),
                ) {
                    Text(ProfilesText.MERGE_WALLET)
                }
            }

            TextButton(
                onClick = { showDelete = true },
                enabled = !saving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("wallet_editor_delete"),
            ) {
                Text(
                    text = ProfilesText.DELETE_WALLET,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (showClosingPicker) {
        WalletDatePickerDialog(
            initialDate = form.closingDate ?: LocalDate.now(),
            onDismiss = { showClosingPicker = false },
            onPick = { picked ->
                showClosingPicker = false
                actions.onClosingDate(picked)
            },
        )
    }

    if (showDuePicker) {
        WalletDatePickerDialog(
            initialDate = form.dueDate
                ?: form.closingDate?.plusDays(1)
                ?: LocalDate.now(),
            onDismiss = { showDuePicker = false },
            onPick = { picked ->
                showDuePicker = false
                actions.onDueDate(picked)
            },
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(ProfilesText.DELETE_WALLET_TITLE) },
            text = { Text(ProfilesText.DELETE_WALLET_MESSAGE) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDelete = false
                        actions.onDeleteWallet()
                    },
                    modifier = Modifier.testTag("wallet_editor_delete_confirm"),
                ) {
                    Text(
                        text = ProfilesText.DELETE,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(ProfilesText.CANCEL)
                }
            },
        )
    }

    if (showMerge) {
        MergeWalletDialog(
            sourceName = form.name.ifBlank { "This wallet" },
            wallets = wallets.filter {
                it.groupId == form.groupId &&
                    it.id != form.profileId &&
                    it.type != ProfileType.CASH
            },
            onDismiss = { showMerge = false },
            onConfirm = { targetId ->
                showMerge = false
                actions.onMergeWallet(targetId)
            },
        )
    }
}

@Composable
private fun MergeWalletDialog(
    sourceName: String,
    wallets: List<Profile>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    val targets = wallets.sortedBy { it.name.lowercase() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ProfilesText.MERGE_TITLE) },
        text = {
            Column(
                modifier = Modifier.testTag("wallet_merge_dialog"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(ProfilesText.mergeMessage(sourceName))
                if (targets.isEmpty()) {
                    Text(
                        text = ProfilesText.NO_MERGE_TARGETS,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    targets.forEach { profile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("wallet_merge_target_${profile.id}")
                                .clickable(
                                    role = Role.RadioButton,
                                ) { selectedId = profile.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedId == profile.id,
                                onClick = { selectedId = profile.id },
                            )
                            Column(modifier = Modifier.padding(start = 8.dp)) {
                                Text(profile.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = profileTypeLabel(profile.type),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { selectedId?.let(onConfirm) },
                enabled = selectedId != null,
                modifier = Modifier.testTag("wallet_merge_confirm"),
            ) {
                Text(ProfilesText.MERGE)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(ProfilesText.CANCEL) }
        },
    )
}

/** Read-only, tappable date field that opens a Material date picker. */
@Composable
private fun WalletDateField(
    label: String,
    value: LocalDate?,
    error: String?,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            onClick = onClick,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .testTag(testTag),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value?.format(WALLET_DATE) ?: ProfilesText.CHOOSE_DATE,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (value == null) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
        error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun WalletDatePickerDialog(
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
                        onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("wallet_date_confirm"),
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(ProfilesText.CANCEL) }
        },
    ) {
        DatePicker(state = state)
    }
}

private val WALLET_DATE: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
