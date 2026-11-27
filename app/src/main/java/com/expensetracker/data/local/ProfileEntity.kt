package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expensetracker.domain.model.ProfileType
import java.time.Instant
import java.time.LocalDate

/**
 * Cards/accounts/wallets plus the built-in Cash wallet. Every row belongs to a
 * [ProfileGroupEntity] through the non-null [groupId].
 *
 * `(groupId, last4)` is the live uniqueness contract, enforced by
 * [com.expensetracker.data.repository.ProfileRepository] inside a transaction
 * so a soft-deleted row cannot block re-creating the same card. The
 * `(bankId, last4)` index is kept for compatibility and bank-scoped lookups.
 * `deletedAt` is a sync tombstone.
 *
 * [billingStartDay]/[billingCycleDays] are the credit-card cycle anchor and
 * the only billing columns the domain reads or writes. [closingDate] and
 * [dueDate] remain as nullable legacy columns so `MIGRATION_5_6` can backfill
 * from them safely; new rows leave them null.
 */
@Entity(
    tableName = "profiles",
    foreignKeys = [
        ForeignKey(
            entity = BankEntity::class,
            parentColumns = ["id"],
            childColumns = ["bankId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = ProfileGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["bankId", "last4"]),
        Index(value = ["groupId", "last4"]),
    ],
)
data class ProfileEntity(
    @PrimaryKey
    val id: String,
    val groupId: String,
    val type: ProfileType,
    val name: String,
    val bankId: String?,
    val last4: String?,
    /** Cycle start day-of-month for a credit wallet; null otherwise. */
    val billingStartDay: Int? = null,
    /** Inclusive cycle length in days for a credit wallet; null otherwise. */
    val billingCycleDays: Int? = null,
    /** Legacy statement close (epoch days); migrated only, never written. */
    val closingDate: LocalDate? = null,
    /** Legacy statement due (epoch days); migrated only, never written. */
    val dueDate: LocalDate? = null,
    val autoCreated: Boolean,
    val needsSetup: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
)
