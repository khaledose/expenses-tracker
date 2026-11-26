package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.BankSenderEntity
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.ProfileGroupDao
import com.expensetracker.data.local.ProfileGroupEntity
import com.expensetracker.data.local.ProfileSenderOverrideDao
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileGroupType
import java.time.Instant
import java.util.UUID

/** Reasons a profile-group draft cannot be saved. UI copy is owned by the surface. */
enum class ProfileGroupValidationError {
    NAME_REQUIRED,
    TYPE_INVALID,
    CASH_SENDERS_NOT_ALLOWED,
    TOO_MANY_SENDERS,
    DUPLICATE_SENDER,
    SENDER_OWNED_BY_OTHER,
    SENDER_OWNED_BY_WALLET,
    NOT_FOUND,
}

/** Group name plus the complete desired global-sender list. */
data class ProfileGroupDraft(
    val type: ProfileGroupType,
    val name: String,
    val senders: List<String> = emptyList(),
)

sealed interface ProfileGroupWriteResult {
    data class Saved(
        val group: ProfileGroup,
        val senders: List<BankSender>,
    ) : ProfileGroupWriteResult

    data class Invalid(
        val errors: List<ProfileGroupValidationError>,
        val sender: String? = null,
        val owningName: String? = null,
    ) : ProfileGroupWriteResult
}

sealed interface ProfileGroupDeleteResult {
    data object Deleted : ProfileGroupDeleteResult

    data class Blocked(val walletCount: Int) : ProfileGroupDeleteResult

    /** The seeded Cash group cannot be deleted. */
    data object Protected : ProfileGroupDeleteResult

    data object NotFound : ProfileGroupDeleteResult
}

/**
 * Two-level Profiles management: top-level Cash/bank/mobile-wallet/other groups
 * and their global sender IDs.
 *
 * - Cash is seeded and type-locked; only its name can change and it can never
 *   own a sender. The Cash group may have zero wallets.
 * - A non-Cash group owns zero or one global sender. A draft with two or more
 *   senders is rejected before any write, so the next successful save replaces
 *   a legacy multi-sender row with exactly one value.
 * - Sender IDs are normalized and unique across `bank_senders` and
 *   `profile_sender_overrides`. A sender bound to another group or used as a
 *   wallet override is rejected.
 * - The first global sender of a non-cash group creates/links its internal
 *   parser bank atomically through [BankRepository.ensureInternalBankForGroup];
 *   later senders bind to the same bank.
 * - A successful edit renames the linked bank so parser display stays
 *   consistent and clears the group's `needsSetup` flag.
 * - A group can only be deleted when it has no live wallets. Its sender
 *   bindings are released and the group is soft-deleted.
 */
class ProfileGroupManagementService(
    private val database: ExpensesDatabase,
    private val profileGroupDao: ProfileGroupDao,
    private val profileDao: ProfileDao,
    private val bankDao: BankDao,
    private val overrideDao: ProfileSenderOverrideDao,
    private val bankRepository: BankRepository,
) {

    suspend fun create(
        draft: ProfileGroupDraft,
        now: Instant = Instant.now(),
    ): ProfileGroupWriteResult = database.withTransaction {
        if (draft.type == ProfileGroupType.CASH) {
            return@withTransaction ProfileGroupWriteResult.Invalid(
                listOf(ProfileGroupValidationError.TYPE_INVALID),
            )
        }
        val name = draft.name.trim()
        if (name.isEmpty()) {
            return@withTransaction ProfileGroupWriteResult.Invalid(
                listOf(ProfileGroupValidationError.NAME_REQUIRED),
            )
        }

        val desired = draft.senders.trimmedSenders()
        validateSenders(desired, ownBankId = null)?.let { return@withTransaction it }

        // Creating the group first lets ensureInternalBankForGroup link the
        // bank to a live row in the same transaction.
        val group = ProfileGroup(
            id = UUID.randomUUID().toString(),
            type = draft.type,
            name = name,
            bankId = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        profileGroupDao.insert(group.toEntity())
        bindSenders(group.id, desired, now, renameBank = false, name = name)

        val saved = profileGroupDao.findActive(group.id)?.toDomain() ?: group
        ProfileGroupWriteResult.Saved(saved, sendersFor(saved))
    }

    suspend fun update(
        groupId: String,
        draft: ProfileGroupDraft,
        now: Instant = Instant.now(),
    ): ProfileGroupWriteResult = database.withTransaction {
        val group = profileGroupDao.findActive(groupId)?.toDomain()
            ?: return@withTransaction ProfileGroupWriteResult.Invalid(
                listOf(ProfileGroupValidationError.NOT_FOUND),
            )

        val name = draft.name.trim()
        if (name.isEmpty()) {
            return@withTransaction ProfileGroupWriteResult.Invalid(
                listOf(ProfileGroupValidationError.NAME_REQUIRED),
            )
        }

        val isCash = group.type == ProfileGroupType.CASH
        if (!isCash && draft.type == ProfileGroupType.CASH) {
            return@withTransaction ProfileGroupWriteResult.Invalid(
                listOf(ProfileGroupValidationError.TYPE_INVALID),
            )
        }
        if (isCash && draft.senders.any { it.trim().isNotEmpty() }) {
            return@withTransaction ProfileGroupWriteResult.Invalid(
                listOf(ProfileGroupValidationError.CASH_SENDERS_NOT_ALLOWED),
            )
        }

        val desired = if (isCash) emptyList() else draft.senders.trimmedSenders()
        validateSenders(desired, ownBankId = group.bankId)
            ?.let { return@withTransaction it }

        val updated = group.copy(
            type = if (isCash) ProfileGroupType.CASH else draft.type,
            name = name,
            needsSetup = false,
            updatedAt = now,
        )
        profileGroupDao.update(updated.toEntity())

        if (!isCash) {
            bindSenders(group.id, desired, now, renameBank = true, name = name)
        }

        val saved = profileGroupDao.findActive(group.id)?.toDomain() ?: updated
        ProfileGroupWriteResult.Saved(saved, sendersFor(saved))
    }

    suspend fun delete(
        groupId: String,
        now: Instant = Instant.now(),
    ): ProfileGroupDeleteResult = database.withTransaction {
        val group = profileGroupDao.findActive(groupId)
            ?: return@withTransaction ProfileGroupDeleteResult.NotFound
        if (group.type == ProfileGroupType.CASH) {
            return@withTransaction ProfileGroupDeleteResult.Protected
        }
        val wallets = profileDao.countActiveForGroup(groupId)
        if (wallets > 0) {
            return@withTransaction ProfileGroupDeleteResult.Blocked(wallets)
        }
        group.bankId?.let { bankDao.deleteSendersForBank(it) }
        profileGroupDao.softDelete(id = groupId, deletedAt = now, now = now)
        ProfileGroupDeleteResult.Deleted
    }

    /** Live global senders for a group, ordered for display. */
    suspend fun sendersFor(group: ProfileGroup): List<BankSender> {
        val bankId = group.bankId ?: return emptyList()
        return bankDao.sendersFor(bankId).map { it.toDomain() }
    }

    /**
     * Applies the desired sender list to the group's internal bank.
     *
     * The first sender creates/links the bank; every missing sender is then
     * inserted and every removed sender is released. When [renameBank] is set,
     * the linked bank takes the group's name so parser display stays aligned.
     */
    private suspend fun bindSenders(
        groupId: String,
        desired: List<NormalizedSender>,
        now: Instant,
        renameBank: Boolean,
        name: String,
    ) {
        var group = profileGroupDao.findActive(groupId) ?: return
        if (desired.isEmpty()) {
            group.bankId?.let { bankDao.deleteSendersForBank(it) }
            if (renameBank) renameLinkedBank(group.bankId, name, now)
            return
        }

        val bank = if (group.bankId != null && bankDao.findById(group.bankId)?.deletedAt == null) {
            bankDao.findById(group.bankId)
        } else {
            bankRepository.ensureInternalBankForGroup(groupId, desired.first().raw, now)
                ?.let { bankDao.findById(it.id) }
        } ?: return

        desired.forEach { sender ->
            if (bankDao.findSender(sender.normalized) == null) {
                bankDao.insertSender(
                    BankSenderEntity(
                        bankId = bank.id,
                        sender = sender.raw,
                        normalizedSender = sender.normalized,
                    ),
                )
            }
        }

        val keep = desired.map { it.normalized }.toSet()
        bankDao.sendersFor(bank.id).forEach { existing ->
            if (existing.normalizedSender !in keep) {
                bankDao.removeSender(bank.id, existing.normalizedSender)
            }
        }

        group = profileGroupDao.findActive(groupId) ?: return
        renameLinkedBank(group.bankId, name, now)
    }

    private suspend fun renameLinkedBank(bankId: String?, name: String, now: Instant) {
        val linkedBankId = bankId ?: return
        val bank = bankDao.findById(linkedBankId)?.takeIf { it.deletedAt == null } ?: return
        if (bank.name == name && !bank.needsSetup) return
        bankDao.update(
            bank.copy(
                name = name,
                needsSetup = false,
                updatedAt = now,
            ),
        )
    }

    /**
     * Rejects duplicate or already-owned senders before any write. Returns null
     * when the whole desired list is valid.
     */
    private suspend fun validateSenders(
        desired: List<NormalizedSender>,
        ownBankId: String?,
    ): ProfileGroupWriteResult.Invalid? {
        val normalized = desired.map { it.normalized }
        if (normalized.size != normalized.distinct().size) {
            return ProfileGroupWriteResult.Invalid(
                errors = listOf(ProfileGroupValidationError.DUPLICATE_SENDER),
                sender = desired.firstOrNull { sender ->
                    normalized.count { it == sender.normalized } > 1
                }?.raw,
            )
        }
        // V7-D4: one global sender per profile. Reject before any bank/owner
        // lookup or write so a legacy two-sender draft cannot be persisted.
        if (desired.size > 1) {
            return ProfileGroupWriteResult.Invalid(
                errors = listOf(ProfileGroupValidationError.TOO_MANY_SENDERS),
                sender = desired[1].raw,
            )
        }

        desired.forEach { sender ->
            val binding = bankDao.findSender(sender.normalized)
            if (binding != null && binding.bankId != ownBankId) {
                val owner = profileGroupDao.findActiveByBankId(binding.bankId)
                val ownerName = owner?.name ?: bankDao.findById(binding.bankId)?.name
                return ProfileGroupWriteResult.Invalid(
                    errors = listOf(ProfileGroupValidationError.SENDER_OWNED_BY_OTHER),
                    sender = binding.sender,
                    owningName = ownerName,
                )
            }
            val override = overrideDao.findByNormalizedSender(sender.normalized)
            if (override != null) {
                val wallet = profileDao.findActive(override.profileId)
                return ProfileGroupWriteResult.Invalid(
                    errors = listOf(ProfileGroupValidationError.SENDER_OWNED_BY_WALLET),
                    sender = override.sender,
                    owningName = wallet?.name,
                )
            }
        }
        return null
    }

    private data class NormalizedSender(
        val raw: String,
        val normalized: String,
    )

    private fun List<String>.trimmedSenders(): List<NormalizedSender> = this
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { NormalizedSender(raw = it, normalized = SeedData.normalizeSender(it)) }
}
