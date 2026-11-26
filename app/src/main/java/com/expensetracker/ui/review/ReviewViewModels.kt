package com.expensetracker.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.ReviewApprovalGateway
import com.expensetracker.data.repository.ReviewApprovalResult
import com.expensetracker.data.repository.ReviewDetail
import com.expensetracker.data.repository.ReviewQueueEntry
import com.expensetracker.data.repository.ReviewQueueStore
import com.expensetracker.data.repository.ReviewRejectionResult
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.TransactionEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the review list renders. Entries never contain the raw body. */
data class ReviewQueueUiState(
    val entries: List<ReviewQueueEntry> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
)

/** One-shot snackbar feedback for the review surfaces. */
data class ReviewNotice(
    val id: Long,
    val message: String,
    val isError: Boolean,
)

/** The item was decided; the screen should leave after showing [message]. */
data class ReviewOutcome(
    val id: Long,
    val message: String,
)

/**
 * Detail state. [detail] is the only UI state that carries the raw SMS body and
 * is rendered exclusively by [ReviewDetailScreen].
 */
data class ReviewDetailUiState(
    val loading: Boolean = true,
    val detail: ReviewDetail? = null,
    val saving: Boolean = false,
    val notice: ReviewNotice? = null,
    val outcome: ReviewOutcome? = null,
    val missing: Boolean = false,
)

@HiltViewModel
class ReviewQueueViewModel @Inject constructor(
    private val store: ReviewQueueStore,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReviewQueueUiState())
    val uiState: StateFlow<ReviewQueueUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            store.observeQueue()
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update { it.copy(loading = false, failed = true) }
                }
                .collect { entries ->
                    _uiState.update {
                        it.copy(entries = entries, loading = false, failed = false)
                    }
                }
        }
    }
}

@HiltViewModel
class ReviewDetailViewModel @Inject constructor(
    private val store: ReviewQueueStore,
    private val gateway: ReviewApprovalGateway,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReviewDetailUiState())
    val uiState: StateFlow<ReviewDetailUiState> = _uiState.asStateFlow()

    private var loadedId: String? = null
    private var sequence: Long = 0L

    /** Loads [reviewItemId] once; re-opening another item reloads it. */
    fun load(reviewItemId: String) {
        if (loadedId == reviewItemId) return
        loadedId = reviewItemId
        _uiState.update {
            it.copy(loading = true, detail = null, missing = false, outcome = null)
        }
        viewModelScope.launch {
            val detail = try {
                withContext(ioDispatcher) { store.loadDetail(reviewItemId) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            _uiState.update {
                if (detail == null) {
                    it.copy(loading = false, missing = true)
                } else {
                    it.copy(loading = false, detail = detail, missing = false)
                }
            }
        }
    }

    fun approve(reviewItemId: String, edit: TransactionEdit) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                when (withContext(ioDispatcher) { gateway.approve(reviewItemId, edit) }) {
                    is ReviewApprovalResult.Approved -> publishOutcome(ReviewText.SAVED)
                    is ReviewApprovalResult.AlreadyApproved ->
                        publishOutcome(ReviewText.ALREADY_APPROVED)

                    ReviewApprovalResult.ReviewItemMissing ->
                        publishOutcome(ReviewText.MISSING_NOTICE)

                    ReviewApprovalResult.RawSmsMissing ->
                        publishNotice(ReviewText.APPROVE_FAILED, isError = true)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice(ReviewText.APPROVE_FAILED, isError = true)
            } finally {
                _uiState.update { it.copy(saving = false) }
            }
        }
    }

    fun reject(reviewItemId: String) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                when (withContext(ioDispatcher) { gateway.reject(reviewItemId) }) {
                    is ReviewRejectionResult.Rejected -> publishOutcome(ReviewText.REJECTED)
                    ReviewRejectionResult.ReviewItemMissing ->
                        publishOutcome(ReviewText.MISSING_NOTICE)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice(ReviewText.REJECT_FAILED, isError = true)
            } finally {
                _uiState.update { it.copy(saving = false) }
            }
        }
    }

    fun dismissNotice(id: Long) {
        _uiState.update { state ->
            if (state.notice?.id == id) state.copy(notice = null) else state
        }
    }

    fun consumeOutcome(id: Long) {
        _uiState.update { state ->
            if (state.outcome?.id == id) state.copy(outcome = null) else state
        }
    }

    private fun publishNotice(message: String, isError: Boolean) {
        sequence += 1
        _uiState.update {
            it.copy(notice = ReviewNotice(sequence, message, isError))
        }
    }

    private fun publishOutcome(message: String) {
        sequence += 1
        _uiState.update { it.copy(outcome = ReviewOutcome(sequence, message)) }
    }
}
