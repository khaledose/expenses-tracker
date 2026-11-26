package com.expensetracker.ui.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.repository.BankDeleteResult
import com.expensetracker.data.repository.BankDraft
import com.expensetracker.data.repository.BankManagementService
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.BankValidationError
import com.expensetracker.data.repository.BankWriteResult
import com.expensetracker.data.repository.ProfileDraft
import com.expensetracker.data.repository.ProfileManagementService
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.ProfileValidationError
import com.expensetracker.data.repository.ProfileWriteResult
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ingest.SmsChannelResult
import com.expensetracker.ingest.SmsInboxChannel
import com.expensetracker.ingest.SmsSenderDirectory
import com.expensetracker.ui.permissions.ReadSmsPermissionChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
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
 * Banks & profiles list and editors.
 *
 * The list observes banks, profiles, sender IDs, and the Unassigned transaction
 * count. Saves go through [ProfileManagementService] / [BankManagementService]
 * so validation, setup flags, merge/delete re-queueing, and sender uniqueness
 * cannot be bypassed by the UI.
 */
@HiltViewModel
class ProfilesViewModel @Inject constructor(
    private val bankRepository: BankRepository,
    private val profileRepository: ProfileRepository,
    private val profileService: ProfileManagementService,
    private val bankService: BankManagementService,
    private val transactionDao: TransactionDao,
    private val senderDirectory: SmsSenderDirectory,
    private val readPermissionChecker: ReadSmsPermissionChecker,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private data class Snapshot(
        val banks: List<Bank>,
        val profiles: List<Profile>,
        val senders: List<BankSender>,
        val unassignedCount: Int,
    )

    private val _uiState = MutableStateFlow(ProfilesUiState())
    val uiState: StateFlow<ProfilesUiState> = _uiState.asStateFlow()

    private var loadedBanks: List<Bank> = emptyList()
    private var loadedProfiles: List<Profile> = emptyList()
    private var loadedSenders: List<BankSender> = emptyList()

    init {
        viewModelScope.launch {
            combine(
                bankRepository.observeBanks(),
                profileRepository.observeProfiles(),
                bankRepository.observeSenders(),
                transactionDao.observeUnassignedProfileCount(),
            ) { banks, profiles, senders, unassigned ->
                Snapshot(banks, profiles, senders, unassigned)
            }
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update {
                        it.copy(loading = false, loadError = "Could not load banks and profiles.")
                    }
                }
                .collect { snapshot ->
                    loadedBanks = snapshot.banks
                    loadedProfiles = snapshot.profiles
                    loadedSenders = snapshot.senders
                    _uiState.update { state ->
                        state.copy(
                            loading = false,
                            loadError = null,
                            banks = snapshot.banks,
                            profiles = snapshot.profiles,
                            senders = snapshot.senders,
                            unassignedCount = snapshot.unassignedCount,
                            groups = ProfileRows.build(
                                banks = snapshot.banks,
                                profiles = snapshot.profiles,
                                senders = snapshot.senders,
                            ),
                        )
                    }
                }
        }
    }

    fun openCreateProfile() {
        _uiState.update {
            it.copy(
                profileForm = ProfileFormState(),
                bankForm = null,
                senderPicker = null,
            )
        }
    }

    fun openEditProfile(profileId: String) {
        val profile = loadedProfiles.firstOrNull { it.id == profileId } ?: return
        _uiState.update {
            it.copy(
                profileForm = ProfileFormState(
                    profileId = profile.id,
                    isCash = profile.type == ProfileType.CASH,
                    type = profile.type,
                    name = profile.name,
                    bankId = profile.bankId,
                    last4 = profile.last4.orEmpty(),
                    closingDay = profile.closingDay?.toString().orEmpty(),
                    dueDay = profile.dueDay?.toString().orEmpty(),
                ),
                bankForm = null,
                senderPicker = null,
            )
        }
    }

    fun openEditBank(bankId: String) {
        val bank = loadedBanks.firstOrNull { it.id == bankId } ?: return
        val senders = loadedSenders.filter { it.bankId == bankId }.map { it.sender }.sorted()
        val profileCount = loadedProfiles.count {
            it.bankId == bankId && it.type != ProfileType.CASH
        }
        _uiState.update {
            it.copy(
                bankForm = BankFormState(
                    bankId = bank.id,
                    name = bank.name,
                    senders = senders,
                    profileCount = profileCount,
                    autoCreated = bank.autoCreated,
                    needsSetup = bank.needsSetup,
                ),
                profileForm = null,
                senderPicker = null,
            )
        }
    }

    fun closeProfileEditor() {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(profileForm = null, senderPicker = null) }
    }

    fun closeBankEditor() {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(bankForm = null, senderPicker = null) }
    }

    fun setName(value: String) = updateProfileForm { it.copy(name = value) }

    fun setType(value: ProfileType) = updateProfileForm { it.copy(type = value) }

    fun setBank(bankId: String?) = updateProfileForm { it.copy(bankId = bankId) }

    fun setLast4(value: String) = updateProfileForm {
        it.copy(last4 = value.filter { character -> character.isDigit() }.take(4))
    }

    fun setClosingDay(value: String) = updateProfileForm {
        it.copy(closingDay = value.filter { character -> character.isDigit() }.take(2))
    }

    fun setDueDay(value: String) = updateProfileForm {
        it.copy(dueDay = value.filter { character -> character.isDigit() }.take(2))
    }

    fun saveProfile() {
        val state = _uiState.value
        val form = state.profileForm ?: return
        if (state.saving) return

        val draft = ProfileDraft(
            type = form.type,
            name = form.name,
            bankId = if (form.isCash) null else form.bankId,
            last4 = if (form.isCash) null else form.last4,
            closingDay = if (form.type == ProfileType.CREDIT) {
                form.closingDay.trim().toIntOrNull()
            } else {
                null
            },
            dueDay = if (form.type == ProfileType.CREDIT) {
                form.dueDay.trim().toIntOrNull()
            } else {
                null
            },
        )

        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val result = if (form.profileId == null) {
                    profileService.create(draft, Instant.now())
                } else {
                    profileService.update(form.profileId, draft, Instant.now())
                }
                when (result) {
                    is ProfileWriteResult.Saved -> {
                        _uiState.update { it.copy(saving = false, profileForm = null) }
                    }

                    is ProfileWriteResult.Invalid -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                profileForm = form.applyProfileErrors(result.errors),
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
                        profileForm = form.copy(generalError = "Could not save the profile."),
                    )
                }
            }
        }
    }

    fun deleteCurrentProfile() {
        val state = _uiState.value
        val form = state.profileForm ?: return
        val profileId = form.profileId ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                profileService.deleteToUnassigned(profileId, Instant.now())
                _uiState.update { it.copy(saving = false, profileForm = null) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        profileForm = form.copy(
                            generalError = "Could not delete the profile.",
                        ),
                    )
                }
            }
        }
    }

    fun mergeCurrentProfile(targetId: String) {
        val state = _uiState.value
        val form = state.profileForm ?: return
        val sourceId = form.profileId ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                profileService.merge(sourceId, targetId, Instant.now())
                _uiState.update { it.copy(saving = false, profileForm = null) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        profileForm = form.copy(
                            generalError = "Could not merge the profile.",
                        ),
                    )
                }
            }
        }
    }

    fun setBankName(value: String) = updateBankForm { it.copy(name = value) }

    fun setSenderInput(value: String) = updateBankForm {
        it.copy(senderInput = value, senderError = null)
    }

    fun addSender() {
        val form = _uiState.value.bankForm ?: return
        val raw = form.senderInput.trim()
        if (raw.isEmpty()) {
            _uiState.update {
                it.copy(
                    bankForm = form.copy(senderError = "Enter a sender ID."),
                )
            }
            return
        }
        val normalized = SeedData.normalizeSender(raw)
        val duplicate = form.senders.any { SeedData.normalizeSender(it) == normalized }
        if (duplicate) {
            _uiState.update {
                it.copy(
                    bankForm = form.copy(
                        senderError = "This sender ID is already in the list.",
                    ),
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                bankForm = form.copy(
                    senders = (form.senders + raw).sorted(),
                    senderInput = "",
                    senderError = null,
                ),
            )
        }
    }

    fun removeSender(sender: String) {
        updateBankForm { form ->
            form.copy(
                senders = form.senders.filterNot { it == sender },
                senderError = null,
            )
        }
    }

    /**
     * Opens the inbox sender picker without requesting permission itself. When
     * [ReadSmsPermissionChecker] says no, the UI shows the prominent disclosure
     * and launches the system dialog; [onSenderPickerPermissionResult] resumes.
     */
    fun openSenderPicker() {
        val state = _uiState.value
        if (state.bankForm == null || state.senderPicker != null) return
        val granted = readPermissionChecker.isGranted()
        _uiState.update {
            it.copy(
                senderPicker = SenderPickerState(
                    loading = false,
                    needsPermission = !granted,
                ),
            )
        }
        if (granted) loadSenderChannels()
    }

    /** System READ_SMS result from the bank editor's permission launcher. */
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
        if (state.bankForm == null || picker.loading) return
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
        val selected = if (normalized in picker.selected) {
            picker.selected - normalized
        } else {
            picker.selected + normalized
        }
        _uiState.update { state ->
            state.copy(senderPicker = state.senderPicker?.copy(selected = selected))
        }
    }

    /** Adds the checked channels to the bank form; Save still commits them. */
    fun addSelectedSenders() {
        val state = _uiState.value
        val picker = state.senderPicker ?: return
        val form = state.bankForm ?: return
        val chosen = picker.channels.filter {
            it.normalizedAddress in picker.selected && it.selectable
        }
        if (chosen.isEmpty()) return

        val existing = form.senders.map { SeedData.normalizeSender(it) }.toSet()
        val additions = chosen
            .map { it.address }
            .filter { SeedData.normalizeSender(it) !in existing }
        _uiState.update {
            it.copy(
                bankForm = if (additions.isEmpty()) {
                    form
                } else {
                    form.copy(
                        senders = (form.senders + additions).sorted(),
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
        if (state.bankForm == null || state.senderPicker == null) return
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
                val latestForm = _uiState.value.bankForm ?: return@launch
                _uiState.update { current ->
                    val picker = current.senderPicker ?: return@update current
                    when (result) {
                        is SmsChannelResult.Loaded -> {
                            val channels = buildSenderChannels(result.scan.channels, latestForm)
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
     * Marks channels already on this bank or bound to another bank so the
     * picker cannot create a save-time uniqueness error.
     */
    private fun buildSenderChannels(
        channels: List<SmsInboxChannel>,
        form: BankFormState,
    ): List<SenderChannelOption> {
        val onThisBank = form.senders
            .map { SeedData.normalizeSender(it) }
            .toSet()
        val ownerBySender = loadedSenders.associateBy {
            SeedData.normalizeSender(it.sender)
        }
        return channels.map { channel ->
            val owner = ownerBySender[channel.normalizedAddress]
            val ownerBank = owner?.let { binding ->
                loadedBanks.firstOrNull { it.id == binding.bankId }
            }
            val alreadyAdded = channel.normalizedAddress in onThisBank
            SenderChannelOption(
                address = channel.address,
                normalizedAddress = channel.normalizedAddress,
                messageCount = channel.messageCount,
                lastReceivedAt = channel.lastReceivedAt,
                alreadyOnThisBank = alreadyAdded,
                ownedByBankName = when {
                    alreadyAdded || owner == null -> null
                    ownerBank == null -> "another bank"
                    else -> ownerBank.name
                },
            )
        }
    }

    fun saveBank() {
        val state = _uiState.value
        val form = state.bankForm ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val result = bankService.save(
                    bankId = form.bankId,
                    draft = BankDraft(name = form.name, senders = form.senders),
                    now = Instant.now(),
                )
                when (result) {
                    is BankWriteResult.Saved -> {
                        _uiState.update { it.copy(saving = false, bankForm = null) }
                    }

                    is BankWriteResult.Invalid -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                bankForm = form.applyBankErrors(result),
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
                        bankForm = form.copy(generalError = "Could not save the bank."),
                    )
                }
            }
        }
    }

    fun deleteCurrentBank() {
        val state = _uiState.value
        val form = state.bankForm ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                when (val result = bankService.delete(form.bankId, Instant.now())) {
                    BankDeleteResult.Deleted -> {
                        _uiState.update { it.copy(saving = false, bankForm = null) }
                    }

                    is BankDeleteResult.Blocked -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                bankForm = form.copy(
                                    generalError = ProfilesText.bankDeleteBlocked(
                                        result.profileCount,
                                    ),
                                ),
                            )
                        }
                    }

                    BankDeleteResult.NotFound -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                bankForm = form.copy(generalError = "This bank no longer exists."),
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
                        bankForm = form.copy(generalError = "Could not delete the bank."),
                    )
                }
            }
        }
    }

    private fun updateProfileForm(transform: (ProfileFormState) -> ProfileFormState) {
        _uiState.update { state ->
            val form = state.profileForm ?: return@update state
            state.copy(profileForm = transform(form).withErrorsCleared())
        }
    }

    private fun updateBankForm(transform: (BankFormState) -> BankFormState) {
        _uiState.update { state ->
            val form = state.bankForm ?: return@update state
            state.copy(bankForm = transform(form).withErrorsCleared())
        }
    }

    private fun ProfileFormState.applyProfileErrors(
        errors: List<ProfileValidationError>,
    ): ProfileFormState {
        fun messageOf(vararg candidates: ProfileValidationError): String? = when {
            errors.none { it in candidates } -> null
            ProfileValidationError.NAME_REQUIRED in errors -> "Enter a name."
            ProfileValidationError.LAST4_INVALID in errors ->
                "Enter exactly 4 digits, or leave it blank."
            ProfileValidationError.DUPLICATE_LAST4 in errors ->
                "Another profile already uses this card at the same bank."
            ProfileValidationError.CLOSING_DAY_INVALID in errors ||
                ProfileValidationError.DUE_DAY_INVALID in errors ->
                "Enter a day from 1 to 31."
            ProfileValidationError.BANK_NOT_FOUND in errors ->
                "Choose a bank that still exists."
            ProfileValidationError.TYPE_INVALID in errors -> "Choose a profile type."
            ProfileValidationError.NOT_FOUND in errors -> "This profile no longer exists."
            else -> "Could not save the profile."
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
                    "Another profile already uses this card at the same bank."
                else -> null
            },
            closingDayError = if (ProfileValidationError.CLOSING_DAY_INVALID in errors) {
                "Enter a day from 1 to 31."
            } else {
                null
            },
            dueDayError = if (ProfileValidationError.DUE_DAY_INVALID in errors) {
                "Enter a day from 1 to 31."
            } else {
                null
            },
            generalError = messageOf(
                ProfileValidationError.TYPE_INVALID,
                ProfileValidationError.BANK_NOT_FOUND,
                ProfileValidationError.NOT_FOUND,
            ),
        )
        val fieldError = listOf(
            mapped.nameError,
            mapped.last4Error,
            mapped.closingDayError,
            mapped.dueDayError,
            mapped.generalError,
        ).any { it != null }
        return if (fieldError) mapped else mapped.copy(generalError = "Could not save the profile.")
    }

    private fun BankFormState.applyBankErrors(result: BankWriteResult.Invalid): BankFormState {
        val mapped = copy(
            nameError = if (BankValidationError.NAME_REQUIRED in result.errors) {
                "Enter a bank name."
            } else {
                null
            },
            senderError = when {
                BankValidationError.DUPLICATE_SENDER in result.errors ->
                    "Each sender ID can appear only once."
                BankValidationError.SENDER_OWNED_BY_OTHER in result.errors ->
                    "This sender ID is already used by " +
                        "${result.owningBankName ?: "another bank"}."
                else -> null
            },
            generalError = if (BankValidationError.NOT_FOUND in result.errors) {
                "This bank no longer exists."
            } else {
                null
            },
        )
        val fieldError = mapped.nameError != null ||
            mapped.senderError != null ||
            mapped.generalError != null
        return if (fieldError) mapped else mapped.copy(generalError = "Could not save the bank.")
    }
}
