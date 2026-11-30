package com.expensetracker.ingest

import com.expensetracker.data.config.BankConfigJsonSource
import com.expensetracker.data.config.BankConfigLoader
import com.expensetracker.data.config.BankConfigParser
import com.expensetracker.data.config.BankConfigRepository
import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.config.CategoryRulesJsonSource
import com.expensetracker.data.config.CategoryRulesLoader
import com.expensetracker.data.config.CategoryRulesProvider
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.ProfileSenderOverrideRepository
import com.expensetracker.data.repository.SenderRouteResolver
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.config.BankDirectory
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.SmsFingerprint
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** Shared fakes/helpers for the Phase 4 ingest tests. No real bank or SMS data. */
internal object SmsTestSupport {

    const val BANKS_ASSET: String = "src/main/assets/banks.json"

    fun document() = BankConfigParser.parse(File(BANKS_ASSET).readText())

    fun directory(): BankDirectory = BankDirectory(document())

    fun bankConfigRepository(): BankConfigRepository = BankConfigRepository(
        BankConfigLoader(BankConfigJsonSource { File(BANKS_ASSET).readText() }),
    )

    fun bankRepository(database: ExpensesDatabase): BankRepository =
        BankRepository(database, database.bankDao(), database.profileGroupDao())

    fun settingsRepository(): SettingsRepository =
        SettingsRepository(InMemoryPreferencesDataStore())

    fun bankResolver(database: ExpensesDatabase): BankResolver =
        BankResolver(bankRepository(database), bankConfigRepository())

    fun senderRouteResolver(database: ExpensesDatabase): SenderRouteResolver =
        SenderRouteResolver(
            bankDao = database.bankDao(),
            profileDao = database.profileDao(),
            profileGroupDao = database.profileGroupDao(),
            overrideDao = database.profileSenderOverrideDao(),
        )

    fun overrideRepository(database: ExpensesDatabase): ProfileSenderOverrideRepository =
        ProfileSenderOverrideRepository(database.profileSenderOverrideDao())

    fun rawDraft(
        body: String,
        sender: String = "CIB",
        bankId: String? = "CIB",
        receivedAt: Instant = Instant.parse("2026-11-25T09:05:00Z"),
        fingerprint: String = SmsFingerprint.compute(sender, receivedAt, body),
        subscriptionId: Long? = null,
    ): RawSmsDraft = RawSmsDraft(
        fingerprint = fingerprint,
        sender = sender,
        body = body,
        receivedAt = receivedAt,
        subscriptionId = subscriptionId,
        bankId = bankId,
    )

    fun transactionDraft(
        id: UUID = UUID.randomUUID(),
        receivedAt: Instant = Instant.parse("2026-11-25T09:05:00Z"),
    ): TransactionDraft = TransactionDraft(
        id = id,
        bankId = "CIB",
        occurredAt = Instant.parse("2026-11-25T09:02:00Z"),
        occurredOn = LocalDate.of(2026, 11, 25),
        occurredTime = LocalTime.of(11, 2),
        timePrecision = TimePrecision.EXACT,
        receivedAt = receivedAt,
        amountMinor = 8721,
        currency = "EGP",
        direction = Direction.DEBIT,
        merchant = "Flash Technolog",
        merchantNormalized = "FLASH TECHNOLOG",
        category = Category.SHOPPING,
        channel = Channel.CARD,
        instrumentType = InstrumentType.CREDIT_CARD,
        instrumentLast4 = "4017",
        reference = null,
        parseStatus = ParseStatus.PARSED,
        confidence = 0.75,
        parserMode = ParserMode.RULES,
        parserVersion = "rules-1.0",
        createdAt = receivedAt,
        updatedAt = receivedAt,
    )
}

/**
 * Deterministic category rules for ingestion tests.
 *
 * Goes through the real JSON parser, so a malformed rule table still fails here,
 * but uses a small table so assertions do not depend on the shipped asset.
 */
internal fun testCategoryRulesProvider(): CategoryRulesProvider {
    val json = """
        {"version":1,"rules":[
          {"id":"test-groceries","category":"GROCERIES","keywords":["carrefour"]},
          {"id":"test-dining","category":"DINING","keywords":["cafe"]}
        ]}
    """.trimIndent()
    return CategoryRulesProvider(CategoryRulesLoader(CategoryRulesJsonSource { json }))
}
