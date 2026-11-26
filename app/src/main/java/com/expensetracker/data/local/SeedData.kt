package com.expensetracker.data.local

import com.expensetracker.domain.model.Category
import java.security.MessageDigest
import java.util.Locale

/**
 * Stable seed data shared by fresh-install creation and the v1 -> v2
 * migration. Keeping it in one place guarantees both paths produce identical
 * rows and ids.
 *
 * Bank ids/names/senders mirror `assets/banks.json`; [SeedDataTest] asserts
 * that this list has not drifted from the asset.
 */
object SeedData {

    data class SeedBank(
        val id: String,
        val name: String,
        val senders: List<String>,
    )

    val banks: List<SeedBank> = listOf(
        SeedBank(
            id = "CIB",
            name = "Commercial International Bank (CIB)",
            senders = listOf("CIB"),
        ),
        SeedBank(
            id = "HSBC",
            name = "HSBC Egypt",
            senders = listOf("HSBC"),
        ),
    )

    const val CASH_PROFILE_ID: String = "profile-cash"
    const val CASH_PROFILE_NAME: String = "Cash"
    const val CASH_PROFILE_GROUP_ID: String = "profile-group-cash"
    const val CASH_PROFILE_GROUP_NAME: String = "Cash"
    const val OTHER_PROFILE_GROUP_ID: String = "profile-group-other"
    const val OTHER_PROFILE_GROUP_NAME: String = "Other"

    /** Stable BANK group id for a seeded, auto-created, or migrated bank. */
    fun bankProfileGroupId(bankId: String): String = "profile-group-bank-$bankId"

    /**
     * Deterministic, opaque group id for an orphan wallet created by the
     * v3 -> v4 migration or by a later management flow. The profile id is
     * hashed so the group id never leaks a card suffix.
     */
    fun orphanProfileGroupId(profileId: String): String =
        "profile-group-" + stableHash("orphan|${profileId.trim().lowercase(Locale.ROOT)}")

    /** Deterministic merchant id derived from the normalized merchant name. */
    fun merchantId(normalizedName: String): String =
        "merchant-" + stableHash("merchant|${normalizedName.trim().uppercase(Locale.ROOT)}")

    const val DEFAULT_CATEGORY_ICON: String = "category"
    // Ink-green primary from DESIGN.md; never the default Material purple.
    const val DEFAULT_CATEGORY_COLOR: String = "#006B57"

    /** Stable id for a seeded category; user categories use UUIDs instead. */
    fun categoryId(category: Category): String =
        "category-" + category.name.lowercase(Locale.ROOT).replace('_', '-')

    fun categoryDisplayName(category: Category): String =
        category.name.split('_').joinToString(" ") { part ->
            part.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase(Locale.ROOT) }
        }

    /** Comparison/normalization rule for sender ids. */
    fun normalizeSender(sender: String): String = sender.trim().uppercase(Locale.ROOT)

    fun bankName(bankId: String): String =
        banks.firstOrNull { it.id.equals(bankId, ignoreCase = true) }?.name ?: bankId

    /**
     * Stable bank id for an auto-created sender. Derived from the normalized
     * sender so a retry targets the same row. [disambiguator] is only used for
     * the rare case where the readable slug is already owned by another bank.
     */
    fun autoBankId(normalizedSender: String, disambiguator: Int = 0): String {
        val slug = sanitize(normalizedSender).trim('-').ifEmpty { "sender" }
        val base = "auto-$slug"
        return if (disambiguator == 0) base else "$base-$disambiguator"
    }

    /**
     * Deterministic, opaque id for a profile backfilled from existing
     * transactions. Stable across a re-run, which keeps the migration
     * idempotent.
     *
     * The card suffix is hashed rather than embedded: the id is uploaded as
     * `profileClientId`, so `"CIB 4017"` must never be readable from it.
     */
    fun autoProfileId(bankId: String, instrumentType: String, last4: String?): String {
        val material = buildString {
            append(bankId.trim().lowercase(Locale.ROOT))
            append('|')
            append(instrumentType.trim().uppercase(Locale.ROOT))
            append('|')
            append(last4?.trim() ?: "none")
        }
        return "profile-auto-" + stableHash(material)
    }

    /** First 16 bytes of SHA-256 as lowercase hex; stable across runs. */
    private fun stableHash(material: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { byte ->
            String.format(Locale.ROOT, "%02x", byte.toInt() and 0xff)
        }
    }

    private fun sanitize(value: String): String =
        value.lowercase(Locale.ROOT)
            .map { character -> if (character.isLetterOrDigit()) character else '-' }
            .joinToString("")
}
