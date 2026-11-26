package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Per-wallet sender override. A wallet may have at most one row, and a
 * normalized sender is globally unique here; the management service also
 * enforces uniqueness across [BankSenderEntity] (the group's global senders).
 */
@Entity(
    tableName = "profile_sender_overrides",
    indices = [
        Index(value = ["profileId"]),
        Index(value = ["normalizedSender"], unique = true),
    ],
)
data class ProfileSenderOverrideEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val profileId: String,
    val sender: String,
    val normalizedSender: String,
)
