package com.expensetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.ProcessingActions
import com.expensetracker.data.repository.ProcessingActionResult
import com.expensetracker.data.repository.ProcessingCounts
import com.expensetracker.data.repository.ProcessingDetail
import com.expensetracker.data.repository.ProcessingListKind
import com.expensetracker.data.repository.ProcessingListRow
import com.expensetracker.data.repository.ProcessingStatusStore
import com.expensetracker.data.repository.ProcessingTarget
import com.expensetracker.data.repository.ReviewApprovalGateway
import com.expensetracker.data.repository.ReviewApprovalResult
import com.expensetracker.data.repository.ReviewRejectionResult
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.TransactionEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.withContext

/** One-shot feedback for the status detail. */
data class ProcessingNotice(
    val id: Long,
    val message: String,
    val isError: Boolean,
)

/** State for the six counters, the one list that can be open, and its detail. */
data class ProcessingStatusUiState(
    val counts: ProcessingCounts = ProcessingCounts(),
    val countsLoading: Boolean = true,
    val openList: ProcessingListKind? = null,
    val rows: List<ProcessingListRow> = emptyList(),
    val rowsLoading: Boolean = false,
    val detail: ProcessingDetail? = null,
    val detailLoading: Boolean = false,
    val detailMissing: Boolean = false,
    val saving: Boolean = false,
    val notice: ProcessingNotice? = null,
    val error: String? = null,
)

/**
 * Sync status orchestration. Reads the aggregate counters, one bounded live
 * list at a time, and the single row detail. Approve runs through the same
 * [ReviewApprovalGateway] the old review screen used, so duplicate taps stay
 * safe; the remaining actions come from [ProcessingActions].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProcessingStatusViewModel @Inject constructor(
    private val store: ProcessingStatusStore,
    private val actions: ProcessingActions,
    private val gateway: ReviewApprovalGateway,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProcessingStatusUiState())
    val uiState: StateFlow<ProcessingStatusUiState> = _uiState.asStateFlow()

    private val selectedList = MutableStateFlow<ProcessingListKind?>(null)
    private var noticeSequence: Long = 0L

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
        _uiState.update {
            it.copy(
                openList = kind,
                rowsLoading = true,
                rows = emptyList(),
                detail = null,
                detailMissing = false,
            )
        }
        selectedList.value = kind
    }

    /** Returns from a list to the counters without leaving the Settings tab. */
    fun closeList() {
        _uiState.update {
            it.copy(
                openList = null,
                rows = emptyList(),
                rowsLoading = false,
                detail = null,
                detailMissing = false,
            )
        }
        selectedList.value = null
    }

    /** Opens the read-only detail for one row. */
    fun openDetail(target: ProcessingTarget) {
        _uiState.update {
            it.copy(
                detail = null,
                detailLoading = true,
                detailMissing = false,
                notice = null,
            )
        }
        viewModelScope.launch {
            val detail = try {
                withContext(ioDispatcher) { store.loadDetail(target) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            _uiState.update { state ->
                if (detail == null) {
                    state.copy(detailLoading = false, detailMissing = true)
                } else {
                    state.copy(
                        detail = detail,
                        detailLoading = false,
                        detailMissing = false,
                        // A notification deep link opens the detail before any
                        // list, so Back still has the right list to return to.
                        openList = state.openList ?: detail.kind,
                    )
                }
            }
        }
    }

    /** Notification entry point: opens a review item's detail directly. */
    fun openReviewDetail(reviewItemId: String) {
        openDetail(ProcessingTarget.ReviewItem(reviewItemId))
    }

    /** Returns from the detail to its list. */
    fun closeDetail() {
        _uiState.update {
            it.copy(detail = null, detailMissing = false, detailLoading = false)
        }
    }

    fun approve(edit: TransactionEdit) {
        val detail = _uiState.value.detail ?: return
        val review = detail.review ?: return
        if (_uiState.value.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                when (
                    withContext(ioDispatcher) {
                        gateway.approve(review.item.id, edit)
                    }
                ) {
                    is ReviewApprovalResult.Approved -> {
                        closeDetail()
                        publishNotice("Transaction approved and queued for sync.")
                    }

                    is ReviewApprovalResult.AlreadyApproved -> {
                        closeDetail()
                        publishNotice("That message was already approved.")
                    }

                    ReviewApprovalResult.ReviewItemMissing,
                    ReviewApprovalResult.RawSmsMissing,
                    -> {
                        closeDetail()
                        publishNotice("That review item no longer exists.", isError = true)
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice("Could not approve the message.", isError = true)
            } finally {
                _uiState.update { it.copy(saving = false) }
            }
        }
    }

    fun reject() {
        val review = _uiState.value.detail?.review ?: return
        if (_uiState.value.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                when (
                    withContext(ioDispatcher) {
                        gateway.reject(review.item.id)
                    }
                ) {
                    is ReviewRejectionResult.Rejected -> {
                        closeDetail()
                        publishNotice("Message rejected and will not be parsed again.")
                    }

                    ReviewRejectionResult.ReviewItemMissing -> {
                        closeDetail()
                        publishNotice("That review item no longer exists.", isError = true)
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice("Could not reject the message.", isError = true)
            } finally {
                _uiState.update { it.copy(saving = false) }
            }
        }
    }

    fun deleteMessage(rawSmsId: Long) {
        runAction(
            success = "Message deleted. Its transaction was kept.",
            failure = "Could not delete the message.",
        ) { actions.deleteMessage(rawSmsId) }
    }

    fun deleteTransaction(transactionId: String) {
        runAction(
            success = "Transaction deleted.",
            failure = "Could not delete the transaction.",
        ) { actions.deleteTransaction(transactionId) }
    }

    fun reprocessMessage(rawSmsId: Long) {
        runAction(
            success = "Message queued for parsing again.",
            failure = "Could not queue the message.",
        ) { actions.reprocessMessage(rawSmsId) }
    }

    fun retrySync() {
        runAction(
            success = "Sync queued. Pending rows retry automatically.",
            failure = "Could not queue a sync.",
        ) { actions.retrySync() }
    }

    fun removeFromSyncQueue(outboxId: Long) {
        runAction(
            success = "Row removed from the sync queue.",
            failure = "Could not remove the row.",
        ) { actions.removeFromSyncQueue(outboxId) }
    }

    fun dismissNotice(id: Long) {
        _uiState.update { state ->
            if (state.notice?.id == id) state.copy(notice = null) else state
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(error = null) }
    }

    private fun runAction(
        success: String,
        failure: String,
        block: suspend () -> ProcessingActionResult,
    ) {
        if (_uiState.value.saving) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                when (withContext(ioDispatcher) { block() }) {
                    ProcessingActionResult.DONE -> {
                        closeDetail()
                        publishNotice(success)
                    }

                    ProcessingActionResult.MISSING -> {
                        closeDetail()
                        publishNotice("That row no longer exists.", isError = true)
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice(failure, isError = true)
            } finally {
                _uiState.update { it.copy(saving = false) }
            }
        }
    }

    private fun publishNotice(message: String, isError: Boolean = false) {
        noticeSequence += 1
        _uiState.update {
            it.copy(notice = ProcessingNotice(noticeSequence, message, isError))
        }
    }
}
