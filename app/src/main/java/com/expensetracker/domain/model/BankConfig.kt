package com.expensetracker.domain.model

import java.time.ZoneId
import kotlinx.serialization.Serializable

/** Root of `assets/banks.json`. */
@Serializable
data class BankConfigDocument(
    val version: Int,
    val banks: List<BankProfile>,
)

/** One allowlisted bank and the template ids it is allowed to produce. */
@Serializable
data class BankProfile(
    val id: String,
    val displayName: String,
    val country: String,
    val timezone: String,
    val defaultCurrency: String,
    val senders: List<String>,
    val templates: List<String>,
) {
    fun zoneId(): ZoneId = ZoneId.of(timezone)
}
