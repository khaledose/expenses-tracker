package com.expensetracker.ui.categories

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.repository.CategoryManagementService
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.RoomBudgetRepository
import com.expensetracker.data.repository.RoomCategoryUsageStore
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.Category
import com.expensetracker.testing.MainDispatcherRule
import com.expensetracker.ui.components.CategoryVisuals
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CategoriesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: ExpensesDatabase
    private lateinit var viewModel: CategoriesViewModel

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    private fun createViewModel(): CategoriesViewModel {
        database = seededInMemoryDatabase()
        val writer = DefaultSyncOutboxWriter(
            database = database,
            outboxDao = database.outboxDao(),
            transactionDao = database.transactionDao(),
        )
        return CategoriesViewModel(
            categoryRepository = CategoryRepository(database.categoryDao(), writer),
            managementService = CategoryManagementService(
                database = database,
                categoryDao = database.categoryDao(),
                transactionDao = database.transactionDao(),
                merchantDao = database.merchantDao(),
                budgetDao = database.budgetDao(),
                syncOutboxWriter = writer,
            ),
            usageStore = RoomCategoryUsageStore(database.transactionDao()),
            budgetRepository = RoomBudgetRepository(database, database.budgetDao()),
            ioDispatcher = mainDispatcherRule.testDispatcher,
        )
    }

    /**
     * Room flows resume on their own executor, so the test alternates between
     * running queued Main tasks and letting the database finish.
     */
    private fun TestScope.awaitState(
        description: String,
        predicate: (CategoriesUiState) -> Boolean,
    ): CategoriesUiState {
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

    private fun TestScope.loaded(): CategoriesUiState {
        viewModel = createViewModel()
        return awaitState("categories to load") { !it.loading }
    }

    @Test
    fun listShowsSeededCategoriesWithUsageAndSupportingCopy() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val state = loaded()

            assertEquals(Category.entries.size, state.rows.size)
            val groceries = state.rows.first { it.systemKey == Category.GROCERIES.name }
            assertTrue(groceries.isSeeded)
            assertFalse(groceries.isOtherFallback)
            assertEquals(
                CategoriesText.rowSupport(isSeeded = true, transactionCount = 0),
                groceries.supporting,
            )
            assertNull(state.loadError)
        }

    @Test
    fun createAndEditGoThroughTheRepositoryAndCloseTheForm() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.openCreate()
            val form = requireNotNull(viewModel.uiState.value.form)
            assertEquals(CategoryVisuals.DEFAULT_ICON_KEY, form.iconKey)
            assertEquals(CategoryVisuals.DEFAULT_COLOR_HEX, form.colorHex)

            viewModel.setName("Pets")
            viewModel.setIcon("other")
            viewModel.setColor("#7A5900")
            viewModel.save()

            val afterCreate = awaitState("category to be created") {
                it.form == null && it.message == "Category added."
            }
            val created = afterCreate.rows.first { it.name == "Pets" }
            assertEquals("other", created.iconKey)
            assertEquals("#7A5900", created.colorHex)
            assertNull(created.systemKey)

            viewModel.openEdit(created.id)
            val editForm = requireNotNull(viewModel.uiState.value.form)
            assertEquals("Pets", editForm.name)
            assertEquals("other", editForm.iconKey)
            assertTrue(editForm.isEditing)

            viewModel.setName("Pets & vet")
            viewModel.setColor("#B3261E")
            viewModel.save()

            awaitState("category edit to be saved") {
                it.form == null && it.message == "Changes saved."
            }
            runBlocking {
                val stored = requireNotNull(database.categoryDao().findById(created.id))
                assertEquals("Pets & vet", stored.name)
                assertEquals("other", stored.icon)
                assertEquals("#B3261E", stored.color)
                assertNull(stored.systemKey)
            }
        }

    @Test
    fun duplicateNameComesBackAsAnInlineError() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.openCreate()
            viewModel.setName("groceries")
            viewModel.save()

            val state = awaitState("duplicate error") {
                it.form?.nameError != null
            }
            assertEquals(
                "That name is already used.",
                state.form?.nameError,
            )
            assertFalse(state.saving)
        }

    @Test
    fun emptyNameAndNonPaletteChoicesAreRejectedBeforeSaving() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            viewModel.openCreate()
            viewModel.save()
            var form = requireNotNull(viewModel.uiState.value.form)
            assertEquals("Enter a category name.", form.nameError)

            viewModel.setName("Purple")
            viewModel.setIcon("bogus")
            viewModel.setColor("#6750A4")
            viewModel.save()
            form = requireNotNull(viewModel.uiState.value.form)
            assertEquals("Choose an icon from the palette.", form.iconError)
            assertEquals("Choose a color from the palette.", form.colorError)
            // The old Material purple is never offered or accepted by the editor.
            assertFalse(CategoryVisuals.isKnownColor("#6750A4"))
            assertFalse(CategoryVisuals.colors.any { it.hex == "#6750A4" })
        }

    @Test
    fun deleteRequiresADestination() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()
            val groceries = viewModel.uiState.value.rows
                .first { it.systemKey == Category.GROCERIES.name }

            viewModel.requestDelete(groceries.id)
            assertNull(viewModel.uiState.value.form)
            assertNotNull(viewModel.uiState.value.delete)

            viewModel.confirmDelete()

            val state = viewModel.uiState.value
            assertEquals(
                "Choose where the transactions go.",
                state.delete?.destinationError,
            )
            assertNotNull(state.delete)
            runBlocking {
                assertNull(database.categoryDao().findById(groceries.id)?.deletedAt)
            }
        }

    @Test
    fun confirmDeleteMovesTransactionsAndReportsTheDestination() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()

            val transaction = testTransaction(
                categoryId = "category-groceries",
            )
            runBlocking { database.transactionDao().insert(transaction) }
            awaitState("usage count") { state ->
                state.rows.firstOrNull { it.systemKey == Category.GROCERIES.name }
                    ?.transactionCount == 1
            }

            val groceries = viewModel.uiState.value.rows
                .first { it.systemKey == Category.GROCERIES.name }
            val dining = viewModel.uiState.value.rows
                .first { it.systemKey == Category.DINING.name }
            assertEquals(1, groceries.transactionCount)

            viewModel.requestDelete(groceries.id)
            viewModel.setDeleteDestination(dining.id)
            viewModel.confirmDelete()

            val state = awaitState("delete to finish") { it.delete == null && it.message != null }
            assertEquals("Moved 1 transaction to Dining.", state.message)
            val refreshed = awaitState("removed row to disappear") { current ->
                current.rows.none { it.id == groceries.id }
            }
            assertEquals(Category.entries.size - 1, refreshed.rows.size)

            runBlocking {
                assertEquals(
                    dining.id,
                    database.transactionDao().findById(transaction.id)?.categoryId,
                )
                assertNotNull(database.categoryDao().findById(groceries.id)?.deletedAt)
                assertEquals(0, database.transactionDao().countOrphanCategoryReferences())
                assertEquals(
                    dining.id,
                    database.categoryDao().findActiveBySystemKey(Category.DINING.name)?.id,
                )
            }
        }

    @Test
    fun editingKeepsALegacyColorAndIconThatIsOutsideThePalette() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()
            val dao = database.categoryDao()
            val health = runBlocking {
                val seeded = requireNotNull(dao.findActiveBySystemKey(Category.HEALTH.name))
                // A pre-v5/synced value: unknown icon key and the old purple.
                seeded.copy(
                    icon = "card",
                    color = "#6750A4",
                    updatedAt = seeded.createdAt.plusSeconds(5),
                )
            }
            runBlocking { dao.update(health) }
            awaitState("legacy appearance") { state ->
                state.rows.firstOrNull { it.id == health.id }?.colorHex == "#6750A4"
            }

            viewModel.openEdit(health.id)
            viewModel.setName("Medical")
            viewModel.save()

            awaitState("rename to save") {
                it.form == null && it.message == "Changes saved."
            }
            runBlocking {
                val stored = requireNotNull(dao.findById(health.id))
                assertEquals("Medical", stored.name)
                assertEquals("card", stored.icon)
                assertEquals("#6750A4", stored.color)
                assertEquals(Category.HEALTH.name, stored.systemKey)
            }
        }

    @Test
    fun otherFallbackCannotBeRemoved() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()
            val other = viewModel.uiState.value.rows
                .first { it.systemKey == Category.OTHER.name }

            viewModel.requestDelete(other.id)

            val state = viewModel.uiState.value
            assertNull(state.delete)
            assertEquals(CategoriesText.OTHER_PROTECTION, state.message)

            viewModel.onMessageShown()
            assertNull(viewModel.uiState.value.message)
        }

    @Test
    fun namesAreCappedAtFortyCharacters() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            loaded()
            viewModel.openCreate()

            viewModel.setName("x".repeat(60))

            assertEquals(
                CategoryRepository.NAME_MAX_LENGTH + 1,
                viewModel.uiState.value.form?.name?.length,
            )
        }
}
