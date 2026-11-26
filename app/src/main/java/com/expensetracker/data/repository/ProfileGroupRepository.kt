package com.expensetracker.data.repository

import com.expensetracker.data.local.ProfileGroupDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileGroupType
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Raw profile-group storage. Validation, sender uniqueness, delete/merge
 * rules, and sync ownership belong to the group management service (T02).
 * Groups are local-only; they are not part of the v6 sync payload.
 */
class ProfileGroupRepository(
    private val profileGroupDao: ProfileGroupDao,
) {

    fun observeGroups(): Flow<List<ProfileGroup>> =
        profileGroupDao.observeActive().map { rows -> rows.map { it.toDomain() } }

    suspend fun listGroups(): List<ProfileGroup> =
        profileGroupDao.listActive().map { it.toDomain() }

    suspend fun listGroups(type: ProfileGroupType): List<ProfileGroup> =
        profileGroupDao.listActiveByType(type).map { it.toDomain() }

    suspend fun findById(id: String): ProfileGroup? =
        profileGroupDao.findActive(id)?.toDomain()

    suspend fun findCash(): ProfileGroup? = profileGroupDao.findCash()?.toDomain()

    suspend fun findByBankId(bankId: String): ProfileGroup? =
        profileGroupDao.findActiveByBankId(bankId)?.toDomain()

    suspend fun insert(group: ProfileGroup) = profileGroupDao.insert(group.toEntity())

    suspend fun update(group: ProfileGroup): Boolean =
        profileGroupDao.update(group.toEntity()) > 0

    suspend fun setNeedsSetup(
        id: String,
        needsSetup: Boolean,
        now: Instant = Instant.now(),
    ): Boolean = profileGroupDao.setNeedsSetup(id, needsSetup, now) > 0

    suspend fun softDelete(id: String, now: Instant = Instant.now()): Boolean =
        profileGroupDao.softDelete(id = id, deletedAt = now, now = now) > 0

    suspend fun count(): Int = profileGroupDao.count()
}
