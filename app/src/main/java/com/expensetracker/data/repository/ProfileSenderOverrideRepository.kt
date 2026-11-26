package com.expensetracker.data.repository

import com.expensetracker.data.local.ProfileSenderOverrideDao
import com.expensetracker.data.local.ProfileSenderOverrideEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.domain.model.ProfileSenderOverride
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Raw per-wallet sender override storage. Cross-table uniqueness with
 * `bank_senders` and the one-override-per-wallet rule are enforced by the
 * management service (T02). A normalized duplicate aborts here.
 */
class ProfileSenderOverrideRepository(
    private val overrideDao: ProfileSenderOverrideDao,
) {

    fun observeAll(): Flow<List<ProfileSenderOverride>> =
        overrideDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun findForProfile(profileId: String): ProfileSenderOverride? =
        overrideDao.findForProfile(profileId)?.toDomain()

    suspend fun listForProfile(profileId: String): List<ProfileSenderOverride> =
        overrideDao.listForProfile(profileId).map { it.toDomain() }

    suspend fun findBySender(sender: String): ProfileSenderOverride? =
        overrideDao.findByNormalizedSender(SeedData.normalizeSender(sender))?.toDomain()

    /** Inserts one override; the caller must have removed an existing one first. */
    suspend fun upsert(
        profileId: String,
        sender: String,
        now: Instant = Instant.now(),
    ): ProfileSenderOverride {
        require(sender.trim().isNotEmpty()) { "Sender override must not be blank" }
        overrideDao.deleteForProfile(profileId)
        val entity = ProfileSenderOverrideEntity(
            profileId = profileId,
            sender = sender.trim(),
            normalizedSender = SeedData.normalizeSender(sender),
        )
        val id = overrideDao.insert(entity)
        return entity.copy(id = id).toDomain()
    }

    suspend fun deleteForProfile(profileId: String): Int =
        overrideDao.deleteForProfile(profileId)

    suspend fun count(): Int = overrideDao.count()
}
