package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * User-facing category. Seeded rows carry `systemKey` = the [Category] enum
 * name so the parser/LLM vocabulary keeps resolving to a stable row even after
 * the user renames or recolors it. `deletedAt` is a sync tombstone.
 */
@Entity(
    tableName = "categories",
    indices = [
        Index(value = ["systemKey"], unique = true),
        Index(value = ["deletedAt"]),
    ],
)
data class CategoryEntity(
    @PrimaryKey
    val id: String,
    val systemKey: String?,
    val name: String,
    val icon: String,
    val color: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
)
