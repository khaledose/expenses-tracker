package com.expensetracker.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.TransactionEditor
import com.expensetracker.data.repository.TransactionFeedStore
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.TransactionDateRanges
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Paginated, filtered transaction feed plus user corrections.
 *
 * The feed observes a growing LIMIT instead of loading the whole table: the
 * first screen is cheap even with thousands of rows, and [loadMore] asks Room
 * for the next page. Bank and date filters are applied in SQL, so they stay
 * correct across pages and never require loading everything first.
 */
@HiltViewModel
class TransactionsViewModel @Inject constructor(
    private val feedStore: TransactionFeedStore,
    private val editor: TransactionEditor,
    private val syncScheduler: SyncScheduler,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private data class FeedQuery(
        val filter: TransactionFilter,
        val limit: Int,
    )

    /** One Room emission with its feed entries already formatted. */
    private data class FeedPage(
        val items: List<TransactionListItem>,
        val total: Int,
        val feed: List<TransactionFeedEntry>,
    )

    private val _uiState = MutableStateFlow(TransactionsUiState())
    val uiState: StateFlow<TransactionsUiState> = _uiState.asStateFlow()

    private val query = MutableStateFlow(FeedQuery(TransactionFilter.ALL, PAGE_SIZE))

    private var noticeSequence: Long = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    private val feedFlow = query.flatMapLatest { current ->
        combine(
            feedStore.observeTransactions(current.filter, current.limit),
            feedStore.observeTransactionCount(current.filter),
        ) { items, total ->
            // Format once per Room emission on the IO dispatcher, never while scrolling.
            FeedPage(
                items = items,
                total = total,
                feed = TransactionFeedFormatter.build(items),
            )
        }
    }

    init {
        viewModelScope.launch {
            feedFlow
                .flowOn(ioDispatcher)
                .catch {
                    _uiState.update { it.copy(loading = false, loadingMore = false) }
                    publishNotice("Could not read local transactions.", isError = true)
                }
                .collect { page ->
                    _uiState.update {
                        it.copy(
                            items = page.items,
                            feed = page.feed,
                            totalCount = page.total,
                            loading = false,
                            loadingMore = false,
                        )
                    }
                }
        }
        viewModelScope.launch {
            feedStore.observeBankIds()
                .flowOn(ioDispatcher)
                .catch { /* The bank filter degrades to "All banks". */ }
                .collect { banks ->
                    _uiState.update { it.copy(bankIds = banks) }
                }
        }
    }

    fun loadMore() {
        val state = _uiState.value
        if (state.loading || state.loadingMore || !state.hasMore) return
        _uiState.update { it.copy(loadingMore = true) }
        query.update { it.copy(limit = it.limit + PAGE_SIZE) }
    }

    fun selectBank(bankId: String?) {
        val normalized = bankId?.takeIf { it.isNotBlank() }
        if (_uiState.value.filter.bankId == normalized) return
        applyFilter(_uiState.value.filter.withBank(normalized))
    }

    /** [custom] is only used when [preset] is [DateRangePreset.CUSTOM]. */
    fun selectDatePreset(
        preset: DateRangePreset,
        custom: DateRange = _uiState.value.customRange,
        today: LocalDate = LocalDate.now(TransactionFilter.BANK_LOCAL_ZONE),
    ) {
        val normalizedCustom = TransactionDateRanges.normalize(custom.from, custom.toInclusive)
        val range = TransactionDateRanges.resolve(preset, today, normalizedCustom)
        _uiState.update {
            it.copy(preset = preset, customRange = normalizedCustom)
        }
        if (_uiState.value.filter.from == range.from &&
            _uiState.value.filter.toInclusive == range.toInclusive
        ) {
            return
        }
        applyFilter(
            _uiState.value.filter.withDateRange(range.from, range.toInclusive),
        )
    }

    fun clearFilters() {
        _uiState.update {
            it.copy(
                preset = DateRangePreset.ALL_TIME,
                customRange = DateRange(null, null),
            )
        }
        applyFilter(TransactionFilter.ALL)
    }

    fun syncNow() {
        if (_uiState.value.syncBusy) return
        _uiState.update { it.copy(syncBusy = true) }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { syncScheduler.scheduleNow() }
                publishNotice("Sync queued. Pending rows retry automatically.")
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice("Could not queue a sync.", isError = true)
            } finally {
                _uiState.update { it.copy(syncBusy = false) }
            }
        }
    }

    /**
     * Persists a validated correction and queues a sync run. The row is
     * re-queued by the repository, so a previously synced transaction is sent
     * again with the corrected values.
     */
    fun saveEdit(transactionId: UUID, edit: TransactionEdit) {
        if (_uiState.value.savingEdit) return
        _uiState.update { it.copy(savingEdit = true) }
        viewModelScope.launch {
            try {
                val updated = withContext(ioDispatcher) {
                    editor.updateTransaction(transactionId, edit)
                }
                if (!updated) {
                    publishNotice("That transaction no longer exists.", isError = true)
                    return@launch
                }
                publishNotice("Transaction updated and queued for sync.")
                try {
                    withContext(ioDispatcher) { syncScheduler.scheduleNow() }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // The row is durably PENDING; the periodic worker retries it.
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice("Could not save the transaction.", isError = true)
            } finally {
                _uiState.update { it.copy(savingEdit = false) }
            }
        }
    }

    fun dismissNotice(id: Long) {
        _uiState.update { state ->
            if (state.notice?.id == id) state.copy(notice = null) else state
        }
    }

    private fun applyFilter(filter: TransactionFilter) {
        _uiState.update {
            it.copy(
                filter = filter,
                items = emptyList(),
                feed = emptyList(),
                totalCount = 0,
                loading = true,
                loadingMore = false,
            )
        }
        query.value = FeedQuery(filter, PAGE_SIZE)
    }

    private fun publishNotice(message: String, isError: Boolean = false) {
        noticeSequence += 1
        _uiState.update {
            it.copy(notice = TransactionsNotice(noticeSequence, message, isError))
        }
    }

    companion object {
        /** Rows fetched per page; small enough to keep initial rendering cheap. */
        const val PAGE_SIZE: Int = 50
    }
}
