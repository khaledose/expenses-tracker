package com.expensetracker.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.InvoiceProfile
import com.expensetracker.data.repository.InvoiceRepository
import com.expensetracker.data.repository.ReviewQueueStore
import com.expensetracker.data.repository.TransactionEditor
import com.expensetracker.data.repository.TransactionEditorOptionsStore
import com.expensetracker.data.repository.TransactionFeedStore
import com.expensetracker.data.repository.TransactionFilterOptionsStore
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.billing.BillingClock
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.InvoicePeriod
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.TransactionDateRanges
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionSort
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
 * for the next page. Wallet, category, merchant, amount, sync-state, and date
 * filters plus the sort order are applied in SQL, so they stay correct across
 * pages and never require loading everything first. Filter options and the
 * review count are live repository flows.
 *
 * The default view is This month + Newest first; [clearFilters] is the
 * explicit "show everything" action and resets to All time + Newest first.
 */
@HiltViewModel
class TransactionsViewModel @Inject constructor(
    private val feedStore: TransactionFeedStore,
    private val filterOptionsStore: TransactionFilterOptionsStore,
    private val invoiceRepository: InvoiceRepository,
    private val billingClock: BillingClock,
    private val editorOptionsStore: TransactionEditorOptionsStore,
    private val reviewQueueStore: ReviewQueueStore,
    private val editor: TransactionEditor,
    private val manualAlerts: ManualTransactionAlertHook,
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

    private val today: LocalDate = billingClock.today()
    private val initialRange: DateRange =
        TransactionDateRanges.resolve(DateRangePreset.THIS_MONTH, today)
    private val initialFilter: TransactionFilter = TransactionFilter.ALL
        .withDateRange(initialRange.from, initialRange.toInclusive)
        .withSort(TransactionSort.NEWEST)

    private val _uiState = MutableStateFlow(
        TransactionsUiState(
            filter = initialFilter,
            preset = DateRangePreset.THIS_MONTH,
        ),
    )
    val uiState: StateFlow<TransactionsUiState> = _uiState.asStateFlow()

    private val query = MutableStateFlow(FeedQuery(initialFilter, PAGE_SIZE))

    /** Live profiles for invoice availability; no Room access in the ViewModel. */
    private var invoiceProfiles: List<InvoiceProfile> = emptyList()

    private var noticeSequence: Long = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    private val feedFlow = query.flatMapLatest { current ->
        combine(
            feedStore.observeTransactions(current.filter, current.limit),
            feedStore.observeTransactionCount(current.filter),
        ) { items, total ->
            // Format once per Room emission on the IO dispatcher, never while
            // scrolling. The sort decides whether date headers are on.
            FeedPage(
                items = items,
                total = total,
                feed = TransactionFeedFormatter.build(items, sort = current.filter.sort),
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
            filterOptionsStore.observeOptions()
                .flowOn(ioDispatcher)
                .catch { /* The sheet degrades to All-only options. */ }
                .collect { options ->
                    _uiState.update { it.copy(filterOptions = options) }
                }
        }
        viewModelScope.launch {
            // The invoice section is advisory; a profile read failure hides the
            // chips rather than breaking the feed.
            invoiceRepository.observeProfiles()
                .flowOn(ioDispatcher)
                .catch { emit(emptyList()) }
                .collect { profiles ->
                    invoiceProfiles = profiles
                    refreshInvoiceState()
                }
            // Editor pickers are live too: a profile/category created while
            // the screen is open must be selectable on the next save.
            editorOptionsStore.observeOptions()
                .flowOn(ioDispatcher)
                .catch { /* Keep the last good options; validation stays honest. */ }
                .collect { options ->
                    _uiState.update { it.copy(editorOptions = options) }
                }
        }
        viewModelScope.launch {
            // The banner is advisory, so a failed count must never blank the
            // feed or show a stale number: it falls back to zero.
            reviewQueueStore.observeCount()
                .flowOn(ioDispatcher)
                .catch { emit(0) }
                .collect { count ->
                    _uiState.update { it.copy(pendingReviewCount = count.coerceAtLeast(0)) }
                }
        }
        refreshInvoiceState()
    }

    fun loadMore() {
        val state = _uiState.value
        if (state.loading || state.loadingMore || !state.hasMore) return
        _uiState.update { it.copy(loadingMore = true) }
        query.update { it.copy(limit = it.limit + PAGE_SIZE) }
    }

    fun selectProfile(profile: ProfileFilter) {
        if (_uiState.value.filter.profile == profile) return
        applyFilter(_uiState.value.filter.withProfile(profile))
    }

    fun selectCategory(categoryId: String?) {
        val normalized = categoryId?.takeIf { it.isNotBlank() }
        if (_uiState.value.filter.categoryId == normalized) return
        applyFilter(_uiState.value.filter.withCategory(normalized))
    }

    fun selectMerchant(merchantId: String?) {
        val normalized = merchantId?.takeIf { it.isNotBlank() }
        if (_uiState.value.filter.merchantId == normalized) return
        applyFilter(_uiState.value.filter.withMerchant(normalized))
    }

    fun selectSyncState(syncState: OutboxState?) {
        if (_uiState.value.filter.syncState == syncState) return
        applyFilter(_uiState.value.filter.withSyncState(syncState))
    }

    /** Applying a range never swaps bounds; the sheet validates them first. */
    fun applyAmountRange(minMinor: Long?, maxMinor: Long?) {
        val min = minMinor?.takeIf { it >= 0 }
        val max = maxMinor?.takeIf { it >= 0 }
        if (_uiState.value.filter.minAmountMinor == min &&
            _uiState.value.filter.maxAmountMinor == max
        ) {
            return
        }
        applyFilter(_uiState.value.filter.withAmountRange(min, max))
    }

    /** Selecting an order applies immediately and resets pagination. */
    fun selectSort(sort: TransactionSort) {
        if (_uiState.value.filter.sort == sort) return
        applyFilter(_uiState.value.filter.withSort(sort))
    }

    /**
     * T14 entry point. Passing null clears the invoice window and returns to
     * the plain date range; T11 never computes the window itself.
     *
     * A window is only accepted for the profile that produced it, so a stale
     * callback cannot silently apply another card's statement to this feed.
     */
    fun selectInvoicePeriod(period: InvoicePeriod?) {
        val current = _uiState.value.filter
        if (period != null) {
            val selectedProfileId = (current.profile as? ProfileFilter.Selected)?.profileId
            if (period.profileId != selectedProfileId) return
        }
        val next = if (period == null) {
            current.withoutInvoicePeriod()
        } else {
            current.withInvoicePeriod(period)
        }
        if (next == current) return
        applyFilter(next)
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

    /**
     * The explicit "show everything" action: clears every narrowing filter and
     * returns to All time + Newest first.
     */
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
     * Persists a validated manual row, then runs best-effort post-save hooks.
     * The transaction and outbox row are committed together before anything
     * else: a notification or scheduling failure can never lose the entry.
     */
    fun saveManual(manual: ManualTransaction) {
        if (_uiState.value.savingCreate) return
        _uiState.update { it.copy(savingCreate = true) }
        viewModelScope.launch {
            try {
                val created = withContext(ioDispatcher) {
                    editor.createManualTransaction(manual)
                }
                _uiState.update {
                    it.copy(createCompletedSignal = it.createCompletedSignal + 1)
                }
                publishNotice("Transaction added and queued for sync.")

                // T13 hook. The row is already durable; notification failures
                // must never turn a successful save into an error.
                try {
                    withContext(ioDispatcher) { manualAlerts.onTransactionCreated(created) }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // Deliberately ignored: the daily budget pass still runs.
                }

                try {
                    withContext(ioDispatcher) { syncScheduler.scheduleNow() }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // The outbox row is PENDING; the periodic worker retries it.
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice("Could not add the transaction.", isError = true)
            } finally {
                _uiState.update { it.copy(savingCreate = false) }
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
        refreshInvoiceState()
    }

    /**
     * Recomputes the invoice section for the current profile selection and
     * today's bank-local date. Cheap and side-effect free: it only reads the
     * already-collected profile list.
     */
    private fun refreshInvoiceState() {
        val availability = InvoiceFilterResolver.resolve(
            profileFilter = _uiState.value.filter.profile,
            profiles = invoiceProfiles,
            today = billingClock.today(),
        )
        _uiState.update {
            it.copy(
                availableInvoicePeriods = availability.periods,
                invoiceFilterHint = availability.hint,
            )
        }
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
