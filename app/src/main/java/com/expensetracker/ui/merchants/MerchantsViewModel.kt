package com.expensetracker.ui.merchants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.MerchantManagementService
import com.expensetracker.data.repository.MerchantRepository
import com.expensetracker.data.repository.MerchantUsageStore
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Merchant
import com.expensetracker.domain.model.MerchantValidationError
import com.expensetracker.domain.model.MerchantWriteResult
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
 * Merchants list and alias/category editing.
 *
 * The list observes active merchants, live transaction counts, and active
 * categories, so a new automatic row updates both the usage label and the
 * category name without polling. Reads never load transaction bodies or SMS.
 * Writes go through [MerchantManagementService], which validates the alias and
 * the category; the merchant name is read-only in this round.
 */
@HiltViewModel
class MerchantsViewModel @Inject constructor(
    private val merchantRepository: MerchantRepository,
    private val managementService: MerchantManagementService,
    private val usageStore: MerchantUsageStore,
    private val categoryRepository: CategoryRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private data class Snapshot(
        val merchants: List<Merchant>,
        val usage: Map<String, Int>,
        val categories: List<CategoryRecord>,
    )

    private val _uiState = MutableStateFlow(MerchantsUiState())
    val uiState: StateFlow<MerchantsUiState> = _uiState.asStateFlow()

    /** Latest counts, reused when the search query changes without a DB read. */
    private var usageCounts: Map<String, Int> = emptyMap()

    init {
        viewModelScope.launch {
            combine(
                merchantRepository.observeMerchants(),
                usageStore.observeUsageCounts(),
                categoryRepository.observeCategories(),
            ) { merchants, usage, categories ->
                Snapshot(merchants = merchants, usage = usage, categories = categories)
            }
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update {
                        it.copy(loading = false, loadError = MerchantsText.LOAD_ERROR)
                    }
                }
                .collect { snapshot ->
                    usageCounts = snapshot.usage
                    _uiState.update { state ->
                        state.copy(
                            loading = false,
                            loadError = null,
                            merchants = snapshot.merchants,
                            categories = snapshot.categories,
                            rows = buildMerchantRows(
                                merchants = snapshot.merchants,
                                categories = snapshot.categories,
                                usageCounts = snapshot.usage,
                                query = state.query,
                            ),
                        )
                    }
                }
        }
    }

    fun setQuery(value: String) {
        _uiState.update { state ->
            state.copy(
                query = value,
                rows = buildMerchantRows(
                    merchants = state.merchants,
                    categories = state.categories,
                    usageCounts = usageCounts,
                    query = value,
                ),
            )
        }
    }

    fun openEdit(merchantId: String) {
        val merchant = _uiState.value.merchants.firstOrNull { it.id == merchantId } ?: return
        _uiState.update {
            it.copy(
                edit = MerchantEditState(
                    merchantId = merchant.id,
                    name = merchant.name,
                    alias = merchant.alias.orEmpty(),
                    categoryId = merchant.categoryId,
                ),
                message = null,
            )
        }
    }

    fun closeEdit() {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(edit = null) }
    }

    fun setAlias(value: String) = updateEdit {
        it.copy(alias = value.take(MerchantManagementService.ALIAS_MAX_LENGTH + 1))
    }

    fun setCategory(categoryId: String?) = updateEdit {
        it.copy(categoryId = categoryId)
    }

    /** Saves the open edit; validation comes back as inline field errors. */
    fun save() {
        val state = _uiState.value
        val edit = state.edit ?: return
        if (state.saving) return

        if (edit.alias.trim().length > MerchantManagementService.ALIAS_MAX_LENGTH) {
            _uiState.update {
                it.copy(
                    edit = edit.copy(
                        aliasError = MerchantValidationError.ALIAS_TOO_LONG.message,
                    ),
                )
            }
            return
        }
        if (edit.categoryId.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    edit = edit.copy(
                        categoryError = MerchantValidationError.CATEGORY_REQUIRED.message,
                    ),
                )
            }
            return
        }

        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val result = managementService.update(
                    merchantId = edit.merchantId,
                    alias = edit.alias,
                    categoryId = edit.categoryId,
                )
                when (result) {
                    is MerchantWriteResult.Saved -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                edit = null,
                                message = MerchantsText.SAVED_MESSAGE,
                            )
                        }
                    }

                    is MerchantWriteResult.Invalid -> {
                        _uiState.update {
                            it.copy(
                                saving = false,
                                edit = edit.applyErrors(result.errors),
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
                        edit = edit.copy(generalError = MerchantsText.SAVE_ERROR),
                    )
                }
            }
        }
    }

    fun onMessageShown() {
        _uiState.update { it.copy(message = null) }
    }

    private fun updateEdit(transform: (MerchantEditState) -> MerchantEditState) {
        _uiState.update { state ->
            val edit = state.edit ?: return@update state
            state.copy(edit = transform(edit).withErrorsCleared())
        }
    }

    private fun MerchantEditState.applyErrors(
        errors: List<MerchantValidationError>,
    ): MerchantEditState {
        fun firstOf(vararg candidates: MerchantValidationError): String? =
            errors.firstOrNull { it in candidates }?.message

        val mapped = copy(
            aliasError = firstOf(MerchantValidationError.ALIAS_TOO_LONG),
            categoryError = firstOf(
                MerchantValidationError.CATEGORY_REQUIRED,
                MerchantValidationError.CATEGORY_NOT_FOUND,
            ),
            generalError = firstOf(MerchantValidationError.NOT_FOUND),
        )
        return if (mapped.aliasError != null ||
            mapped.categoryError != null ||
            mapped.generalError != null
        ) {
            mapped
        } else {
            mapped.copy(generalError = errors.first().message)
        }
    }
}
