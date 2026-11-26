package com.expensetracker.data.repository

import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.domain.model.Profile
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

        // A changed last4 is always a new card, never a fuzzy match. Only an
        // exact live duplicate is rejected here; the UI never suggests merging.
        if (bankId != null && last4 != null && last4.length == 4 && last4.all { it.isDigit() }) {
            val duplicate = profileDao.findActiveByBankAndLast4(bankId, last4)
            if (duplicate != null && duplicate.id != existing?.id) {
                errors += ProfileValidationError.DUPLICATE_LAST4
            }
        }

        if (errors.isNotEmpty()) return ProfileWriteResult.Invalid(errors)

        val ready = isReady(draft.type, closingDay, dueDay)
        val profile = existing?.copy(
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
