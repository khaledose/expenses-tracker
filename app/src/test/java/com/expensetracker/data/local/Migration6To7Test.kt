package com.expensetracker.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * `MIGRATION_6_7` on a v6-shaped `merchants` table.
 *
 * Room validates the migrated schema against the exported v7 schema when a real
 * database opens, so this test only has to prove the SQL itself: the column is
 * added, existing rows survive with a null key, and the lookup index exists.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration6To7Test {

    @Test
    fun merchantKeyIsAddedWithoutTouchingExistingRows() {
        val database = openV6MerchantsTable()
        try {
            MIGRATION_6_7.migrate(database)

            assertEquals(
                listOf("id", "name", "normalizedName", "alias", "categoryId", "createdAt",
                    "updatedAt", "deletedAt", "merchantKey"),
                columns(database),
            )

            database.query("SELECT merchantKey, categoryId FROM merchants").use { cursor ->
                assertTrue("the v6 row must survive", cursor.moveToFirst())
                assertTrue("an existing row has no key yet", cursor.isNull(0))
                assertEquals("category-other", cursor.getString(1))
            }

            database.query(
                "SELECT name FROM sqlite_master WHERE type = 'index' " +
                    "AND name = 'index_merchants_merchantKey'",
            ).use { cursor ->
                assertTrue("the lookup index must exist", cursor.count == 1)
            }
        } finally {
            database.close()
        }
    }

    private fun columns(database: SupportSQLiteDatabase): List<String> =
        database.query("PRAGMA table_info(`merchants`)").use { cursor ->
            val names = mutableListOf<String>()
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                names += cursor.getString(nameIndex)
            }
            names
        }

    private fun openV6MerchantsTable(): SupportSQLiteDatabase {
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `merchants` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`normalizedName` TEXT NOT NULL, `alias` TEXT, " +
                        "`categoryId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_merchants_normalizedName` " +
                        "ON `merchants` (`normalizedName`)",
                )
                db.execSQL(
                    "INSERT INTO `merchants` " +
                        "(`id`,`name`,`normalizedName`,`alias`,`categoryId`,`createdAt`,`updatedAt`,`deletedAt`) " +
                        "VALUES ('m1','CARREFOUR MAADI','CARREFOUR MAADI',NULL,'category-other',0,0,NULL)",
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(
            RuntimeEnvironment.getApplication(),
        )
            .name(null)
            .callback(callback)
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(configuration).writableDatabase
    }
}
