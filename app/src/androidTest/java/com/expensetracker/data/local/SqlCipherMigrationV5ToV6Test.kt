package com.expensetracker.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TimePrecision
import java.security.SecureRandom
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens a real encrypted v5 database with a credit wallet (closing 20 Nov /
 * due 25 Nov), a non-credit wallet, a tombstoned credit wallet, and a
 * transaction, applies [MIGRATION_5_6], and asserts the legacy dates became a
 * cycle start day plus length without losing a row. Room also validates the
 * migrated schema against the exported v6 schema when the database opens.
 */
@RunWith(AndroidJUnit4::class)
class SqlCipherMigrationV5ToV6Test {

    @Test
    fun billingCycleIsBackfilledAndEveryProfileAndTransactionSurvives() = runBlocking {
        System.loadLibrary("sqlcipher")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val passphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        context.deleteDatabase(DATABASE_NAME)

        try {
            createV5Database(context, passphrase)

            val database = Room.databaseBuilder(
                context,
                ExpensesDatabase::class.java,
                DATABASE_NAME,
            )
                .openHelperFactory(SupportOpenHelperFactory(passphrase.copyOf()))
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                )
                .build()

            try {
                val insurance = requireNotNull(
                    database.profileDao().findById(CREDIT_PROFILE_ID),
                )
                assertEquals(ProfileType.CREDIT, insurance.type)
                assertEquals("CIB Card", insurance.name)
                assertEquals("4017", insurance.last4)
                assertFalse(insurance.autoCreated)
                assertFalse(insurance.needsSetup)
                assertEquals(CREATED_AT_MILLIS, insurance.createdAt.toEpochMilli())
                // closing 20 Nov -> start 21, 21 Oct through 20 Nov inclusive.
                assertEquals(21, insurance.billingStartDay)
                assertEquals(31, insurance.billingCycleDays)
                // The legacy columns stay for a safe migration.
                assertEquals(LocalDate.of(2026, 11, 20), insurance.closingDate)
                assertEquals(LocalDate.of(2026, 11, 25), insurance.dueDate)

                // A non-credit wallet keeps its data but cannot own a cycle.
                val debit = requireNotNull(database.profileDao().findById(DEBIT_PROFILE_ID))
                assertNull(debit.billingStartDay)
                assertNull(debit.billingCycleDays)

                // Tombstones and old flags are preserved, and their legacy
                // closing date is still converted so a restore keeps the period.
                val tombstone = requireNotNull(database.profileDao().findById(TOMBSTONE_PROFILE_ID))
                assertNotNull(tombstone.deletedAt)
                assertEquals(6, tombstone.billingStartDay)
                assertEquals(31, tombstone.billingCycleDays)

                // The transaction survives and still points at the credit wallet.
                val stored = requireNotNull(database.transactionDao().findById(TRANSACTION_ID))
                assertEquals(8_721L, stored.amountMinor)
                assertEquals(CREDIT_PROFILE_ID, stored.profileId)
                assertEquals("Flash Technolog", stored.merchant)
                assertEquals(1, database.transactionDao().count())

                // The Cash wallet survives with no billing cycle.
                val cash = requireNotNull(database.profileDao().findById(SeedData.CASH_PROFILE_ID))
                assertNull(cash.billingStartDay)
                assertNull(cash.billingCycleDays)

                val columns = ArrayList<String>()
                database.openHelper.readableDatabase.query("PRAGMA table_info(`profiles`)").use {
                    val nameIndex = it.getColumnIndexOrThrow("name")
                    while (it.moveToNext()) columns += it.getString(nameIndex)
                }
                assertTrue(columns.contains("billingStartDay"))
                assertTrue(columns.contains("billingCycleDays"))
                assertTrue(columns.contains("closingDate"))
                assertTrue(columns.contains("dueDate"))
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    /** Creates a real v1 file, then runs the 1->2 through 4->5 migrations. */
    private fun createV5Database(context: Context, passphrase: ByteArray) {
        val helper = SupportOpenHelperFactory(passphrase.copyOf()).create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(DATABASE_NAME)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        try {
            val db = helper.writableDatabase
            createV1Tables(db)
            insertV1Fixture(db)
            MIGRATION_1_2.migrate(db)
            MIGRATION_2_3.migrate(db)
            MIGRATION_3_4.migrate(db)
            insertV4Profiles(db)
            db.execSQL(
                "UPDATE `transactions` SET `profileId` = ? WHERE `id` = ?",
                arrayOf<Any?>(CREDIT_PROFILE_ID, TRANSACTION_ID),
            )
            MIGRATION_4_5.migrate(db)
            // Pin the v5 estimates to the dates this test asserts on.
            db.execSQL(
                "UPDATE `profiles` SET `closingDate` = ?, `dueDate` = ? WHERE `id` = ?",
                arrayOf<Any?>(
                    LocalDate.of(2026, 11, 20).toEpochDay(),
                    LocalDate.of(2026, 11, 25).toEpochDay(),
                    CREDIT_PROFILE_ID,
                ),
            )
            db.execSQL(
                "UPDATE `profiles` SET `closingDate` = ?, `dueDate` = NULL WHERE `id` = ?",
                arrayOf<Any?>(
                    LocalDate.of(2026, 11, 5).toEpochDay(),
                    TOMBSTONE_PROFILE_ID,
                ),
            )
            db.version = 5
        } finally {
            helper.close()
        }
    }

    private fun insertV4Profiles(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO `profiles`
                (`id`, `groupId`, `type`, `name`, `bankId`, `last4`, `closingDay`,
                 `dueDay`, `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`,
                 `deletedAt`)
            VALUES (?, ?, 'CREDIT', 'CIB Card', 'CIB', '4017', 20, 25, 0, 0, ?, ?, NULL)
            """.trimIndent(),
            arrayOf<Any?>(
                CREDIT_PROFILE_ID,
                SeedData.bankProfileGroupId("CIB"),
                CREATED_AT_MILLIS,
                CREATED_AT_MILLIS,
            ),
        )
        db.execSQL(
            """
            INSERT INTO `profiles`
                (`id`, `groupId`, `type`, `name`, `bankId`, `last4`, `closingDay`,
                 `dueDay`, `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`,
                 `deletedAt`)
            VALUES (?, ?, 'DEBIT', 'CIB Debit', 'CIB', '1111', 12, 2, 0, 0, ?, ?, NULL)
            """.trimIndent(),
            arrayOf<Any?>(
                DEBIT_PROFILE_ID,
                SeedData.bankProfileGroupId("CIB"),
                CREATED_AT_MILLIS,
                CREATED_AT_MILLIS,
            ),
        )
        db.execSQL(
            """
            INSERT INTO `profiles`
                (`id`, `groupId`, `type`, `name`, `bankId`, `last4`, `closingDay`,
                 `dueDay`, `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`,
                 `deletedAt`)
            VALUES (?, ?, 'CREDIT', 'Old card', 'HSBC', '9999', 5, 25, 0, 0, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                TOMBSTONE_PROFILE_ID,
                SeedData.bankProfileGroupId("HSBC"),
                CREATED_AT_MILLIS,
                CREATED_AT_MILLIS,
                CREATED_AT_MILLIS,
            ),
        )
    }

    private fun createV1Tables(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `raw_sms` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `fingerprint` TEXT NOT NULL,
                `sender` TEXT NOT NULL,
                `body` TEXT NOT NULL,
                `receivedAt` INTEGER NOT NULL,
                `subscriptionId` INTEGER,
                `bankId` TEXT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX `index_raw_sms_fingerprint` ON `raw_sms` (`fingerprint`)")
        db.execSQL("CREATE INDEX `index_raw_sms_receivedAt` ON `raw_sms` (`receivedAt`)")
        db.execSQL("CREATE INDEX `index_raw_sms_bankId` ON `raw_sms` (`bankId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `transactions` (
                `id` TEXT NOT NULL,
                `rawSmsId` INTEGER,
                `bankId` TEXT NOT NULL,
                `occurredAt` INTEGER NOT NULL,
                `occurredOn` INTEGER NOT NULL,
                `occurredTime` INTEGER NOT NULL,
                `timePrecision` TEXT NOT NULL,
                `receivedAt` INTEGER NOT NULL,
                `amountMinor` INTEGER NOT NULL,
                `currency` TEXT NOT NULL,
                `direction` TEXT NOT NULL,
                `merchant` TEXT,
                `merchantNormalized` TEXT,
                `category` TEXT NOT NULL,
                `channel` TEXT NOT NULL,
                `instrumentType` TEXT NOT NULL,
                `instrumentLast4` TEXT,
                `reference` TEXT,
                `parseStatus` TEXT NOT NULL,
                `confidence` REAL NOT NULL,
                `parserMode` TEXT NOT NULL,
                `parserVersion` TEXT NOT NULL,
                `llmProvider` TEXT,
                `llmModel` TEXT,
                `promptVersion` TEXT,
                `serverId` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`rawSmsId`) REFERENCES `raw_sms`(`id`)
                    ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_transactions_rawSmsId` ON `transactions` (`rawSmsId`)")
        db.execSQL("CREATE INDEX `index_transactions_bankId` ON `transactions` (`bankId`)")
        db.execSQL("CREATE INDEX `index_transactions_occurredAt` ON `transactions` (`occurredAt`)")
        db.execSQL("CREATE INDEX `index_transactions_parseStatus` ON `transactions` (`parseStatus`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `outbox` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `transactionId` TEXT NOT NULL,
                `state` TEXT NOT NULL,
                `attemptCount` INTEGER NOT NULL,
                `lastError` TEXT,
                `nextAttemptAt` INTEGER,
                `createdAt` INTEGER NOT NULL,
                FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX `index_outbox_transactionId` ON `outbox` (`transactionId`)")
        db.execSQL("CREATE INDEX `index_outbox_state` ON `outbox` (`state`)")
        db.execSQL("CREATE INDEX `index_outbox_nextAttemptAt` ON `outbox` (`nextAttemptAt`)")
    }

    private fun insertV1Fixture(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO `raw_sms`
                (`id`, `fingerprint`, `sender`, `body`, `receivedAt`, `subscriptionId`, `bankId`)
            VALUES (1, 'migration-v5-v6-fixture', 'CIB', 'synthetic fixture body', ?, NULL, 'CIB')
            """.trimIndent(),
            arrayOf<Any?>(CREATED_AT_MILLIS),
        )
        db.execSQL(
            """
            INSERT INTO `transactions` (
                `id`, `rawSmsId`, `bankId`, `occurredAt`, `occurredOn`, `occurredTime`,
                `timePrecision`, `receivedAt`, `amountMinor`, `currency`, `direction`,
                `merchant`, `merchantNormalized`, `category`, `channel`, `instrumentType`,
                `instrumentLast4`, `reference`, `parseStatus`, `confidence`, `parserMode`,
                `parserVersion`, `llmProvider`, `llmModel`, `promptVersion`, `serverId`,
                `createdAt`, `updatedAt`
            ) VALUES (
                ?, 1, 'CIB', ?, ?, ?, ?, ?, 8721, 'EGP', ?,
                'Flash Technolog', 'FLASH TECHNOLOG', 'SHOPPING', ?, ?, 
                '4017', NULL, ?, 0.95, ?, 'rules-1', NULL, NULL, NULL, NULL, ?, ?
            )
            """.trimIndent(),
            arrayOf<Any?>(
                TRANSACTION_ID,
                CREATED_AT_MILLIS,
                RECEIVED_EPOCH_DAY,
                RECEIVED_NANO_OF_DAY,
                TimePrecision.EXACT.name,
                CREATED_AT_MILLIS,
                Direction.DEBIT.name,
                Channel.CARD.name,
                InstrumentType.CREDIT_CARD.name,
                ParseStatus.PARSED.name,
                ParserMode.RULES.name,
                CREATED_AT_MILLIS,
                CREATED_AT_MILLIS,
            ),
        )
        db.execSQL(
            """
            INSERT INTO `outbox`
                (`transactionId`, `state`, `attemptCount`, `lastError`, `nextAttemptAt`, `createdAt`)
            VALUES (?, 'PENDING', 0, NULL, NULL, ?)
            """.trimIndent(),
            arrayOf<Any?>(TRANSACTION_ID, CREATED_AT_MILLIS),
        )
    }

    private companion object {
        const val DATABASE_NAME = "sqlcipher-migration-v5-v6-test.db"
        const val TRANSACTION_ID = "55555555-5555-5555-5555-555555555555"
        const val CREDIT_PROFILE_ID = "profile-migration-credit-v6"
        const val DEBIT_PROFILE_ID = "profile-migration-debit-v6"
        const val TOMBSTONE_PROFILE_ID = "profile-migration-tombstone-v6"
        const val CREATED_AT_MILLIS = 1_764_064_320_000L

        // 2025-11-25 11:02 in Africa/Cairo stored as UTC fields.
        const val RECEIVED_EPOCH_DAY = 20_416L
        const val RECEIVED_NANO_OF_DAY = 39_720_000_000_000L
    }
}
