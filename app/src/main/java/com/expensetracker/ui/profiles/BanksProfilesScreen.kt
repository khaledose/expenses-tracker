package com.expensetracker.ui.profiles

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState
import com.expensetracker.ui.components.SectionHeader
import com.expensetracker.ui.components.profileTypeLabel

/**
 * All intents exposed by Banks & profiles. Grouping them keeps the stateful
 * screen, the stateless content used by Compose tests, and both editors in sync.
 */
data class ProfilesActions(
    val onAddProfile: () -> Unit = {},
    val onEditProfile: (String) -> Unit = {},
    val onEditBank: (String) -> Unit = {},
    val onDismissProfile: () -> Unit = {},
    val onDismissBank: () -> Unit = {},
    val onName: (String) -> Unit = {},
    val onType: (ProfileType) -> Unit = {},
    val onBank: (String?) -> Unit = {},
    val onLast4: (String) -> Unit = {},
    val onClosingDay: (String) -> Unit = {},
    val onDueDay: (String) -> Unit = {},
    val onSaveProfile: () -> Unit = {},
    val onDeleteProfile: () -> Unit = {},
    val onMergeProfile: (String) -> Unit = {},
    val onBankName: (String) -> Unit = {},
    val onSenderInput: (String) -> Unit = {},
    val onAddSender: () -> Unit = {},
    val onRemoveSender: (String) -> Unit = {},
    val onOpenSenderPicker: () -> Unit = {},
    val onCloseSenderPicker: () -> Unit = {},
    val onSenderQuery: (String) -> Unit = {},
    val onToggleSenderChannel: (String) -> Unit = {},
    val onAddSelectedSenders: () -> Unit = {},
    val onRetrySenderChannels: () -> Unit = {},
    val onSaveBank: () -> Unit = {},
    val onDeleteBank: () -> Unit = {},
)

@Composable
fun BanksProfilesScreen(
    viewModel: ProfilesViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val readLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onSenderPickerPermissionResult(granted) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshSenderPickerPermission()
    }

    ProfilesContent(
        state = state,
        actions = ProfilesActions(
            onAddProfile = viewModel::openCreateProfile,
            onEditProfile = viewModel::openEditProfile,
            onEditBank = viewModel::openEditBank,
            onDismissProfile = viewModel::closeProfileEditor,
            onDismissBank = viewModel::closeBankEditor,
            onName = viewModel::setName,
            onType = viewModel::setType,
            onBank = viewModel::setBank,
            onLast4 = viewModel::setLast4,
            onClosingDay = viewModel::setClosingDay,
            onDueDay = viewModel::setDueDay,
            onSaveProfile = viewModel::saveProfile,
            onDeleteProfile = viewModel::deleteCurrentProfile,
            onMergeProfile = viewModel::mergeCurrentProfile,
            onBankName = viewModel::setBankName,
            onSenderInput = viewModel::setSenderInput,
            onAddSender = viewModel::addSender,
            onRemoveSender = viewModel::removeSender,
            onOpenSenderPicker = viewModel::openSenderPicker,
            onCloseSenderPicker = viewModel::closeSenderPicker,
            onSenderQuery = viewModel::setSenderQuery,
            onToggleSenderChannel = viewModel::toggleSenderChannel,
            onAddSelectedSenders = viewModel::addSelectedSenders,
            onRetrySenderChannels = viewModel::retrySenderChannels,
            onSaveBank = viewModel::saveBank,
            onDeleteBank = viewModel::deleteCurrentBank,
        ),
        onBack = onBack,
        onRequestInboxPermission = {
            readLauncher.launch(Manifest.permission.READ_SMS)
        },
        modifier = modifier,
    )
}

/** State-driven surface used by both the app and Compose UI tests. */
@Composable
internal fun ProfilesContent(
    state: ProfilesUiState,
    actions: ProfilesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestInboxPermission: () -> Unit = {},
) {
    BackHandler(enabled = state.profileForm != null) { actions.onDismissProfile() }
    BackHandler(enabled = state.bankForm != null && state.senderPicker == null) {
        actions.onDismissBank()
    }
    BackHandler(enabled = state.senderPicker != null) { actions.onCloseSenderPicker() }

    ProfilesList(
        state = state,
        onBack = onBack,
        onAddProfile = actions.onAddProfile,
        onEditProfile = actions.onEditProfile,
        onEditBank = actions.onEditBank,
        modifier = modifier,
    )

    state.profileForm?.let { form ->
        ProfileEditorDialog(
            form = form,
            banks = state.banks,
            profiles = state.profiles,
            saving = state.saving,
            onDismiss = actions.onDismissProfile,
            actions = actions,
        )
    }

    state.bankForm?.let { form ->
        val picker = state.senderPicker
        if (picker != null) {
            SenderPickerDialog(
                state = picker,
                onClose = actions.onCloseSenderPicker,
                onQuery = actions.onSenderQuery,
                onToggle = actions.onToggleSenderChannel,
                onAdd = actions.onAddSelectedSenders,
                onRequestPermission = onRequestInboxPermission,
                onRetry = actions.onRetrySenderChannels,
            )
        } else {
            BankEditorDialog(
                form = form,
                saving = state.saving,
                onDismiss = actions.onDismissBank,
                actions = actions,
            )
        }
    }
}

@Composable
private fun ProfilesList(
    state: ProfilesUiState,
    onBack: () -> Unit,
    onAddProfile: () -> Unit,
    onEditProfile: (String) -> Unit,
    onEditBank: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_banks_profiles"),
    ) {
        AppTopAppBar(
            title = ProfilesText.TITLE,
            navigationIcon = { AppBackButton(onBack = onBack) },
            actions = {
                IconButton(
                    onClick = onAddProfile,
                    modifier = Modifier.testTag("profiles_add"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = ProfilesText.ADD_PROFILE,
                    )
                }
            },
        )

        Text(
            text = ProfilesText.SUPPORT,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )

        when {
            state.loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("profiles_loading"),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            }

            state.loadError != null -> EmptyState(
                title = "Banks & profiles unavailable",
                message = state.loadError,
                showIcon = false,
                modifier = Modifier.testTag("profiles_error"),
            )

            else -> ProfilesGroupedList(
                state = state,
                onEditProfile = onEditProfile,
                onEditBank = onEditBank,
            )
        }
    }
}

@Composable
private fun ProfilesGroupedList(
    state: ProfilesUiState,
    onEditProfile: (String) -> Unit,
    onEditBank: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("profiles_list"),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        state.groups.forEachIndexed { groupIndex, group ->
            if (group.key != "cash") {
                item(key = "header_${group.key}") {
                    val bank = group.bank
                    if (bank != null) {
                        if (groupIndex > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                        BankHeaderRow(
                            display = bank,
                            onEdit = onEditBank,
                        )
                    } else {
                        SectionHeader(
                            title = group.title,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
            group.rows.forEachIndexed { index, row ->
                item(key = row.profile.id) {
                    if (group.bank != null && index == 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    ProfileRow(display = row, onEdit = onEditProfile)
                    if (index != group.rows.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }

        if (state.groups.none { it.bank != null }) {
            item(key = "no_banks") {
                Text(
                    text = ProfilesText.NO_BANKS,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .testTag("profiles_no_banks"),
                )
            }
        }

        item(key = "unassigned") {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            UnassignedRow(count = state.unassignedCount)
        }
    }
}

@Composable
private fun BankHeaderRow(
    display: BankRowDisplay,
    onEdit: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag(display.testTag)
            .clickable(
                onClickLabel = "Edit bank",
                role = Role.Button,
            ) { onEdit(display.bank.id) }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = display.bank.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (display.senders.isEmpty()) {
                    ProfilesText.NO_SENDERS
                } else {
                    "SMS: ${display.senders.joinToString(", ")}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            StatusBadges(
                autoCreated = display.bank.autoCreated,
                needsSetup = display.bank.needsSetup,
                testId = display.bank.id,
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun ProfileRow(
    display: ProfileRowDisplay,
    onEdit: (String) -> Unit,
) {
    val profile = display.profile
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag(display.testTag)
            .clickable(
                onClickLabel = "Edit ${profile.name}",
                role = Role.Button,
            ) { onEdit(profile.id) }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = profile.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = display.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            StatusBadges(
                autoCreated = profile.autoCreated,
                needsSetup = profile.needsSetup,
                testId = profile.id,
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusBadges(
    autoCreated: Boolean,
    needsSetup: Boolean,
    testId: String,
) {
    if (!autoCreated && !needsSetup) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        if (autoCreated) {
            StatusBadge(
                text = ProfilesText.AUTO_CREATED,
                modifier = Modifier.testTag("badge_auto_created_$testId"),
            )
        }
        if (needsSetup) {
            StatusBadge(
                text = ProfilesText.NEEDS_SETUP,
                modifier = Modifier.testTag("badge_needs_setup_$testId"),
            )
        }
    }
}

@Composable
private fun StatusBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun UnassignedRow(count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_unassigned")
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = ProfilesText.UNASSIGNED,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = ProfilesText.unassignedSummary(count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProfileEditorDialog(
    form: ProfileFormState,
    banks: List<Bank>,
    profiles: List<Profile>,
    saving: Boolean,
    onDismiss: () -> Unit,
    actions: ProfilesActions,
) {
    var showDelete by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("profile_form"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Scaffold(
                topBar = {
                    AppTopAppBar(
                        title = form.title,
                        navigationIcon = {
                            IconButton(
                                onClick = { if (!saving) onDismiss() },
                                enabled = !saving,
                                modifier = Modifier.testTag("profile_form_close"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arrow_back),
                                    contentDescription = "Back",
                                )
                            }
                        },
                    )
                },
                bottomBar = {
                    SaveBar(
                        saving = saving,
                        onSave = actions.onSaveProfile,
                        testTag = "profile_form_save",
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    form.generalError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("profile_form_error"),
                        )
                    }

                    if (form.isCash) {
                        Text(
                            text = ProfilesText.CASH_LOCKED,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    OutlinedTextField(
                        value = form.name,
                        onValueChange = actions.onName,
                        label = { Text(ProfilesText.PROFILE_NAME_LABEL) },
                        singleLine = true,
                        isError = form.nameError != null,
                        supportingText = form.nameError?.let { { Text(it) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_form_name"),
                    )

                    if (!form.isCash) {
                        PickerField(
                            label = ProfilesText.PROFILE_TYPE_LABEL,
                            value = profileTypeLabel(form.type),
                            options = ProfileType.entries
                                .filter { it != ProfileType.CASH }
                                .map { type ->
                                    PickerOption(
                                        key = type.name,
                                        label = profileTypeLabel(type),
                                    )
                                },
                            onSelect = { key ->
                                key?.let { name ->
                                    ProfileType.entries
                                        .firstOrNull { it.name == name }
                                        ?.let(actions.onType)
                                }
                            },
                            testTag = "profile_form_type",                        )

                        PickerField(
                            label = ProfilesText.PROFILE_BANK_LABEL,
                            value = form.bankId?.let { id ->
                                banks.firstOrNull { it.id == id }?.name
                            } ?: ProfilesText.NO_BANK,
                            options = buildList {
                                add(PickerOption(key = null, label = ProfilesText.NO_BANK))
                                banks.sortedBy { it.name.lowercase() }.forEach { bank ->
                                    add(PickerOption(key = bank.id, label = bank.name))
                                }
                            },
                            onSelect = actions.onBank,
                            testTag = "profile_form_bank",
                        )

                        OutlinedTextField(
                            value = form.last4,
                            onValueChange = actions.onLast4,
                            label = { Text(ProfilesText.PROFILE_LAST4_LABEL) },
                            singleLine = true,
                            isError = form.last4Error != null,
                            supportingText = form.last4Error?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_form_last4"),
                        )
                    }

                    if (!form.isCash && form.type == ProfileType.CREDIT) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            OutlinedTextField(
                                value = form.closingDay,
                                onValueChange = actions.onClosingDay,
                                label = { Text(ProfilesText.CLOSING_DAY_LABEL) },
                                singleLine = true,
                                isError = form.closingDayError != null,
                                supportingText = form.closingDayError?.let { { Text(it) } },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("profile_form_closing"),
                            )
                            OutlinedTextField(
                                value = form.dueDay,
                                onValueChange = actions.onDueDay,
                                label = { Text(ProfilesText.DUE_DAY_LABEL) },
                                singleLine = true,
                                isError = form.dueDayError != null,
                                supportingText = form.dueDayError?.let { { Text(it) } },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("profile_form_due"),
                            )
                        }
                        Text(
                            text = "Billing days are optional now. A credit profile clears " +
                                "Needs setup once both are set.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (form.isEditing && !form.isCash) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        TextButton(
                            onClick = { showMerge = true },
                            enabled = !saving,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("profile_form_merge"),
                        ) {
                            Text(ProfilesText.MERGE_PROFILE)
                        }
                        TextButton(
                            onClick = { showDelete = true },
                            enabled = !saving,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("profile_form_delete"),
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
                            modifier = Modifier.testTag("profile_delete_confirm"),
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
                MergeProfileDialog(
                    sourceName = form.name.ifBlank { "This profile" },
                    profiles = profiles.filter {
                        it.id != form.profileId && it.type != ProfileType.CASH
                    },
                    onDismiss = { showMerge = false },
                    onConfirm = { targetId ->
                        showMerge = false
                        actions.onMergeProfile(targetId)
                    },
                )
            }
        }
    }
}

@Composable
private fun MergeProfileDialog(
    sourceName: String,
    profiles: List<Profile>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    val targets = profiles.sortedBy { it.name.lowercase() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ProfilesText.MERGE_TITLE) },
        text = {
            Column(
                modifier = Modifier.testTag("profile_merge_dialog"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(ProfilesText.mergeMessage(sourceName))
                if (targets.isEmpty()) {
                    Text(
                        text = "Create another profile first, then merge into it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    targets.forEach { profile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("profile_merge_target_${profile.id}")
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
                modifier = Modifier.testTag("profile_merge_confirm"),
            ) {
                Text(ProfilesText.MERGE)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(ProfilesText.CANCEL) }
        },
    )
}

@Composable
private fun BankEditorDialog(
    form: BankFormState,
    saving: Boolean,
    onDismiss: () -> Unit,
    actions: ProfilesActions,
) {
    var showDelete by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("bank_form"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Scaffold(
                topBar = {
                    AppTopAppBar(
                        title = "Edit bank",
                        navigationIcon = {
                            IconButton(
                                onClick = { if (!saving) onDismiss() },
                                enabled = !saving,
                                modifier = Modifier.testTag("bank_form_close"),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arrow_back),
                                    contentDescription = "Back",
                                )
                            }
                        },
                    )
                },
                bottomBar = {
                    SaveBar(
                        saving = saving,
                        onSave = actions.onSaveBank,
                        testTag = "bank_form_save",
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    form.generalError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("bank_form_error"),
                        )
                    }

                    StatusBadges(
                        autoCreated = form.autoCreated,
                        needsSetup = form.needsSetup,
                        testId = "bank_form",
                    )

                    OutlinedTextField(
                        value = form.name,
                        onValueChange = actions.onBankName,
                        label = { Text(ProfilesText.BANK_NAME_LABEL) },
                        singleLine = true,
                        isError = form.nameError != null,
                        supportingText = form.nameError?.let { { Text(it) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bank_form_name"),
                    )

                    SectionHeader(
                        title = ProfilesText.SENDERS_SECTION,
                        supporting = ProfilesText.SENDERS_SUPPORT,
                    )

                    if (form.senders.isEmpty()) {
                        Text(
                            text = ProfilesText.NO_SENDERS,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("bank_senders_empty"),
                        )
                    } else {
                        form.senders.forEachIndexed { index, sender ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("bank_sender_row_$sender"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = sender,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { actions.onRemoveSender(sender) },
                                    enabled = !saving,
                                    modifier = Modifier.testTag("bank_sender_remove_$sender"),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = "Remove sender $sender",
                                    )
                                }
                            }
                            if (index != form.senders.lastIndex) {
                                HorizontalDivider(
                                    thickness = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = form.senderInput,
                            onValueChange = actions.onSenderInput,
                            label = { Text(ProfilesText.SENDER_INPUT_LABEL) },
                            singleLine = true,
                            isError = form.senderError != null,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("bank_form_sender_input"),
                        )
                        OutlinedButton(
                            onClick = actions.onAddSender,
                            enabled = !saving,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("bank_form_add_sender"),
                        ) {
                            Text(ProfilesText.ADD_SENDER)
                        }
                    }

                    form.senderError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("bank_form_sender_error"),
                        )
                    }

                    OutlinedButton(
                        onClick = actions.onOpenSenderPicker,
                        enabled = !saving,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("bank_form_pick_sender"),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_inbox),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = ProfilesText.CHOOSE_FROM_INBOX,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    if (form.profileCount == 0) {
                        TextButton(
                            onClick = { showDelete = true },
                            enabled = !saving,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("bank_form_delete"),
                        ) {
                            Text(
                                text = ProfilesText.DELETE_BANK,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else {
                        Text(
                            text = ProfilesText.bankDeleteBlocked(form.profileCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("bank_delete_blocked"),
                        )
                    }
                }
            }

            if (showDelete) {
                AlertDialog(
                    onDismissRequest = { showDelete = false },
                    title = { Text(ProfilesText.DELETE_BANK_TITLE) },
                    text = { Text(ProfilesText.DELETE_BANK_MESSAGE) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showDelete = false
                                actions.onDeleteBank()
                            },
                            modifier = Modifier.testTag("bank_delete_confirm"),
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
    }
}

@Composable
private fun SaveBar(
    saving: Boolean,
    onSave: () -> Unit,
    testTag: String,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Button(
                onClick = onSave,
                enabled = !saving,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(testTag),
            ) {
                Text(if (saving) ProfilesText.SAVING else ProfilesText.SAVE)
            }
        }
    }
}

private data class PickerOption(
    val key: String?,
    val label: String,
)

/**
 * Read-only button that opens a Material dropdown. Sender/bank/type lists are
 * short, so a simple menu is the right control; a bottom sheet would add a
 * second navigation layer for no benefit.
 */
@Composable
private fun PickerField(
    label: String,
    value: String,
    options: List<PickerOption>,
    onSelect: (String?) -> Unit,
    testTag: String,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(testTag)
                    .semantics { contentDescription = "$label: $value" },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            onSelect(option.key)
                            expanded = false
                        },
                        modifier = Modifier.testTag(
                            "${testTag}_option_${option.key ?: "none"}",
                        ),
                    )
                }
            }
        }
    }
}
