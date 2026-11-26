package com.expensetracker.domain.model

/** Direction of money movement as seen by the account holder. */
enum class Direction {
    DEBIT,
    CREDIT,
    UNKNOWN,
}

/** Fixed category set; the LLM may only choose from these values. */
enum class Category {
    GROCERIES,
    DINING,
    TRANSPORT,
    FUEL,
    UTILITIES,
    TELECOM,
    RENT,
    HEALTH,
    EDUCATION,
    SHOPPING,
    ENTERTAINMENT,
    TRAVEL,
    SUBSCRIPTIONS,
    CASH_WITHDRAWAL,
    TRANSFER,
    FEES,
    INCOME,
    OTHER,
}

/** Payment channel. InstaPay is a channel, never a bank. */
enum class Channel {
    CARD,
    INSTAPAY,
}

enum class InstrumentType {
    CREDIT_CARD,
    DEBIT_CARD,
    ACCOUNT,
}

/** How [com.expensetracker.domain.model.Transaction.occurredAt] was derived. */
enum class TimePrecision {
    EXACT,
    RECEIVED_TIME,
    RECEIVED_TIMESTAMP,
}

enum class ParseStatus {
    PARSED,
    PARTIAL,
    FAILED,
}

enum class ParserMode {
    RULES,
    LOCAL_LLM,
    REMOTE_LLM,
    RULES_FALLBACK,
}

enum class OutboxState {
    PENDING,
    SYNCED,
    BLOCKED,
}

/** Provider selected by the user in settings. */
enum class ParserType {
    LOCAL,
    REMOTE,
}

/**
 * Kind of top-level account a [ProfileGroup] represents. Cash is the single
 * seeded group; a bank group owns its internal parser bank; mobile-wallet and
 * other groups get an internal bank when their first sender is added.
 */
enum class ProfileGroupType {
    CASH,
    BANK,
    MOBILE_WALLET,
    OTHER,
}

/**
 * Kind of account or instrument a [Profile] represents. `CASH` is the seeded
 * built-in profile; `UNSPECIFIED` is the D7 fallback for bank accounts whose
 * real type is not known yet.
 */
enum class ProfileType {
    CASH,
    DEBIT,
    CREDIT,
    PREPAID,
    WALLET,
    UNSPECIFIED,
}

/** Where a transaction came from. SMS ingestion and manual entry only for v5. */
enum class TransactionOrigin {
    SMS,
    MANUAL,
}

/** Budget recurrence; period math is owned by the budgets feature (T13). */
enum class BudgetPeriodType {
    WEEKLY,
    MONTHLY,
    EVERY_N_DAYS,
    FIXED,
}

/**
 * Why a raw SMS was routed to the review queue. Kept coarse on purpose; the
 * free-form explanation belongs in [ReviewItem.parsedJson] or the UI copy.
 */
enum class ReviewReason {
    LOW_CONFIDENCE,
    PARSE_FAILURE,
}

/** How the remote OpenAI-compatible endpoint is asked to emit JSON. */
enum class StructuredOutputMode {
    AUTO,
    JSON_SCHEMA,
    JSON_OBJECT,
    NONE,
}
