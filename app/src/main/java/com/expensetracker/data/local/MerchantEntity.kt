package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * Normalized merchant mapping. `normalizedName` is the stable identity used by
 * transactions and is unique; `name` keeps the latest raw spelling, while the
 * optional [alias] is what the feed renders when present. `deletedAt` is a
 * local tombstone; there is no delete action in this round.
 */
@Entity(
    tableName = "merchants",
    indices = [
        Index(value = ["normalizedName"], unique = true),
        Index(value = ["categoryId"]),
        Index(value = ["deletedAt"]),
    ],
)
data class MerchantEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val normalizedName: String,
    val alias: String?,
    val categoryId: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
)
