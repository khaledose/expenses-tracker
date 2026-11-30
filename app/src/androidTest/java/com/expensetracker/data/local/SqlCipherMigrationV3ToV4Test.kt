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
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.TimePrecision
import java.security.SecureRandom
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
 * Opens a real encrypted v3 database with a Cash wallet, a bank card, an
 * orphan wallet, a transaction, and a merchant spelling, applies
 * [MIGRATION_3_4], and asserts amount/date/profile/group/category/merchant all
 * survive. Room also validates the migrated schema against the exported v4
 * schema when the database opens.
 */
@RunWith(AndroidJUnit4::class)
class SqlCipherMigrationV3ToV4Test {

    @Test
    fun walletsGroupsCategoriesAndMerchantsSurviveMigration() = runBlocking {
        System.loadLibrary("sqlcipher")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val passphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        context.deleteDatabase(DATABASE_NAME)

        try {
            createV3Database(context, passphrase)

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
                val stored = database.transactionDao().findById(TRANSACTION_ID)
                assertNotNull("migration lost the transaction", stored)
                stored!!
                assertEquals(8_721L, stored.amountMinor)
                assertEquals("EGP", stored.currency)
                assertEquals(RECEIVED_EPOCH_DAY, stored.occurredOn.toEpochDay())
                assertEquals(TimePrecision.EXACT, stored.timePrecision)
                assertEquals("Flash Technolog", stored.merchant)
                assertEquals("FLASH TECHNOLOG", stored.merchantNormalized)
                assertEquals("category-shopping", stored.categoryId)

                val cashProfiles = database.profileDao().listActive()
                    .filter { it.type == com.expensetracker.domain.model.ProfileType.CASH }
                assertEquals(1, cashProfiles.size)
                val cash = cashProfiles.single()
                assertEquals(SeedData.CASH_PROFILE_GROUP_ID, cash.groupId)
                val cashGroup = requireNotNull(database.profileGroupDao().findActive(cash.groupId))
                assertEquals(ProfileGroupType.CASH, cashGroup.type)
                assertNull(cashGroup.bankId)

                val bankProfile = requireNotNull(
                    database.profileDao().findById(requireNotNull(stored.profileId)),
                )
                assertEquals("CIB", bankProfile.bankId)
                assertEquals("4017", bankProfile.last4)
                assertEquals(SeedData.bankProfileGroupId("CIB"), bankProfile.groupId)
                val bankGroup = requireNotNull(
                    database.profileGroupDao().findActive(bankProfile.groupId),
                )
                assertEquals(ProfileGroupType.BANK, bankGroup.type)
                assertEquals("CIB", bankGroup.bankId)

                val orphan = requireNotNull(database.profileDao().findById(ORPHAN_PROFILE_ID))
                assertNull(orphan.bankId)
                val orphanGroup = requireNotNull(
                    database.profileGroupDao().findActive(orphan.groupId),
                )
                assertEquals(ProfileGroupType.MOBILE_WALLET, orphanGroup.type)
                assertNull(orphanGroup.bankId)
                assertFalse(
                    "orphan wallet must not share the bank group",
                    orphan.groupId == SeedData.bankProfileGroupId("CIB"),
                )
                assertEquals(4, database.profileGroupDao().count())

                val merchant = requireNotNull(
                    database.merchantDao().findActiveByNormalizedName("FLASH TECHNOLOG"),
                )
                assertEquals("Flash Technolog", merchant.name)
                assertEquals(SeedData.merchantId("FLASH TECHNOLOG"), merchant.id)
                assertEquals("category-shopping", merchant.categoryId)
                assertNull(merchant.alias)
                assertEquals(merchant.id, stored.merchantId)

                // bank_senders stays the global table for the bank group.
                assertEquals("CIB", database.bankDao().findSender("CIB")?.bankId)
                assertEquals(1, database.transactionDao().count())
                assertTrue(database.bankDao().listActive().isNotEmpty())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    /** Creates the v1 file, then runs the real 1->2 and 2->3 migrations. */
    private fun createV3Database(context: Context, passphrase: ByteArray) {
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
            // A wallet that is not backed by a live bank is an orphan in v3.
            db.execSQL(
                """
                INSERT INTO `profiles`
                    (`id`, `type`, `name`, `bankId`, `last4`, `closingDay`, `dueDay`,
                     `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`, `deletedAt`)
                VALUES (?, 'WALLET', 'Old wallet', NULL, NULL, NULL, NULL, 0, 0, ?, ?, NULL)
                """.trimIndent(),
                arrayOf<Any?>(ORPHAN_PROFILE_ID, CREATED_AT_MILLIS, CREATED_AT_MILLIS),
            )
            db.version = 3
        } finally {
            helper.close()
        }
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
            VALUES (1, 'migration-v3-v4-fixture', 'CIB', 'synthetic fixture body', ?, NULL, 'CIB')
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
        const val DATABASE_NAME = "sqlcipher-migration-v3-v4-test.db"
        const val TRANSACTION_ID = "33333333-3333-3333-3333-333333333333"
        const val ORPHAN_PROFILE_ID = "profile-orphan-wallet"
        const val CREATED_AT_MILLIS = 1_764_064_320_000L

        // 2025-11-25 11:02 in Africa/Cairo stored as UTC fields.
        const val RECEIVED_EPOCH_DAY = 20_416L
        const val RECEIVED_NANO_OF_DAY = 39_720_000_000_000L
    }
}
