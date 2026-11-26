package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.BankSenderEntity
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankSender
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Bank master data plus sender-id lookups. Sender comparison is normalized
 * (trimmed, uppercased), matching the unique index on `normalizedSender`.
 */
class BankRepository(
    private val database: ExpensesDatabase,
    private val bankDao: BankDao,
) {

    fun observeBanks(): Flow<List<Bank>> =
        bankDao.observeActive().map { rows -> rows.map { it.toDomain() } }

    suspend fun listBanks(): List<Bank> = bankDao.listActive().map { it.toDomain() }

    suspend fun listAutoCreatedBanks(): List<Bank> =
        bankDao.listAutoCreated().map { it.toDomain() }

    suspend fun findById(id: String): Bank? = bankDao.findById(id)?.toDomain()

    /** Case-insensitive bank lookup, used by profile resolution. */
    suspend fun findByIdIgnoreCase(id: String): Bank? =
        bankDao.findByIdIgnoreCase(id)?.toDomain()

    suspend fun findBySender(sender: String): Bank? =
        bankDao.findByNormalizedSender(SeedData.normalizeSender(sender))?.toDomain()

    suspend fun findSender(sender: String): BankSender? =
        bankDao.findSender(SeedData.normalizeSender(sender))?.toDomain()

    suspend fun sendersFor(bankId: String): List<BankSender> =
        bankDao.sendersFor(bankId).map { it.toDomain() }

    /** Observes every sender ID so the management list stays current. */
    fun observeSenders(): Flow<List<BankSender>> =
        bankDao.observeSenders().map { rows -> rows.map { it.toDomain() } }

    /** All configured raw sender ids, used to narrow an inbox read. */
    suspend fun listSenders(): List<String> = bankDao.listSenders()

    /** Inserts a bank; a duplicate id aborts the transaction. */
    suspend fun insert(bank: Bank) = bankDao.insert(bank.toEntity())

    suspend fun update(bank: Bank): Boolean = bankDao.update(bank.toEntity()) > 0

    /** Adds a sender id; a normalized duplicate aborts. */
    suspend fun addSender(bankId: String, sender: String): Long = bankDao.insertSender(
        BankSenderEntity(
            bankId = bankId,
            sender = sender.trim(),
            normalizedSender = SeedData.normalizeSender(sender),
        ),
    )

    /**
     * Creates (or returns) the auto-created bank for [sender].
     *
     * Idempotent: the lookup and insert run in one database transaction, the id
     * is derived from the normalized sender, and an existing live binding wins.
     * The raw sender is kept as configured; only [sender] trimmed becomes the
     * bank name. Ids are disambiguated only when the readable slug is already
     * owned by a different bank.
     */
    suspend fun ensureAutoCreatedBank(
        sender: String,
        now: Instant = Instant.now(),
    ): Bank = database.withTransaction {
        val rawSender = sender.trim()
        require(rawSender.isNotEmpty()) { "Cannot auto-create a bank for a blank sender" }
        val normalized = SeedData.normalizeSender(rawSender)

        val existingSender = bankDao.findSender(normalized)
        if (existingSender != null) {
            val existingBank = bankDao.findById(existingSender.bankId)
            if (existingBank != null && existingBank.deletedAt == null) {
                return@withTransaction existingBank.toDomain()
            }
        }

        var disambiguator = 0
        var id = SeedData.autoBankId(normalized, disambiguator)
        while (bankDao.findById(id) != null) {
            disambiguator += 1
            id = SeedData.autoBankId(normalized, disambiguator)
        }

        val bank = Bank(
            id = id,
            name = rawSender,
            autoCreated = true,
            needsSetup = true,
            createdAt = now,
            updatedAt = now,
        )
        bankDao.insert(bank.toEntity())

        if (existingSender != null) {
            // The sender was bound to a soft-deleted bank; move the binding so
            // the unique normalized-sender index stays satisfied.
            bankDao.rebindSender(normalizedSender = normalized, bankId = id)
        } else {
            bankDao.insertSender(
                BankSenderEntity(
                    bankId = id,
                    sender = rawSender,
                    normalizedSender = normalized,
                ),
            )
        }
        bank
    }

    suspend fun count(): Int = bankDao.count()
}
