package com.expensetracker.ui.profiles

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.material3.rememberDatePickerState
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
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState
import com.expensetracker.ui.components.SectionHeader
import com.expensetracker.ui.components.profileTypeLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * All intents exposed by Profiles. Grouping them keeps the stateful screen, the
 * stateless content used by Compose tests, and both editors in sync.
 */
data class ProfilesActions(
    val onAddGroup: () -> Unit = {},
    val onEditGroup: (String) -> Unit = {},
    val onAddWallet: (String) -> Unit = {},
    val onEditWallet: (String) -> Unit = {},
    val onDismissGroup: () -> Unit = {},
    val onDismissWallet: () -> Unit = {},
    val onGroupName: (String) -> Unit = {},
    val onGroupType: (ProfileGroupType) -> Unit = {},
    val onGroupSenderInput: (String) -> Unit = {},
    val onAddGroupSender: () -> Unit = {},
    val onRemoveGroupSender: (String) -> Unit = {},
    val onSaveGroup: () -> Unit = {},
    val onDeleteGroup: () -> Unit = {},
    val onWalletName: (String) -> Unit = {},
    val onWalletType: (ProfileType) -> Unit = {},
    val onWalletLast4: (String) -> Unit = {},
    val onOverrideInput: (String) -> Unit = {},
    val onApplyOverride: () -> Unit = {},
    val onClearOverride: () -> Unit = {},
    val onClosingDate: (LocalDate?) -> Unit = {},
    val onDueDate: (LocalDate?) -> Unit = {},
    val onSaveWallet: () -> Unit = {},
    val onDeleteWallet: () -> Unit = {},
    val onMergeWallet: (String) -> Unit = {},
    val onOpenGroupSenderPicker: () -> Unit = {},
    val onOpenWalletSenderPicker: () -> Unit = {},
    val onCloseSenderPicker: () -> Unit = {},
    val onSenderQuery: (String) -> Unit = {},
    val onToggleSenderChannel: (String) -> Unit = {},
    val onAddSelectedSenders: () -> Unit = {},
    val onRetrySenderChannels: () -> Unit = {},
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
            onAddGroup = viewModel::openCreateGroup,
            onEditGroup = viewModel::openEditGroup,
            onAddWallet = viewModel::openCreateWallet,
            onEditWallet = viewModel::openEditWallet,
            onDismissGroup = viewModel::closeGroupEditor,
            onDismissWallet = viewModel::closeWalletEditor,
            onGroupName = viewModel::setGroupName,
            onGroupType = viewModel::setGroupType,
            onGroupSenderInput = viewModel::setGroupSenderInput,
            onAddGroupSender = viewModel::addGroupSender,
            onRemoveGroupSender = viewModel::removeGroupSender,
            onSaveGroup = viewModel::saveGroup,
            onDeleteGroup = viewModel::deleteCurrentGroup,
            onWalletName = viewModel::setWalletName,
            onWalletType = viewModel::setWalletType,
            onWalletLast4 = viewModel::setWalletLast4,
            onOverrideInput = viewModel::setOverrideInput,
            onApplyOverride = viewModel::applyOverrideInput,
            onClearOverride = viewModel::clearOverride,
            onClosingDate = viewModel::setWalletClosingDate,
            onDueDate = viewModel::setWalletDueDate,
            onSaveWallet = viewModel::saveWallet,
            onDeleteWallet = viewModel::deleteCurrentWallet,
            onMergeWallet = viewModel::mergeCurrentWallet,
            onOpenGroupSenderPicker = viewModel::openGroupSenderPicker,
            onOpenWalletSenderPicker = viewModel::openWalletSenderPicker,
            onCloseSenderPicker = viewModel::closeSenderPicker,
            onSenderQuery = viewModel::setSenderQuery,
            onToggleSenderChannel = viewModel::toggleSenderChannel,
            onAddSelectedSenders = viewModel::addSelectedSenders,
            onRetrySenderChannels = viewModel::retrySenderChannels,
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
    BackHandler(enabled = state.groupForm != null) { actions.onDismissGroup() }
    BackHandler(enabled = state.walletForm != null && state.senderPicker == null) {
        actions.onDismissWallet()
    }
    BackHandler(enabled = state.senderPicker != null) { actions.onCloseSenderPicker() }

    ProfilesList(
        state = state,
        onBack = onBack,
        actions = actions,
        modifier = modifier,
    )

    state.groupForm?.let { form ->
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
            GroupEditorDialog(
                form = form,
                saving = state.saving,
                onDismiss = actions.onDismissGroup,
                actions = actions,
            )
        }
    }

    state.walletForm?.let { form ->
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
            WalletEditorDialog(
                form = form,
                wallets = state.profiles,
                saving = state.saving,
                onDismiss = actions.onDismissWallet,
                actions = actions,
            )
        }
    }
}

@Composable
private fun ProfilesList(
    state: ProfilesUiState,
    onBack: () -> Unit,
    actions: ProfilesActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_profiles"),
    ) {
        AppTopAppBar(
            title = ProfilesText.TITLE,
            navigationIcon = { AppBackButton(onBack = onBack) },
            actions = {
                IconButton(
                    onClick = actions.onAddGroup,
                    modifier = Modifier.testTag("group_add"),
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
                title = "Profiles unavailable",
                message = state.loadError,
                showIcon = false,
                modifier = Modifier.testTag("profiles_error"),
            )

            else -> ProfilesGroupedList(
                state = state,
                actions = actions,
            )
        }
    }
}

@Composable
private fun ProfilesGroupedList(
    state: ProfilesUiState,
    actions: ProfilesActions,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("profiles_list"),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (state.groups.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = ProfilesText.NO_PROFILES,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .testTag("profiles_empty"),
                )
            }
        }

        state.groups.forEachIndexed { groupIndex, group ->
            item(key = "group_${group.group.id}") {
                if (groupIndex > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                ProfileGroupHeaderRow(
                    display = group,
                    onEdit = actions.onEditGroup,
                    onAddWallet = actions.onAddWallet,
                )
            }
            group.wallets.forEachIndexed { index, wallet ->
                item(key = wallet.profile.id) {
                    if (index == 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    WalletRow(display = wallet, onEdit = actions.onEditWallet)
                    if (index != group.wallets.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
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
private fun ProfileGroupHeaderRow(
    display: ProfileGroupDisplay,
    onEdit: (String) -> Unit,
    onAddWallet: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag(display.testTag)
            .clickable(
                onClickLabel = "Edit profile",
                role = Role.Button,
            ) { onEdit(display.group.id) }
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = display.group.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${display.typeLabel} · ${ProfilesText.walletCountLabel(display.walletCount)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!display.group.isCash) {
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
            }
            StatusBadges(
                autoCreated = display.group.autoCreated,
                needsSetup = display.group.needsSetup,
                testId = display.group.id,
            )
        }
        IconButton(
            onClick = { onAddWallet(display.group.id) },
            modifier = Modifier.testTag("wallet_add_${display.group.id}"),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = "Add wallet to ${display.group.name}",
            )
        }
    }
}

@Composable
private fun WalletRow(
    display: WalletRowDisplay,
    onEdit: (String) -> Unit,
) {
    val profile = display.profile
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(display.testTag)
            .clickable(
                onClickLabel = "Edit ${profile.name}",
                role = Role.Button,
            ) { onEdit(profile.id) }
            .semantics(mergeDescendants = true) {}
            .padding(start = 28.dp, top = 10.dp, bottom = 10.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = profile.name,
                style = MaterialTheme.typography.bodyLarge,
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
            display.overrideSender?.let { sender ->
                Text(
                    text = "Override · $sender",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("wallet_override_${profile.id}"),
                )
            }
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
            modifier = Modifier.padding(start = 8.dp),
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
private fun GroupEditorDialog(
    form: ProfileGroupFormState,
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
                .testTag("group_form"),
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
                                modifier = Modifier.testTag("group_form_close"),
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
                        onSave = actions.onSaveGroup,
                        testTag = "group_form_save",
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
                            modifier = Modifier.testTag("group_form_error"),
                        )
                    }

                    StatusBadges(
                        autoCreated = form.autoCreated,
                        needsSetup = form.needsSetup,
                        testId = "group_form",
                    )

                    OutlinedTextField(
                        value = form.name,
                        onValueChange = actions.onGroupName,
                        label = { Text(ProfilesText.GROUP_NAME_LABEL) },
                        singleLine = true,
                        isError = form.nameError != null,
                        supportingText = form.nameError?.let { { Text(it) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("group_form_name"),
                    )

                    if (form.isCash) {
                        Text(
                            text = "${ProfilesText.GROUP_TYPE_LABEL} · " +
                                ProfilesText.profileGroupTypeLabel(ProfileGroupType.CASH),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("group_form_cash_type"),
                        )
                        Text(
                            text = ProfilesText.CASH_LOCKED,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                        ?.let(actions.onGroupType)
                                }
                            },
                            testTag = "group_form_type",
                        )

                        SenderListSection(
                            senders = form.senders,
                            senderInput = form.senderInput,
                            senderError = form.senderError,
                            saving = saving,
                            section = ProfilesText.SENDERS_SECTION,
                            support = ProfilesText.SENDERS_SUPPORT,
                            inputLabel = ProfilesText.SENDER_INPUT_LABEL,
                            emptySupport = ProfilesText.NO_SENDERS,
                            rowTagPrefix = "group_sender",
                            inputTag = "group_form_sender_input",
                            addTag = "group_form_add_sender",
                            pickTag = "group_form_pick_sender",
                            errorTag = "group_form_sender_error",
                            onSenderInput = actions.onGroupSenderInput,
                            onAddSender = actions.onAddGroupSender,
                            onRemoveSender = actions.onRemoveGroupSender,
                            onOpenPicker = actions.onOpenGroupSenderPicker,
                        )
                    }

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    when {
                        form.isCash -> Text(
                            text = "Cash is always available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        form.walletCount > 0 -> Text(
                            text = ProfilesText.groupDeleteBlocked(form.walletCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("group_delete_blocked"),
                        )

                        form.isEditing -> TextButton(
                            onClick = { showDelete = true },
                            enabled = !saving,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("group_form_delete"),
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
                                actions.onDeleteGroup()
                            },
                            modifier = Modifier.testTag("group_delete_confirm"),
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
private fun WalletEditorDialog(
    form: WalletFormState,
    wallets: List<Profile>,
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
                .testTag("wallet_form"),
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
                                modifier = Modifier.testTag("wallet_form_close"),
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
                        onSave = actions.onSaveWallet,
                        testTag = "wallet_form_save",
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
                            modifier = Modifier.testTag("wallet_form_error"),
                        )
                    }

                    Text(
                        text = "${form.groupName} · " +
                            ProfilesText.profileGroupTypeLabel(form.groupType),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("wallet_form_group"),
                    )

                    OutlinedTextField(
                        value = form.name,
                        onValueChange = actions.onWalletName,
                        label = { Text(ProfilesText.WALLET_NAME_LABEL) },
                        singleLine = true,
                        isError = form.nameError != null,
                        supportingText = form.nameError?.let { { Text(it) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wallet_form_name"),
                    )

                    if (form.isCashGroup) {
                        Text(
                            text = ProfileType.CASH.let { profileTypeLabel(it) },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("wallet_form_cash_type"),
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
                            testTag = "wallet_form_type",
                        )

                        OutlinedTextField(
                            value = form.last4,
                            onValueChange = actions.onWalletLast4,
                            label = { Text(ProfilesText.PROFILE_LAST4_LABEL) },
                            singleLine = true,
                            isError = form.last4Error != null,
                            supportingText = form.last4Error?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wallet_form_last4"),
                        )
                    }

                    if (form.supportsOverride) {
                        SectionHeader(
                            title = ProfilesText.OVERRIDE_SECTION,
                            supporting = ProfilesText.OVERRIDE_SUPPORT,
                        )
                        form.overrideSender?.let { sender ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("wallet_override_row"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = sender,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = actions.onClearOverride,
                                    enabled = !saving,
                                    modifier = Modifier.testTag("wallet_form_clear_override"),
                                ) {
                                    Text(ProfilesText.REMOVE)
                                }
                            }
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
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("wallet_form_override_input"),
                            )
                            OutlinedButton(
                                onClick = actions.onApplyOverride,
                                enabled = !saving,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wallet_form_add_override"),
                            ) {
                                Text(ProfilesText.ADD_SENDER)
                            }
                        }
                        form.overrideError?.let { error ->
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("wallet_form_override_error"),
                            )
                        }
                        OutlinedButton(
                            onClick = actions.onOpenWalletSenderPicker,
                            enabled = !saving,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("wallet_form_pick_sender"),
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
                    }

                    if (form.supportsCreditDays) {
                        var showClosingPicker by remember { mutableStateOf(false) }
                        var showDuePicker by remember { mutableStateOf(false) }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            WalletDateField(
                                label = ProfilesText.CLOSING_DATE_LABEL,
                                value = form.closingDate,
                                error = form.closingDateError,
                                testTag = "wallet_form_closing",
                                onClick = { showClosingPicker = true },
                                modifier = Modifier.weight(1f),
                            )
                            WalletDateField(
                                label = ProfilesText.DUE_DATE_LABEL,
                                value = form.dueDate,
                                error = form.dueDateError,
                                testTag = "wallet_form_due",
                                onClick = { showDuePicker = true },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text(
                            text = "A credit wallet clears Needs setup once both dates are " +
                                "set and the due date is after the closing date.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                                    .testTag("wallet_form_merge"),
                            ) {
                                Text(ProfilesText.MERGE_WALLET)
                            }
                        }
                        if (form.isProtectedCash) {
                            Text(
                                text = ProfilesText.PROTECTED_CASH,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("wallet_delete_protected"),
                            )
                        } else {
                            TextButton(
                                onClick = { showDelete = true },
                                enabled = !saving,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wallet_form_delete"),
                            ) {
                                Text(
                                    text = ProfilesText.DELETE_WALLET,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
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
                            modifier = Modifier.testTag("wallet_delete_confirm"),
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
    }
}

@Composable
private fun SenderListSection(
    senders: List<String>,
    senderInput: String,
    senderError: String?,
    saving: Boolean,
    section: String,
    support: String,
    inputLabel: String,
    emptySupport: String,
    rowTagPrefix: String,
    inputTag: String,
    addTag: String,
    pickTag: String,
    errorTag: String,
    onSenderInput: (String) -> Unit,
    onAddSender: () -> Unit,
    onRemoveSender: (String) -> Unit,
    onOpenPicker: () -> Unit,
) {
    SectionHeader(title = section, supporting = support)

    if (senders.isEmpty()) {
        Text(
            text = emptySupport,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("${rowTagPrefix}_empty"),
        )
    } else {
        senders.forEachIndexed { index, sender ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("${rowTagPrefix}_row_$sender"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = sender,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onRemoveSender(sender) },
                    enabled = !saving,
                    modifier = Modifier.testTag("${rowTagPrefix}_remove_$sender"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = "Remove sender $sender",
                    )
                }
            }
            if (index != senders.lastIndex) {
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
            value = senderInput,
            onValueChange = onSenderInput,
            label = { Text(inputLabel) },
            singleLine = true,
            isError = senderError != null,
            modifier = Modifier
                .weight(1f)
                .testTag(inputTag),
        )
        OutlinedButton(
            onClick = onAddSender,
            enabled = !saving,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(addTag),
        ) {
            Text(ProfilesText.ADD_SENDER)
        }
    }

    senderError?.let { error ->
        Text(
            text = error,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag(errorTag),
        )
    }

    OutlinedButton(
        onClick = onOpenPicker,
        enabled = !saving,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(pickTag),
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
 * Read-only button that opens a Material dropdown. Type lists are short, so a
 * menu is the right control; a bottom sheet would add a second navigation
 * layer for no benefit.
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
                modifier = Modifier.testTag("wallet_form_date_confirm"),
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
