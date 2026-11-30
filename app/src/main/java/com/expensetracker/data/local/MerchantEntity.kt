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
 *
 * [merchantKey] is the branch-tolerant identity used only for category lookups
 * (see [com.expensetracker.domain.parse.MerchantKey]). It is nullable because
 * rows created before v7 have no key; those keep resolving by `normalizedName`.
 */
@Entity(
    tableName = "merchants",
    indices = [
        Index(value = ["normalizedName"], unique = true),
        Index(value = ["merchantKey"]),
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
    val merchantKey: String? = null,
)
