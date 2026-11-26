package com.expensetracker.domain.model

import java.time.Instant

/**
 * Top level of the profile hierarchy. A group represents Cash, a bank, a
 * mobile wallet, or another account; wallets/cards in [Profile] belong to one
 * group and inherit its internal parser bank ([bankId]).
 */
data class ProfileGroup(
    val id: String,
    val type: ProfileGroupType,
    val name: String,
    val bankId: String?,
    val autoCreated: Boolean,
    val needsSetup: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
) {
    val isCash: Boolean get() = type == ProfileGroupType.CASH

    val isDeleted: Boolean get() = deletedAt != null
}

/** A wallet's sender override. At most one per wallet. */
data class ProfileSenderOverride(
    val id: Long = 0,
    val profileId: String,
    val sender: String,
    val normalizedSender: String,
)

/**
 * Merchant mapping keyed by [normalizedName]. [name] is the latest raw
 * spelling, [alias] is the preferred display name, and [categoryId] is the
 * destination category for new automatic rows.
 */
data class Merchant(
    val id: String,
    val name: String,
    val normalizedName: String,
    val alias: String?,
    val categoryId: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
) {
    val displayName: String get() = alias?.trim()?.takeIf { it.isNotEmpty() } ?: name

    val isDeleted: Boolean get() = deletedAt != null
}
