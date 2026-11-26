package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Result of [ProfileRepository.findOrCreateDetailed]. */
data class ProfileResolution(
    val profile: Profile?,
    val created: Boolean,
)

/**
 * Profile resolution and lifecycle operations.
 *
 * `findOrCreate` is the frozen seam used by ingestion: it matches a live
 * profile by case-insensitive bank id + exact last4, and only creates one when
 * none exists. The lookup and insert run in one DB transaction, so concurrent
 * workers cannot create two live profiles for the same card even though the
 * `(bankId, last4)` index is intentionally non-unique (soft-deleted rows must
 * not block re-creation).
 */
class ProfileRepository(
    private val database: ExpensesDatabase,
    private val profileDao: ProfileDao,
    private val bankDao: BankDao,
) {

    fun observeProfiles(): Flow<List<Profile>> =
        profileDao.observeActive().map { rows -> rows.map { it.toDomain() } }

    suspend fun listProfiles(): List<Profile> = profileDao.listActive().map { it.toDomain() }

    suspend fun listProfilesForBank(bankId: String): List<Profile> =
        profileDao.listActiveForBank(bankId).map { it.toDomain() }

    suspend fun findById(id: String): Profile? = profileDao.findActive(id)?.toDomain()

    suspend fun findCash(): Profile? = profileDao.findCash()?.toDomain()

    /** Read-only lookup used when auto-create is disabled (Unassigned on miss). */
    suspend fun findByBankAndLast4(bankId: String?, last4: String?): Profile? {
        val trimmedLast4 = last4?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val requestedBankId = bankId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return profileDao.findActiveByBankAndLast4(requestedBankId, trimmedLast4)?.toDomain()
    }

    /**
     * Returns the live profile for [bankId] + [last4], creating an
     * auto-created, needs-setup row when missing.
     *
     * Returns null for the Unassigned case (no bank or no last4), and when the
     * bank is not known locally; creating a bank is T05's responsibility.
     */
    suspend fun findOrCreate(
        bankId: String?,
        inferredType: ProfileType,
        last4: String?,
        now: Instant = Instant.now(),
    ): Profile? = findOrCreateDetailed(bankId, inferredType, last4, now).profile

    /**
     * Same as [findOrCreate] but reports whether the profile was created, so
     * ingestion can emit a "new card detected" event without a second query.
     */
    suspend fun findOrCreateDetailed(
        bankId: String?,
        inferredType: ProfileType,
        last4: String?,
        now: Instant = Instant.now(),
    ): ProfileResolution {
        val trimmedLast4 = last4?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ProfileResolution(profile = null, created = false)
        val requestedBankId = bankId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ProfileResolution(profile = null, created = false)

        return database.withTransaction {
            val bank = bankDao.findByIdIgnoreCase(requestedBankId)
                ?: return@withTransaction ProfileResolution(profile = null, created = false)
            val existing = profileDao.findActiveByBankAndLast4(bank.id, trimmedLast4)
            if (existing != null) {
                ProfileResolution(profile = existing.toDomain(), created = false)
            } else {
                val created = Profile(
                    id = UUID.randomUUID().toString(),
                    type = inferredType,
                    name = "${bank.name} $trimmedLast4",
                    bankId = bank.id,
                    last4 = trimmedLast4,
                    closingDay = null,
                    dueDay = null,
                    autoCreated = true,
                    needsSetup = true,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                )
                profileDao.insert(created.toEntity())
                ProfileResolution(profile = created, created = true)
            }
        }
    }

    suspend fun update(profile: Profile): Boolean = profileDao.update(profile.toEntity()) > 0

    suspend fun setNeedsSetup(
        id: String,
        needsSetup: Boolean,
        now: Instant = Instant.now(),
    ): Boolean = profileDao.setNeedsSetup(id, needsSetup, now) > 0

    suspend fun clearNeedsSetup(id: String, now: Instant = Instant.now()): Boolean =
        setNeedsSetup(id = id, needsSetup = false, now = now)

    /**
     * Moves every transaction from [sourceId] to [targetId] and soft-deletes
     * the source. Returns the number of moved transactions (0 when either
     * profile is missing, they are the same, or the source is Cash).
     *
     * Sync re-queueing for moved rows is orchestration owned by T09.
     */
    suspend fun merge(
        sourceId: String,
        targetId: String,
        now: Instant = Instant.now(),
    ): Int {
        if (sourceId == targetId) return 0
        return database.withTransaction {
            val source = profileDao.findActive(sourceId) ?: return@withTransaction 0
            if (source.type == ProfileType.CASH) return@withTransaction 0
            profileDao.findActive(targetId) ?: return@withTransaction 0
            val moved = profileDao.moveTransactions(
                sourceProfileId = sourceId,
                targetProfileId = targetId,
                now = now,
            )
            profileDao.softDelete(id = sourceId, deletedAt = now, now = now)
            moved
        }
    }

    /**
     * Moves transactions to Unassigned (null profile) and soft-deletes the
     * profile. Cash cannot be deleted. Returns the number of moved rows.
     */
    suspend fun deleteToUnassigned(id: String, now: Instant = Instant.now()): Int =
        database.withTransaction {
            val profile = profileDao.findActive(id) ?: return@withTransaction 0
            if (profile.type == ProfileType.CASH) return@withTransaction 0
            val moved = profileDao.unassignTransactions(profileId = id, now = now)
            profileDao.softDelete(id = id, deletedAt = now, now = now)
            moved
        }

    suspend fun count(): Int = profileDao.count()
}
