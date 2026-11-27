package com.expensetracker.ui.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.expensetracker.domain.billing.BillingCycleCalculator
import com.expensetracker.domain.billing.BillingCycleText
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.components.SectionHeader
import com.expensetracker.ui.components.profileTypeLabel
import java.time.LocalDate

/**
 * Full-screen wallet editor. Order: name, type, last-4, sender override,
 * credit billing cycle, merge/delete, and a sticky save. Cash hides last-4,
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
    today: LocalDate = LocalDate.now(BillingCycleCalculator.BANK_ZONE),
) {
    var showDelete by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }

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

        if (form.showsBillingCycle) {
            SectionHeader(
                title = ProfilesText.BILLING_SECTION,
                supporting = ProfilesText.BILLING_SUPPORT,
            )

            OutlinedTextField(
                value = form.billingStartDay,
                onValueChange = actions.onBillingStartDay,
                label = { Text(ProfilesText.CYCLE_START_LABEL) },
                singleLine = true,
                isError = form.billingStartDayError != null,
                supportingText = {
                    Text(form.billingStartDayError ?: ProfilesText.CYCLE_START_SUPPORT)
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wallet_editor_cycle_start"),
            )

            OutlinedTextField(
                value = form.billingCycleDays,
                onValueChange = actions.onBillingCycleDays,
                label = { Text(ProfilesText.CYCLE_LENGTH_LABEL) },
                singleLine = true,
                isError = form.billingCycleDaysError != null,
                supportingText = {
                    Text(form.billingCycleDaysError ?: ProfilesText.CYCLE_LENGTH_SUPPORT)
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wallet_editor_cycle_length"),
            )

            val preview = form.billingAnchor?.let { anchor ->
                BillingCycleCalculator.cycleFor(anchor = anchor, date = today)
            }?.let(BillingCycleText::previewLabel)
            if (preview != null) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wallet_editor_cycle_preview"),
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
