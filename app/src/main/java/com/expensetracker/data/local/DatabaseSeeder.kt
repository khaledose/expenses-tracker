package com.expensetracker.data.local

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.expensetracker.domain.model.Category

/**
 * Seeds the lookup tables. `INSERT OR IGNORE` with stable ids makes the
 * operation idempotent, so it is safe to run on every fresh install and to
 * re-run from tests. It never overwrites user edits.
 *
 * [seed] writes the current (v4) shape and is used on fresh installs and after
 * a data reset. [seedV2] is the frozen v1 -> v2 migration seed: it must not
 * touch `profile_groups`, because that table does not exist until v4.
 */
object DatabaseSeeder {

    /** Room callback used by the production database builder. */
    val callback: RoomDatabase.Callback = object : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            seed(db, System.currentTimeMillis())
        }

        /**
         * v5 repair for pre-v5 installs that still hold the old purple seed
         * default. Idempotent and never touches an edited row; see
         * [CategoryDefaultsCleanup].
         */
        override fun onOpen(db: SupportSQLiteDatabase) {
            CategoryDefaultsCleanup.apply(db, System.currentTimeMillis())
        }
    }

    fun seed(db: SupportSQLiteDatabase, nowMillis: Long) {
        seedCategories(db, nowMillis)
        seedBanks(db, nowMillis)
        seedProfileGroups(db, nowMillis)
        seedCashProfile(db, nowMillis)
    }

    /** Frozen v2 lookup seed used by [MIGRATION_1_2]; never writes v4 tables. */
    fun seedV2(db: SupportSQLiteDatabase, nowMillis: Long) {
        seedCategories(db, nowMillis)
        seedBanks(db, nowMillis)
        seedCashProfileV2(db, nowMillis)
    }

    private fun seedCategories(db: SupportSQLiteDatabase, nowMillis: Long) {
        Category.entries.forEach { category ->
            db.execSQL(
                """
                INSERT OR IGNORE INTO categories
                    (id, systemKey, name, icon, color, createdAt, updatedAt, deletedAt)
                VALUES (?, ?, ?, ?, ?, ?, ?, NULL)
                """.trimIndent(),
                arrayOf<Any?>(
                    SeedData.categoryId(category),
                    category.name,
                    SeedData.categoryDisplayName(category),
                    SeedData.DEFAULT_CATEGORY_ICON,
                    SeedData.DEFAULT_CATEGORY_COLOR,
                    nowMillis,
                    nowMillis,
                ),
            )
        }
    }

    private fun seedBanks(db: SupportSQLiteDatabase, nowMillis: Long) {
        SeedData.banks.forEach { bank ->
            db.execSQL(
                """
                INSERT OR IGNORE INTO banks
                    (id, name, autoCreated, needsSetup, createdAt, updatedAt, deletedAt)
                VALUES (?, ?, 0, 0, ?, ?, NULL)
                """.trimIndent(),
                arrayOf<Any?>(bank.id, bank.name, nowMillis, nowMillis),
            )
            bank.senders.forEach { sender ->
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO bank_senders
                        (bankId, sender, normalizedSender)
                    VALUES (?, ?, ?)
                    """.trimIndent(),
                    arrayOf(bank.id, sender, SeedData.normalizeSender(sender)),
                )
            }
        }
    }

    private fun seedProfileGroups(db: SupportSQLiteDatabase, nowMillis: Long) {
        db.execSQL(
            """
            INSERT OR IGNORE INTO profile_groups
                (id, type, name, bankId, autoCreated, needsSetup, createdAt, updatedAt, deletedAt)
            VALUES (?, 'CASH', ?, NULL, 0, 0, ?, ?, NULL)
            """.trimIndent(),
            arrayOf<Any?>(
                SeedData.CASH_PROFILE_GROUP_ID,
                SeedData.CASH_PROFILE_GROUP_NAME,
                nowMillis,
                nowMillis,
            ),
        )
        SeedData.banks.forEach { bank ->
            db.execSQL(
                """
                INSERT OR IGNORE INTO profile_groups
                    (id, type, name, bankId, autoCreated, needsSetup, createdAt, updatedAt, deletedAt)
                VALUES (?, 'BANK', ?, ?, 0, 0, ?, ?, NULL)
                """.trimIndent(),
                arrayOf<Any?>(
                    SeedData.bankProfileGroupId(bank.id),
                    bank.name,
                    bank.id,
                    nowMillis,
                    nowMillis,
                ),
            )
        }
    }

    private fun seedCashProfile(db: SupportSQLiteDatabase, nowMillis: Long) {
        db.execSQL(
            """
            INSERT OR IGNORE INTO profiles
                (id, groupId, type, name, bankId, last4, closingDate, dueDate,
                 autoCreated, needsSetup, createdAt, updatedAt, deletedAt)
            VALUES (?, ?, 'CASH', ?, NULL, NULL, NULL, NULL, 0, 0, ?, ?, NULL)
            """.trimIndent(),
            arrayOf<Any?>(
                SeedData.CASH_PROFILE_ID,
                SeedData.CASH_PROFILE_GROUP_ID,
                SeedData.CASH_PROFILE_NAME,
                nowMillis,
                nowMillis,
            ),
        )
    }

    /** v2 profiles had no `groupId`; used only while upgrading a v1 file. */
    private fun seedCashProfileV2(db: SupportSQLiteDatabase, nowMillis: Long) {
        db.execSQL(
            """
            INSERT OR IGNORE INTO profiles
                (id, type, name, bankId, last4, closingDay, dueDay,
                 autoCreated, needsSetup, createdAt, updatedAt, deletedAt)
            VALUES (?, 'CASH', ?, NULL, NULL, NULL, NULL, 0, 0, ?, ?, NULL)
            """.trimIndent(),
            arrayOf<Any?>(
                SeedData.CASH_PROFILE_ID,
                SeedData.CASH_PROFILE_NAME,
                nowMillis,
                nowMillis,
            ),
        )
    }
}
