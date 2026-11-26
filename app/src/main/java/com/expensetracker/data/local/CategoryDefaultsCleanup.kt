package com.expensetracker.data.local

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * One-time repair for databases seeded before v5.
 *
 * Early builds seeded every category with the Material default purple
 * (`#6750A4`). v5 seeds the ink-green brand primary instead. The repair runs on
 * every open but only ever matches rows that:
 *
 * - are a seeded category (`systemKey IS NOT NULL`, active),
 * - still carry exactly the old default (`color = '#6750A4'`), and
 * - have never been edited (`updatedAt == createdAt`).
 *
 * The last condition is the guard that protects a user-chosen color: any edit
 * bumps `updatedAt`, so a row a person touched is never overwritten. After the
 * update `updatedAt != createdAt`, which also makes the repair idempotent.
 *
 * The same predicate is expressed in [CategoryDao.updateUntouchedSeededColor]
 * for the repository/test path; keep the two in sync.
 */
object CategoryDefaultsCleanup {

    const val LEGACY_MATERIAL_PURPLE: String = "#6750A4"

    const val UPDATE_SQL: String =
        "UPDATE categories SET color = ?, updatedAt = ? " +
            "WHERE systemKey IS NOT NULL AND deletedAt IS NULL " +
            "AND color = ? AND updatedAt = createdAt"

    /** Returns the number of repaired rows (0 on every run after the first). */
    fun apply(db: SupportSQLiteDatabase, nowMillis: Long): Int {
        val statement = db.compileStatement(UPDATE_SQL)
        return try {
            statement.bindString(1, SeedData.DEFAULT_CATEGORY_COLOR)
            statement.bindLong(2, nowMillis)
            statement.bindString(3, LEGACY_MATERIAL_PURPLE)
            statement.executeUpdateDelete()
        } finally {
            statement.close()
        }
    }
}
