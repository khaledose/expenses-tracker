package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.BankSenderEntity
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankSender
import java.time.Instant

/** Reasons a bank draft cannot be saved. UI copy is owned by the surface. */
enum class BankValidationError {
    NAME_REQUIRED,
    NOT_FOUND,
    DUPLICATE_SENDER,
    SENDER_OWNED_BY_OTHER,
}

/** Bank name plus the complete desired sender-id list. */
data class BankDraft(
    val name: String,
    val senders: List<String>,
)

sealed interface BankWriteResult {
    data class Saved(
        val bank: Bank,
        val senders: List<BankSender>,
    ) : BankWriteResult

    data class Invalid(
        val errors: List<BankValidationError>,
        val sender: String? = null,
        val owningBankName: String? = null,
    ) : BankWriteResult
}

sealed interface BankDeleteResult {
    data object Deleted : BankDeleteResult

    data class Blocked(val profileCount: Int) : BankDeleteResult

    data object NotFound : BankDeleteResult
}

/**
 * Bank editing and deletion for Banks & profiles.
 *
 * Sender ids are normalized (trimmed, uppercased) and unique across all banks,
 * matching the `bank_senders` unique index. A successful edit clears the
 * `needsSetup` flag. Deletion is blocked while a live profile still references
 * the bank; otherwise the bank is tombstoned and its sender ids are released so
 * another bank (or a future auto-created bank) can claim them.
 */
class BankManagementService(
    private val database: ExpensesDatabase,
    private val bankDao: BankDao,
    private val profileDao: ProfileDao,
) {

    suspend fun save(
        bankId: String,
        draft: BankDraft,
        now: Instant = Instant.now(),
    ): BankWriteResult = database.withTransaction {
        val bank = bankDao.findById(bankId)?.takeIf { it.deletedAt == null }?.toDomain()
            ?: return@withTransaction BankWriteResult.Invalid(
                listOf(BankValidationError.NOT_FOUND),
            )

        val name = draft.name.trim()
        if (name.isEmpty()) {
            return@withTransaction BankWriteResult.Invalid(
                listOf(BankValidationError.NAME_REQUIRED),
            )
        }

        val desired = draft.senders
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val normalized = desired.map { SeedData.normalizeSender(it) }
        if (normalized.size != normalized.distinct().size) {
            return@withTransaction BankWriteResult.Invalid(
                listOf(BankValidationError.DUPLICATE_SENDER),
                sender = desired.firstOrNull { sender ->
                    normalized.count { it == SeedData.normalizeSender(sender) } > 1
                },
            )
        }

        normalized.forEach { sender ->
            val bound = bankDao.findSender(sender)
            if (bound != null && bound.bankId != bankId) {
                val owner = bankDao.findById(bound.bankId)
                return@withTransaction BankWriteResult.Invalid(
                    errors = listOf(BankValidationError.SENDER_OWNED_BY_OTHER),
                    sender = bound.sender,
                    owningBankName = owner?.name,
                )
            }
        }

        val updated = bank.copy(
            name = name,
            needsSetup = false,
            updatedAt = now,
        )
        bankDao.update(updated.toEntity())

        val existing = bankDao.sendersFor(bankId)
        val existingByNormalized = existing.associateBy { it.normalizedSender }
        existing.forEach { sender ->
            if (sender.normalizedSender !in normalized) {
                bankDao.removeSender(bankId, sender.normalizedSender)
            }
        }
        desired.forEachIndexed { index, raw ->
            if (existingByNormalized[normalized[index]] == null) {
                bankDao.insertSender(
                    BankSenderEntity(
                        bankId = bankId,
                        sender = raw,
                        normalizedSender = normalized[index],
                    ),
                )
            }
        }

        BankWriteResult.Saved(
            bank = updated,
            senders = bankDao.sendersFor(bankId).map { it.toDomain() },
        )
    }

    suspend fun delete(bankId: String, now: Instant = Instant.now()): BankDeleteResult =
        database.withTransaction {
            val bank = bankDao.findById(bankId)?.takeIf { it.deletedAt == null }
                ?: return@withTransaction BankDeleteResult.NotFound
            val profiles = profileDao.listActiveForBank(bankId)
            if (profiles.isNotEmpty()) {
                return@withTransaction BankDeleteResult.Blocked(profiles.size)
            }
            bankDao.softDelete(id = bankId, deletedAt = now, now = now)
            bankDao.deleteSendersForBank(bankId)
            BankDeleteResult.Deleted
        }
}
