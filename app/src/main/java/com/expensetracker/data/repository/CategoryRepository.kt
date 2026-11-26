package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.CategoryDefaultsCleanup
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.data.sync.SyncOutboxWriter
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.CategoryValidationError
import com.expensetracker.domain.model.CategoryWriteResult
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Category rows plus the parser-enum resolver.
 *
 * The [Category] enum remains the parser/LLM vocabulary; `systemKey` on each
 * seeded row is the enum name, and [resolve] maps it back to the stable row.
 * [insert]/[update] are the raw seams used by seeding/sync; user edits go
 * through [create]/[updateDetails], which validate and preserve `systemKey`.
 */
class CategoryRepository(
    private val categoryDao: CategoryDao,
    private val syncOutboxWriter: SyncOutboxWriter,
) {

    fun observeCategories(): Flow<List<CategoryRecord>> =
        categoryDao.observeActive().map { rows -> rows.map { it.toDomain() } }

    suspend fun listCategories(): List<CategoryRecord> =
        categoryDao.listActive().map { it.toDomain() }

    suspend fun findById(id: String): CategoryRecord? = categoryDao.findById(id)?.toDomain()

    /** Maps a parser enum to its seeded row, or null if it was removed. */
    suspend fun resolve(category: Category): CategoryRecord? =
        categoryDao.findActiveBySystemKey(category.name)?.toDomain()

    suspend fun findByName(name: String): CategoryRecord? =
        categoryDao.findActiveByName(name)?.toDomain()

    /** Raw insert for seeding/sync paths; user input must use [create]. */
    suspend fun insert(category: CategoryRecord) {
        categoryDao.insert(category.toEntity())
        syncOutboxWriter.enqueueCategory(category.id, category.updatedAt)
    }

    /** Raw update for sync paths; user input must use [updateDetails]. */
    suspend fun update(category: CategoryRecord): Boolean {
        if (categoryDao.update(category.toEntity()) <= 0) return false
        syncOutboxWriter.enqueueCategory(category.id, category.updatedAt)
        return true
    }

    /**
     * Creates a user category (`systemKey = null`). Names are unique
     * case-insensitively across active rows, so "Food" and "food" cannot both
     * exist.
     */
    suspend fun create(
        name: String,
        icon: String,
        color: String,
        now: Instant = Instant.now(),
    ): CategoryWriteResult {
        val trimmedName = name.trim()
        val normalizedIcon = icon.trim()
        val normalizedColor = normalizeColor(color)
        val errors = validate(
            name = trimmedName,
            icon = normalizedIcon,
            color = normalizedColor,
            excludeId = null,
        )
        if (errors.isNotEmpty()) return CategoryWriteResult.Invalid(errors)

        val record = CategoryRecord(
            id = UUID.randomUUID().toString(),
            systemKey = null,
            name = trimmedName,
            icon = normalizedIcon,
            color = normalizedColor,
            createdAt = now,
            updatedAt = now,
        )
        categoryDao.insert(record.toEntity())
        syncOutboxWriter.enqueueCategory(record.id, now)
        return CategoryWriteResult.Saved(record)
    }

    /**
     * Edits name/icon/color while preserving identity: the row id, `systemKey`,
     * `createdAt`, and any tombstone stay exactly as they were. Seeded rows are
     * therefore safe to rename without breaking parser/LLM resolution.
     */
    suspend fun updateDetails(
        id: String,
        name: String,
        icon: String,
        color: String,
        now: Instant = Instant.now(),
    ): CategoryWriteResult {
        val existing = categoryDao.findById(id)?.takeIf { it.deletedAt == null }
            ?: return CategoryWriteResult.Invalid(listOf(CategoryValidationError.NOT_FOUND))
        val trimmedName = name.trim()
        val normalizedIcon = icon.trim()
        val normalizedColor = normalizeColor(color)
        val errors = validate(
            name = trimmedName,
            icon = normalizedIcon,
            color = normalizedColor,
            excludeId = id,
        )
        if (errors.isNotEmpty()) return CategoryWriteResult.Invalid(errors)

        val updated = existing.toDomain().copy(
            name = trimmedName,
            icon = normalizedIcon,
            color = normalizedColor,
            updatedAt = now,
        )
        if (categoryDao.update(updated.toEntity()) <= 0) {
            return CategoryWriteResult.Invalid(listOf(CategoryValidationError.NOT_FOUND))
        }
        syncOutboxWriter.enqueueCategory(updated.id, now)
        return CategoryWriteResult.Saved(updated)
    }

    suspend fun count(): Int = categoryDao.count()

    /**
     * Belt-and-braces legacy color repair used by the Categories ViewModel.
     * Production also runs it from the Room open callback (see
     * [CategoryDefaultsCleanup]); both are idempotent.
     */
    suspend fun restoreLegacyDefaultColors(now: Instant = Instant.now()): Int {
        val candidates = categoryDao.listUntouchedSeededWithColor(
            CategoryDefaultsCleanup.LEGACY_MATERIAL_PURPLE,
        )
        if (candidates.isEmpty()) return 0
        val updated = categoryDao.updateUntouchedSeededColor(
            legacyColor = CategoryDefaultsCleanup.LEGACY_MATERIAL_PURPLE,
            newColor = SeedData.DEFAULT_CATEGORY_COLOR,
            updatedAt = now,
        )
        if (updated > 0) {
            syncOutboxWriter.enqueueCategories(candidates.map { it.id }, now)
        }
        return updated
    }

    private suspend fun validate(
        name: String,
        icon: String,
        color: String,
        excludeId: String?,
    ): List<CategoryValidationError> {
        val errors = mutableListOf<CategoryValidationError>()
        when {
            name.isEmpty() -> errors += CategoryValidationError.NAME_REQUIRED
            name.length > NAME_MAX_LENGTH -> errors += CategoryValidationError.NAME_TOO_LONG
        }
        if (!ICON_PATTERN.matches(icon)) errors += CategoryValidationError.ICON_INVALID
        if (!COLOR_PATTERN.matches(color)) errors += CategoryValidationError.COLOR_INVALID
        if (name.isNotEmpty() && name.length <= NAME_MAX_LENGTH) {
            val duplicate = categoryDao.listActive().any { row ->
                row.id != excludeId && row.name.trim().equals(name, ignoreCase = true)
            }
            if (duplicate) errors += CategoryValidationError.NAME_DUPLICATE
        }
        return errors.distinct().sortedBy { it.ordinal }
    }

    /** Uppercase `#RRGGBB`; anything else is rejected by [COLOR_PATTERN]. */
    private fun normalizeColor(color: String): String =
        color.trim().uppercase(Locale.ROOT)

    companion object {
        const val NAME_MAX_LENGTH: Int = 40
        private val ICON_PATTERN = Regex("^[a-z0-9_]{1,32}$")
        private val COLOR_PATTERN = Regex("^#[0-9A-F]{6}$")
    }
}
