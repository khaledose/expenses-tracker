package com.expensetracker.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.expensetracker.domain.billing.BillingCycleCalculator
import java.time.LocalDate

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
        DatabaseSeeder.seedV2(db, System.currentTimeMillis())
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
 * v3 -> v4: add the two-level profile hierarchy and merchant mappings.
 *
 * 1. Create `profile_groups`, `profile_sender_overrides`, and `merchants`.
 * 2. Seed the single Cash group.
 * 3. Create one BANK group per existing bank, linked to that bank.
 * 4. Create a MOBILE_WALLET/OTHER group per orphan wallet (no live bank).
 * 5. Rebuild `profiles` with the non-null `groupId` and assign every row.
 * 6. Backfill one merchant per `merchantNormalized` and stamp `merchantId`.
 *
 * `bank_senders` is unchanged: it remains the global sender table for a
 * group's internal bank. There is no destructive fallback.
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val now = System.currentTimeMillis()
        createProfileGroups(db)
        createProfileSenderOverrides(db)
        createMerchants(db)
        db.execSQL("ALTER TABLE `transactions` ADD COLUMN `merchantId` TEXT")

        seedCashGroup(db, now)
        seedBankGroups(db, now)
        seedOrphanGroups(db, now)
        rebuildProfilesWithGroups(db, now)
        backfillMerchants(db, now)

        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_merchantId` " +
            "ON `transactions` (`merchantId`)")
    }
}

/**
 * v4 -> v5: replace the day-of-month billing fields with full anchor dates.
 *
 * `profiles` is rebuilt in place: every id, group, bank, type, name, last4,
 * flag, timestamp, and tombstone is copied. For a live credit wallet whose old
 * closing and due days are both valid, the anchor pair is backfilled from the
 * migration date in `Africa/Cairo` with the v7 calculator: closing on or after
 * today, due on the next occurrence after that closing. Any missing or invalid
 * day leaves both dates null so the wallet stays "Needs setup".
 *
 * The two v4 indices and both foreign keys are recreated exactly. There is no
 * destructive fallback.
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        rebuildProfilesForBillingDates(
            db = db,
            today = LocalDate.now(BillingCycleCalculator.BANK_ZONE),
        )
    }
}

/**
 * v5 -> v6: replace the stored closing/due date pair with a monthly cycle start
 * day and an inclusive cycle length.
 *
 * Both new columns are added as nullable, then every live or tombstoned CREDIT
 * row with a legacy closing date is backfilled so its old statement period is
 * preserved: the cycle starts the day after the close and runs through the
 * close inclusive. The derived due date is the cycle end. The legacy
 * `closingDate`/`dueDate` columns stay in place for a safe migration, but the
 * domain mappers no longer read or write them.
 *
 * There is no destructive fallback.
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `profiles` ADD COLUMN `billingStartDay` INTEGER")
        db.execSQL("ALTER TABLE `profiles` ADD COLUMN `billingCycleDays` INTEGER")
        backfillBillingCycles(db)
    }
}

private fun backfillBillingCycles(db: SupportSQLiteDatabase) {
    val rows = ArrayList<Pair<String, Long>>()
    db.query(
        """
        SELECT `id`, `closingDate` FROM `profiles`
        WHERE `type` = 'CREDIT' AND `closingDate` IS NOT NULL
        """.trimIndent(),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            rows += cursor.getString(0) to cursor.getLong(1)
        }
    }
    rows.forEach { (id, closingEpochDay) ->
        val anchor = BillingCycleCalculator.anchorFromLegacyClosing(
            LocalDate.ofEpochDay(closingEpochDay),
        )
        db.execSQL(
            "UPDATE `profiles` SET `billingStartDay` = ?, `billingCycleDays` = ? WHERE `id` = ?",
            arrayOf<Any?>(anchor.startDay, anchor.cycleDays, id),
        )
    }
}

private data class V4ProfileRow(
    val id: String,
    val groupId: String,
    val type: String,
    val name: String,
    val bankId: String?,
    val last4: String?,
    val closingDay: Int?,
    val dueDay: Int?,
    val autoCreated: Int,
    val needsSetup: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
)

internal fun rebuildProfilesForBillingDates(db: SupportSQLiteDatabase, today: LocalDate) {
    val rows = ArrayList<V4ProfileRow>()
    db.query(
        """
        SELECT `id`, `groupId`, `type`, `name`, `bankId`, `last4`, `closingDay`,
               `dueDay`, `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`,
               `deletedAt`
        FROM `profiles`
        """.trimIndent(),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            rows += V4ProfileRow(
                id = cursor.getString(0),
                groupId = cursor.getString(1),
                type = cursor.getString(2),
                name = cursor.getString(3),
                bankId = if (cursor.isNull(4)) null else cursor.getString(4),
                last4 = if (cursor.isNull(5)) null else cursor.getString(5),
                closingDay = if (cursor.isNull(6)) null else cursor.getInt(6),
                dueDay = if (cursor.isNull(7)) null else cursor.getInt(7),
                autoCreated = cursor.getInt(8),
                needsSetup = cursor.getInt(9),
                createdAt = cursor.getLong(10),
                updatedAt = cursor.getLong(11),
                deletedAt = if (cursor.isNull(12)) null else cursor.getLong(12),
            )
        }
    }

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `profiles_new` (
            `id` TEXT NOT NULL,
            `groupId` TEXT NOT NULL,
            `type` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `bankId` TEXT,
            `last4` TEXT,
            `closingDate` INTEGER,
            `dueDate` INTEGER,
            `autoCreated` INTEGER NOT NULL,
            `needsSetup` INTEGER NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            `deletedAt` INTEGER,
            PRIMARY KEY(`id`),
            FOREIGN KEY(`bankId`) REFERENCES `banks`(`id`)
                ON UPDATE NO ACTION ON DELETE SET NULL,
            FOREIGN KEY(`groupId`) REFERENCES `profile_groups`(`id`)
                ON UPDATE NO ACTION ON DELETE RESTRICT
        )
        """.trimIndent(),
    )

    rows.forEach { row ->
        val legacyDates: LegacyBillingDates? =
            if (row.type == "CREDIT" && row.deletedAt == null) {
                legacyBillingDates(
                    closingDay = row.closingDay,
                    dueDay = row.dueDay,
                    today = today,
                )
            } else {
                null
            }
        db.execSQL(
            """
            INSERT INTO `profiles_new` (
                `id`, `groupId`, `type`, `name`, `bankId`, `last4`, `closingDate`,
                `dueDate`, `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`,
                `deletedAt`
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                row.id,
                row.groupId,
                row.type,
                row.name,
                row.bankId,
                row.last4,
                legacyDates?.closingDate?.toEpochDay(),
                legacyDates?.dueDate?.toEpochDay(),
                row.autoCreated,
                row.needsSetup,
                row.createdAt,
                row.updatedAt,
                row.deletedAt,
            ),
        )
    }

    db.execSQL("DROP TABLE `profiles`")
    db.execSQL("ALTER TABLE `profiles_new` RENAME TO `profiles`")
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_profiles_bankId_last4` " +
            "ON `profiles` (`bankId`, `last4`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_profiles_groupId_last4` " +
            "ON `profiles` (`groupId`, `last4`)",
    )
}

private data class LegacyBillingDates(
    val closingDate: LocalDate,
    val dueDate: LocalDate,
)

/**
 * The v5 date rule, kept only to rebuild a v4 profile during `MIGRATION_4_5`.
 * It closes on the first occurrence of [closingDay] on or after [today] and
 * pays on the next occurrence of [dueDay] strictly after that close.
 */
private fun legacyBillingDates(
    closingDay: Int?,
    dueDay: Int?,
    today: LocalDate,
): LegacyBillingDates? {
    if (closingDay == null || dueDay == null) return null
    if (closingDay !in 1..31 || dueDay !in 1..31) return null
    val closing = legacyDayOnOrAfter(today, closingDay)
    val sameMonthDue = legacyClampedDay(closing, dueDay)
    val due = if (sameMonthDue.isAfter(closing)) {
        sameMonthDue
    } else {
        legacyClampedDay(closing.plusMonths(1), dueDay)
    }
    return LegacyBillingDates(closingDate = closing, dueDate = due)
}

private fun legacyDayOnOrAfter(date: LocalDate, day: Int): LocalDate {
    val candidate = legacyClampedDay(date, day)
    return if (candidate.isBefore(date)) legacyClampedDay(date.plusMonths(1), day) else candidate
}

private fun legacyClampedDay(date: LocalDate, day: Int): LocalDate {
    val month = java.time.YearMonth.from(date)
    return month.atDay(day.coerceIn(1, month.lengthOfMonth()))
}

private fun createProfileGroups(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `profile_groups` (
            `id` TEXT NOT NULL,
            `type` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `bankId` TEXT,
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
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_profile_groups_type` ON `profile_groups` (`type`)")
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_profile_groups_bankId` ON `profile_groups` (`bankId`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_profile_groups_deletedAt` " +
            "ON `profile_groups` (`deletedAt`)",
    )
}

private fun createProfileSenderOverrides(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `profile_sender_overrides` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `profileId` TEXT NOT NULL,
            `sender` TEXT NOT NULL,
            `normalizedSender` TEXT NOT NULL
        )
        """.trimIndent(),
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_profile_sender_overrides_profileId` " +
            "ON `profile_sender_overrides` (`profileId`)",
    )
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_profile_sender_overrides_normalizedSender` " +
            "ON `profile_sender_overrides` (`normalizedSender`)",
    )
}

private fun createMerchants(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `merchants` (
            `id` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `normalizedName` TEXT NOT NULL,
            `alias` TEXT,
            `categoryId` TEXT NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            `deletedAt` INTEGER,
            PRIMARY KEY(`id`)
        )
        """.trimIndent(),
    )
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_merchants_normalizedName` " +
            "ON `merchants` (`normalizedName`)",
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_merchants_categoryId` ON `merchants` (`categoryId`)")
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_merchants_deletedAt` ON `merchants` (`deletedAt`)",
    )
}

private fun seedCashGroup(db: SupportSQLiteDatabase, now: Long) {
    db.execSQL(
        """
        INSERT OR IGNORE INTO `profile_groups`
            (`id`, `type`, `name`, `bankId`, `autoCreated`, `needsSetup`,
             `createdAt`, `updatedAt`, `deletedAt`)
        VALUES (?, 'CASH', ?, NULL, 0, 0, ?, ?, NULL)
        """.trimIndent(),
        arrayOf<Any?>(SeedData.CASH_PROFILE_GROUP_ID, SeedData.CASH_PROFILE_GROUP_NAME, now, now),
    )
}

private fun seedBankGroups(db: SupportSQLiteDatabase, now: Long) {
    val banks = ArrayList<Array<Any?>>()
    db.query(
        "SELECT `id`, `name`, `autoCreated`, `needsSetup` FROM `banks` ORDER BY `id` ASC",
    ).use { cursor ->
        while (cursor.moveToNext()) {
            banks += arrayOf<Any?>(
                SeedData.bankProfileGroupId(cursor.getString(0)),
                cursor.getString(1),
                cursor.getString(0),
                cursor.getInt(2),
                cursor.getInt(3),
                now,
                now,
            )
        }
    }
    banks.forEach { args ->
        db.execSQL(
            """
            INSERT OR IGNORE INTO `profile_groups`
                (`id`, `type`, `name`, `bankId`, `autoCreated`, `needsSetup`,
                 `createdAt`, `updatedAt`, `deletedAt`)
            VALUES (?, 'BANK', ?, ?, ?, ?, ?, ?, NULL)
            """.trimIndent(),
            args,
        )
    }
}

/**
 * A wallet whose bank is missing or tombstoned gets its own group so it cannot
 * share the deleted/global sender bindings. WALLET maps to MOBILE_WALLET;
 * everything else (prepaid, unspecified, stale cards) maps to OTHER.
 */
private fun seedOrphanGroups(db: SupportSQLiteDatabase, now: Long) {
    val orphans = ArrayList<OrphanWallet>()
    db.query(
        """
        SELECT p.`id`, p.`type`, p.`name`, p.`autoCreated`, p.`needsSetup`
        FROM `profiles` p
        WHERE p.`type` != 'CASH'
          AND (
                p.`bankId` IS NULL
                OR NOT EXISTS (
                    SELECT 1 FROM `banks` b
                    WHERE b.`id` COLLATE NOCASE = p.`bankId`
                      AND b.`deletedAt` IS NULL
                )
              )
        ORDER BY p.`id` ASC
        """.trimIndent(),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            orphans += OrphanWallet(
                profileId = cursor.getString(0),
                type = if (cursor.getString(1) == "WALLET") "MOBILE_WALLET" else "OTHER",
                name = cursor.getString(2),
                autoCreated = cursor.getInt(3),
                needsSetup = cursor.getInt(4),
            )
        }
    }
    orphans.forEach { orphan ->
        db.execSQL(
            """
            INSERT OR IGNORE INTO `profile_groups`
                (`id`, `type`, `name`, `bankId`, `autoCreated`, `needsSetup`,
                 `createdAt`, `updatedAt`, `deletedAt`)
            VALUES (?, ?, ?, NULL, ?, ?, ?, ?, NULL)
            """.trimIndent(),
            arrayOf<Any?>(
                SeedData.orphanProfileGroupId(orphan.profileId),
                orphan.type,
                orphan.name,
                orphan.autoCreated,
                orphan.needsSetup,
                now,
                now,
            ),
        )
    }
}

private data class OrphanWallet(
    val profileId: String,
    val type: String,
    val name: String,
    val autoCreated: Int,
    val needsSetup: Int,
)

private fun rebuildProfilesWithGroups(db: SupportSQLiteDatabase, now: Long) {
    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `profile_group_assignment` (
            `profileId` TEXT NOT NULL PRIMARY KEY,
            `groupId` TEXT NOT NULL
        )
        """.trimIndent(),
    )

    // Cash wallets all map to the seeded Cash group.
    db.execSQL(
        """
        INSERT OR REPLACE INTO `profile_group_assignment` (`profileId`, `groupId`)
        SELECT `id`, ? FROM `profiles` WHERE `type` = 'CASH'
        """.trimIndent(),
        arrayOf<Any?>(SeedData.CASH_PROFILE_GROUP_ID),
    )
    // Bank-backed wallets map to the group owned by their live bank.
    db.execSQL(
        """
        INSERT OR REPLACE INTO `profile_group_assignment` (`profileId`, `groupId`)
        SELECT p.`id`, ? || b.`id`
        FROM `profiles` p
        INNER JOIN `banks` b
            ON b.`id` COLLATE NOCASE = p.`bankId`
           AND b.`deletedAt` IS NULL
        WHERE p.`type` != 'CASH'
        """.trimIndent(),
        arrayOf<Any?>("profile-group-bank-"),
    )
    // Every remaining non-cash wallet got its own orphan group above.
    val orphanIds = ArrayList<String>()
    db.query(
        """
        SELECT p.`id` FROM `profiles` p
        LEFT JOIN `profile_group_assignment` a ON a.`profileId` = p.`id`
        WHERE p.`type` != 'CASH' AND a.`profileId` IS NULL
        """.trimIndent(),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            orphanIds += cursor.getString(0)
        }
    }
    orphanIds.forEach { profileId ->
        db.execSQL(
            "INSERT OR REPLACE INTO `profile_group_assignment` (`profileId`, `groupId`) VALUES (?, ?)",
            arrayOf<Any?>(profileId, SeedData.orphanProfileGroupId(profileId)),
        )
    }

    db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS `profiles_new` (
            `id` TEXT NOT NULL,
            `groupId` TEXT NOT NULL,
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
                ON UPDATE NO ACTION ON DELETE SET NULL,
            FOREIGN KEY(`groupId`) REFERENCES `profile_groups`(`id`)
                ON UPDATE NO ACTION ON DELETE RESTRICT
        )
        """.trimIndent(),
    )
    db.execSQL(
        """
        INSERT INTO `profiles_new` (
            `id`, `groupId`, `type`, `name`, `bankId`, `last4`, `closingDay`,
            `dueDay`, `autoCreated`, `needsSetup`, `createdAt`, `updatedAt`, `deletedAt`
        )
        SELECT
            p.`id`, a.`groupId`, p.`type`, p.`name`, p.`bankId`, p.`last4`,
            p.`closingDay`, p.`dueDay`, p.`autoCreated`, p.`needsSetup`,
            p.`createdAt`, p.`updatedAt`, p.`deletedAt`
        FROM `profiles` p
        INNER JOIN `profile_group_assignment` a ON a.`profileId` = p.`id`
        """.trimIndent(),
    )

    db.execSQL("DROP TABLE `profiles`")
    db.execSQL("ALTER TABLE `profiles_new` RENAME TO `profiles`")
    db.execSQL("DROP TABLE `profile_group_assignment`")
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_profiles_bankId_last4` " +
            "ON `profiles` (`bankId`, `last4`)",
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_profiles_groupId_last4` " +
            "ON `profiles` (`groupId`, `last4`)",
    )
}

private data class MerchantBackfill(
    val normalizedName: String,
    val categoryId: String?,
)

private fun backfillMerchants(db: SupportSQLiteDatabase, now: Long) {
    val rows = ArrayList<MerchantBackfill>()
    db.query(
        """
        SELECT `merchantNormalized` FROM `transactions`
        WHERE `merchantNormalized` IS NOT NULL
          AND TRIM(`merchantNormalized`) != ''
        GROUP BY `merchantNormalized`
        ORDER BY `merchantNormalized` ASC
        """.trimIndent(),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            val normalized = cursor.getString(0)
            rows += MerchantBackfill(
                normalizedName = normalized,
                categoryId = latestCategoryId(db, normalized),
            )
        }
    }
    rows.forEach { row ->
        val name = latestMerchantSpelling(db, row.normalizedName) ?: row.normalizedName
        val merchantId = SeedData.merchantId(row.normalizedName)
        val categoryId = row.categoryId ?: SeedData.categoryId(com.expensetracker.domain.model.Category.OTHER)
        db.execSQL(
            """
            INSERT OR IGNORE INTO `merchants`
                (`id`, `name`, `normalizedName`, `alias`, `categoryId`,
                 `createdAt`, `updatedAt`, `deletedAt`)
            VALUES (?, ?, ?, NULL, ?, ?, ?, NULL)
            """.trimIndent(),
            arrayOf<Any?>(merchantId, name, row.normalizedName, categoryId, now, now),
        )
        db.execSQL(
            "UPDATE `transactions` SET `merchantId` = ? WHERE `merchantNormalized` = ?",
            arrayOf<Any?>(merchantId, row.normalizedName),
        )
    }
}

private fun latestMerchantSpelling(db: SupportSQLiteDatabase, normalizedName: String): String? =
    db.query(
        """
        SELECT `merchant` FROM `transactions`
        WHERE `merchantNormalized` = ?
          AND `merchant` IS NOT NULL
          AND TRIM(`merchant`) != ''
        ORDER BY `occurredAt` DESC, `createdAt` DESC, `id` DESC
        LIMIT 1
        """.trimIndent(),
        arrayOf<Any?>(normalizedName),
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

private fun latestCategoryId(db: SupportSQLiteDatabase, normalizedName: String): String? =
    db.query(
        """
        SELECT `categoryId` FROM `transactions`
        WHERE `merchantNormalized` = ?
          AND `categoryId` IS NOT NULL
        ORDER BY `occurredAt` DESC, `createdAt` DESC, `id` DESC
        LIMIT 1
        """.trimIndent(),
        arrayOf<Any?>(normalizedName),
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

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

/**
 * v6 -> v7: add `merchants.merchantKey`, the branch-tolerant identity used for
 * category learning.
 *
 * The column stays nullable and is not backfilled. Rows created before v7 keep
 * resolving by their unique `normalizedName`, so nothing changes for them; rows
 * touched from v7 onward also store a key, and new spellings of the same
 * merchant converge on it. Backfilling with the old `normalizedName` would be
 * wrong because that value carries the branch noise the key exists to remove.
 *
 * There is no destructive fallback.
 */
val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `merchants` ADD COLUMN `merchantKey` TEXT")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_merchants_merchantKey` ON `merchants` (`merchantKey`)",
        )
    }
}
