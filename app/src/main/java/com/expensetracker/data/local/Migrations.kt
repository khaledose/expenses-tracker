package com.expensetracker.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 -> v2: add banks/senders, profiles, categories, review/rejected rows,
 * budgets, and notification dedupe; extend transactions with
 * profile/category/origin/notes and make `bankId` nullable.
 *
 * SQLite cannot relax a NOT NULL constraint in place, so `transactions` is
 * rebuilt and copied. `outbox` references `transactions`, so its rows are
 * staged in a temporary table, the child table is dropped before the parent,
 * and the unchanged outbox DDL is recreated afterwards. No data is lost and
 * there is no destructive fallback anywhere.
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        createLookupTables(db)
        DatabaseSeeder.seed(db, System.currentTimeMillis())
        rebuildTransactions(db)
        backfillTransactions(db)
    }
}

/**
 * v2 -> v3: generalize the transaction-only outbox to one row per
 * `(entityType, entityId)`.
 *
 * Every existing row already tracks a transaction, so it is copied as
 * `TRANSACTION` + its old `transactionId`. The old unique transaction index and
 * the foreign key are dropped (the new table has no FK because one table cannot
 * reference three entity tables); the data and timestamps are preserved.
 * No destructive fallback.
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `outbox_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `entityType` TEXT NOT NULL,
                `entityId` TEXT NOT NULL,
                `state` TEXT NOT NULL,
                `attemptCount` INTEGER NOT NULL,
                `lastError` TEXT,
                `nextAttemptAt` INTEGER,
                `createdAt` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO `outbox_new`
                (`id`, `entityType`, `entityId`, `state`, `attemptCount`,
                 `lastError`, `nextAttemptAt`, `createdAt`)
            SELECT `id`, 'TRANSACTION', `transactionId`, `state`, `attemptCount`,
                   `lastError`, `nextAttemptAt`, `createdAt`
            FROM `outbox`
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE `outbox`")
        db.execSQL("ALTER TABLE `outbox_new` RENAME TO `outbox`")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_outbox_entityType_entityId` " +
                "ON `outbox` (`entityType`, `entityId`)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_state` ON `outbox` (`state`)")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_outbox_nextAttemptAt` ON `outbox` (`nextAttemptAt`)",
        )
        rewriteLegacyProfileIds(db)
    }
}

/**
 * v1 -> v2 backfilled profile ids embedded the card suffix
 * (`profile-auto-cib-credit-card-4017`). That id is uploaded as
 * `profileClientId`, so it must not stay readable. Replace every matching
 * profile id with an opaque UUID and repoint its transactions; `profileId` is a
 * plain column (no foreign key), so the rewrite is a two-statement loop.
 */
private fun rewriteLegacyProfileIds(db: SupportSQLiteDatabase) {
    val legacyIds = ArrayList<String>()
    db.query(
        """
        SELECT `id`, `last4` FROM `profiles`
        WHERE `last4` IS NOT NULL AND `id` LIKE 'profile-auto-%'
        """.trimIndent(),
    ).use { cursor ->
        val idIndex = cursor.getColumnIndexOrThrow("id")
        val last4Index = cursor.getColumnIndexOrThrow("last4")
        while (cursor.moveToNext()) {
            val id = cursor.getString(idIndex)
            val last4 = cursor.getString(last4Index)
            if (id.endsWith("-$last4")) {
                legacyIds += id
            }
        }
    }
    legacyIds.forEach { oldId ->
        val newId = java.util.UUID.randomUUID().toString()
        db.execSQL(
            "UPDATE `transactions` SET `profileId` = ? WHERE `profileId` = ?",
            arrayOf<Any?>(newId, oldId),
        )
        db.execSQL(
            "UPDATE `profiles` SET `id` = ? WHERE `id` = ?",
            arrayOf<Any?>(newId, oldId),
        )
    }
}

private fun createLookupTables(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `banks` (
            `id` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `autoCreated` INTEGER NOT NULL,
            `needsSetup` INTEGER NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            `deletedAt` INTEGER,
            PRIMARY KEY(`id`)
        )
        """.trimIndent(),
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_banks_deletedAt` ON `banks` (`deletedAt`)")

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `bank_senders` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `bankId` TEXT NOT NULL,
            `sender` TEXT NOT NULL,
            `normalizedSender` TEXT NOT NULL,
            FOREIGN KEY(`bankId`) REFERENCES `banks`(`id`)
                ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_bank_senders_bankId` ON `bank_senders` (`bankId`)")
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_bank_senders_normalizedSender` " +
            "ON `bank_senders` (`normalizedSender`)",
    )

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `profiles` (
            `id` TEXT NOT NULL,
            `type` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `bankId` TEXT,
            `last4` TEXT,
            `closingDay` INTEGER,
            `dueDay` INTEGER,
            `autoCreated` INTEGER NOT NULL,
            `needsSetup` INTEGER NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            `deletedAt` INTEGER,
            PRIMARY KEY(`id`),
            FOREIGN KEY(`bankId`) REFERENCES `banks`(`id`)
                ON UPDATE NO ACTION ON DELETE SET NULL
        )
        """.trimIndent(),
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_profiles_bankId_last4` " +
            "ON `profiles` (`bankId`, `last4`)",
    )

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `categories` (
            `id` TEXT NOT NULL,
            `systemKey` TEXT,
            `name` TEXT NOT NULL,
            `icon` TEXT NOT NULL,
            `color` TEXT NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            `deletedAt` INTEGER,
            PRIMARY KEY(`id`)
        )
        """.trimIndent(),
    )
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_systemKey` " +
            "ON `categories` (`systemKey`)",
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_categories_deletedAt` ON `categories` (`deletedAt`)")

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `review_items` (
            `id` TEXT NOT NULL,
            `rawSmsId` INTEGER NOT NULL,
            `reason` TEXT NOT NULL,
            `confidence` REAL NOT NULL,
            `parsedJson` TEXT,
            `createdAt` INTEGER NOT NULL,
            PRIMARY KEY(`id`),
            FOREIGN KEY(`rawSmsId`) REFERENCES `raw_sms`(`id`)
                ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
    )
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_review_items_rawSmsId` " +
            "ON `review_items` (`rawSmsId`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_review_items_createdAt` " +
            "ON `review_items` (`createdAt`)",
    )

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `rejected_messages` (
            `id` TEXT NOT NULL,
            `messageHash` TEXT NOT NULL,
            `createdAt` INTEGER NOT NULL,
            PRIMARY KEY(`id`)
        )
        """.trimIndent(),
    )
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_rejected_messages_messageHash` " +
            "ON `rejected_messages` (`messageHash`)",
    )

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `budgets` (
            `id` TEXT NOT NULL,
            `categoryId` TEXT NOT NULL,
            `amountMinor` INTEGER NOT NULL,
            `currency` TEXT NOT NULL,
            `periodType` TEXT NOT NULL,
            `intervalDays` INTEGER,
            `startDate` INTEGER NOT NULL,
            `endDate` INTEGER,
            `thresholdPercent` INTEGER NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            PRIMARY KEY(`id`),
            FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`)
                ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_budgets_categoryId` ON `budgets` (`categoryId`)")

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `notification_events` (
            `key` TEXT NOT NULL,
            `firedAt` INTEGER NOT NULL,
            PRIMARY KEY(`key`)
        )
        """.trimIndent(),
    )
}

private fun rebuildTransactions(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `transactions_new` (
            `id` TEXT NOT NULL,
            `rawSmsId` INTEGER,
            `bankId` TEXT,
            `profileId` TEXT,
            `categoryId` TEXT,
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
            `origin` TEXT NOT NULL DEFAULT 'SMS',
            `notes` TEXT,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            PRIMARY KEY(`id`),
            FOREIGN KEY(`rawSmsId`) REFERENCES `raw_sms`(`id`)
                ON UPDATE NO ACTION ON DELETE SET NULL
        )
        """.trimIndent(),
    )
    db.execSQL(
        """
        INSERT INTO `transactions_new` (
            `id`, `rawSmsId`, `bankId`, `profileId`, `categoryId`,
            `occurredAt`, `occurredOn`, `occurredTime`, `timePrecision`,
            `receivedAt`, `amountMinor`, `currency`, `direction`, `merchant`,
            `merchantNormalized`, `category`, `channel`, `instrumentType`,
            `instrumentLast4`, `reference`, `parseStatus`, `confidence`,
            `parserMode`, `parserVersion`, `llmProvider`, `llmModel`,
            `promptVersion`, `serverId`, `origin`, `notes`, `createdAt`, `updatedAt`
        )
        SELECT
            `id`, `rawSmsId`, `bankId`, NULL, NULL,
            `occurredAt`, `occurredOn`, `occurredTime`, `timePrecision`,
            `receivedAt`, `amountMinor`, `currency`, `direction`, `merchant`,
            `merchantNormalized`, `category`, `channel`, `instrumentType`,
            `instrumentLast4`, `reference`, `parseStatus`, `confidence`,
            `parserMode`, `parserVersion`, `llmProvider`, `llmModel`,
            `promptVersion`, `serverId`, 'SMS', NULL, `createdAt`, `updatedAt`
        FROM `transactions`
        """.trimIndent(),
    )

    // Stage the unchanged outbox rows, then drop child -> parent so foreign
    // keys can never cascade or block. The outbox schema itself is untouched.
    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `outbox_backup` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `transactionId` TEXT NOT NULL,
            `state` TEXT NOT NULL,
            `attemptCount` INTEGER NOT NULL,
            `lastError` TEXT,
            `nextAttemptAt` INTEGER,
            `createdAt` INTEGER NOT NULL
        )
        """.trimIndent(),
    )
    db.execSQL(
        """
        INSERT INTO `outbox_backup`
            (`id`, `transactionId`, `state`, `attemptCount`, `lastError`,
             `nextAttemptAt`, `createdAt`)
        SELECT `id`, `transactionId`, `state`, `attemptCount`, `lastError`,
               `nextAttemptAt`, `createdAt`
        FROM `outbox`
        """.trimIndent(),
    )
    db.execSQL("DROP TABLE `outbox`")
    db.execSQL("DROP TABLE `transactions`")
    db.execSQL("ALTER TABLE `transactions_new` RENAME TO `transactions`")

    createTransactionIndices(db)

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
    db.execSQL(
        """
        INSERT INTO `outbox`
            (`id`, `transactionId`, `state`, `attemptCount`, `lastError`,
             `nextAttemptAt`, `createdAt`)
        SELECT `id`, `transactionId`, `state`, `attemptCount`, `lastError`,
               `nextAttemptAt`, `createdAt`
        FROM `outbox_backup`
        """.trimIndent(),
    )
    db.execSQL("DROP TABLE `outbox_backup`")
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_outbox_transactionId` " +
            "ON `outbox` (`transactionId`)",
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_state` ON `outbox` (`state`)")
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_outbox_nextAttemptAt` ON `outbox` (`nextAttemptAt`)",
    )
}

private fun createTransactionIndices(db: SupportSQLiteDatabase) {
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_transactions_rawSmsId` " +
            "ON `transactions` (`rawSmsId`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_transactions_bankId` ON `transactions` (`bankId`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_transactions_profileId` " +
            "ON `transactions` (`profileId`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` " +
            "ON `transactions` (`categoryId`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_transactions_occurredAt` " +
            "ON `transactions` (`occurredAt`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_transactions_parseStatus` " +
            "ON `transactions` (`parseStatus`)",
    )
}

/**
 * Backfill: map the parser enum to the seeded category row, infer one profile
 * per distinct (bank, instrument type, last4), and stamp SMS origin.
 */
private fun backfillTransactions(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        UPDATE `transactions`
        SET `categoryId` = (
            SELECT `id` FROM `categories`
            WHERE `categories`.`systemKey` = `transactions`.`category`
        )
        """.trimIndent(),
    )
    db.execSQL("UPDATE `transactions` SET `origin` = 'SMS', `notes` = NULL")
    val now = System.currentTimeMillis()
    val cursor = db.query(
        """
        SELECT DISTINCT `bankId`, `instrumentType`, `instrumentLast4`
        FROM `transactions`
        WHERE `bankId` IS NOT NULL
        """.trimIndent(),
    )
    cursor.use {
        val bankIndex = it.getColumnIndexOrThrow("bankId")
        val typeIndex = it.getColumnIndexOrThrow("instrumentType")
        val last4Index = it.getColumnIndexOrThrow("instrumentLast4")
        while (it.moveToNext()) {
            val bankId = it.getString(bankIndex)
            val instrumentType = it.getString(typeIndex)
            val last4 = if (it.isNull(last4Index)) null else it.getString(last4Index)
            ensureBankExists(db, bankId, now)
            val profileId = SeedData.autoProfileId(bankId, instrumentType, last4)
            db.execSQL(
                """
                INSERT OR IGNORE INTO `profiles`
                    (`id`, `type`, `name`, `bankId`, `last4`, `closingDay`, `dueDay`,
                     `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`, `deletedAt`)
                VALUES (?, ?, ?, ?, ?, NULL, NULL, 1, 1, ?, ?, NULL)
                """.trimIndent(),
                arrayOf<Any?>(
                    profileId,
                    profileTypeFor(instrumentType),
                    profileName(bankId, last4),
                    bankId,
                    last4,
                    now,
                    now,
                ),
            )
            db.execSQL(
                """
                UPDATE `transactions`
                SET `profileId` = ?
                WHERE `bankId` = ?
                  AND `instrumentType` = ?
                  AND `instrumentLast4` IS ?
                """.trimIndent(),
                arrayOf(profileId, bankId, instrumentType, last4),
            )
        }
    }
}

private fun ensureBankExists(db: SupportSQLiteDatabase, bankId: String, nowMillis: Long) {
    db.execSQL(
        """
        INSERT OR IGNORE INTO `banks`
            (`id`, `name`, `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`, `deletedAt`)
        VALUES (?, ?, 0, 1, ?, ?, NULL)
        """.trimIndent(),
        arrayOf<Any?>(bankId, SeedData.bankName(bankId), nowMillis, nowMillis),
    )
}

private fun profileTypeFor(instrumentType: String): String = when (instrumentType) {
    "CREDIT_CARD" -> "CREDIT"
    "DEBIT_CARD" -> "DEBIT"
    // D7: InstaPay/bank accounts have no dedicated profile type.
    else -> "UNSPECIFIED"
}

private fun profileName(bankId: String, last4: String?): String {
    val bankName = SeedData.bankName(bankId)
    return if (last4 == null) bankName else "$bankName $last4"
}
