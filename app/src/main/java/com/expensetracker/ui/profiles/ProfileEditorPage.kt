package com.expensetracker.ui.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.ui.components.SectionHeader

/**
 * Full-screen profile editor. Order: name, type (locked for Cash), the single
 * sender ID, delete, and a sticky save. Cash hides the sender and delete
 * sections entirely.
 */
@Composable
internal fun ProfileEditorPage(
    form: ProfileGroupFormState,
    saving: Boolean,
    actions: ProfilesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDelete by remember { mutableStateOf(false) }

    EditorPage(
        title = form.title,
        screenTag = "screen_profile_editor",
        onBack = { if (!saving) onBack() },
        saveTag = "profile_editor_save",
        saving = saving,
        onSave = actions.onSaveProfile,
        modifier = modifier,
    ) {
        form.generalError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("profile_editor_error"),
            )
        }

        StatusBadges(
            autoCreated = form.autoCreated,
            needsSetup = form.needsSetup,
            testId = "profile_editor",
        )

        OutlinedTextField(
            value = form.name,
            onValueChange = actions.onProfileName,
            label = { Text(ProfilesText.GROUP_NAME_LABEL) },
            singleLine = true,
            isError = form.nameError != null,
            supportingText = form.nameError?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_editor_name"),
        )

        if (form.isCash) {
            ProfileValueRow(
                label = ProfilesText.GROUP_TYPE_LABEL,
                value = ProfilesText.profileGroupTypeLabel(ProfileGroupType.CASH),
                supporting = ProfilesText.CASH_LOCKED,
                modifier = Modifier.testTag("profile_editor_cash_type"),
            )
        } else {
            PickerField(
                label = ProfilesText.GROUP_TYPE_LABEL,
                value = ProfilesText.profileGroupTypeLabel(form.type),
                options = listOf(
                    ProfileGroupType.BANK,
                    ProfileGroupType.MOBILE_WALLET,
                    ProfileGroupType.OTHER,
                ).map { type ->
                    PickerOption(
                        key = type.name,
                        label = ProfilesText.profileGroupTypeLabel(type),
                    )
                },
                onSelect = { key ->
                    key?.let { name ->
                        ProfileGroupType.entries
                            .firstOrNull { it.name == name }
                            ?.let(actions.onProfileType)
                    }
                },
                testTag = "profile_editor_type",
            )

            SectionHeader(
                title = ProfilesText.SENDER_ID_LABEL,
                supporting = ProfilesText.SENDER_SUPPORT,
            )

            form.sender?.let { sender ->
                SenderValueRow(
                    sender = sender,
                    enabled = !saving,
                    onRemove = { actions.onRemoveProfileSender(sender) },
                    rowTag = "profile_editor_sender_row",
                    removeTag = "profile_editor_remove_sender",
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = form.senderInput,
                    onValueChange = actions.onProfileSenderInput,
                    label = { Text(ProfilesText.SENDER_INPUT_LABEL) },
                    singleLine = true,
                    isError = form.senderError != null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("profile_editor_sender_input"),
                )
                OutlinedButton(
                    onClick = actions.onAddProfileSender,
                    enabled = !saving,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("profile_editor_add_sender"),
                ) {
                    Text(ProfilesText.ADD_SENDER)
                }
            }

            form.senderError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("profile_editor_sender_error"),
                )
            }

            ChooseFromInboxButton(
                onClick = actions.onPickProfileSender,
                enabled = !saving,
                testTag = "profile_editor_pick_sender",
            )
        }

        if (!form.isCash) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            when {
                form.walletCount > 0 -> Text(
                    text = ProfilesText.groupDeleteBlocked(form.walletCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_editor_delete_blocked"),
                )

                form.isEditing -> TextButton(
                    onClick = { showDelete = true },
                    enabled = !saving,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("profile_editor_delete"),
                ) {
                    Text(
                        text = ProfilesText.DELETE_PROFILE,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(ProfilesText.DELETE_PROFILE_TITLE) },
            text = { Text(ProfilesText.DELETE_PROFILE_MESSAGE) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDelete = false
                        actions.onDeleteProfile()
                    },
                    modifier = Modifier.testTag("profile_editor_delete_confirm"),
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
}
