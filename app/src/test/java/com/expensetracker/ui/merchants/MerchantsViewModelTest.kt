package com.expensetracker.ui.merchants

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.MerchantEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.MerchantManagementService
import com.expensetracker.data.repository.MerchantRepository
import com.expensetracker.data.repository.RoomMerchantUsageStore
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Merchant
import com.expensetracker.testing.MainDispatcherRule
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T05 Merchants list and edit flows: alias-first display, raw-name fallback,
 * case-insensitive search, live usage counts, and inline validation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MerchantsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: ExpensesDatabase
    private lateinit var viewModel: MerchantsViewModel

    private val now: Instant = Instant.parse("2026-11-26T10:00:00Z")
    private val shoppingId = SeedData.categoryId(Category.SHOPPING)
    private val groceriesId = SeedData.categoryId(Category.GROCERIES)
    private val transportId = SeedData.categoryId(Category.TRANSPORT)
    private val diningId = SeedData.categoryId(Category.DINING)

    private val flashId = "merchant-flash"
    private val metroId = "merchant-metro"
    private val uberId = "merchant-uber"

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    private fun createViewModel(): MerchantsViewModel {
        database = seededInMemoryDatabase()
        runBlocking { seedMerchantsAndTransactions() }
        val writer = DefaultSyncOutboxWriter(
            database = database,
            outboxDao = database.outboxDao(),
            transactionDao = database.transactionDao(),
        )
        return MerchantsViewModel(
            merchantRepository = MerchantRepository(database.merchantDao()),
            managementService = MerchantManagementService(
                merchantDao = database.merchantDao(),
                categoryDao = database.categoryDao(),
            ),
            usageStore = RoomMerchantUsageStore(database.transactionDao()),
            categoryRepository = CategoryRepository(database.categoryDao(), writer),
            ioDispatcher = mainDispatcherRule.testDispatcher,
        )
    }

    private suspend fun seedMerchantsAndTransactions() {
        database.merchantDao().insert(
            merchant(
                id = flashId,
                name = "Flash Technolog",
                alias = "Flash",
                categoryId = shoppingId,
            ),
        )
        database.merchantDao().insert(
            merchant(
                id = metroId,
                name = "Metro Market",
                alias = null,
                categoryId = groceriesId,
            ),
        )
        database.merchantDao().insert(
            merchant(
                id = uberId,
                name = "Uber",
                alias = "Ride",
                categoryId = transportId,
            ),
        )
        database.transactionDao().insert(transaction(flashId))
        database.transactionDao().insert(transaction(flashId))
        database.transactionDao().insert(transaction(metroId))
    }

    private fun merchant(
        id: String,
        name: String,
        alias: String?,
        categoryId: String,
    ) = MerchantEntity(
        id = id,
        name = name,
        normalizedName = name.uppercase(),
        alias = alias,
        categoryId = categoryId,
        createdAt = now,
        updatedAt = now,
    )

    private fun transaction(merchantId: String) = testTransaction().copy(
        id = UUID.randomUUID().toString(),
        merchantId = merchantId,
    )

    /**
     * Room flows resume on their own executor, so the test alternates between
     * running queued Main tasks and letting the database finish.
     */
    private fun TestScope.awaitState(
        description: String,
        predicate: (MerchantsUiState) -> Boolean,
    ): MerchantsUiState {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            runCurrent()
            val state = viewModel.uiState.value
            if (predicate(state)) return state
            Thread.sleep(10)
        }
        runCurrent()
        error("Timed out waiting for $description. Last state: ${viewModel.uiState.value}")
    }

    private fun TestScope.loaded(): MerchantsUiState {
        viewModel = createViewModel()
        return awaitState("merchants to load") { !it.loading && it.rows.size == 3 }
    }

    private fun MerchantsUiState.row(id: String): MerchantRowDisplay =
        rows.first { it.id == id }

    @Test
    fun listUsesAliasFirstWithCategoryAndLiveCounts() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val state = loaded()

            assertEquals(3, state.merchants.size)
            val flash = state.row(flashId)
            assertEquals("Flash", flash.displayName)
            assertEquals("Flash Technolog", flash.name)
            assertTrue(flash.showsRawName)
            assertEquals(MerchantsText.supporting("Shopping", 2), flash.supporting)
            assertEquals(MerchantsText.rawLabel("Flash Technolog"), flash.rawLabel)

            val metro = state.row(metroId)
            assertEquals("Metro Market", metro.displayName)
            assertFalse(metro.showsRawName)
            assertEquals(MerchantsText.supporting("Groceries", 1), metro.supporting)

            val uber = state.row(uberId)
            assertEquals("Ride", uber.displayName)
            assertEquals(MerchantsText.supporting("Transport", 0), uber.supporting)
            assertNull(state.loadError)
        }

    @Test
    fun usageCountsStayLiveWhenATransactionIsAdded() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            database.transactionDao().insert(transaction(flashId))

            val state = awaitState("the flash count to reach 3") {
                it.rows.firstOrNull { row -> row.id == flashId }?.transactionCount == 3
            }
            assertEquals(3, state.row(flashId).transactionCount)
        }

    @Test
    fun searchMatchesAliasRawNameAndIsCaseInsensitive() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.setQuery("flash")
            assertEquals(listOf(flashId), viewModel.uiState.value.rows.map { it.id })

            viewModel.setQuery("TECHNOLOG")
            assertEquals(listOf(flashId), viewModel.uiState.value.rows.map { it.id })

            viewModel.setQuery("metro")
            assertEquals(listOf(metroId), viewModel.uiState.value.rows.map { it.id })

            viewModel.setQuery("ride")
            assertEquals(listOf(uberId), viewModel.uiState.value.rows.map { it.id })

            viewModel.setQuery("zzz")
            val empty = viewModel.uiState.value
            assertTrue(empty.rows.isEmpty())
            assertTrue(empty.hasNoSearchResults)
            assertFalse(empty.isEmpty)

            viewModel.setQuery("")
            assertEquals(3, viewModel.uiState.value.rows.size)
        }

    @Test
    fun editPrefillsAndSaveTrimsAliasAndChangesCategory() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.openEdit(flashId)
            val edit = requireNotNull(viewModel.uiState.value.edit)
            assertEquals("Flash Technolog", edit.name)
            assertEquals("Flash", edit.alias)
            assertEquals(shoppingId, edit.categoryId)

            viewModel.setAlias("  Flash Pay  ")
            viewModel.setCategory(diningId)
            viewModel.save()

            val state = awaitState("the edited merchant to reload") {
                it.edit == null && it.rows.firstOrNull { row -> row.id == flashId }
                    ?.displayName == "Flash Pay"
            }
            val flash = state.row(flashId)
            assertEquals("Flash Pay", flash.alias)
            assertEquals("Dining", flash.categoryName)
            assertEquals(MerchantsText.SAVED_MESSAGE, state.message)

            val stored = requireNotNull(database.merchantDao().findById(flashId))
            assertEquals("Flash Pay", stored.alias)
            assertEquals(diningId, stored.categoryId)
            assertEquals("Flash Technolog", stored.name)
            assertEquals("FLASH TECHNOLOG", stored.normalizedName)
            assertEquals(3, database.merchantDao().count())
        }

    @Test
    fun blankAliasClearsTheAliasAndFallsBackToTheRawName() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.openEdit(flashId)
            viewModel.setAlias("   ")
            viewModel.save()

            val state = awaitState("the alias to clear") {
                it.edit == null && it.rows.firstOrNull { row -> row.id == flashId }
                    ?.displayName == "Flash Technolog"
            }
            assertNull(state.row(flashId).alias)
            assertFalse(state.row(flashId).showsRawName)
            assertNull(requireNotNull(database.merchantDao().findById(flashId)).alias)
        }

    @Test
    fun overlongAliasShowsAnInlineErrorAndStaysOpen() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.openEdit(flashId)
            viewModel.setAlias("x".repeat(MerchantManagementService.ALIAS_MAX_LENGTH + 1))
            viewModel.save()

            val state = viewModel.uiState.value
            assertNotNull(state.edit)
            assertEquals(
                "Use 120 characters or fewer.",
                state.edit?.aliasError,
            )
            assertEquals("Flash", requireNotNull(database.merchantDao().findById(flashId)).alias)
        }

    @Test
    fun inactiveCategoryShowsAnInlineErrorAndStaysOpen() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.openEdit(metroId)
            viewModel.setCategory("category-missing")
            viewModel.save()

            val state = awaitState("the category error") {
                it.edit?.categoryError != null
            }
            assertEquals("That category no longer exists.", state.edit?.categoryError)
            assertNotNull(state.edit)
            assertEquals(
                metroId,
                requireNotNull(database.merchantDao().findById(metroId)).id,
            )
            assertEquals(groceriesId, requireNotNull(database.merchantDao().findById(metroId)).categoryId)
        }

    @Test
    fun cancelClosesTheEditWithoutWriting() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.openEdit(flashId)
            viewModel.setAlias("Changed")
            viewModel.closeEdit()

            assertNull(viewModel.uiState.value.edit)
            assertEquals("Flash", requireNotNull(database.merchantDao().findById(flashId)).alias)
        }

    @Test
    fun loadErrorTakesPrecedenceOverEmptyAndNoResults() {
        val error = MerchantsUiState(loading = false, loadError = MerchantsText.LOAD_ERROR)
        assertFalse(error.isEmpty)
        assertFalse(error.hasNoSearchResults)

        val empty = MerchantsUiState(loading = false)
        assertTrue(empty.isEmpty)
        assertFalse(empty.hasNoSearchResults)
    }

    @Test
    fun rowsFallBackToUncategorizedWhenTheCategoryNameIsMissing() {
        val rows = buildMerchantRows(
            merchants = listOf(
                Merchant(
                    id = "merchant-orphan",
                    name = "Orphan",
                    normalizedName = "ORPHAN",
                    alias = null,
                    categoryId = "category-missing",
                    createdAt = now,
                    updatedAt = now,
                ),
            ),
            categories = emptyList(),
            usageCounts = emptyMap(),
            query = "",
        )

        assertEquals(MerchantsText.UNCATEGORIZED, rows.single().categoryName)
        assertEquals(0, rows.single().transactionCount)
    }
}
