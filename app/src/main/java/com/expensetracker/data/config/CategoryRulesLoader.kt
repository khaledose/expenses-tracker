package com.expensetracker.data.config

import android.content.Context
import com.expensetracker.domain.model.CategoryRulesDocument
import com.expensetracker.domain.parse.CategoryRules
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Reads the raw category rules JSON. Injectable so tests can supply a fixture. */
fun interface CategoryRulesJsonSource {
    suspend fun read(): String
}

class AssetCategoryRulesJsonSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : CategoryRulesJsonSource {

    override suspend fun read(): String = withContext(Dispatchers.IO) {
        context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    companion object {
        const val ASSET_NAME: String = "category_rules.json"
    }
}

object CategoryRulesParser {

    private val json = Json {
        ignoreUnknownKeys = true
    }

    /** Parses and validates the asset. A malformed document throws. */
    fun parse(raw: String): CategoryRules {
        val document = try {
            json.decodeFromString(CategoryRulesDocument.serializer(), raw)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Invalid category rules JSON", e)
        }
        return CategoryRules.compile(document)
    }
}

class CategoryRulesLoader(private val source: CategoryRulesJsonSource) {

    suspend fun load(): CategoryRules = CategoryRulesParser.parse(source.read())
}

/**
 * Loads the rules once per process and caches the compiled engine.
 *
 * Ingestion must never be blocked by a bad asset: if the document cannot be read
 * or validated, [rules] falls back to [CategoryRules.DEFAULT] so SMS still
 * parses. Tests assert the asset itself with [CategoryRulesParser], which is
 * strict.
 */
@Singleton
class CategoryRulesProvider @Inject constructor(
    private val loader: CategoryRulesLoader,
) {

    @Volatile
    private var cached: CategoryRules? = null

    private val mutex = Mutex()

    suspend fun rules(): CategoryRules {
        cached?.let { return it }
        val loaded = mutex.withLock {
            cached ?: loadOrFallback().also { cached = it }
        }
        return loaded
    }

    private suspend fun loadOrFallback(): CategoryRules = try {
        loader.load()
    } catch (_: IllegalArgumentException) {
        CategoryRules.DEFAULT
    } catch (_: java.io.IOException) {
        CategoryRules.DEFAULT
    }
}
