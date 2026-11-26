package com.expensetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.DataReset
import com.expensetracker.di.IoDispatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the Data management subpage renders. */
data class DataManagementUiState(
    val dialogOpen: Boolean = false,
    val confirmationText: String = "",
    val deleting: Boolean = false,
    val completedAt: Instant? = null,
    val error: String? = null,
) {
    val confirmationMatches: Boolean
        get() = confirmationText.trim() == DataManagementViewModel.CONFIRMATION_PHRASE
}

/**
 * Delete-all-data orchestration. The destructive work lives behind [DataReset],
 * and the ViewModel only allows it after the user types the confirmation word.
 */
@HiltViewModel
class DataManagementViewModel @Inject constructor(
    private val dataReset: DataReset,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DataManagementUiState())
    val uiState: StateFlow<DataManagementUiState> = _uiState.asStateFlow()

    fun openDialog() {
        _uiState.update {
            it.copy(dialogOpen = true, confirmationText = "", error = null)
        }
    }

    fun dismissDialog() {
        if (_uiState.value.deleting) return
        _uiState.update { it.copy(dialogOpen = false, confirmationText = "") }
    }

    fun onConfirmationTextChange(value: String) {
        _uiState.update { it.copy(confirmationText = value, error = null) }
    }

    /**
     * Runs the reset only when the typed phrase matches. Double-tap is guarded
     * by [DataManagementUiState.deleting].
     */
    fun confirmDelete() {
        val state = _uiState.value
        if (!state.confirmationMatches || state.deleting) return
        _uiState.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    dataReset.resetAllData(Instant.now())
                }
                _uiState.update {
                    it.copy(
                        deleting = false,
                        dialogOpen = false,
                        confirmationText = "",
                        completedAt = result.completedAt,
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        deleting = false,
                        error = "Could not delete local data. Nothing else was changed.",
                    )
                }
            }
        }
    }

    fun dismissCompletion() {
        _uiState.update { it.copy(completedAt = null) }
    }

    companion object {
        const val CONFIRMATION_PHRASE: String = "DELETE"
    }
}
