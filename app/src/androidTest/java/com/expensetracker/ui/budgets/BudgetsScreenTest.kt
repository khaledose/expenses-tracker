package com.expensetracker.ui.budgets

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose-level tests for the Budgets surface, driven by a state holder so the
 * list, empty state, form, confirmation, and over/near copy are covered without
 * Hilt or a database.
 */
@RunWith(AndroidJUnit4::class)
class BudgetsScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-11-01T00:00:00Z")

    private val groceries = CategoryRecord(
        id = "groceries",
        systemKey = "GROCERIES",
        name = "Groceries",
        icon = "",
        color = "",
        createdAt = now,
        updatedAt = now,
    )

    private val dining = CategoryRecord(
        id = "dining",
        systemKey = "DINING",
        name = "Dining",
        icon = "",
        color = "",
        createdAt = now,
        updatedAt = now,
    )

    private fun nearRow() = BudgetRowDisplay(
        budgetId = "budget-groceries",
        categoryId = "groceries",
        categoryName = "Groceries",
        periodLabel = "Monthly · November 2026",
        spentLabel = "EGP 850.00",
        limitLabel = "EGP 1,000.00",
        statusLabel = "Near limit · EGP 150.00 left",
        thresholdLabel = "Alert at 80%",
        thresholdPercent = 80,
        progressFraction = 0.85f,
        standing = BudgetStanding.NEAR_LIMIT,
        tone = BudgetTone.NEAR,
        creditsLabel = null,
        testTag = "budget_row_budget-groceries",
    )

    private fun overRow() = nearRow().copy(
        budgetId = "budget-dining",
        categoryId = "dining",
        categoryName = "Dining",
        periodLabel = "Weekly · 23-29 Nov 2026",
        spentLabel = "EGP 1,250.00",
        statusLabel = "Over by EGP 250.00",
        progressFraction = 1f,
        standing = BudgetStanding.EXCEEDED,
        tone = BudgetTone.OVER,
        testTag = "budget_row_budget-dining",
    )

    private fun baseState(groups: List<BudgetGroupDisplay>): BudgetsUiState = BudgetsUiState(
        loading = false,
        groups = groups,
        categories = listOf(groceries, dining),
        budgetedCategoryIds = setOf("groceries"),
        defaultThresholdPercent = 80,
    )

    private fun form(budgetId: String? = null): BudgetFormState = BudgetFormState(
        budgetId = budgetId,
        amountInput = if (budgetId == null) "" else "850.00",
        categoryId = "groceries",
        periodType = BudgetPeriodType.MONTHLY,
        startDate = LocalDate.of(2026, 11, 1),
        thresholdInput = "80",
    )

    /**
     * Sets the content with a mutable state holder. Add/edit mutate the holder
     * like the ViewModel would, so the screen's own navigation is exercised.
     */
    private fun setContent(
        initial: BudgetsUiState,
        onDelete: () -> Unit = {},
        onSave: () -> Unit = {},
    ): MutableState<BudgetsUiState> {
        val holder = mutableStateOf(initial)
        fun editField(transform: (BudgetFormState) -> BudgetFormState) {
            val current = holder.value.form ?: return
            holder.value = holder.value.copy(form = transform(current))
        }
        composeRule.setContent {
            ExpensesTrackerTheme {
                BudgetsContent(
                    state = holder.value,
                    actions = BudgetActions(
                        onAdd = {
                            holder.value = holder.value.copy(form = form())
                        },
                        onEdit = { id ->
                            holder.value = holder.value.copy(
                                form = form(budgetId = id),
                            )
                        },
                        onDismissForm = {
                            holder.value = holder.value.copy(form = null)
                        },
                        onAmount = { value -> editField { it.copy(amountInput = value) } },
                        onCurrency = { value -> editField { it.copy(currency = value) } },
                        onCategory = { value -> editField { it.copy(categoryId = value) } },
                        onPeriodType = { value -> editField { it.copy(periodType = value) } },
                        onInterval = { value -> editField { it.copy(intervalInput = value) } },
                        onStartDate = { value -> editField { it.copy(startDate = value) } },
                        onEndDate = { value -> editField { it.copy(endDate = value) } },
                        onThreshold = { value -> editField { it.copy(thresholdInput = value) } },
                        onSave = {
                            onSave()
                            holder.value = holder.value.copy(form = null)
                        },
                        onDelete = {
                            onDelete()
                            holder.value = holder.value.copy(form = null)
                        },
                    ),
                )
            }
        }
        return holder
    }

    @Test
    fun emptyStateShowsOneSentenceAndOpensTheForm() {
        setContent(baseState(groups = emptyList()))

        composeRule.onNodeWithTag("screen_budgets").assertIsDisplayed()
        composeRule.onNodeWithTag("budgets_empty").assertIsDisplayed()
        composeRule.onNodeWithText("No budgets yet").assertIsDisplayed()
        composeRule
            .onNodeWithText("Set a category limit to see spending progress here.")
            .assertIsDisplayed()

        composeRule.onNodeWithText("Add budget").performClick()
        composeRule.onNodeWithTag("budget_form").assertIsDisplayed()
        composeRule.onNodeWithTag("budget_form_amount").assertIsDisplayed()
    }

    @Test
    fun appBarAddOpensTheFormAndCancelClosesIt() {
        setContent(baseState(groups = emptyList()))

        composeRule.onNodeWithTag("budgets_add").performClick()
        composeRule.onNodeWithTag("budget_form").assertIsDisplayed()

        composeRule.onNodeWithTag("budget_form_close").performClick()
        composeRule.onNodeWithTag("screen_budgets").assertIsDisplayed()
    }

    @Test
    fun flatListShowsPeriodsProgressAndOverNearText() {
        setContent(
            baseState(
                groups = listOf(
                    BudgetGroupDisplay("Active", listOf(nearRow(), overRow())),
                ),
            ),
        )

        composeRule.onNodeWithTag("budgets_list").assertIsDisplayed()
        composeRule.onNodeWithTag("budget_row_budget-groceries").assertIsDisplayed()
        composeRule.onNodeWithTag("budget_row_budget-dining").assertIsDisplayed()
        composeRule.onNodeWithText("Monthly · November 2026").assertIsDisplayed()
        composeRule.onNodeWithText("Weekly · 23-29 Nov 2026").assertIsDisplayed()
        composeRule.onNodeWithText("Near limit · EGP 150.00 left").assertIsDisplayed()
        composeRule.onNodeWithText("Over by EGP 250.00").assertIsDisplayed()
        composeRule.onNodeWithTag("budget_progress_budget-groceries", useUnmergedTree = true)
            .assertContentDescriptionEquals("Alert at 80%")
        composeRule.onNodeWithTag("budget_progress_budget-dining", useUnmergedTree = true)
            .assertContentDescriptionEquals("Alert at 80%")
    }

    @Test
    fun tappingARowOpensTheEditFormPrefilled() {
        setContent(baseState(groups = listOf(BudgetGroupDisplay("Active", listOf(nearRow())))))

        composeRule.onNodeWithTag("budget_row_budget-groceries").performClick()

        composeRule.onNodeWithTag("budget_form").assertIsDisplayed()
        composeRule.onNodeWithTag("budget_form_amount").assertTextContains("850.00")
        composeRule.onNodeWithTag("budget_form_delete").assertIsDisplayed()
    }

    @Test
    fun saveClosesTheForm() {
        var saves = 0
        setContent(
            baseState(groups = emptyList()),
            onSave = { saves += 1 },
        )

        composeRule.onNodeWithTag("budgets_add").performClick()
        composeRule.onNodeWithTag("budget_form_save").performClick()

        assertEquals(1, saves)
        composeRule.onNodeWithTag("screen_budgets").assertIsDisplayed()
    }

    @Test
    fun fixedPeriodUsesOneRangeFieldAndOnePicker() {
        setContent(baseState(groups = emptyList()))

        composeRule.onNodeWithTag("budgets_add").performClick()
        composeRule.onNodeWithTag("budget_form_period").performClick()
        composeRule.onNodeWithTag("budget_form_period_option_FIXED").performClick()

        composeRule.onNodeWithTag("budget_form_range").assertIsDisplayed()
        composeRule.onNodeWithText(BudgetsText.RANGE_PLACEHOLDER).assertIsDisplayed()
        composeRule.onNodeWithTag("budget_form_start").assertDoesNotExist()
        composeRule.onNodeWithTag("budget_form_end").assertDoesNotExist()

        composeRule.onNodeWithTag("budget_form_range").performClick()
        composeRule.onNodeWithTag("budget_range_confirm").assertIsDisplayed()
        // Both bounds are required, so confirm starts disabled.
        composeRule.onNodeWithTag("budget_range_confirm").assertIsNotEnabled()
    }

    @Test
    fun deleteRequiresConfirmation() {
        var deletes = 0
        setContent(
            baseState(groups = listOf(BudgetGroupDisplay("Active", listOf(nearRow())))),
            onDelete = { deletes += 1 },
        )

        composeRule.onNodeWithTag("budget_row_budget-groceries").performClick()
        composeRule.onNodeWithTag("budget_form_delete").performClick()

        composeRule.onNodeWithText("Delete this budget?").assertIsDisplayed()
        composeRule
            .onNodeWithText("The limit is removed. Transactions and their categories stay.")
            .assertIsDisplayed()

        composeRule.onNodeWithTag("budget_delete_confirm").performClick()
        assertEquals(1, deletes)
        composeRule.onNodeWithTag("screen_budgets").assertIsDisplayed()
    }
}
