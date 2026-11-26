package com.expensetracker.ui.budgets

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.RoomBudgetRepository
import com.expensetracker.data.repository.RoomBudgetSpendStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.budget.BudgetCalendar
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.testing.InMemoryPreferencesDataStore
import com.expensetracker.testing.MainDispatcherRule
import com.expensetracker.testing.NoOpSyncOutboxWriter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Form-state tests for the budgets screen. Only synchronous paths are exercised
 * (open, edit defaults, and inline validation) so no Room flow has to be
 * advanced; persistence is covered by BudgetRepositoryTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: ExpensesDatabase

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    private fun viewModel(): BudgetsViewModel {
        database = seededInMemoryDatabase()
        return BudgetsViewModel(
            budgetRepository = RoomBudgetRepository(database, database.budgetDao()),
            categoryRepository = CategoryRepository(database.categoryDao(), NoOpSyncOutboxWriter),
            spendStore = RoomBudgetSpendStore(database.transactionDao()),
            settingsRepository = SettingsRepository(InMemoryPreferencesDataStore()),
            ioDispatcher = mainDispatcherRule.testDispatcher,
        )
    }

    @Test
    fun createFormStartsWithoutACategoryAndUsesTheDefaultThreshold() {
        val viewModel = viewModel()

        viewModel.openCreate()

        val form = requireNotNull(viewModel.uiState.value.form)
        assertNull(form.categoryId)
        assertEquals("80", form.thresholdInput)
        assertEquals(BudgetPeriodType.MONTHLY, form.periodType)
        assertEquals(BudgetCalendar.today(), form.startDate)
        assertFalse(form.isEditing)
        assertEquals("Add budget", form.title)
    }

    @Test
    fun savingAnEmptyFormReportsAmountAndCategoryInline() {
        val viewModel = viewModel()
        viewModel.openCreate()

        viewModel.save()

        val form = requireNotNull(viewModel.uiState.value.form)
        assertFalse(viewModel.uiState.value.saving)
        assertEquals("Enter an amount greater than zero.", form.amountError)
        assertEquals("Choose a category.", form.categoryError)
        assertNull(form.generalError)
    }

    @Test
    fun fixedAndEveryNPeriodsRequireTheirOwnFields() {
        val viewModel = viewModel()
        viewModel.openCreate()
        viewModel.setAmount("1000")
        viewModel.setThreshold("80")

        viewModel.setPeriodType(BudgetPeriodType.FIXED)
        viewModel.save()
        assertEquals(
            "Choose an end date for a fixed budget.",
            requireNotNull(viewModel.uiState.value.form).dateError,
        )

        viewModel.setPeriodType(BudgetPeriodType.EVERY_N_DAYS)
        viewModel.setInterval("")
        viewModel.save()
        assertEquals(
            "Enter between 1 and 3650 days.",
            requireNotNull(viewModel.uiState.value.form).intervalError,
        )
    }

    @Test
    fun invalidThresholdIsReportedInline() {
        val viewModel = viewModel()
        viewModel.openCreate()
        viewModel.setAmount("1000")
        viewModel.setThreshold("0")

        viewModel.save()

        assertEquals(
            "Choose a threshold between 1% and 100%.",
            requireNotNull(viewModel.uiState.value.form).thresholdError,
        )
    }

    @Test
    fun changingAPeriodClearsFieldsThatNoLongerApply() {
        val viewModel = viewModel()
        viewModel.openCreate()
        viewModel.setPeriodType(BudgetPeriodType.FIXED)
        viewModel.setEndDate(BudgetCalendar.today())

        viewModel.setPeriodType(BudgetPeriodType.MONTHLY)

        val form = requireNotNull(viewModel.uiState.value.form)
        assertNull(form.endDate)
    }
}
