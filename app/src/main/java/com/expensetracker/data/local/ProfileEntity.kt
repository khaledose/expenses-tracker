package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expensetracker.domain.model.ProfileType
import java.time.Instant

/**
 * Cards/accounts/wallets plus the built-in Cash profile.
 *
 * `(bankId, last4)` is deliberately a non-unique index: uniqueness for live
 * rows is enforced by [com.expensetracker.data.repository.ProfileRepository]
 * inside a transaction so a soft-deleted row cannot block re-creating the same
 * card. `deletedAt` is a sync tombstone.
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
    ],
    indices = [
        Index(value = ["bankId", "last4"]),
    ],
)
data class ProfileEntity(
    @PrimaryKey
    val id: String,
    val type: ProfileType,
    val name: String,
    val bankId: String?,
    val last4: String?,
    val closingDay: Int?,
    val dueDay: Int?,
    val autoCreated: Boolean,
    val needsSetup: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
)
