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

    const val DEFAULT_CATEGORY_ICON: String = "category"
    const val DEFAULT_CATEGORY_COLOR: String = "#6750A4"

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
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        val hex = digest.take(16).joinToString("") { byte ->
            String.format(Locale.ROOT, "%02x", byte.toInt() and 0xff)
        }
        return "profile-auto-$hex"
    }
}
