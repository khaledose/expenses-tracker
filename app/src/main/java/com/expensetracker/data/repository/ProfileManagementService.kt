package com.expensetracker.data.repository

import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.ProfileGroupDao
import com.expensetracker.data.local.ProfileGroupEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import java.time.Instant
import java.util.UUID

/**
 * Field-level reasons a profile draft cannot be saved. The UI maps these to
 * inline errors; the strings deliberately live in the surface, not here.
 */
enum class ProfileValidationError {
    NAME_REQUIRED,
    TYPE_INVALID,
    BANK_NOT_FOUND,
    LAST4_INVALID,
    DUPLICATE_LAST4,
    CLOSING_DAY_INVALID,
    DUE_DAY_INVALID,
    GROUP_NOT_FOUND,
    NOT_FOUND,
}

/** Editable profile fields. Day values are null when the user left them blank. */
data class ProfileDraft(
    val type: ProfileType,
    val name: String,
    val bankId: String?,
    val last4: String?,
    val closingDay: Int?,
    val dueDay: Int?,
    /** T02 adds group selection; null keeps/derives the wallet's group. */
    val groupId: String? = null,
)

sealed interface ProfileWriteResult {
    data class Saved(val profile: Profile) : ProfileWriteResult

    data class Invalid(val errors: List<ProfileValidationError>) : ProfileWriteResult
}

/**
 * Profile CRUD orchestration for the Banks & profiles surface.
 *
 * - `(bankId, last4)` is unique for live profiles but is not a database index,
 *   because a soft-deleted card must not block re-creating it. The check and the
 *   write therefore live here.
 * - A profile's stored `needsSetup` flag is derived on every save: it clears
 *   when the type is not UNSPECIFIED and, for CREDIT, both billing days are set.
 *   An incomplete edit keeps the flag set.
 * - Merge and delete reuse [ProfileRepository], which already re-queues moved
 *   transactions and uploads the profile tombstone. Cash is protected in both
 *   directions of a merge.
 */
class ProfileManagementService(
    private val profileDao: ProfileDao,
    private val bankDao: BankDao,
    private val profileGroupDao: ProfileGroupDao,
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
     * Moves every transaction to [targetId] and removes the source. Returns the
     * number moved; zero for a missing/same profile or when either side is the
     * built-in Cash profile. Re-queueing is performed by [ProfileRepository].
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
        return profileRepository.merge(sourceId = sourceId, targetId = targetId, now = now)
    }

    /**
     * Deletes a profile after moving its transactions to Unassigned. Cash cannot
     * be deleted. Re-queueing is performed by [ProfileRepository].
     */
    suspend fun deleteToUnassigned(
        profileId: String,
        now: Instant = Instant.now(),
    ): Int = profileRepository.deleteToUnassigned(profileId, now)

    private suspend fun write(
        existing: Profile?,
        draft: ProfileDraft,
        now: Instant,
    ): ProfileWriteResult {
        val errors = mutableListOf<ProfileValidationError>()

        val name = draft.name.trim()
        if (name.isEmpty()) {
            errors += ProfileValidationError.NAME_REQUIRED
        }

        // The seeded Cash profile is type-locked; only its name can change.
        if (existing?.type == ProfileType.CASH) {
            val updated = existing.copy(
                name = name,
                bankId = null,
                last4 = null,
                closingDay = null,
                dueDay = null,
                needsSetup = false,
                updatedAt = now,
            )
            if (errors.isNotEmpty()) return ProfileWriteResult.Invalid(errors)
            return save(existing = existing, updated = updated)
        }

        if (draft.type == ProfileType.CASH) {
            errors += ProfileValidationError.TYPE_INVALID
        }

        val bankId = draft.bankId?.trim()?.takeIf { it.isNotEmpty() }
        if (bankId != null) {
            val bank = bankDao.findByIdIgnoreCase(bankId)
            if (bank == null || bank.deletedAt != null) {
                errors += ProfileValidationError.BANK_NOT_FOUND
            }
        }

        val last4 = draft.last4?.trim()?.takeIf { it.isNotEmpty() }
        if (last4 != null && (last4.length != 4 || last4.any { !it.isDigit() })) {
            errors += ProfileValidationError.LAST4_INVALID
        }

        val isCredit = draft.type == ProfileType.CREDIT
        val closingDay = draft.closingDay.takeIf { isCredit }
        val dueDay = draft.dueDay.takeIf { isCredit }
        if (closingDay != null && closingDay !in 1..31) {
            errors += ProfileValidationError.CLOSING_DAY_INVALID
        }
        if (dueDay != null && dueDay !in 1..31) {
            errors += ProfileValidationError.DUE_DAY_INVALID
        }

        // A wallet's group is explicit, preserved from the existing row, or
        // derived from its bank (new rows only until T02 exposes the picker).
        val groupId = resolveGroupId(
            requestedGroupId = draft.groupId,
            existingGroupId = existing?.groupId,
            bankId = bankId,
            type = draft.type,
            now = now,
        )
        if (
            groupId == null &&
            ProfileValidationError.BANK_NOT_FOUND !in errors
        ) {
            errors += ProfileValidationError.GROUP_NOT_FOUND
        }

        // A changed last4 is always a new card, never a fuzzy match. Only an
        // exact live duplicate inside the same group is rejected here.
        if (
            groupId != null &&
            last4 != null &&
            last4.length == 4 &&
            last4.all { it.isDigit() }
        ) {
            val duplicate = profileDao.findActiveByGroupAndLast4(groupId, last4)
            if (duplicate != null && duplicate.id != existing?.id) {
                errors += ProfileValidationError.DUPLICATE_LAST4
            }
        }

        if (errors.isNotEmpty()) return ProfileWriteResult.Invalid(errors)

        val ready = isReady(draft.type, closingDay, dueDay)
        val profile = existing?.copy(
            groupId = requireNotNull(groupId),
            type = draft.type,
            name = name,
            bankId = bankId,
            last4 = last4,
            closingDay = closingDay,
            dueDay = dueDay,
            needsSetup = !ready,
            updatedAt = now,
        ) ?: Profile(
            id = UUID.randomUUID().toString(),
            groupId = requireNotNull(groupId),
            type = draft.type,
            name = name,
            bankId = bankId,
            last4 = last4,
            closingDay = closingDay,
            dueDay = dueDay,
            autoCreated = false,
            needsSetup = !ready,
            createdAt = now,
            updatedAt = now,
        )

        return save(existing = existing, updated = profile)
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

    /**
     * Group resolution for the legacy single-level editor. T02 replaces this
     * with an explicit picker; until then:
     * - an explicit group wins,
     * - an edit keeps its existing group,
     * - CASH uses the seeded Cash group,
     * - a bank-backed wallet uses/creates that bank's BANK group,
     * - a bank-less wallet uses a stable OTHER group.
     */
    private suspend fun resolveGroupId(
        requestedGroupId: String?,
        existingGroupId: String?,
        bankId: String?,
        type: ProfileType,
        now: Instant,
    ): String? {
        requestedGroupId?.trim()?.takeIf { it.isNotEmpty() }?.let { requested ->
            return if (profileGroupDao.findActive(requested) != null) requested else null
        }
        existingGroupId?.let { existing ->
            if (profileGroupDao.findActive(existing) != null) return existing
        }
        if (type == ProfileType.CASH) {
            return profileGroupDao.findCash()?.id
        }
        if (bankId != null) {
            val bank = bankDao.findByIdIgnoreCase(bankId) ?: return null
            profileGroupDao.findActiveByBankId(bank.id)?.let { return it.id }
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
            return profileGroupDao.findActiveByBankId(bank.id)?.id ?: group.id
        }
        profileGroupDao.findActive(SeedData.OTHER_PROFILE_GROUP_ID)?.let { return it.id }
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
        return profileGroupDao.findActive(other.id)?.id ?: other.id
    }

    private fun isReady(type: ProfileType, closingDay: Int?, dueDay: Int?): Boolean =
        when (type) {
            ProfileType.CASH -> true
            ProfileType.UNSPECIFIED -> false
            ProfileType.CREDIT -> closingDay != null && dueDay != null
            ProfileType.DEBIT,
            ProfileType.PREPAID,
            ProfileType.WALLET,
            -> true
        }
}
