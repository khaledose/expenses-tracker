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
import com.expensetracker.domain.model.TimePrecision
import java.security.SecureRandom
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens a real encrypted v2 database that already has a transaction and a
 * PENDING outbox row, applies [MIGRATION_2_3], and asserts the row becomes a
 * `TRANSACTION` row that still points at the same transaction.
 *
 * The v2 database is produced by running the real [MIGRATION_1_2] on a v1 file
 * instead of hand-writing the whole v2 schema, so this test exercises the same
 * upgrade path a user's device takes.
 */
@RunWith(AndroidJUnit4::class)
class SqlCipherMigrationV2ToV3Test {

    @Test
    fun pendingTransactionOutboxRowBecomesTransactionEntity() = runBlocking {
        System.loadLibrary("sqlcipher")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val passphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        context.deleteDatabase(DATABASE_NAME)

        try {
            createV2Database(context, passphrase)

            val database = Room.databaseBuilder(
                context,
                ExpensesDatabase::class.java,
                DATABASE_NAME,
            )
                .openHelperFactory(SupportOpenHelperFactory(passphrase.copyOf()))
                .addMigrations(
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
                assertEquals(8_721L, stored!!.amountMinor)

                // The legacy profile id contained the card suffix; v3 must
                // replace it with an opaque id and repoint the transaction.
                val migratedProfileId = requireNotNull(stored.profileId)
                assertFalse(
                    "profile id must not embed last4: $migratedProfileId",
                    migratedProfileId.contains("4017"),
                )
                val migratedProfile = requireNotNull(
                    database.profileDao().findById(migratedProfileId),
                )
                assertEquals(SeedData.bankProfileGroupId("CIB"), migratedProfile.groupId)
                assertNull(database.profileDao().findById(LEGACY_PROFILE_ID))

                val outbox = database.outboxDao()
                    .findByEntity(OutboxEntityType.TRANSACTION, TRANSACTION_ID)
                assertNotNull("migration lost the outbox row", outbox)
                outbox!!
                assertEquals(OutboxEntityType.TRANSACTION, outbox.entityType)
                assertEquals(TRANSACTION_ID, outbox.entityId)
                assertEquals(OutboxState.PENDING, outbox.state)
                assertEquals(1, outbox.attemptCount)
                assertEquals("UPSTREAM", outbox.lastError)
                assertEquals(CREATED_AT_MILLIS, outbox.createdAt.toEpochMilli())
                assertEquals(CREATED_AT_MILLIS + 60_000L, outbox.nextAttemptAt!!.toEpochMilli())

                // The old transaction-only query surface is gone; the same id
                // under another entity type must be a different row.
                assertNull(
                    database.outboxDao()
                        .findByEntity(OutboxEntityType.PROFILE, TRANSACTION_ID),
                )

                // No destructive fallback: everything is still present.
                assertEquals(1, database.transactionDao().count())
                assertEquals(1, database.rawSmsDao().count())
                assertEquals(1, database.outboxDao().count())
                assertFalse(database.bankDao().listActive().isEmpty())
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    /** Creates v1, runs the real 1->2 migration, and stamps user_version = 2. */
    private fun createV2Database(context: Context, passphrase: ByteArray) {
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
            // Simulate a device that already upgraded under the old scheme:
            // the backfilled profile id embedded the card suffix.
            db.execSQL(
                """
                UPDATE `profiles` SET `id` = ?
                WHERE `type` = 'CREDIT' AND `last4` = '4017'
                """.trimIndent(),
                arrayOf<Any?>(LEGACY_PROFILE_ID),
            )
            db.execSQL(
                "UPDATE `transactions` SET `profileId` = ? WHERE `profileId` IS NOT NULL",
                arrayOf<Any?>(LEGACY_PROFILE_ID),
            )
            db.version = 2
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
            VALUES (1, 'migration-v2-fixture', 'CIB', 'synthetic fixture body', ?, NULL, 'CIB')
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
            VALUES (?, 'PENDING', 1, 'UPSTREAM', ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(TRANSACTION_ID, CREATED_AT_MILLIS + 60_000L, CREATED_AT_MILLIS),
        )
    }

    private companion object {
        const val DATABASE_NAME = "sqlcipher-migration-v2-v3-test.db"
        const val TRANSACTION_ID = "22222222-2222-2222-2222-222222222222"
        const val LEGACY_PROFILE_ID = "profile-auto-cib-credit-card-4017"
        const val CREATED_AT_MILLIS = 1_764_064_320_000L

        // 2025-11-25 11:02 in Africa/Cairo stored as UTC millis.
        const val RECEIVED_EPOCH_DAY = 20_416L
        const val RECEIVED_NANO_OF_DAY = 39_720_000_000_000L
    }
}
