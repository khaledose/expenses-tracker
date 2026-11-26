package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.ProfileGroupDao
import com.expensetracker.data.local.ProfileGroupEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Field-level reasons a profile draft cannot be saved. The UI maps these to
 * inline errors; the strings deliberately live in the surface, not here.
 */
enum class ProfileValidationError {
    NAME_REQUIRED,
    TYPE_INVALID,
    TYPE_NOT_ALLOWED,
    BANK_NOT_FOUND,
    LAST4_INVALID,
    DUPLICATE_LAST4,
    CLOSING_DATE_REQUIRED,
    DUE_DATE_REQUIRED,
    DUE_DATE_NOT_AFTER_CLOSING,
    GROUP_NOT_FOUND,
    OVERRIDE_NOT_ALLOWED,
    OVERRIDE_IS_GLOBAL_SENDER,
    OVERRIDE_OWNED_BY_WALLET,
    NOT_FOUND,
}

/** Editable profile fields. Date values are null when the user left them blank. */
data class ProfileDraft(
    val type: ProfileType,
    val name: String,
    val bankId: String?,
    val last4: String?,
    val closingDate: LocalDate?,
    val dueDate: LocalDate?,
    /** Explicit parent profile. New wallets always pass it. */
    val groupId: String? = null,
    /** At most one sender override; null/blank clears the wallet's override. */
    val overrideSender: String? = null,
)

sealed interface ProfileWriteResult {
    data class Saved(val profile: Profile) : ProfileWriteResult

    data class Invalid(val errors: List<ProfileValidationError>) : ProfileWriteResult
}

/**
 * Wallet CRUD orchestration for the Profiles surface.
 *
 * - A wallet always belongs to a profile group. Its type must fit that group:
 *   Cash holds only CASH wallets; a bank holds CREDIT/DEBIT/PREPAID/UNSPECIFIED;
 *   a mobile wallet or other group holds WALLET/UNSPECIFIED/PREPAID.
 * - `(groupId, last4)` is unique for live wallets but is not a database index,
 *   because a soft-deleted card must not block re-creation. The check and the
 *   write therefore live here.
 * - A wallet may own at most one sender override. Cross-table uniqueness with
 *   `bank_senders` and the other overrides is enforced here before writing.
 * - A wallet's stored `needsSetup` flag is derived on every save: it clears
 *   when the type is not UNSPECIFIED and, for CREDIT, both billing dates are
 *   set with the due date after the closing date.
 * - Merge is limited to two wallets of the same group. Delete moves
 *   transactions to Unassigned. The seeded Cash wallet and the last wallet of a
 *   Cash group are protected.
 */
class ProfileManagementService(
    private val database: ExpensesDatabase,
    private val profileDao: ProfileDao,
    private val bankDao: BankDao,
    private val profileGroupDao: ProfileGroupDao,
    private val overrideRepository: ProfileSenderOverrideRepository,
    private val profileRepository: ProfileRepository,
) {

    suspend fun create(draft: ProfileDraft, now: Instant = Instant.now()): ProfileWriteResult =
        write(existing = null, draft = draft, now = now)

    suspend fun update(
        profileId: String,
        draft: ProfileDraft,
        now: Instant = Instant.now(),
    ): ProfileWriteResult {
        val existing = profileRepository.findById(profileId)
            ?: return ProfileWriteResult.Invalid(listOf(ProfileValidationError.NOT_FOUND))
        return write(existing = existing, draft = draft, now = now)
    }

    /**
     * Moves every transaction to [targetId] and removes the source. Only two
     * wallets of the same group can merge; Cash wallets are never merged.
     */
    suspend fun merge(
        sourceId: String,
        targetId: String,
        now: Instant = Instant.now(),
    ): Int {
        if (sourceId == targetId) return 0
        val source = profileRepository.findById(sourceId) ?: return 0
        if (source.type == ProfileType.CASH) return 0
        val target = profileRepository.findById(targetId) ?: return 0
        if (target.type == ProfileType.CASH) return 0
        if (source.groupId != target.groupId) return 0
        val moved = profileRepository.merge(sourceId = sourceId, targetId = targetId, now = now)
        if (profileRepository.findById(sourceId) == null) {
            overrideRepository.deleteForProfile(sourceId)
        }
        return moved
    }

    /**
     * Deletes a wallet after moving its transactions to Unassigned. The seeded
     * Cash wallet is protected, and a Cash group keeps at least one wallet.
     * Its sender override is released so the sender can be reused.
     */
    suspend fun deleteToUnassigned(
        profileId: String,
        now: Instant = Instant.now(),
    ): Int = database.withTransaction {
        val profile = profileRepository.findById(profileId) ?: return@withTransaction 0
        if (profile.type == ProfileType.CASH) {
            val isSeeded = profile.id == SeedData.CASH_PROFILE_ID
            val liveInGroup = profileDao.countActiveForGroup(profile.groupId)
            if (isSeeded || liveInGroup <= 1) return@withTransaction 0
        }
        val moved = profileRepository.deleteToUnassigned(profileId, now)
        if (profileRepository.findById(profileId) == null) {
            overrideRepository.deleteForProfile(profileId)
        }
        moved
    }

    /** True when [profileId] is the seeded, undeletable Cash wallet. */
    fun isProtectedCash(profile: Profile): Boolean =
        profile.type == ProfileType.CASH && profile.id == SeedData.CASH_PROFILE_ID

    private suspend fun write(
        existing: Profile?,
        draft: ProfileDraft,
        now: Instant,
    ): ProfileWriteResult = database.withTransaction {
        val errors = mutableListOf<ProfileValidationError>()

        val name = draft.name.trim()
        if (name.isEmpty()) {
            errors += ProfileValidationError.NAME_REQUIRED
        }

        val overrideSender = draft.overrideSender?.trim()?.takeIf { it.isNotEmpty() }

        // The seeded and any additional Cash wallet are type-locked. Only the
        // name is editable, and Cash never owns a sender.
        if (existing?.type == ProfileType.CASH) {
            if (overrideSender != null) {
                errors += ProfileValidationError.OVERRIDE_NOT_ALLOWED
            }
            if (errors.isNotEmpty()) return@withTransaction ProfileWriteResult.Invalid(errors)
            val updated = existing.copy(
                name = name,
                bankId = null,
                last4 = null,
                closingDate = null,
                dueDate = null,
                needsSetup = false,
                updatedAt = now,
            )
            return@withTransaction save(existing = existing, updated = updated)
        }

        val group = resolveGroup(draft = draft, existing = existing, now = now, errors = errors)
            ?: return@withTransaction ProfileWriteResult.Invalid(errors)

        val type = draft.type
        if (!ProfileRules.isWalletTypeAllowed(group.type, type)) {
            errors += if (type == ProfileType.CASH) {
                ProfileValidationError.TYPE_INVALID
            } else {
                ProfileValidationError.TYPE_NOT_ALLOWED
            }
        }

        val isCashGroup = group.type == ProfileGroupType.CASH
        val last4 = if (isCashGroup) {
            null
        } else {
            draft.last4?.trim()?.takeIf { it.isNotEmpty() }
        }
        if (last4 != null && (last4.length != 4 || last4.any { !it.isDigit() })) {
            errors += ProfileValidationError.LAST4_INVALID
        }

        val isCredit = type == ProfileType.CREDIT
        val closingDate = draft.closingDate.takeIf { isCredit }
        val dueDate = draft.dueDate.takeIf { isCredit }
        if (isCredit) {
            if (closingDate == null && dueDate != null) {
                errors += ProfileValidationError.CLOSING_DATE_REQUIRED
            }
            if (dueDate == null && closingDate != null) {
                errors += ProfileValidationError.DUE_DATE_REQUIRED
            }
            if (closingDate != null && dueDate != null && !dueDate.isAfter(closingDate)) {
                errors += ProfileValidationError.DUE_DATE_NOT_AFTER_CLOSING
            }
        }

        when (validateOverride(overrideSender, existing?.id, group.type)) {
            ProfileValidationError.OVERRIDE_NOT_ALLOWED ->
                errors += ProfileValidationError.OVERRIDE_NOT_ALLOWED

            ProfileValidationError.OVERRIDE_IS_GLOBAL_SENDER ->
                errors += ProfileValidationError.OVERRIDE_IS_GLOBAL_SENDER

            ProfileValidationError.OVERRIDE_OWNED_BY_WALLET ->
                errors += ProfileValidationError.OVERRIDE_OWNED_BY_WALLET

            else -> Unit
        }

        // A changed last4 is always a new card, never a fuzzy match. Only an
        // exact live duplicate inside the same group is rejected here.
        if (
            last4 != null &&
            last4.length == 4 &&
            last4.all { it.isDigit() }
        ) {
            val duplicate = profileDao.findActiveByGroupAndLast4(group.id, last4)
            if (duplicate != null && duplicate.id != existing?.id) {
                errors += ProfileValidationError.DUPLICATE_LAST4
            }
        }

        if (errors.isNotEmpty()) return@withTransaction ProfileWriteResult.Invalid(errors)

        val ready = isReady(type, closingDate, dueDate)
        val bankId = group.bankId
        val profile = existing?.copy(
            groupId = group.id,
            type = type,
            name = name,
            bankId = bankId,
            last4 = last4,
            closingDate = closingDate,
            dueDate = dueDate,
            needsSetup = !ready,
            updatedAt = now,
        ) ?: Profile(
            id = UUID.randomUUID().toString(),
            groupId = group.id,
            type = type,
            name = name,
            bankId = bankId,
            last4 = last4,
            closingDate = closingDate,
            dueDate = dueDate,
            autoCreated = false,
            needsSetup = !ready,
            createdAt = now,
            updatedAt = now,
        )

        val result = save(existing = existing, updated = profile)
        if (result is ProfileWriteResult.Saved) {
            persistOverride(profile.id, overrideSender, now)
        }
        result
    }

    private suspend fun save(existing: Profile?, updated: Profile): ProfileWriteResult {
        val saved = if (existing == null) {
            profileRepository.insert(updated)
        } else {
            profileRepository.update(updated)
        }
        return if (saved) {
            ProfileWriteResult.Saved(updated)
        } else {
            ProfileWriteResult.Invalid(listOf(ProfileValidationError.NOT_FOUND))
        }
    }

    private suspend fun validateOverride(
        overrideSender: String?,
        profileId: String?,
        groupType: ProfileGroupType,
    ): ProfileValidationError? {
        if (overrideSender == null) return null
        if (!ProfileRules.overrideAllowed(groupType)) {
            return ProfileValidationError.OVERRIDE_NOT_ALLOWED
        }
        val normalized = SeedData.normalizeSender(overrideSender)
        if (normalized.isEmpty()) return null
        if (bankDao.findSender(normalized) != null) {
            return ProfileValidationError.OVERRIDE_IS_GLOBAL_SENDER
        }
        val existing = overrideRepository.findBySender(overrideSender)
        if (existing != null && existing.profileId != profileId) {
            return ProfileValidationError.OVERRIDE_OWNED_BY_WALLET
        }
        return null
    }

    private suspend fun persistOverride(
        profileId: String,
        overrideSender: String?,
        now: Instant,
    ) {
        if (overrideSender == null) {
            overrideRepository.deleteForProfile(profileId)
            return
        }
        val existing = overrideRepository.findForProfile(profileId)
        if (existing?.normalizedSender == SeedData.normalizeSender(overrideSender)) return
        overrideRepository.upsert(profileId = profileId, sender = overrideSender, now = now)
    }

    /**
     * Group resolution. An explicit group wins; an edit keeps its group; the
     * legacy bank-based path resolves/creates the bank's BANK group; Cash falls
     * back to the seeded Cash group, then the stable Other group.
     */
    private suspend fun resolveGroup(
        draft: ProfileDraft,
        existing: Profile?,
        now: Instant,
        errors: MutableList<ProfileValidationError>,
    ): ProfileGroup? {
        draft.groupId?.trim()?.takeIf { it.isNotEmpty() }?.let { requested ->
            val group = profileGroupDao.findActive(requested)?.toDomain()
            if (group == null) errors += ProfileValidationError.GROUP_NOT_FOUND
            return group
        }
        existing?.groupId?.let { existingGroupId ->
            profileGroupDao.findActive(existingGroupId)?.let { return it.toDomain() }
        }
        draft.bankId?.trim()?.takeIf { it.isNotEmpty() }?.let { requestedBank ->
            val bank = bankDao.findByIdIgnoreCase(requestedBank)
            if (bank == null || bank.deletedAt != null) {
                errors += ProfileValidationError.BANK_NOT_FOUND
                return null
            }
            profileGroupDao.findActiveByBankId(bank.id)?.let { return it.toDomain() }
            val group = ProfileGroupEntity(
                id = SeedData.bankProfileGroupId(bank.id),
                type = ProfileGroupType.BANK,
                name = bank.name,
                bankId = bank.id,
                autoCreated = bank.autoCreated,
                needsSetup = bank.needsSetup,
                createdAt = now,
                updatedAt = now,
            )
            profileGroupDao.insertIgnore(group)
            return profileGroupDao.findActiveByBankId(bank.id)?.toDomain()
                ?: profileGroupDao.findById(group.id)?.toDomain()
        }
        if (draft.type == ProfileType.CASH) {
            return profileGroupDao.findCash()?.toDomain()
        }
        profileGroupDao.findActive(SeedData.OTHER_PROFILE_GROUP_ID)?.let { return it.toDomain() }
        val other = ProfileGroupEntity(
            id = SeedData.OTHER_PROFILE_GROUP_ID,
            type = ProfileGroupType.OTHER,
            name = SeedData.OTHER_PROFILE_GROUP_NAME,
            bankId = null,
            autoCreated = true,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        profileGroupDao.insertIgnore(other)
        return profileGroupDao.findActive(other.id)?.toDomain()
    }

    private fun isReady(
        type: ProfileType,
        closingDate: LocalDate?,
        dueDate: LocalDate?,
    ): Boolean =
        when (type) {
            ProfileType.CASH -> true
            ProfileType.UNSPECIFIED -> false
            ProfileType.CREDIT ->
                closingDate != null && dueDate != null && dueDate.isAfter(closingDate)
            ProfileType.DEBIT,
            ProfileType.PREPAID,
            ProfileType.WALLET,
            -> true
        }
}
