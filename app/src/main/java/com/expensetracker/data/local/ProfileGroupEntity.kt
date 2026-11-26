package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expensetracker.domain.model.ProfileGroupType
import java.time.Instant

/**
 * Top level of the two-level profile hierarchy: Cash, a bank, a mobile wallet,
 * or another account. Wallets/cards live in `profiles` and point at a group.
 *
 * `bankId` is the group's internal parser bank. Cash and sender-less groups
 * leave it null until a global sender is added; `bank_senders` stays the global
 * sender table for that internal bank.
 */
@Entity(
    tableName = "profile_groups",
    foreignKeys = [
        ForeignKey(
            entity = BankEntity::class,
            parentColumns = ["id"],
            childColumns = ["bankId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["type"]),
        Index(value = ["bankId"]),
        Index(value = ["deletedAt"]),
    ],
)
data class ProfileGroupEntity(
    @PrimaryKey
    val id: String,
    val type: ProfileGroupType,
    val name: String,
    val bankId: String?,
    val autoCreated: Boolean,
    val needsSetup: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
)
