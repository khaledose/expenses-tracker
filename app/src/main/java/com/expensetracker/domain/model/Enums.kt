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

/** How the remote OpenAI-compatible endpoint is asked to emit JSON. */
enum class StructuredOutputMode {
    AUTO,
    JSON_SCHEMA,
    JSON_OBJECT,
    NONE,
}
