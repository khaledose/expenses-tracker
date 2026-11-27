package com.expensetracker.ui.profiles

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.domain.billing.BillingCycleCalculator
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import java.time.LocalDate

/**
 * All intents exposed by Profiles. Grouping them keeps the stateful screen, the
 * stateless content used by Compose tests, and both full-screen editors in
 * sync.
 */
data class ProfilesActions(
    val onAddProfile: () -> Unit = {},
    val onOpenDetail: (String) -> Unit = {},
    val onEditProfile: (String) -> Unit = {},
    val onAddWallet: (String) -> Unit = {},
    val onEditWallet: (String) -> Unit = {},
    val onNavigateBack: () -> Unit = {},
    val onProfileName: (String) -> Unit = {},
    val onProfileType: (ProfileGroupType) -> Unit = {},
    val onProfileSenderInput: (String) -> Unit = {},
    val onAddProfileSender: () -> Unit = {},
    val onRemoveProfileSender: (String) -> Unit = {},
    val onPickProfileSender: () -> Unit = {},
    val onSaveProfile: () -> Unit = {},
    val onDeleteProfile: () -> Unit = {},
    val onWalletName: (String) -> Unit = {},
    val onWalletType: (ProfileType) -> Unit = {},
    val onWalletLast4: (String) -> Unit = {},
    val onBillingStartDay: (String) -> Unit = {},
    val onBillingCycleDays: (String) -> Unit = {},
    val onOverrideInput: (String) -> Unit = {},
    val onApplyOverride: () -> Unit = {},
    val onClearOverride: () -> Unit = {},
    val onSaveWallet: () -> Unit = {},
    val onDeleteWallet: () -> Unit = {},
    val onMergeWallet: (String) -> Unit = {},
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
            onAddProfile = viewModel::openCreateGroup,
            onOpenDetail = viewModel::openGroupDetail,
            onEditProfile = viewModel::openEditGroup,
            onAddWallet = viewModel::openCreateWallet,
            onEditWallet = viewModel::openEditWallet,
            onNavigateBack = viewModel::navigateBack,
            onProfileName = viewModel::setGroupName,
            onProfileType = viewModel::setGroupType,
            onProfileSenderInput = viewModel::setGroupSenderInput,
            onAddProfileSender = viewModel::addGroupSender,
            onRemoveProfileSender = viewModel::removeGroupSender,
            onPickProfileSender = viewModel::openGroupSenderPicker,
            onSaveProfile = viewModel::saveGroup,
            onDeleteProfile = viewModel::deleteCurrentGroup,
            onWalletName = viewModel::setWalletName,
            onWalletType = viewModel::setWalletType,
            onWalletLast4 = viewModel::setWalletLast4,
            onBillingStartDay = viewModel::setWalletBillingStartDay,
            onBillingCycleDays = viewModel::setWalletBillingCycleDays,
            onOverrideInput = viewModel::setOverrideInput,
            onApplyOverride = viewModel::applyOverrideInput,
            onClearOverride = viewModel::clearOverride,
            onSaveWallet = viewModel::saveWallet,
            onDeleteWallet = viewModel::deleteCurrentWallet,
            onMergeWallet = viewModel::mergeCurrentWallet,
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

/**
 * Route-driven surface used by both the app and Compose UI tests. List → Detail
 * → full-screen editor; system Back unwinds one level at a time, and the shell
 * owns Back from the list.
 */
@Composable
internal fun ProfilesContent(
    state: ProfilesUiState,
    actions: ProfilesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestInboxPermission: () -> Unit = {},
    today: LocalDate = LocalDate.now(BillingCycleCalculator.BANK_ZONE),
) {
    val route = state.route
    val selectedGroup = state.selectedGroup()

    BackHandler(enabled = route != ProfilesRoute.List && state.senderPicker == null) {
        actions.onNavigateBack()
    }

    when (route) {
        ProfilesRoute.List -> ProfilesListScreen(
            state = state,
            actions = actions,
            onBack = onBack,
            modifier = modifier,
        )

        is ProfilesRoute.Detail -> if (selectedGroup != null) {
            ProfileDetailScreen(
                display = selectedGroup,
                actions = actions,
                onBack = actions.onNavigateBack,
                modifier = modifier,
            )
        } else {
            ProfilesListScreen(
                state = state,
                actions = actions,
                onBack = onBack,
                modifier = modifier,
            )
        }

        is ProfilesRoute.ProfileEditor -> {
            val form = state.groupForm
            when {
                form != null -> ProfileEditorPage(
                    form = form,
                    saving = state.saving,
                    actions = actions,
                    onBack = actions.onNavigateBack,
                    modifier = modifier,
                )

                selectedGroup != null -> ProfileDetailScreen(
                    display = selectedGroup,
                    actions = actions,
                    onBack = actions.onNavigateBack,
                    modifier = modifier,
                )

                else -> ProfilesListScreen(
                    state = state,
                    actions = actions,
                    onBack = onBack,
                    modifier = modifier,
                )
            }
        }

        is ProfilesRoute.WalletEditor -> {
            val form = state.walletForm
            when {
                form != null -> WalletEditorPage(
                    form = form,
                    wallets = state.profiles,
                    saving = state.saving,
                    actions = actions,
                    onBack = actions.onNavigateBack,
                    modifier = modifier,
                    today = today,
                )

                selectedGroup != null -> ProfileDetailScreen(
                    display = selectedGroup,
                    actions = actions,
                    onBack = actions.onNavigateBack,
                    modifier = modifier,
                )

                else -> ProfilesListScreen(
                    state = state,
                    actions = actions,
                    onBack = onBack,
                    modifier = modifier,
                )
            }
        }
    }

    state.senderPicker?.let { picker ->
        SenderPickerDialog(
            state = picker,
            onClose = actions.onCloseSenderPicker,
            onQuery = actions.onSenderQuery,
            onToggle = actions.onToggleSenderChannel,
            onAdd = actions.onAddSelectedSenders,
            onRequestPermission = onRequestInboxPermission,
            onRetry = actions.onRetrySenderChannels,
        )
    }
}
