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
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionOrigin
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
 * Opens a real encrypted v1 database with a CIB credit-card transaction,
 * migrates it through [MIGRATION_1_2], and asserts the row survives with its
 * amount/date, newly backfilled bank/profile/category, SMS origin, and outbox
 * state. This is the guard against a destructive or lossy upgrade.
 */
@RunWith(AndroidJUnit4::class)
class SqlCipherMigrationV1ToV2Test {

    @Test
    fun cibTransactionSurvivesMigrationWithProfileAndCategory() = runBlocking {
        System.loadLibrary("sqlcipher")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val passphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        context.deleteDatabase(DATABASE_NAME)

        try {
            createV1Database(context, passphrase)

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
                assertEquals("CIB", stored.bankId)
                assertEquals("Flash Technolog", stored.merchant)
                assertEquals(TransactionOrigin.SMS, stored.origin)
                assertNull(stored.notes)

                val category = requireNotNull(stored.categoryId)
                val categoryRow = database.categoryDao().findById(category)
                assertNotNull("category was not backfilled", categoryRow)
                assertEquals("SHOPPING", categoryRow!!.systemKey)
                assertEquals("Shopping", categoryRow.name)

                val profileId = requireNotNull(stored.profileId)
                val profile = database.profileDao().findById(profileId)
                assertNotNull("profile was not backfilled", profile)
                profile!!
                assertEquals(ProfileType.CREDIT, profile.type)
                assertEquals("CIB", profile.bankId)
                assertEquals("4017", profile.last4)
                assertTrue(profile.autoCreated)
                assertTrue(profile.needsSetup)
                assertEquals(SeedData.bankProfileGroupId("CIB"), profile.groupId)
                assertNotNull(database.profileGroupDao().findActive(profile.groupId))

                // Lookup rows seeded by the migration.
                assertEquals(
                    "Commercial International Bank (CIB)",
                    database.bankDao().findById("CIB")?.name,
                )
                assertEquals("CIB", database.bankDao().findByNormalizedSender("CIB")?.id)
                assertEquals("HSBC", database.bankDao().findByNormalizedSender("HSBC")?.id)
                assertNotNull(database.profileDao().findCash())
                assertEquals(
                    SeedData.categoryId(com.expensetracker.domain.model.Category.OTHER),
                    database.categoryDao()
                        .findActiveBySystemKey("OTHER")?.id,
                )

                // Outbox was rebuilt without losing the pending row.
                val outbox = database.outboxDao()
                    .findByEntity(OutboxEntityType.TRANSACTION, TRANSACTION_ID)
                assertNotNull(outbox)
                assertEquals(OutboxState.PENDING, outbox!!.state)
                assertEquals(0, outbox.attemptCount)

                // No destructive fallback: every row is still present.
                assertEquals(1, database.transactionDao().count())
                assertEquals(1, database.rawSmsDao().count())
                assertEquals(1, database.outboxDao().count())
                assertFalse(
                    database.bankDao().listActive().isEmpty(),
                )
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    private fun createV1Database(context: Context, passphrase: ByteArray) {
        val helper = SupportOpenHelperFactory(passphrase.copyOf()).create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(DATABASE_NAME)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        try {
            val db = helper.writableDatabase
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
            db.execSQL(
                "CREATE UNIQUE INDEX `index_raw_sms_fingerprint` ON `raw_sms` (`fingerprint`)",
            )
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

            val receivedAt = 1_764_064_320_000L
            db.execSQL(
                """
                INSERT INTO `raw_sms`
                    (`id`, `fingerprint`, `sender`, `body`, `receivedAt`, `subscriptionId`, `bankId`)
                VALUES (1, 'migration-fixture', 'CIB', 'synthetic fixture body', ?, NULL, 'CIB')
                """.trimIndent(),
                arrayOf<Any?>(receivedAt),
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
                    receivedAt,
                    RECEIVED_EPOCH_DAY,
                    RECEIVED_NANO_OF_DAY,
                    TimePrecision.EXACT.name,
                    receivedAt,
                    Direction.DEBIT.name,
                    Channel.CARD.name,
                    InstrumentType.CREDIT_CARD.name,
                    ParseStatus.PARSED.name,
                    ParserMode.RULES.name,
                    receivedAt,
                    receivedAt,
                ),
            )
            db.execSQL(
                """
                INSERT INTO `outbox`
                    (`transactionId`, `state`, `attemptCount`, `lastError`, `nextAttemptAt`, `createdAt`)
                VALUES (?, 'PENDING', 0, NULL, NULL, ?)
                """.trimIndent(),
                arrayOf<Any?>(TRANSACTION_ID, receivedAt),
            )
        } finally {
            helper.close()
        }
    }

    private companion object {
        const val DATABASE_NAME = "sqlcipher-migration-v1-v2-test.db"
        const val TRANSACTION_ID = "11111111-1111-1111-1111-111111111111"

        // 2025-11-25 11:02 in Africa/Cairo stored as UTC millis.
        const val RECEIVED_EPOCH_DAY = 20_416L
        const val RECEIVED_NANO_OF_DAY = 39_720_000_000_000L
    }
}
