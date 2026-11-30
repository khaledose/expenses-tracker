package com.expensetracker.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.billing.BillingCycleCalculator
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
 * Opens a real encrypted v4 database with a credit wallet (closing 20 / due
 * 25), a non-credit wallet, a tombstoned wallet, and a transaction, applies
 * [MIGRATION_4_5], and asserts the old day fields became full anchor dates
 * without losing any row. Room also validates the migrated schema against the
 * exported v5 schema when the database opens.
 */
@RunWith(AndroidJUnit4::class)
class SqlCipherMigrationV4ToV5Test {

    @Test
    fun billingDatesAreBackfilledAndEveryProfileAndTransactionSurvives() = runBlocking {
        System.loadLibrary("sqlcipher")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val passphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        context.deleteDatabase(DATABASE_NAME)
        val todayBefore = LocalDate.now(BillingCycleCalculator.BANK_ZONE)

        try {
            createV4Database(context, passphrase)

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
                assertEquals(SeedData.bankProfileGroupId("CIB"), insurance.groupId)
                assertEquals("CIB", insurance.bankId)
                assertFalse(insurance.autoCreated)
                assertFalse(insurance.needsSetup)
                assertEquals(CREATED_AT_MILLIS, insurance.createdAt.toEpochMilli())
                val closing = requireNotNull(insurance.closingDate)
                val due = requireNotNull(insurance.dueDate)
                assertEquals(20, closing.dayOfMonth)
                assertEquals(25, due.dayOfMonth)
                assertTrue("closing must be on or after the migration date", !closing.isBefore(todayBefore))
                assertTrue("due must be after closing", due.isAfter(closing))

                // A non-credit wallet keeps its data but cannot own dates.
                val debit = requireNotNull(database.profileDao().findById(DEBIT_PROFILE_ID))
                assertNull(debit.closingDate)
                assertNull(debit.dueDate)

                // Tombstones and old flags are preserved.
                val tombstone = requireNotNull(database.profileDao().findById(TOMBSTONE_PROFILE_ID))
                assertNotNull(tombstone.deletedAt)
                assertNull(tombstone.closingDate)
                assertNull(tombstone.dueDate)

                // The transaction survives and still points at the credit wallet.
                val stored = requireNotNull(database.transactionDao().findById(TRANSACTION_ID))
                assertEquals(8_721L, stored.amountMinor)
                assertEquals(CREDIT_PROFILE_ID, stored.profileId)
                assertEquals("Flash Technolog", stored.merchant)
                assertEquals(1, database.transactionDao().count())

                // The Cash wallet survives with no billing dates.
                val cash = requireNotNull(database.profileDao().findById(SeedData.CASH_PROFILE_ID))
                assertNull(cash.closingDate)
                assertNull(cash.dueDate)

                // The old day columns are gone from the rebuilt table.
                val columns = ArrayList<String>()
                database.openHelper.readableDatabase.query("PRAGMA table_info(`profiles`)").use {
                    val nameIndex = it.getColumnIndexOrThrow("name")
                    while (it.moveToNext()) columns += it.getString(nameIndex)
                }
                assertTrue(columns.contains("closingDate"))
                assertTrue(columns.contains("dueDate"))
                assertFalse(columns.contains("closingDay"))
                assertFalse(columns.contains("dueDay"))
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    /** Creates a real v1 file, then runs the 1->2, 2->3, and 3->4 migrations. */
    private fun createV4Database(context: Context, passphrase: ByteArray) {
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
            db.version = 4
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
            VALUES (1, 'migration-v4-v5-fixture', 'CIB', 'synthetic fixture body', ?, NULL, 'CIB')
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
        const val DATABASE_NAME = "sqlcipher-migration-v4-v5-test.db"
        const val TRANSACTION_ID = "44444444-4444-4444-4444-444444444444"
        const val CREDIT_PROFILE_ID = "profile-migration-credit"
        const val DEBIT_PROFILE_ID = "profile-migration-debit"
        const val TOMBSTONE_PROFILE_ID = "profile-migration-tombstone"
        const val CREATED_AT_MILLIS = 1_764_064_320_000L

        // 2025-11-25 11:02 in Africa/Cairo stored as UTC fields.
        const val RECEIVED_EPOCH_DAY = 20_416L
        const val RECEIVED_NANO_OF_DAY = 39_720_000_000_000L
    }
}
