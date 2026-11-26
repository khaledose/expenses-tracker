package com.expensetracker.data.repository

import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.BankSenderEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankSender
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Bank master data plus sender-id lookups. Sender comparison is normalized
 * (trimmed, uppercased), matching the unique index on `normalizedSender`.
 */
class BankRepository(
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

    suspend fun sendersFor(bankId: String): List<BankSender> =
        bankDao.sendersFor(bankId).map { it.toDomain() }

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

    suspend fun count(): Int = bankDao.count()
}
