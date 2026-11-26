package com.expensetracker.ui.budgets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.BudgetRepository
import com.expensetracker.data.repository.BudgetSpend
import com.expensetracker.data.repository.BudgetSpendStore
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.budget.BudgetCalendar
import com.expensetracker.domain.budget.BudgetPeriods
import com.expensetracker.domain.budget.BudgetValidationError
import com.expensetracker.domain.budget.BudgetWriteResult
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.parse.CurrencyCodes
import com.expensetracker.domain.parse.MoneyParser
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Budgets list and form.
 *
 * The list observes budgets, categories, the user's default threshold, and a
 * transaction revision. Each emission computes the current cycle for every
 * budget, sums that cycle's D8 spend, and formats flat rows; ended fixed
 * budgets keep their final range and are grouped last.
 */
@HiltViewModel
class BudgetsViewModel @Inject constructor(
    private val budgetRepository: BudgetRepository,
    private val categoryRepository: CategoryRepository,
    private val spendStore: BudgetSpendStore,
    private val settingsRepository: SettingsRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private data class Snapshot(
        val budgets: List<Budget>,
        val categories: List<CategoryRecord>,
        val defaultThresholdPercent: Int,
    )

    private data class EvaluatedSnapshot(
        val snapshot: Snapshot,
        val spends: Map<String, BudgetSpend>,
        val today: LocalDate,
    )

    private val _uiState = MutableStateFlow(BudgetsUiState())
    val uiState: StateFlow<BudgetsUiState> = _uiState.asStateFlow()

    /** Last loaded budgets, used to prefill an edit form without re-reading Room. */
    private var loadedBudgets: List<Budget> = emptyList()

    init {
        viewModelScope.launch {
            combine(
                budgetRepository.observeBudgets(),
                categoryRepository.observeCategories(),
                settingsRepository.settings,
                spendStore.observeSpendRevision(),
            ) { budgets, categories, settings, _ ->
                Snapshot(
                    budgets = budgets,
                    categories = categories,
                    defaultThresholdPercent = settings.defaultBudgetThresholdPercent,
                )
            }
                .map { snapshot ->
                    val today = BudgetCalendar.today()
                    val spends = mutableMapOf<String, BudgetSpend>()
                    snapshot.budgets.forEach { budget ->
                        val period = BudgetPeriods.periodFor(budget, today)
                        spends[budget.categoryId] = if (period == null) {
                            BudgetSpend.NONE
                        } else {
                            spendStore.spend(
                                categoryId = budget.categoryId,
                                fromInstant = period.startInstant,
                                toExclusiveInstant = period.endExclusiveInstant,
                            )
                        }
                    }
                    EvaluatedSnapshot(snapshot = snapshot, spends = spends, today = today)
                }
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update {
                        it.copy(loading = false, loadError = BudgetsText.LOAD_ERROR)
                    }
                }
                .collect { evaluated ->
                    val snapshot = evaluated.snapshot
                    loadedBudgets = snapshot.budgets
                    _uiState.update { state ->
                        state.copy(
                            loading = false,
                            loadError = null,
                            categories = snapshot.categories,
                            budgetedCategoryIds = snapshot.budgets
                                .map { budget -> budget.categoryId }
                                .toSet(),
                            defaultThresholdPercent = snapshot.defaultThresholdPercent,
                            groups = BudgetRows.build(
                                budgets = snapshot.budgets,
                                categories = snapshot.categories,
                                spends = evaluated.spends,
                                today = evaluated.today,
                            ),
                        )
                    }
                }
        }
    }

    fun openCreate() {
        val state = _uiState.value
        // No preselection: the first alphabetical category can be a transfer or
        // cash-withdrawal bucket, which has no budgetable spend under D8.
        _uiState.update {
            it.copy(
                form = BudgetFormState(
                    categoryId = null,
                    thresholdInput = state.defaultThresholdPercent.toString(),
                    startDate = BudgetCalendar.today(),
                ),
            )
        }
    }

    fun openEdit(budgetId: String) {
        val budget = loadedBudgets.firstOrNull { it.id == budgetId } ?: return
        val exponent = CurrencyCodes.exponent(budget.currency)
        val amount = java.math.BigDecimal.valueOf(budget.amountMinor)
            .movePointLeft(exponent)
            .setScale(exponent)
            .toPlainString()
        _uiState.update {
            it.copy(
                form = BudgetFormState(
                    budgetId = budget.id,
                    amountInput = amount,
                    currency = budget.currency,
                    categoryId = budget.categoryId,
                    periodType = budget.periodType,
                    intervalInput = budget.intervalDays?.toString() ?: "30",
                    startDate = budget.startDate,
                    endDate = budget.endDate,
                    thresholdInput = budget.thresholdPercent.toString(),
                ),
            )
        }
    }

    fun closeForm() {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(form = null) }
    }

    fun setAmount(input: String) = updateForm { it.copy(amountInput = input) }

    fun setCurrency(currency: String) = updateForm {
        it.copy(currency = currency.uppercase())
    }

    fun setCategory(categoryId: String?) = updateForm {
        it.copy(categoryId = categoryId)
    }

    fun setPeriodType(type: BudgetPeriodType) = updateForm { form ->
        form.copy(
            periodType = type,
            intervalInput = if (type == BudgetPeriodType.EVERY_N_DAYS) {
                form.intervalInput.takeIf { it.toIntOrNull() != null } ?: "30"
            } else {
                form.intervalInput
            },
            endDate = if (type == BudgetPeriodType.FIXED) form.endDate else null,
            intervalError = null,
            dateError = null,
        )
    }

    fun setInterval(input: String) = updateForm { it.copy(intervalInput = input) }

    fun setStartDate(date: LocalDate) = updateForm { it.copy(startDate = date) }

    fun setEndDate(date: LocalDate?) = updateForm { it.copy(endDate = date) }

    fun setThreshold(input: String) = updateForm { it.copy(thresholdInput = input) }

    /**
     * Parses the form, then asks the repository to save. Field-level problems
     * keep the sheet open with inline errors; repository errors (duplicate
     * category, missing category) map back to the category field.
     */
    fun save() {
        val state = _uiState.value
        val form = state.form ?: return
        if (state.saving) return

        val currency = form.currency.trim().uppercase()
        val amountMinor = if (CurrencyCodes.isKnown(currency)) {
            MoneyParser.parseMinor(form.amountInput.trim(), currency)
        } else {
            null
        }
        val interval = if (form.periodType == BudgetPeriodType.EVERY_N_DAYS) {
            form.intervalInput.trim().toIntOrNull()?.takeIf { it in 1..3_650 }
        } else {
            null
        }
        val threshold = form.thresholdInput.trim().toIntOrNull()?.takeIf { it in 1..100 }

        val amountError = if (amountMinor == null) "Enter an amount greater than zero." else null
        val categoryError = if (form.categoryId == null) "Choose a category." else null
        val intervalError = if (
            form.periodType == BudgetPeriodType.EVERY_N_DAYS && interval == null
        ) {
            "Enter between 1 and 3650 days."
        } else {
            null
        }
        val dateError = when {
            form.periodType != BudgetPeriodType.FIXED -> null
            form.endDate == null -> BudgetValidationError.END_DATE_REQUIRED.message
            form.endDate.isBefore(form.startDate) -> BudgetValidationError.END_BEFORE_START.message
            else -> null
        }
        val thresholdError = if (threshold == null) {
            BudgetValidationError.THRESHOLD_OUT_OF_RANGE.message
        } else {
            null
        }
        if (amountError != null || categoryError != null || intervalError != null ||
            dateError != null || thresholdError != null
        ) {
            _uiState.update {
                it.copy(
                    form = form.copy(
                        amountError = amountError,
                        currencyError = if (!CurrencyCodes.isKnown(currency)) {
                            BudgetValidationError.CURRENCY_INVALID.message
                        } else {
                            null
                        },
                        categoryError = categoryError,
                        intervalError = intervalError,
                        dateError = dateError,
                        thresholdError = thresholdError,
                    ),
                )
            }
            return
        }

        val now = Instant.now()
        val existing = form.budgetId?.let { id -> loadedBudgets.firstOrNull { it.id == id } }
        val budget = Budget(
            id = form.budgetId ?: UUID.randomUUID().toString(),
            categoryId = requireNotNull(form.categoryId),
            amountMinor = requireNotNull(amountMinor),
            currency = currency,
            periodType = form.periodType,
            intervalDays = if (form.periodType == BudgetPeriodType.EVERY_N_DAYS) interval else null,
            startDate = form.startDate,
            endDate = if (form.periodType == BudgetPeriodType.FIXED) form.endDate else null,
            thresholdPercent = requireNotNull(threshold),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )

        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val result = if (form.isEditing) {
                    budgetRepository.update(budget)
                } else {
                    budgetRepository.create(budget)
                }
                when (result) {
                    BudgetWriteResult.Saved -> {
                        _uiState.update { it.copy(saving = false, form = null) }
                    }

                    is BudgetWriteResult.Invalid -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                form = form.applyErrors(result.errors),
                            )
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        form = form.copy(generalError = "Could not save the budget."),
                    )
                }
            }
        }
    }

    /** Deletes the form's budget after the screen has confirmed. */
    fun deleteCurrent() {
        val state = _uiState.value
        val form = state.form ?: return
        val id = form.budgetId ?: return
        if (state.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val deleted = budgetRepository.delete(id)
                _uiState.update {
                    if (deleted) {
                        it.copy(saving = false, form = null)
                    } else {
                        it.copy(
                            saving = false,
                            form = form.copy(
                                generalError = BudgetValidationError.NOT_FOUND.message,
                            ),
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        form = form.copy(generalError = "Could not delete the budget."),
                    )
                }
            }
        }
    }

    private fun updateForm(transform: (BudgetFormState) -> BudgetFormState) {
        _uiState.update { state ->
            val form = state.form ?: return@update state
            state.copy(form = transform(form).withErrorsCleared())
        }
    }

    private fun BudgetFormState.applyErrors(
        errors: List<BudgetValidationError>,
    ): BudgetFormState {
        fun firstOf(vararg candidates: BudgetValidationError): String? =
            errors.firstOrNull { it in candidates }?.message

        val mapped = copy(
            amountError = firstOf(BudgetValidationError.AMOUNT_NOT_POSITIVE),
            currencyError = firstOf(BudgetValidationError.CURRENCY_INVALID),
            categoryError = firstOf(
                BudgetValidationError.CATEGORY_REQUIRED,
                BudgetValidationError.CATEGORY_NOT_FOUND,
                BudgetValidationError.DUPLICATE_CATEGORY,
            ),
            intervalError = firstOf(
                BudgetValidationError.INTERVAL_REQUIRED,
                BudgetValidationError.UNEXPECTED_INTERVAL,
            ),
            dateError = firstOf(
                BudgetValidationError.END_DATE_REQUIRED,
                BudgetValidationError.END_BEFORE_START,
                BudgetValidationError.UNEXPECTED_END_DATE,
            ),
            thresholdError = firstOf(BudgetValidationError.THRESHOLD_OUT_OF_RANGE),
            generalError = firstOf(BudgetValidationError.NOT_FOUND),
        )
        val anyField = listOf(
            mapped.amountError,
            mapped.currencyError,
            mapped.categoryError,
            mapped.intervalError,
            mapped.dateError,
            mapped.thresholdError,
            mapped.generalError,
        ).any { it != null }
        return if (anyField) mapped else mapped.copy(generalError = errors.first().message)
    }
}
