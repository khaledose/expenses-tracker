package com.expensetracker.domain.model

import java.time.Instant

/**
 * A card, account, wallet, or the built-in Cash wallet. Every profile belongs
 * to one top-level [ProfileGroup] through [groupId]. `last4` is an identifier,
 * never a display name, and is unique per group while the row is alive
 * (enforced by [com.expensetracker.data.repository.ProfileRepository], not a
 * unique index: soft-deleted rows must not block re-creation).
 *
 * [closingDay] and [dueDay] are only meaningful for [ProfileType.CREDIT].
 */
data class Profile(
    val id: String,
    val groupId: String,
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
) {
    val isCash: Boolean get() = type == ProfileType.CASH

    val isDeleted: Boolean get() = deletedAt != null
}
