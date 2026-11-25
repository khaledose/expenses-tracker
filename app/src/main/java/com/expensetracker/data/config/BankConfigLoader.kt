package com.expensetracker.data.config

import android.content.Context
import com.expensetracker.domain.config.BankDirectory
import com.expensetracker.domain.model.BankConfigDocument
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.DateTimeException
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Reads the raw bank configuration JSON. Injectable so tests can supply a fixture. */
fun interface BankConfigJsonSource {
    suspend fun read(): String
}

class AssetBankConfigJsonSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : BankConfigJsonSource {

    override suspend fun read(): String = withContext(Dispatchers.IO) {
        context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    companion object {
        const val ASSET_NAME: String = "banks.json"
    }
}

object BankConfigParser {

    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun parse(raw: String): BankConfigDocument {
        val document = try {
            json.decodeFromString(BankConfigDocument.serializer(), raw)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Invalid bank configuration JSON", e)
        }
        validate(document)
        return document
    }

    private fun validate(document: BankConfigDocument) {
        require(document.version >= 1) { "Bank configuration version must be >= 1" }
        require(document.banks.isNotEmpty()) { "Bank configuration must contain at least one bank" }

        val ids = mutableSetOf<String>()
        document.banks.forEach { bank ->
            require(bank.id.isNotBlank()) { "Bank id must not be blank" }
            require(ids.add(bank.id)) { "Duplicate bank id ${bank.id}" }
            require(bank.displayName.isNotBlank()) { "Bank ${bank.id} has a blank display name" }
            require(bank.country.isNotBlank()) { "Bank ${bank.id} has a blank country" }
            require(bank.defaultCurrency.matches(CURRENCY_PATTERN)) {
                "Bank ${bank.id} has an invalid ISO 4217 currency"
            }
            try {
                ZoneId.of(bank.timezone)
            } catch (e: DateTimeException) {
                throw IllegalArgumentException("Bank ${bank.id} has an invalid timezone", e)
            }
            require(bank.senders.isNotEmpty()) { "Bank ${bank.id} has no senders" }
            bank.senders.forEach { sender ->
                require(sender.isNotBlank()) { "Bank ${bank.id} has a blank sender" }
            }
            require(bank.templates.isNotEmpty()) { "Bank ${bank.id} has no templates" }
            bank.templates.forEach { template ->
                require(template.isNotBlank()) { "Bank ${bank.id} has a blank template id" }
            }
        }

        // BankDirectory rejects senders shared by different banks; instantiate it
        // here so an invalid asset fails at load time rather than at first SMS.
        BankDirectory(document)
    }

    private val CURRENCY_PATTERN = Regex("[A-Z]{3}")
}

class BankConfigLoader(private val source: BankConfigJsonSource) {

    suspend fun load(): BankConfigDocument = BankConfigParser.parse(source.read())
}

/**
 * Caches the parsed asset for the process lifetime. Bank configuration is
 * static; a single immutable [BankDirectory] is safe to share.
 */
@Singleton
class BankConfigRepository @Inject constructor(
    private val loader: BankConfigLoader,
) {

    @Volatile
    private var cached: BankDirectory? = null

    private val mutex = Mutex()

    suspend fun directory(): BankDirectory {
        cached?.let { return it }
        return mutex.withLock {
            cached ?: BankDirectory(loader.load()).also { cached = it }
        }
    }
}
