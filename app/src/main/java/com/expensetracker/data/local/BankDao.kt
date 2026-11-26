package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface BankDao {

    /** A duplicate bank id aborts; `bank_senders` uniqueness is separate. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: BankEntity)

    @Update
    suspend fun update(entity: BankEntity): Int

    @Query("SELECT * FROM banks WHERE id = :id")
    suspend fun findById(id: String): BankEntity?

    /** Case-insensitive lookup used by profile resolution. */
    @Query("SELECT * FROM banks WHERE id COLLATE NOCASE = :id LIMIT 1")
    suspend fun findByIdIgnoreCase(id: String): BankEntity?

    @Query("SELECT * FROM banks WHERE deletedAt IS NULL ORDER BY name ASC, id ASC")
    fun observeActive(): Flow<List<BankEntity>>

    @Query("SELECT * FROM banks WHERE deletedAt IS NULL ORDER BY name ASC, id ASC")
    suspend fun listActive(): List<BankEntity>

    @Query("SELECT * FROM banks WHERE autoCreated = 1 AND deletedAt IS NULL ORDER BY name ASC")
    suspend fun listAutoCreated(): List<BankEntity>

    /** Returns the bank owning a normalized sender id, if any. */
    @Query(
        """
        SELECT b.* FROM banks b
        INNER JOIN bank_senders s ON s.bankId = b.id
        WHERE s.normalizedSender = :normalizedSender AND b.deletedAt IS NULL
        LIMIT 1
        """,
    )
    suspend fun findByNormalizedSender(normalizedSender: String): BankEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSender(entity: BankSenderEntity): Long

    @Query("SELECT * FROM bank_senders WHERE bankId = :bankId ORDER BY sender ASC")
    suspend fun sendersFor(bankId: String): List<BankSenderEntity>

    /** Observed so the Banks & profiles list refreshes when an ID is added or removed. */
    @Query("SELECT * FROM bank_senders ORDER BY sender ASC")
    fun observeSenders(): Flow<List<BankSenderEntity>>

    @Query("SELECT * FROM bank_senders WHERE normalizedSender = :normalizedSender LIMIT 1")
    suspend fun findSender(normalizedSender: String): BankSenderEntity?

    @Query(
        "DELETE FROM bank_senders WHERE bankId = :bankId AND normalizedSender = :normalizedSender",
    )
    suspend fun removeSender(bankId: String, normalizedSender: String): Int

    @Query("DELETE FROM bank_senders WHERE bankId = :bankId")
    suspend fun deleteSendersForBank(bankId: String): Int

    /** Raw sender ids for inbox narrowing (seeded and auto-created banks). */
    @Query("SELECT sender FROM bank_senders ORDER BY sender ASC")
    suspend fun listSenders(): List<String>

    /**
     * Moves an existing sender binding to a replacement bank. Used only when a
     * soft-deleted auto-created bank is re-detected; the unique index is on the
     * normalized sender, not on the bank.
     */
    @Query("UPDATE bank_senders SET bankId = :bankId WHERE normalizedSender = :normalizedSender")
    suspend fun rebindSender(normalizedSender: String, bankId: String): Int

    @Query("SELECT COUNT(*) FROM banks WHERE deletedAt IS NULL")
    suspend fun count(): Int

    /** Soft-delete tombstone; sender IDs are removed by the management service. */
    @Query("UPDATE banks SET deletedAt = :deletedAt, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Instant, now: Instant): Int
}
