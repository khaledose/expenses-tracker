package com.expensetracker.domain.model

import java.time.Instant

/**
 * User-facing category row.
 *
 * [systemKey] is non-null for the categories seeded from the [Category] enum
 * and stays stable even when the user edits the name/icon/color; the parser
 * and LLM keep emitting enum values, and the resolver maps them here. User
 * categories have a null [systemKey].
 */
data class CategoryRecord(
    val id: String,
    val systemKey: String?,
    val name: String,
    val icon: String,
    val color: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
) {
    val isDeleted: Boolean get() = deletedAt != null
}
