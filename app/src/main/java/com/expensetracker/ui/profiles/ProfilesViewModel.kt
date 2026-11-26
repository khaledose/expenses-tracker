package com.expensetracker.ui.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.ProfileDraft
import com.expensetracker.data.repository.ProfileGroupDeleteResult
import com.expensetracker.data.repository.ProfileGroupDraft
import com.expensetracker.data.repository.ProfileGroupManagementService
import com.expensetracker.data.repository.ProfileGroupValidationError
import com.expensetracker.data.repository.ProfileGroupWriteResult
import com.expensetracker.data.repository.ProfileManagementService
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.ProfileRules
import com.expensetracker.data.repository.ProfileValidationError
import com.expensetracker.data.repository.ProfileWriteResult
import com.expensetracker.data.repository.ProfileGroupRepository
import com.expensetracker.data.repository.ProfileSenderOverrideRepository
import com.expensetracker.data.repository.ProfileUsageStore
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileSenderOverride
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ingest.SmsChannelResult
import com.expensetracker.ingest.SmsInboxChannel
import com.expensetracker.ingest.SmsSenderDirectory
import com.expensetracker.ui.permissions.ReadSmsPermissionChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Two-level Profiles list and editors.
 *
 * The list observes profile groups, wallets, sender IDs, wallet overrides, and
 * the Unassigned transaction count. Saves go through
 * [ProfileGroupManagementService] / [ProfileManagementService] so type rules,
 * sender uniqueness, setup flags, and delete/merge re-queueing cannot be
 * bypassed by the UI.
 */
@HiltViewModel
class ProfilesViewModel @Inject constructor(
    private val bankRepository: BankRepository,
    private val profileRepository: ProfileRepository,
    private val profileGroupRepository: ProfileGroupRepository,
    private val overrideRepository: ProfileSenderOverrideRepository,
    private val profileService: ProfileManagementService,
    private val groupService: ProfileGroupManagementService,
    private val transactionDao: TransactionDao,
    private val usageStore: ProfileUsageStore,
    private val senderDirectory: SmsSenderDirectory,
    private val readPermissionChecker: ReadSmsPermissionChecker,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private data class Snapshot(
        val groups: List<ProfileGroup>,
        val profiles: List<Profile>,
        val senders: List<BankSender>,
        val overrides: List<ProfileSenderOverride>,
        val unassignedCount: Int,
        val usage: Map<String, Int> = emptyMap(),
    )

    private val _uiState = MutableStateFlow(ProfilesUiState())
    val uiState: StateFlow<ProfilesUiState> = _uiState.asStateFlow()

    /**
     * Set when [openEditProfile] arrives before the profile flow has loaded.
     * Resolved once per snapshot; a stale id falls back to the profile detail,
     * then to the list.
     */
    private var pendingDeepLinkProfileId: String? = null

    init {
        viewModelScope.launch {
            combine(
                combine(
                    profileGroupRepository.observeGroups(),
                    profileRepository.observeProfiles(),
                    bankRepository.observeSenders(),
                    overrideRepository.observeAll(),
                    transactionDao.observeUnassignedProfileCount(),
                ) { groups, profiles, senders, overrides, unassigned ->
                    Snapshot(groups, profiles, senders, overrides, unassigned)
                },
                usageStore.observeUsage(),
            ) { snapshot, usage ->
                snapshot.copy(usage = usage)
            }
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update {
                        it.copy(loading = false, loadError = "Could not load profiles.")
                    }
                }
                .collect { snapshot ->
                    _uiState.update { state ->
                        state.copy(
                            loading = false,
                            loadError = null,
                            profileGroups = snapshot.groups,
                            profiles = snapshot.profiles,
                            senders = snapshot.senders,
                            overrides = snapshot.overrides,
                            unassignedCount = snapshot.unassignedCount,
                            groups = ProfileGroups.build(
                                groups = snapshot.groups,
                                profiles = snapshot.profiles,
                                senders = snapshot.senders,
                                overrides = snapshot.overrides,
                                usage = snapshot.usage,
                            ),
                        )
                    }
                    resolvePendingDeepLink()
                    reconcileRoute()
                }
        }
    }

    // ------------------------------------------------------------ navigation

    /** List row tap: open the read-only profile detail surface. */
    fun openGroupDetail(groupId: String) {
        val state = _uiState.value
        if (state.profileGroups.none { it.id == groupId }) return
        _uiState.update { it.copy(route = ProfilesRoute.Detail(groupId)) }
    }

    /** Back inside the destination. The shell owns Back from the list. */
    fun navigateBack() {
        val state = _uiState.value
        if (state.saving) return
        when (val route = state.route) {
            ProfilesRoute.List -> Unit

            is ProfilesRoute.Detail ->
                _uiState.update { it.copy(route = ProfilesRoute.List) }

            is ProfilesRoute.ProfileEditor -> _uiState.update {
                it.copy(
                    groupForm = null,
                    senderPicker = null,
                    route = route.groupId
                        ?.let { groupId -> ProfilesRoute.Detail(groupId) }
                        ?: ProfilesRoute.List,
                )
            }

            is ProfilesRoute.WalletEditor -> _uiState.update {
                it.copy(
                    walletForm = null,
                    senderPicker = null,
                    route = ProfilesRoute.Detail(route.groupId),
                )
            }
        }
    }

    // ---------------------------------------------------------------- groups

    fun openCreateGroup() {
        _uiState.update {
            it.copy(
                groupForm = ProfileGroupFormState(
                    type = ProfileGroupType.BANK,
                ),
                walletForm = null,
                senderPicker = null,
                route = ProfilesRoute.ProfileEditor(groupId = null),
            )
        }
    }

    fun openEditGroup(groupId: String) {
        val state = _uiState.value
        val group = state.profileGroups.firstOrNull { it.id == groupId } ?: return
        val senders = senderNamesFor(group, state.senders)
        val wallets = state.profiles.count { it.groupId == groupId }
        _uiState.update {
            it.copy(
                groupForm = ProfileGroupFormState(
                    groupId = group.id,
                    type = group.type,
                    name = group.name,
                    // Keep the editor single-select even with legacy rows.
                    senders = senders.take(1),
                    isCash = group.type == ProfileGroupType.CASH,
                    walletCount = wallets,
                    autoCreated = group.autoCreated,
                    needsSetup = group.needsSetup,
                ),
                walletForm = null,
                senderPicker = null,
                route = ProfilesRoute.ProfileEditor(groupId = group.id),
            )
        }
    }

    fun closeGroupEditor() = navigateBack()

    fun setGroupName(value: String) = updateGroupForm { it.copy(name = value) }

    fun setGroupType(value: ProfileGroupType) = updateGroupForm { it.copy(type = value) }

    fun setGroupSenderInput(value: String) = updateGroupForm {
        it.copy(senderInput = value, senderError = null)
    }

    /**
     * Adds the one sender the profile may own. Adding another replaces it, so
     * the form can never hold two; the service enforces the same rule.
     */
    fun addGroupSender() {
        val form = _uiState.value.groupForm ?: return
        val raw = form.senderInput.trim()
        if (raw.isEmpty()) {
            setGroupSenderError("Enter a sender ID.")
            return
        }
        val normalized = SeedData.normalizeSender(raw)
        val targetBankId = _uiState.value.profileGroups
            .firstOrNull { it.id == form.groupId }
            ?.bankId
        val current = _uiState.value
        val globalOwner = current.senders.firstOrNull {
            it.normalizedSender == normalized && it.bankId != targetBankId
        }
        if (globalOwner != null) {
            val ownerName = current.profileGroups
                .firstOrNull { it.bankId == globalOwner.bankId }
                ?.name
                ?: "another profile"
            setGroupSenderError("This sender ID is already used by $ownerName.")
            return
        }
        val overrideOwner = current.overrides.firstOrNull {
            it.normalizedSender == normalized
        }
        if (overrideOwner != null) {
            val walletName = current.profiles
                .firstOrNull { it.id == overrideOwner.profileId }
                ?.name
            setGroupSenderError(
                "This sender ID is used by the wallet " +
                    "${walletName ?: "on another profile"}.",
            )
            return
        }
        updateGroupForm {
            it.copy(
                senders = listOf(raw),
                senderInput = "",
                senderError = null,
            )
        }
    }

    fun removeGroupSender(sender: String) {
        updateGroupForm {
            it.copy(
                senders = it.senders.filterNot { existing -> existing == sender },
                senderError = null,
            )
        }
    }

    fun saveGroup() {
        val state = _uiState.value
        val form = state.groupForm ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val draft = ProfileGroupDraft(
                    type = form.type,
                    name = form.name,
                    senders = form.senders,
                )
                val result = if (form.groupId == null) {
                    groupService.create(draft, Instant.now())
                } else {
                    groupService.update(form.groupId, draft, Instant.now())
                }
                when (result) {
                    is ProfileGroupWriteResult.Saved -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                groupForm = null,
                                senderPicker = null,
                                route = ProfilesRoute.Detail(result.group.id),
                            )
                        }
                    }

                    is ProfileGroupWriteResult.Invalid -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                groupForm = form.applyGroupErrors(result),
                            )
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        groupForm = form.copy(generalError = "Could not save the profile."),
                    )
                }
            }
        }
    }

    fun deleteCurrentGroup() {
        val state = _uiState.value
        val form = state.groupForm ?: return
        val groupId = form.groupId ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                when (val result = groupService.delete(groupId, Instant.now())) {
                    ProfileGroupDeleteResult.Deleted -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                groupForm = null,
                                senderPicker = null,
                                route = ProfilesRoute.List,
                            )
                        }
                    }

                    is ProfileGroupDeleteResult.Blocked -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                groupForm = form.copy(
                                    generalError = ProfilesText.groupDeleteBlocked(
                                        result.walletCount,
                                    ),
                                ),
                            )
                        }
                    }

                    ProfileGroupDeleteResult.Protected -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                groupForm = form.copy(
                                    generalError = "Cash cannot be deleted.",
                                ),
                            )
                        }
                    }

                    ProfileGroupDeleteResult.NotFound -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                groupForm = form.copy(
                                    generalError = "This profile no longer exists.",
                                ),
                            )
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        groupForm = form.copy(generalError = "Could not delete the profile."),
                    )
                }
            }
        }
    }

    // --------------------------------------------------------------- wallets

    fun openCreateWallet(groupId: String) {
        val group = _uiState.value.profileGroups.firstOrNull { it.id == groupId } ?: return
        _uiState.update {
            it.copy(
                walletForm = WalletFormState(
                    groupId = group.id,
                    groupType = group.type,
                    groupName = group.name,
                    type = ProfileRules.defaultWalletType(group.type),
                ),
                groupForm = null,
                senderPicker = null,
                route = ProfilesRoute.WalletEditor(groupId = group.id, profileId = null),
            )
        }
    }

    /**
     * Notification / invoice-setup deep link. Opens the wallet editor with the
     * profile detail underneath. If the profile flow has not loaded yet the id
     * is staged and resolved against the first snapshot; a removed wallet falls
     * back to its detail, then to the list.
     */
    fun openEditProfile(profileId: String) {
        if (_uiState.value.loading) {
            pendingDeepLinkProfileId = profileId
            return
        }
        resolveDeepLink(profileId)
    }

    fun openEditWallet(profileId: String) {
        val state = _uiState.value
        val profile = state.profiles.firstOrNull { it.id == profileId } ?: return
        val group = state.profileGroups.firstOrNull { it.id == profile.groupId } ?: return
        val override = state.overrides.firstOrNull { it.profileId == profile.id }
        _uiState.update {
            it.copy(
                walletForm = WalletFormState(
                    profileId = profile.id,
                    groupId = group.id,
                    groupType = group.type,
                    groupName = group.name,
                    type = profile.type,
                    name = profile.name,
                    last4 = profile.last4.orEmpty(),
                    overrideSender = override?.sender,
                    closingDate = profile.closingDate,
                    dueDate = profile.dueDate,
                ),
                groupForm = null,
                senderPicker = null,
                route = ProfilesRoute.WalletEditor(
                    groupId = group.id,
                    profileId = profile.id,
                ),
            )
        }
    }

    fun closeWalletEditor() = navigateBack()

    fun setWalletName(value: String) = updateWalletForm { it.copy(name = value) }

    fun setWalletType(value: ProfileType) = updateWalletForm { it.copy(type = value) }

    fun setWalletLast4(value: String) = updateWalletForm {
        it.copy(last4 = value.filter { character -> character.isDigit() }.take(4))
    }

    fun setWalletClosingDate(value: LocalDate?) = updateWalletForm {
        it.copy(closingDate = value, closingDateError = null)
    }

    fun setWalletDueDate(value: LocalDate?) = updateWalletForm {
        it.copy(dueDate = value, dueDateError = null)
    }

    fun setOverrideInput(value: String) = updateWalletForm {
        it.copy(overrideInput = value, overrideError = null)
    }

    fun applyOverrideInput() {
        val form = _uiState.value.walletForm ?: return
        val raw = form.overrideInput.trim()
        if (raw.isEmpty()) {
            setWalletOverrideError("Enter a sender ID.")
            return
        }
        val normalized = SeedData.normalizeSender(raw)
        val current = _uiState.value
        val globalOwner = current.senders.firstOrNull { it.normalizedSender == normalized }
        if (globalOwner != null) {
            setWalletOverrideError("This sender is already a profile sender ID.")
            return
        }
        val overrideOwner = current.overrides.firstOrNull {
            it.normalizedSender == normalized && it.profileId != form.profileId
        }
        if (overrideOwner != null) {
            val walletName = current.profiles
                .firstOrNull { it.id == overrideOwner.profileId }
                ?.name
            setWalletOverrideError(
                "This sender is already used by ${walletName ?: "another wallet"}.",
            )
            return
        }
        updateWalletForm {
            it.copy(overrideSender = raw, overrideInput = "", overrideError = null)
        }
    }

    fun clearOverride() {
        updateWalletForm { it.copy(overrideSender = null, overrideInput = "", overrideError = null) }
    }

    fun saveWallet() {
        val state = _uiState.value
        val form = state.walletForm ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val override = if (form.supportsOverride) {
                    form.overrideSender ?: form.overrideInput.trim().takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                val draft = ProfileDraft(
                    type = form.type,
                    name = form.name,
                    bankId = null,
                    last4 = if (form.supportsLast4) form.last4 else null,
                    closingDate = if (form.type == ProfileType.CREDIT) {
                        form.closingDate
                    } else {
                        null
                    },
                    dueDate = if (form.type == ProfileType.CREDIT) {
                        form.dueDate
                    } else {
                        null
                    },
                    groupId = form.groupId,
                    overrideSender = override,
                )
                val result = if (form.profileId == null) {
                    profileService.create(draft, Instant.now())
                } else {
                    profileService.update(form.profileId, draft, Instant.now())
                }
                when (result) {
                    is ProfileWriteResult.Saved -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                walletForm = null,
                                senderPicker = null,
                                route = ProfilesRoute.Detail(form.groupId),
                            )
                        }
                    }

                    is ProfileWriteResult.Invalid -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                walletForm = form.applyWalletErrors(result.errors),
                            )
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        walletForm = form.copy(generalError = "Could not save the wallet."),
                    )
                }
            }
        }
    }

    fun deleteCurrentWallet() {
        val state = _uiState.value
        val form = state.walletForm ?: return
        val profileId = form.profileId ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                profileService.deleteToUnassigned(profileId, Instant.now())
                if (profileRepository.findById(profileId) == null) {
                    _uiState.update {
                        it.copy(
                            saving = false,
                            walletForm = null,
                            senderPicker = null,
                            route = ProfilesRoute.Detail(form.groupId),
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            saving = false,
                            walletForm = form.copy(
                                generalError = "Could not delete the wallet.",
                            ),
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        walletForm = form.copy(generalError = "Could not delete the wallet."),
                    )
                }
            }
        }
    }

    fun mergeCurrentWallet(targetId: String) {
        val state = _uiState.value
        val form = state.walletForm ?: return
        val sourceId = form.profileId ?: return
        if (state.saving) return
        if (targetId == sourceId) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                profileService.merge(sourceId, targetId, Instant.now())
                if (profileRepository.findById(sourceId) == null) {
                    _uiState.update {
                        it.copy(
                            saving = false,
                            walletForm = null,
                            senderPicker = null,
                            route = ProfilesRoute.Detail(form.groupId),
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            saving = false,
                            walletForm = form.copy(
                                generalError = "Choose another wallet in this profile.",
                            ),
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        walletForm = form.copy(generalError = "Could not merge the wallet."),
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------- sender picker

    fun openGroupSenderPicker() {
        if (_uiState.value.groupForm == null) return
        // Profiles own exactly one sender, so the picker is single-select.
        openSenderPicker(
            singleSelect = true,
            title = ProfilesText.PICKER_TITLE,
        )
    }

    fun openWalletSenderPicker() {
        val form = _uiState.value.walletForm ?: return
        if (!form.supportsOverride) return
        openSenderPicker(
            singleSelect = true,
            title = ProfilesText.PICKER_OVERRIDE_TITLE,
        )
    }

    private fun openSenderPicker(singleSelect: Boolean, title: String) {
        if (_uiState.value.senderPicker != null) return
        val granted = readPermissionChecker.isGranted()
        _uiState.update {
            it.copy(
                senderPicker = SenderPickerState(
                    singleSelect = singleSelect,
                    title = title,
                    loading = false,
                    needsPermission = !granted,
                ),
            )
        }
        if (granted) loadSenderChannels()
    }

    /** System READ_SMS result from either editor's permission launcher. */
    fun onSenderPickerPermissionResult(granted: Boolean) {
        val picker = _uiState.value.senderPicker ?: return
        if (granted) {
            _uiState.update {
                it.copy(
                    senderPicker = picker.copy(
                        loading = false,
                        needsPermission = false,
                        permissionDenied = false,
                        error = null,
                    ),
                )
            }
            loadSenderChannels()
        } else {
            _uiState.update {
                it.copy(
                    senderPicker = picker.copy(
                        loading = false,
                        needsPermission = false,
                        permissionDenied = true,
                    ),
                )
            }
        }
    }

    /** Covers granting READ_SMS from Android settings while the picker is open. */
    fun refreshSenderPickerPermission() {
        val state = _uiState.value
        val picker = state.senderPicker ?: return
        if (state.groupForm == null && state.walletForm == null) return
        if (picker.loading) return
        if (!readPermissionChecker.isGranted()) return
        if (!picker.needsPermission && !picker.permissionDenied && picker.error == null) return
        loadSenderChannels()
    }

    fun setSenderQuery(value: String) {
        _uiState.update { state ->
            state.copy(senderPicker = state.senderPicker?.copy(query = value))
        }
    }

    fun toggleSenderChannel(normalizedAddress: String) {
        val picker = _uiState.value.senderPicker ?: return
        val normalized = SeedData.normalizeSender(normalizedAddress)
        val option = picker.channels.firstOrNull { it.normalizedAddress == normalized } ?: return
        if (!option.selectable) return
        val selected = when {
            picker.singleSelect && normalized in picker.selected -> emptySet()
            picker.singleSelect -> setOf(normalized)
            normalized in picker.selected -> picker.selected - normalized
            else -> picker.selected + normalized
        }
        _uiState.update { state ->
            state.copy(senderPicker = state.senderPicker?.copy(selected = selected))
        }
    }

    /** Adds the checked channels; Save still commits them. */
    fun addSelectedSenders() {
        val state = _uiState.value
        val picker = state.senderPicker ?: return
        val chosen = picker.channels.filter {
            it.normalizedAddress in picker.selected && it.selectable
        }
        if (chosen.isEmpty()) return

        if (picker.singleSelect) {
            val chosenAddress = chosen.first().address
            if (state.walletForm != null) {
                val wallet = state.walletForm
                _uiState.update {
                    it.copy(
                        walletForm = wallet.copy(
                            overrideSender = chosenAddress,
                            overrideInput = "",
                            overrideError = null,
                        ),
                        senderPicker = null,
                    )
                }
                return
            }
            val group = state.groupForm ?: return
            _uiState.update {
                it.copy(
                    groupForm = group.copy(
                        senders = listOf(chosenAddress),
                        senderInput = "",
                        senderError = null,
                    ),
                    senderPicker = null,
                )
            }
            return
        }

        val group = state.groupForm ?: return
        val existing = group.senders.map { SeedData.normalizeSender(it) }.toSet()
        val additions = chosen
            .map { it.address }
            .filter { SeedData.normalizeSender(it) !in existing }
        _uiState.update {
            it.copy(
                groupForm = if (additions.isEmpty()) {
                    group
                } else {
                    group.copy(
                        senders = (group.senders + additions).sorted(),
                        senderInput = "",
                        senderError = null,
                    )
                },
                senderPicker = null,
            )
        }
    }

    fun closeSenderPicker() {
        _uiState.update { it.copy(senderPicker = null) }
    }

    /** Retries a failed scan without leaving the editor. */
    fun retrySenderChannels() {
        if (_uiState.value.senderPicker == null) return
        loadSenderChannels()
    }

    private fun loadSenderChannels() {
        val state = _uiState.value
        if (state.senderPicker == null) return
        if (state.groupForm == null && state.walletForm == null) return
        if (state.senderPicker.loading) return

        _uiState.update {
            it.copy(
                senderPicker = it.senderPicker?.copy(
                    loading = true,
                    error = null,
                    permissionDenied = false,
                ),
            )
        }
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) { senderDirectory.listChannels() }
                _uiState.update { current ->
                    val picker = current.senderPicker ?: return@update current
                    when (result) {
                        is SmsChannelResult.Loaded -> {
                            val channels = buildSenderChannels(result.scan.channels)
                            val available = channels.map { it.normalizedAddress }.toSet()
                            current.copy(
                                senderPicker = picker.copy(
                                    loading = false,
                                    channels = channels,
                                    selected = picker.selected.intersect(available),
                                    truncated = result.scan.truncated,
                                    needsPermission = false,
                                    permissionDenied = false,
                                    error = null,
                                ),
                            )
                        }

                        SmsChannelResult.PermissionDenied -> current.copy(
                            senderPicker = picker.copy(
                                loading = false,
                                needsPermission = true,
                                error = null,
                            ),
                        )

                        SmsChannelResult.Failed -> current.copy(
                            senderPicker = picker.copy(
                                loading = false,
                                error = ProfilesText.PICKER_ERROR,
                            ),
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update { current ->
                    current.copy(
                        senderPicker = current.senderPicker?.copy(
                            loading = false,
                            error = ProfilesText.PICKER_ERROR,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Marks channels already on the current profile, used as an override, or
     * owned elsewhere so the picker cannot create a save-time uniqueness error.
     */
    private fun buildSenderChannels(
        channels: List<SmsInboxChannel>,
    ): List<SenderChannelOption> {
        val state = _uiState.value
        val groupForm = state.groupForm
        val walletForm = state.walletForm
        val walletMode = walletForm != null

        val targetGroup = state.profileGroups.firstOrNull {
            it.id == (groupForm?.groupId ?: walletForm?.groupId)
        }
        val targetBankId = targetGroup?.bankId
        val alreadyAdded = if (walletMode) {
            walletForm.overrideSender?.let { SeedData.normalizeSender(it) }?.let(::setOf)
                .orEmpty()
        } else {
            groupForm?.senders.orEmpty()
                .map { SeedData.normalizeSender(it) }
                .toSet()
        }
        val groupByBank = state.profileGroups.mapNotNull { group ->
            group.bankId?.let { bankId -> bankId to group }
        }.toMap()
        val ownerBySender = state.senders.associate { sender ->
            sender.normalizedSender to (
                groupByBank[sender.bankId]?.name
                    ?: if (sender.bankId == targetBankId) targetGroup.name else null
                )
        }
        val overrideOwnerBySender = state.overrides.associate { override ->
            val owner = state.profiles.firstOrNull { it.id == override.profileId }
            override.normalizedSender to owner?.name
        }

        return channels.map { channel ->
            val normalized = channel.normalizedAddress
            val added = normalized in alreadyAdded
            val groupOwner = ownerBySender[normalized]
            val overrideOwner = overrideOwnerBySender[normalized]
            SenderChannelOption(
                address = channel.address,
                normalizedAddress = normalized,
                messageCount = channel.messageCount,
                lastReceivedAt = channel.lastReceivedAt,
                alreadyAdded = added,
                ownedByName = when {
                    added -> null
                    overrideOwner != null -> overrideOwner
                    groupOwner != null -> groupOwner
                    else -> null
                },
            )
        }
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Resolves a staged deep link against the loaded snapshot. A missing
     * wallet falls back to its profile detail, then the list.
     */
    private fun resolvePendingDeepLink() {
        val pending = pendingDeepLinkProfileId ?: return
        pendingDeepLinkProfileId = null
        resolveDeepLink(pending)
    }

    private fun resolveDeepLink(profileId: String) {
        val state = _uiState.value
        val profile = state.profiles.firstOrNull { it.id == profileId }
        if (profile != null) {
            val group = state.profileGroups.firstOrNull { it.id == profile.groupId }
            if (group != null) {
                openEditWallet(profile.id)
                return
            }
        }
        if (state.profileGroups.any { it.id == profileId }) {
            _uiState.update { it.copy(route = ProfilesRoute.Detail(profileId)) }
            return
        }
        _uiState.update {
            it.copy(
                route = ProfilesRoute.List,
                groupForm = null,
                walletForm = null,
                senderPicker = null,
            )
        }
    }

    /** Drops a route whose group or form disappeared after a write. */
    private fun reconcileRoute() {
        val state = _uiState.value
        val groupExists = { id: String -> state.profileGroups.any { it.id == id } }
        when (val route = state.route) {
            ProfilesRoute.List -> Unit

            is ProfilesRoute.Detail -> {
                if (!groupExists(route.groupId)) {
                    _uiState.update { it.copy(route = ProfilesRoute.List) }
                }
            }

            is ProfilesRoute.ProfileEditor -> {
                val groupId = route.groupId
                when {
                    state.groupForm == null -> _uiState.update {
                        it.copy(
                            route = groupId
                                ?.takeIf(groupExists)
                                ?.let { id -> ProfilesRoute.Detail(id) }
                                ?: ProfilesRoute.List,
                        )
                    }

                    groupId != null && !groupExists(groupId) -> _uiState.update {
                        it.copy(groupForm = null, route = ProfilesRoute.List)
                    }
                }
            }

            is ProfilesRoute.WalletEditor -> {
                when {
                    state.walletForm == null -> _uiState.update {
                        it.copy(
                            route = route.groupId
                                .takeIf(groupExists)
                                ?.let { id -> ProfilesRoute.Detail(id) }
                                ?: ProfilesRoute.List,
                        )
                    }

                    !groupExists(route.groupId) -> _uiState.update {
                        it.copy(walletForm = null, route = ProfilesRoute.List)
                    }
                }
            }
        }
    }

    private fun updateGroupForm(transform: (ProfileGroupFormState) -> ProfileGroupFormState) {
        _uiState.update { state ->
            val form = state.groupForm ?: return@update state
            state.copy(groupForm = transform(form).withErrorsCleared())
        }
    }

    private fun setGroupSenderError(message: String) {
        _uiState.update { state ->
            val form = state.groupForm ?: return@update state
            state.copy(groupForm = form.copy(senderError = message))
        }
    }

    private fun setWalletOverrideError(message: String) {
        _uiState.update { state ->
            val form = state.walletForm ?: return@update state
            state.copy(walletForm = form.copy(overrideError = message))
        }
    }

    private fun updateWalletForm(transform: (WalletFormState) -> WalletFormState) {
        _uiState.update { state ->
            val form = state.walletForm ?: return@update state
            state.copy(walletForm = transform(form).withErrorsCleared())
        }
    }

    private fun senderNamesFor(
        group: ProfileGroup,
        senders: List<BankSender>,
    ): List<String> {
        val bankId = group.bankId ?: return emptyList()
        return senders.filter { it.bankId == bankId }.map { it.sender }.sorted()
    }

    private fun ProfileGroupFormState.applyGroupErrors(
        result: ProfileGroupWriteResult.Invalid,
    ): ProfileGroupFormState {
        val mapped = copy(
            nameError = if (ProfileGroupValidationError.NAME_REQUIRED in result.errors) {
                "Enter a name."
            } else {
                null
            },
            senderError = when {
                ProfileGroupValidationError.DUPLICATE_SENDER in result.errors ->
                    "Each sender ID can appear only once."

                ProfileGroupValidationError.TOO_MANY_SENDERS in result.errors ->
                    "Each profile can have one sender ID."

                ProfileGroupValidationError.SENDER_OWNED_BY_OTHER in result.errors ->
                    "This sender ID is already used by " +
                        "${result.owningName ?: "another profile"}."

                ProfileGroupValidationError.SENDER_OWNED_BY_WALLET in result.errors ->
                    "This sender ID is used by the wallet " +
                        "${result.owningName ?: "on another profile"}."

                ProfileGroupValidationError.CASH_SENDERS_NOT_ALLOWED in result.errors ->
                    "Cash cannot have sender IDs."

                else -> null
            },
            generalError = when {
                ProfileGroupValidationError.TYPE_INVALID in result.errors ->
                    "Choose a profile type."

                ProfileGroupValidationError.NOT_FOUND in result.errors ->
                    "This profile no longer exists."

                else -> null
            },
        )
        val fieldError = mapped.nameError != null ||
            mapped.senderError != null ||
            mapped.generalError != null
        return if (fieldError) mapped else mapped.copy(generalError = "Could not save the profile.")
    }

    private fun WalletFormState.applyWalletErrors(
        errors: List<ProfileValidationError>,
    ): WalletFormState {
        fun messageOf(vararg candidates: ProfileValidationError): String? = when {
            errors.none { it in candidates } -> null
            ProfileValidationError.NAME_REQUIRED in errors -> "Enter a name."
            ProfileValidationError.LAST4_INVALID in errors ->
                "Enter exactly 4 digits, or leave it blank."
            ProfileValidationError.DUPLICATE_LAST4 in errors ->
                "Another wallet in this profile already uses these last 4 digits."
            ProfileValidationError.CLOSING_DATE_REQUIRED in errors ->
                "Choose a closing date, or clear the due date."
            ProfileValidationError.DUE_DATE_REQUIRED in errors ->
                "Choose a due date, or clear the closing date."
            ProfileValidationError.DUE_DATE_NOT_AFTER_CLOSING in errors ->
                "The due date must be after the closing date."
            ProfileValidationError.GROUP_NOT_FOUND in errors ->
                "Choose a profile that still exists."
            ProfileValidationError.TYPE_INVALID in errors ||
                ProfileValidationError.TYPE_NOT_ALLOWED in errors ->
                "Choose a type that fits this profile."
            ProfileValidationError.OVERRIDE_NOT_ALLOWED in errors ->
                "Cash wallets cannot have a sender."
            ProfileValidationError.OVERRIDE_IS_GLOBAL_SENDER in errors ->
                "This sender is already a profile sender ID."
            ProfileValidationError.OVERRIDE_OWNED_BY_WALLET in errors ->
                "Another wallet already uses this sender."
            ProfileValidationError.NOT_FOUND in errors -> "This wallet no longer exists."
            else -> "Could not save the wallet."
        }

        val mapped = copy(
            nameError = if (ProfileValidationError.NAME_REQUIRED in errors) {
                "Enter a name."
            } else {
                null
            },
            last4Error = when {
                ProfileValidationError.LAST4_INVALID in errors ->
                    "Enter exactly 4 digits, or leave it blank."
                ProfileValidationError.DUPLICATE_LAST4 in errors ->
                    "Another wallet in this profile already uses these last 4 digits."
                else -> null
            },
            overrideError = when {
                ProfileValidationError.OVERRIDE_NOT_ALLOWED in errors ->
                    "Cash wallets cannot have a sender."
                ProfileValidationError.OVERRIDE_IS_GLOBAL_SENDER in errors ->
                    "This sender is already a profile sender ID."
                ProfileValidationError.OVERRIDE_OWNED_BY_WALLET in errors ->
                    "Another wallet already uses this sender."
                else -> null
            },
            closingDateError = if (ProfileValidationError.CLOSING_DATE_REQUIRED in errors) {
                "Choose a closing date, or clear the due date."
            } else {
                null
            },
            dueDateError = when {
                ProfileValidationError.DUE_DATE_REQUIRED in errors ->
                    "Choose a due date, or clear the closing date."
                ProfileValidationError.DUE_DATE_NOT_AFTER_CLOSING in errors ->
                    "The due date must be after the closing date."
                else -> null
            },
            generalError = messageOf(
                ProfileValidationError.TYPE_INVALID,
                ProfileValidationError.TYPE_NOT_ALLOWED,
                ProfileValidationError.GROUP_NOT_FOUND,
                ProfileValidationError.NOT_FOUND,
            ),
        )
        val fieldError = listOf(
            mapped.nameError,
            mapped.last4Error,
            mapped.overrideError,
            mapped.closingDateError,
            mapped.dueDateError,
            mapped.generalError,
        ).any { it != null }
        return if (fieldError) mapped else mapped.copy(generalError = "Could not save the wallet.")
    }
}
