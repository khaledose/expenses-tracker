package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryDefaultsCleanup
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.toEntity
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryValidationError
import com.expensetracker.domain.model.CategoryWriteResult
import com.expensetracker.domain.model.OutboxEntityType
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CategoryRepositoryTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: CategoryRepository

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        repository = CategoryRepository(
            categoryDao = database.categoryDao(),
            syncOutboxWriter = DefaultSyncOutboxWriter(
                database = database,
                outboxDao = database.outboxDao(),
                transactionDao = database.transactionDao(),
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun saved(result: CategoryWriteResult): com.expensetracker.domain.model.CategoryRecord {
        assertTrue("expected Saved, was $result", result is CategoryWriteResult.Saved)
        return (result as CategoryWriteResult.Saved).category
    }

    private fun errors(result: CategoryWriteResult): List<CategoryValidationError> {
        assertTrue("expected Invalid, was $result", result is CategoryWriteResult.Invalid)
        return (result as CategoryWriteResult.Invalid).errors
    }

    @Test
    fun createPersistsAnUnseededCategoryAndQueuesIt() = runBlocking {
        val created = saved(repository.create("Pets", "other", "#7A5900", TEST_NOW))

        assertNull(created.systemKey)
        assertEquals("Pets", repository.findByName("pets")?.name)
        assertEquals(created, repository.findById(created.id))
        assertEquals(TEST_NOW, created.createdAt)
        assertEquals(TEST_NOW, created.updatedAt)

        val queued = database.outboxDao()
            .findByEntity(OutboxEntityType.CATEGORY, created.id)
        assertNotNull(queued)
    }

    @Test
    fun editingASeededCategoryKeepsItsIdentityAndParserKey() = runBlocking {
        val seeded = requireNotNull(repository.resolve(Category.GROCERIES))

        val updated = saved(
            repository.updateDetails(
                id = seeded.id,
                name = "Food & drink",
                icon = "basket",
                color = "#B3261E",
                now = TEST_NOW.plusSeconds(30),
            ),
        )

        assertEquals(seeded.id, updated.id)
        assertEquals(Category.GROCERIES.name, updated.systemKey)
        assertEquals(seeded.createdAt, updated.createdAt)
        assertEquals(TEST_NOW.plusSeconds(30), updated.updatedAt)
        assertEquals("Food & drink", updated.name)
        assertEquals("basket", updated.icon)
        assertEquals("#B3261E", updated.color)

        // The LLM/parser keeps emitting GROCERIES and still resolves.
        val resolved = requireNotNull(repository.resolve(Category.GROCERIES))
        assertEquals(seeded.id, resolved.id)
        assertEquals("Food & drink", resolved.name)
        assertEquals(seeded.id, repository.findByName("food & drink")?.id)
        assertEquals(Category.entries.size, repository.count())
    }

    @Test
    fun duplicateNamesAreRejectedCaseInsensitivelyButSelfEditsAreAllowed() = runBlocking {
        val pets = saved(repository.create("Pets", "other", "#7A5900", TEST_NOW))

        assertEquals(
            listOf(CategoryValidationError.NAME_DUPLICATE),
            errors(repository.create("pets", "other", "#7A5900", TEST_NOW)),
        )
        assertEquals(
            listOf(CategoryValidationError.NAME_DUPLICATE),
            errors(repository.create("  PETS  ", "other", "#7A5900", TEST_NOW)),
        )
        assertEquals(
            listOf(CategoryValidationError.NAME_DUPLICATE),
            errors(repository.create("Groceries", "basket", "#006B57", TEST_NOW)),
        )

        val dining = requireNotNull(repository.resolve(Category.DINING))
        assertEquals(
            listOf(CategoryValidationError.NAME_DUPLICATE),
            errors(
                repository.updateDetails(
                    id = dining.id,
                    name = "PETS",
                    icon = "food",
                    color = "#006B57",
                ),
            ),
        )

        // The same row may change only the casing of its own name.
        val renamed = saved(
            repository.updateDetails(
                id = pets.id,
                name = "PETS",
                icon = "other",
                color = "#7A5900",
            ),
        )
        assertEquals("PETS", renamed.name)
    }

    @Test
    fun invalidNameIconAndColorComeBackAsFieldErrors() = runBlocking {
        assertEquals(
            listOf(CategoryValidationError.NAME_REQUIRED),
            errors(repository.create("   ", "other", "#006B57", TEST_NOW)),
        )
        assertEquals(
            listOf(CategoryValidationError.NAME_TOO_LONG),
            errors(repository.create("x".repeat(CategoryRepository.NAME_MAX_LENGTH + 1), "other", "#006B57", TEST_NOW)),
        )
        assertEquals(
            listOf(
                CategoryValidationError.ICON_INVALID,
                CategoryValidationError.COLOR_INVALID,
            ),
            errors(repository.create("Valid", "Not A Key", "purple", TEST_NOW)),
        )
        assertEquals(
            listOf(CategoryValidationError.NOT_FOUND),
            errors(
                repository.updateDetails(
                    id = UUID.randomUUID().toString(),
                    name = "Missing",
                    icon = "other",
                    color = "#006B57",
                ),
            ),
        )
    }

    @Test
    fun editingANameOnlyNeverTouchesTheIconOrColor() = runBlocking {
        val health = requireNotNull(repository.resolve(Category.HEALTH))
        val before = health.copy(icon = "health", color = "#B3261E")
        repository.update(before)

        val updated = saved(
            repository.updateDetails(
                id = health.id,
                name = "Medical",
                icon = before.icon,
                color = before.color,
            ),
        )
        assertEquals("health", updated.icon)
        assertEquals("#B3261E", updated.color)
        assertEquals(Category.HEALTH.name, updated.systemKey)
        assertEquals(updated.id, repository.observeCategories().first().first { it.name == "Medical" }.id)
    }

    @Test
    fun legacyPurpleIsRepairedOnlyForUntouchedSeededRows() = runBlocking {
        val dao = database.categoryDao()
        val groceries = requireNotNull(dao.findActiveBySystemKey(Category.GROCERIES.name))
        // Seeded, still at the old default, never edited.
        dao.update(groceries.copy(color = CategoryDefaultsCleanup.LEGACY_MATERIAL_PURPLE))
        // Seeded, legacy color, but the user touched it.
        val dining = requireNotNull(dao.findActiveBySystemKey(Category.DINING.name))
        dao.update(
            dining.copy(
                color = CategoryDefaultsCleanup.LEGACY_MATERIAL_PURPLE,
                updatedAt = dining.createdAt.plusSeconds(5),
            ),
        )
        // Custom row with the same old hex.
        val custom = CategoryRepositoryTestSupport.customCategory(
            id = "custom-purple",
            color = CategoryDefaultsCleanup.LEGACY_MATERIAL_PURPLE,
        )
        dao.insert(custom.toEntity())

        assertEquals(1, repository.restoreLegacyDefaultColors(TEST_NOW.plusSeconds(60)))

        val repaired = requireNotNull(dao.findById(groceries.id))
        assertEquals(com.expensetracker.data.local.SeedData.DEFAULT_CATEGORY_COLOR, repaired.color)
        assertEquals(TEST_NOW.plusSeconds(60), repaired.updatedAt)

        assertEquals(
            CategoryDefaultsCleanup.LEGACY_MATERIAL_PURPLE,
            dao.findById(dining.id)?.color,
        )
        assertEquals(
            CategoryDefaultsCleanup.LEGACY_MATERIAL_PURPLE,
            dao.findById(custom.id)?.color,
        )
        // Second run is a no-op.
        assertEquals(0, repository.restoreLegacyDefaultColors(TEST_NOW.plusSeconds(120)))
    }

    @Test
    fun databaseOpenRepairUsesTheSamePredicate() = runBlocking {
        val dao = database.categoryDao()
        val utilities = requireNotNull(dao.findActiveBySystemKey(Category.UTILITIES.name))
        dao.update(utilities.copy(color = CategoryDefaultsCleanup.LEGACY_MATERIAL_PURPLE))

        val applied = CategoryDefaultsCleanup.apply(
            db = database.openHelper.writableDatabase,
            nowMillis = TEST_NOW.plusSeconds(90).toEpochMilli(),
        )

        assertEquals(1, applied)
        assertEquals(
            com.expensetracker.data.local.SeedData.DEFAULT_CATEGORY_COLOR,
            dao.findById(utilities.id)?.color,
        )
    }
}

/** Local fixture builder kept out of the shared test support. */
internal object CategoryRepositoryTestSupport {

    fun customCategory(
        id: String,
        color: String,
    ): com.expensetracker.domain.model.CategoryRecord =
        com.expensetracker.domain.model.CategoryRecord(
            id = id,
            systemKey = null,
            name = "Custom",
            icon = "other",
            color = color,
            createdAt = TEST_NOW,
            updatedAt = TEST_NOW,
        )
}
