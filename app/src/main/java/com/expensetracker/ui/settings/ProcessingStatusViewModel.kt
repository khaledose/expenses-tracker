package com.expensetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.ProcessingCounts
import com.expensetracker.data.repository.ProcessingListKind
import com.expensetracker.data.repository.ProcessingListRow
import com.expensetracker.data.repository.ProcessingStatusStore
import com.expensetracker.di.IoDispatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State for the six counters and the one list that can be open at a time. */
data class ProcessingStatusUiState(
    val counts: ProcessingCounts = ProcessingCounts(),
    val countsLoading: Boolean = true,
    val openList: ProcessingListKind? = null,
    val rows: List<ProcessingListRow> = emptyList(),
    val rowsLoading: Boolean = false,
    val error: String? = null,
)

/**
 * Processing & sync status orchestration. Reads the aggregate counters and,
 * when a counter opens, one bounded live list. Every row projection comes from
 * the store without an SMS body.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProcessingStatusViewModel @Inject constructor(
    private val store: ProcessingStatusStore,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProcessingStatusUiState())
    val uiState: StateFlow<ProcessingStatusUiState> = _uiState.asStateFlow()

    private val selectedList = MutableStateFlow<ProcessingListKind?>(null)

    init {
        viewModelScope.launch {
            store.observeCounts()
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update {
                        it.copy(
                            countsLoading = false,
                            error = "Could not read local status counts.",
                        )
                    }
                }
                .collect { counts ->
                    _uiState.update { it.copy(counts = counts, countsLoading = false) }
                }
        }
        viewModelScope.launch {
            selectedList
                .flatMapLatest { kind ->
                    if (kind == null) flowOf(emptyList()) else store.observeList(kind)
                }
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update {
                        it.copy(rowsLoading = false, error = "Could not read the status list.")
                    }
                }
                .collect { rows ->
                    _uiState.update { it.copy(rows = rows, rowsLoading = false) }
                }
        }
    }

    /** Opens one counter's list. */
    fun openList(kind: ProcessingListKind) {
        _uiState.update { it.copy(openList = kind, rowsLoading = true, rows = emptyList()) }
        selectedList.value = kind
    }

    /** Returns from a list to the counters without leaving the Settings tab. */
    fun closeList() {
        _uiState.update { it.copy(openList = null, rows = emptyList(), rowsLoading = false) }
        selectedList.value = null
    }

    fun dismissError() {
        _uiState.update { it.copy(error = null) }
    }
}
