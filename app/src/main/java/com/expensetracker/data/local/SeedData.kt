package com.expensetracker.data.local

import com.expensetracker.domain.model.Category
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
     * Deterministic id for a profile backfilled from existing transactions.
     * Stable across a re-run, which keeps the migration idempotent.
     */
    fun autoProfileId(bankId: String, instrumentType: String, last4: String?): String =
        "profile-auto-${sanitize(bankId)}-${sanitize(instrumentType)}-${last4 ?: "none"}"

    private fun sanitize(value: String): String =
        value.lowercase(Locale.ROOT).map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
}
