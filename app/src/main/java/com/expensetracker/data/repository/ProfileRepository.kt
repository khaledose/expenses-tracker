package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.BankEntity
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.ProfileGroupDao
import com.expensetracker.data.local.ProfileGroupEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.data.sync.SyncOutboxWriter
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroupType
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
 * `findOrCreate(groupId, ...)` is the group-aware contract: it matches a live
 * wallet by exact last4 inside one group and only creates one when none
 * exists. Lookup and insert run in one DB transaction, so concurrent workers
 * cannot create two live wallets for the same card even though the index is
 * intentionally non-unique (soft-deleted rows must not block re-creation).
 *
 * `findOrCreateDetailed(bankId, ...)` is the bank-based compatibility seam
 * used by ingestion until T03 switches it to the sender-route resolver. It
 * resolves (and, for a bank inserted outside [BankRepository], lazily creates)
 * the bank's BANK group before delegating to the same group-aware path.
 */
class ProfileRepository(
    private val database: ExpensesDatabase,
    private val profileDao: ProfileDao,
    private val bankDao: BankDao,
    private val profileGroupDao: ProfileGroupDao,
    private val syncOutboxWriter: SyncOutboxWriter,
) {

    fun observeProfiles(): Flow<List<Profile>> =
        profileDao.observeActive().map { rows -> rows.map { it.toDomain() } }

    suspend fun listProfiles(): List<Profile> = profileDao.listActive().map { it.toDomain() }

    suspend fun listProfilesForBank(bankId: String): List<Profile> =
        profileDao.listActiveForBank(bankId).map { it.toDomain() }

    suspend fun listProfilesForGroup(groupId: String): List<Profile> =
        profileDao.listActiveForGroup(groupId).map { it.toDomain() }

    suspend fun findById(id: String): Profile? = profileDao.findActive(id)?.toDomain()

    suspend fun findCash(): Profile? = profileDao.findCash()?.toDomain()

    /** Read-only lookup used when auto-create is disabled (Unassigned on miss). */
    suspend fun findByBankAndLast4(bankId: String?, last4: String?): Profile? {
        val trimmedLast4 = last4?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val requestedBankId = bankId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return profileDao.findActiveByBankAndLast4(requestedBankId, trimmedLast4)?.toDomain()
    }

    /** Read-only group-scoped last-4 lookup (auto-create off / forced routes). */
    suspend fun findByGroupAndLast4(groupId: String?, last4: String?): Profile? {
        val trimmedLast4 = last4?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val requestedGroupId = groupId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return profileDao.findActiveByGroupAndLast4(requestedGroupId, trimmedLast4)?.toDomain()
    }

    /**
     * Group-level fallback for a message with no card suffix: returns the single
     * live wallet without a last4, or creates an "Account" wallet
     * ([ProfileType.UNSPECIFIED]) when the group has none.
     *
     * Returns null (Unassigned) for a missing group or when several null-last4
     * wallets make the destination ambiguous. Callers that run inside their own
     * transaction still get a consistent read because the lookup and the insert
     * are serialized here.
     */
    suspend fun findOrCreateAccountInGroup(
        groupId: String?,
        now: Instant = Instant.now(),
    ): ProfileResolution {
        val requestedGroupId = groupId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ProfileResolution(profile = null, created = false)

        return database.withTransaction {
            val group = profileGroupDao.findActive(requestedGroupId)
                ?: return@withTransaction ProfileResolution(profile = null, created = false)
            val nullLast4 = profileDao.listActiveForGroup(group.id).filter { it.last4 == null }
            when {
                nullLast4.size == 1 ->
                    ProfileResolution(profile = nullLast4.single().toDomain(), created = false)
                nullLast4.size > 1 ->
                    ProfileResolution(profile = null, created = false)
                else -> {
                    val bankId = group.bankId
                        ?.let { bankDao.findByIdIgnoreCase(it) }
                        ?.takeIf { it.deletedAt == null }
                        ?.id
                    val created = Profile(
                        id = UUID.randomUUID().toString(),
                        groupId = group.id,
                        type = ProfileType.UNSPECIFIED,
                        name = "Account",
                        bankId = bankId,
                        last4 = null,
                        closingDate = null,
                        dueDate = null,
                        autoCreated = true,
                        needsSetup = true,
                        createdAt = now,
                        updatedAt = now,
                        deletedAt = null,
                    )
                    profileDao.insert(created.toEntity())
                    syncOutboxWriter.enqueueProfile(created.id, now)
                    ProfileResolution(profile = created, created = true)
                }
            }
        }
    }

    /**
     * Returns the live wallet for [groupId] + [last4], creating an
     * auto-created, needs-setup row when missing.
     *
     * Returns null for the Unassigned case (no group or no last4) and when the
     * group is missing or tombstoned.
     */
    suspend fun findOrCreate(
        groupId: String?,
        inferredType: ProfileType,
        last4: String?,
        now: Instant = Instant.now(),
    ): Profile? = findOrCreateInGroupDetailed(groupId, inferredType, last4, now).profile

    /**
     * Same as [findOrCreate] but reports whether the wallet was created, so
     * ingestion can emit a "new card detected" event without a second query.
     */
    suspend fun findOrCreateInGroupDetailed(
        groupId: String?,
        inferredType: ProfileType,
        last4: String?,
        now: Instant = Instant.now(),
    ): ProfileResolution {
        val trimmedLast4 = last4?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ProfileResolution(profile = null, created = false)
        val requestedGroupId = groupId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return ProfileResolution(profile = null, created = false)

        return database.withTransaction {
            val group = profileGroupDao.findActive(requestedGroupId)
                ?: return@withTransaction ProfileResolution(profile = null, created = false)
            resolveInGroup(group, inferredType, trimmedLast4, now)
        }
    }

    /**
     * Bank-based compatibility seam for ingestion and the legacy Banks screen.
     * The bank's BANK group is created atomically when it is missing, which
     * keeps banks inserted directly through [BankDao] usable in tests.
     */
    suspend fun findOrCreateForBank(
        bankId: String?,
        inferredType: ProfileType,
        last4: String?,
        now: Instant = Instant.now(),
    ): Profile? = findOrCreateDetailed(bankId, inferredType, last4, now).profile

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
            val group = ensureBankGroup(bank, now)
            resolveInGroup(group, inferredType, trimmedLast4, now)
        }
    }

    private suspend fun resolveInGroup(
        group: ProfileGroupEntity,
        inferredType: ProfileType,
        last4: String,
        now: Instant,
    ): ProfileResolution {
        val existing = profileDao.findActiveByGroupAndLast4(group.id, last4)
        if (existing != null) {
            return ProfileResolution(profile = existing.toDomain(), created = false)
        }
        val bankId = group.bankId
            ?.let { bankDao.findByIdIgnoreCase(it) }
            ?.takeIf { it.deletedAt == null }
            ?.id
        val created = Profile(
            id = UUID.randomUUID().toString(),
            groupId = group.id,
            type = inferredType,
            name = "${group.name} $last4",
            bankId = bankId,
            last4 = last4,
            closingDate = null,
            dueDate = null,
            autoCreated = true,
            needsSetup = true,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        profileDao.insert(created.toEntity())
        syncOutboxWriter.enqueueProfile(created.id, now)
        return ProfileResolution(profile = created, created = true)
    }

    private suspend fun ensureBankGroup(bank: BankEntity, now: Instant): ProfileGroupEntity {
        profileGroupDao.findActiveByBankId(bank.id)?.let { return it }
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
        return profileGroupDao.findActiveByBankId(bank.id)
            ?: profileGroupDao.findById(group.id)
            ?: error("Could not ensure the BANK group for ${bank.id}")
    }

    /** Saves the profile and re-queues its sync row (a no-op if unchanged). */
    suspend fun update(profile: Profile): Boolean = database.withTransaction {
        if (profileDao.update(profile.toEntity()) <= 0) {
            return@withTransaction false
        }
        syncOutboxWriter.enqueueProfile(profile.id, profile.updatedAt)
        true
    }

    /**
     * Inserts a user-created profile and queues it for sync. Uniqueness and
     * needs-setup derivation are owned by
     * [com.expensetracker.data.repository.ProfileManagementService].
     */
    suspend fun insert(profile: Profile): Boolean = database.withTransaction {
        profileDao.insert(profile.toEntity())
        syncOutboxWriter.enqueueProfile(profile.id, profile.updatedAt)
        true
    }

    suspend fun setNeedsSetup(
        id: String,
        needsSetup: Boolean,
        now: Instant = Instant.now(),
    ): Boolean = database.withTransaction {
        if (profileDao.setNeedsSetup(id, needsSetup, now) <= 0) {
            return@withTransaction false
        }
        syncOutboxWriter.enqueueProfile(id, now)
        true
    }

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
            // The source tombstone propagates, and every moved row is sent
            // again against its new parent.
            syncOutboxWriter.enqueueProfile(sourceId, now)
            syncOutboxWriter.enqueueProfile(targetId, now)
            syncOutboxWriter.requeueTransactionsForProfile(targetId, now)
            moved
        }
    }

    /**
     * Moves transactions to Unassigned (null profile) and soft-deletes the
     * profile. The seeded Cash wallet is protected; an extra wallet inside the
     * Cash group may be removed as long as one live Cash wallet remains.
     * Returns the number of moved rows.
     */
    suspend fun deleteToUnassigned(id: String, now: Instant = Instant.now()): Int =
        database.withTransaction {
            val profile = profileDao.findActive(id) ?: return@withTransaction 0
            if (profile.type == ProfileType.CASH) {
                val isSeeded = profile.id == SeedData.CASH_PROFILE_ID
                val liveInGroup = profileDao.countActiveForGroup(profile.groupId)
                if (isSeeded || liveInGroup <= 1) return@withTransaction 0
            }
            val affected = profileDao.idsForProfile(id)
            val moved = profileDao.unassignTransactions(profileId = id, now = now)
            profileDao.softDelete(id = id, deletedAt = now, now = now)
            syncOutboxWriter.enqueueProfile(id, now)
            syncOutboxWriter.requeueTransactions(affected, now)
            moved
        }

    suspend fun count(): Int = profileDao.count()
}
