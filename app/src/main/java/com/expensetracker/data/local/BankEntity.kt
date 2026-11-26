package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * Bank master data. CIB/HSBC are seeded from `assets/banks.json`; auto-created
 * banks (T05) carry `autoCreated = true` and start with `needsSetup = true`.
 */
@Entity(
    tableName = "banks",
    indices = [
        Index(value = ["deletedAt"]),
    ],
)
data class BankEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val autoCreated: Boolean,
    val needsSetup: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
)

/**
 * Sender id allowlist for a bank. `normalizedSender` (trimmed, uppercased) is
 * globally unique so two banks cannot claim the same sender.
 */
@Entity(
    tableName = "bank_senders",
    foreignKeys = [
        ForeignKey(
            entity = BankEntity::class,
            parentColumns = ["id"],
            childColumns = ["bankId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["bankId"]),
        Index(value = ["normalizedSender"], unique = true),
    ],
)
data class BankSenderEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val bankId: String,
    val sender: String,
    val normalizedSender: String,
)
