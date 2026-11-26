package com.expensetracker.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.BudgetRepository
import com.expensetracker.data.repository.CategoryManagementService
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.CategoryUsageStore
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.CategoryBudgetDisposition
import com.expensetracker.domain.model.CategoryDeleteResult
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.CategoryValidationError
import com.expensetracker.domain.model.CategoryWriteResult
import com.expensetracker.ui.components.CategoryVisuals
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Categories list and add/edit/remove flows.
 *
 * The list observes active categories, transaction usage counts, and budgets.
 * Writes go through [CategoryRepository] (validation + systemKey preservation)
 * and deletes through [CategoryManagementService] (transactional reassign).
 * A one-time legacy-color repair runs before the first collection; it is
 * idempotent and also runs from the Room open callback.
 */
@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val categoryRepository: CategoryRepository,
    private val managementService: CategoryManagementService,
    private val usageStore: CategoryUsageStore,
    private val budgetRepository: BudgetRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private data class Snapshot(
        val categories: List<CategoryRecord>,
        val usage: Map<String, Int>,
        val budgetedCategoryIds: Set<String>,
    )

    private val _uiState = MutableStateFlow(CategoriesUiState())
    val uiState: StateFlow<CategoriesUiState> = _uiState.asStateFlow()

    /** Last loaded categories, used to prefill an edit form without re-reading. */
    private var loadedCategories: List<CategoryRecord> = emptyList()

    init {
        viewModelScope.launch {
            try {
                categoryRepository.restoreLegacyDefaultColors()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // A repair failure must never block category management.
            }
            combine(
                categoryRepository.observeCategories(),
                usageStore.observeUsageCounts(),
                budgetRepository.observeBudgets(),
            ) { categories, usage, budgets ->
                Snapshot(
                    categories = categories,
                    usage = usage,
                    budgetedCategoryIds = budgets.map { it.categoryId }.toSet(),
                )
            }
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update {
                        it.copy(loading = false, loadError = CategoriesText.LOAD_ERROR)
                    }
                }
                .collect { snapshot ->
                    loadedCategories = snapshot.categories
                    _uiState.update { state ->
                        state.copy(
                            loading = false,
                            loadError = null,
                            categories = snapshot.categories,
                            rows = snapshot.categories.map { category ->
                                CategoryRowDisplay(
                                    id = category.id,
                                    name = category.name,
                                    iconKey = category.icon,
                                    colorHex = category.color,
                                    systemKey = category.systemKey,
                                    transactionCount = snapshot.usage[category.id] ?: 0,
                                    hasBudget = category.id in snapshot.budgetedCategoryIds,
                                )
                            },
                        )
                    }
                }
        }
    }

    fun openCreate() {
        _uiState.update {
            it.copy(
                form = CategoryFormState(),
                message = null,
            )
        }
    }

    fun openEdit(categoryId: String) {
        val row = _uiState.value.rows.firstOrNull { it.id == categoryId } ?: return
        _uiState.update {
            it.copy(
                form = CategoryFormState(
                    categoryId = row.id,
                    systemKey = row.systemKey,
                    name = row.name,
                    iconKey = row.iconKey,
                    colorHex = row.colorHex,
                    initialIconKey = row.iconKey,
                    initialColorHex = row.colorHex,
                ),
                message = null,
            )
        }
    }

    fun closeForm() {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(form = null) }
    }

    fun setName(value: String) = updateForm {
        it.copy(name = value.take(CategoryRepository.NAME_MAX_LENGTH + 1))
    }

    fun setIcon(key: String) = updateForm { it.copy(iconKey = key) }

    fun setColor(hex: String) = updateForm { it.copy(colorHex = hex) }

    /** Saves the open form; repository validation comes back as inline errors. */
    fun save() {
        val state = _uiState.value
        val form = state.form ?: return
        if (state.saving) return

        val name = form.name.trim()
        val localErrors = buildList {
            when {
                name.isEmpty() -> add(CategoryValidationError.NAME_REQUIRED)
                name.length > CategoryRepository.NAME_MAX_LENGTH ->
                    add(CategoryValidationError.NAME_TOO_LONG)
            }
            if (!form.keepsInitialIcon && !CategoryVisuals.isKnownIcon(form.iconKey)) {
                add(CategoryValidationError.ICON_INVALID)
            }
            if (!form.keepsInitialColor && !CategoryVisuals.isKnownColor(form.colorHex)) {
                add(CategoryValidationError.COLOR_INVALID)
            }
        }
        if (localErrors.isNotEmpty()) {
            _uiState.update { it.copy(form = form.applyErrors(localErrors)) }
            return
        }

        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val result = if (form.isEditing) {
                    categoryRepository.updateDetails(
                        id = requireNotNull(form.categoryId),
                        name = name,
                        icon = form.iconKey,
                        color = form.colorHex,
                    )
                } else {
                    categoryRepository.create(
                        name = name,
                        icon = form.iconKey,
                        color = form.colorHex,
                    )
                }
                when (result) {
                    is CategoryWriteResult.Saved -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                form = null,
                                message = if (form.isEditing) {
                                    "Changes saved."
                                } else {
                                    "Category added."
                                },
                            )
                        }
                    }

                    is CategoryWriteResult.Invalid -> {
                        _uiState.update {
                            it.copy(saving = false, form = form.applyErrors(result.errors))
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        form = form.copy(generalError = "Could not save the category."),
                    )
                }
            }
        }
    }

    /**
     * Opens the remove confirmation. The Other fallback is rejected here as
     * well as in the service; the UI also hides the affordance for it.
     */
    fun requestDelete(categoryId: String) {
        val row = _uiState.value.rows.firstOrNull { it.id == categoryId } ?: return
        if (row.isOtherFallback) {
            _uiState.update { it.copy(message = CategoriesText.OTHER_PROTECTION) }
            return
        }
        _uiState.update {
            it.copy(
                form = null,
                delete = CategoryDeleteState(
                    categoryId = row.id,
                    categoryName = row.name,
                    hasBudget = row.hasBudget,
                ),
                message = null,
            )
        }
    }

    fun dismissDelete() {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(delete = null) }
    }

    fun setDeleteDestination(categoryId: String?) = updateDelete {
        it.copy(destinationId = categoryId, destinationError = null, generalError = null)
    }

    fun setDeleteBudgetAction(action: CategoryBudgetAction) = updateDelete {
        it.copy(budgetAction = action, destinationError = null, generalError = null)
    }

    /** Confirms the remove after the destination (and budget choice) is set. */
    fun confirmDelete() {
        val state = _uiState.value
        val delete = state.delete ?: return
        if (state.saving) return

        val destinationId = delete.destinationId
        val error = when {
            destinationId == null ->
                CategoryValidationError.DESTINATION_REQUIRED

            destinationId == delete.categoryId ->
                CategoryValidationError.DESTINATION_SAME

            else -> null
        }
        if (error != null) {
            _uiState.update {
                it.copy(delete = delete.copy(destinationError = error.message))
            }
            return
        }

        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val result = managementService.deleteAndReassign(
                    categoryId = delete.categoryId,
                    destinationId = destinationId,
                    budgetDisposition = when (delete.budgetAction) {
                        CategoryBudgetAction.MOVE ->
                            CategoryBudgetDisposition.MOVE_TO_DESTINATION

                        CategoryBudgetAction.DELETE -> CategoryBudgetDisposition.DELETE
                    },
                )
                when (result) {
                    is CategoryDeleteResult.Deleted -> {
                        val destinationName = loadedCategories
                            .firstOrNull { it.id == destinationId }
                            ?.name
                            ?: delete.categoryName
                        _uiState.update {
                            it.copy(
                                saving = false,
                                delete = null,
                                message = CategoriesText.movedMessage(
                                    transactionsMoved = result.transactionsMoved,
                                    destinationName = destinationName,
                                ),
                            )
                        }
                    }

                    is CategoryDeleteResult.Invalid -> {
                        val mapped = delete.applyErrors(result.errors)
                        _uiState.update { it.copy(saving = false, delete = mapped) }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        saving = false,
                        delete = delete.copy(
                            generalError = "Could not remove the category.",
                        ),
                    )
                }
            }
        }
    }

    fun onMessageShown() {
        _uiState.update { it.copy(message = null) }
    }

    private fun updateForm(transform: (CategoryFormState) -> CategoryFormState) {
        _uiState.update { state ->
            val form = state.form ?: return@update state
            state.copy(form = transform(form).withErrorsCleared())
        }
    }

    private fun updateDelete(transform: (CategoryDeleteState) -> CategoryDeleteState) {
        _uiState.update { state ->
            val delete = state.delete ?: return@update state
            state.copy(delete = transform(delete))
        }
    }

    private fun CategoryFormState.applyErrors(
        errors: List<CategoryValidationError>,
    ): CategoryFormState {
        fun firstOf(vararg candidates: CategoryValidationError): String? =
            errors.firstOrNull { it in candidates }?.message

        val mapped = copy(
            nameError = firstOf(
                CategoryValidationError.NAME_REQUIRED,
                CategoryValidationError.NAME_TOO_LONG,
                CategoryValidationError.NAME_DUPLICATE,
            ),
            iconError = firstOf(CategoryValidationError.ICON_INVALID),
            colorError = firstOf(CategoryValidationError.COLOR_INVALID),
            generalError = firstOf(CategoryValidationError.NOT_FOUND),
        )
        return if (mapped.hasError()) mapped else mapped.copy(generalError = errors.first().message)
    }

    private fun CategoryDeleteState.applyErrors(
        errors: List<CategoryValidationError>,
    ): CategoryDeleteState {
        fun firstOf(vararg candidates: CategoryValidationError): String? =
            errors.firstOrNull { it in candidates }?.message

        val mapped = copy(
            destinationError = firstOf(
                CategoryValidationError.DESTINATION_REQUIRED,
                CategoryValidationError.DESTINATION_SAME,
                CategoryValidationError.DESTINATION_NOT_FOUND,
                CategoryValidationError.DESTINATION_BUDGET_EXISTS,
            ),
            generalError = firstOf(
                CategoryValidationError.NOT_FOUND,
                CategoryValidationError.OTHER_PROTECTED,
            ),
        )
        return if (mapped.destinationError != null || mapped.generalError != null) {
            mapped
        } else {
            mapped.copy(generalError = errors.first().message)
        }
    }

    private fun CategoryFormState.hasError(): Boolean =
        nameError != null || iconError != null || colorError != null || generalError != null
}
