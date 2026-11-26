package com.expensetracker.domain.config

import com.expensetracker.domain.model.BankConfigDocument
import com.expensetracker.domain.model.BankProfile
import java.util.Locale

/**
 * Resolves an SMS sender to a bank using only trimmed, case-insensitive exact
 * matching. Partial, contains, or prefix matching is intentionally unsupported.
 */
class BankDirectory(document: BankConfigDocument) {

    /** Raw configured senders, used to narrow an inbox query before reading bodies. */
    val senders: List<String> = document.banks
        .flatMap { bank -> bank.senders }
        .distinct()

    private val banksById: Map<String, BankProfile> = document.banks.associateBy { it.id }
    private val banksBySender: Map<String, BankProfile>

    init {
        val bySender = mutableMapOf<String, BankProfile>()
        document.banks.forEach { bank ->
            bank.senders.forEach { sender ->
                val key = normalizeSender(sender)
                require(key.isNotEmpty()) { "Bank ${bank.id} has a blank sender" }
                val existing = bySender[key]
                require(existing == null || existing.id == bank.id) {
                    "Sender '$sender' is claimed by both ${existing?.id} and ${bank.id}"
                }
                bySender[key] = bank
            }
        }
        banksBySender = bySender.toMap()
    }

    fun bankForSender(sender: String): BankProfile? {
        val key = normalizeSender(sender)
        if (key.isEmpty()) return null
        return banksBySender[key]
    }

    fun bankById(id: String): BankProfile? = banksById[id]

    companion object {
        fun normalizeSender(sender: String): String = sender.trim().lowercase(Locale.ROOT)
    }
}
