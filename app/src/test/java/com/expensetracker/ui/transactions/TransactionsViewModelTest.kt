package com.expensetracker.ui.transactions

import com.expensetracker.data.repository.TransactionEditor
import com.expensetracker.data.repository.TransactionFeedStore
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.testing.MainDispatcherRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var feedStore: FakeTransactionFeedStore
    private lateinit var editor: FakeTransactionEditor
    private lateinit var syncScheduler: FakeSyncScheduler

    @Before
    fun setUp() {
        feedStore = FakeTransactionFeedStore()
        editor = FakeTransactionEditor()
        syncScheduler = FakeSyncScheduler()
    }

    private fun createViewModel(): TransactionsViewModel = TransactionsViewModel(
        feedStore = feedStore,
        editor = editor,
        syncScheduler = syncScheduler,
        ioDispatcher = mainDispatcherRule.testDispatcher,
    )

    private fun TestScope.loadedViewModel(): TransactionsViewModel {
        val viewModel = createViewModel()
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun firstPageIsLimitedAndReportsTheTotal() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = List(TransactionsViewModel.PAGE_SIZE + 30) { index ->
                item(occurredOn = LocalDate.of(2026, 11, 25))
            }

            val state = loadedViewModel().uiState.value

            assertEquals(TransactionsViewModel.PAGE_SIZE, state.items.size)
            assertEquals(TransactionsViewModel.PAGE_SIZE + 30, state.totalCount)
            assertTrue(state.hasMore)
            assertFalse(state.loading)
            assertEquals(TransactionsViewModel.PAGE_SIZE, feedStore.requestedLimits.last())
        }

    @Test
    fun loadMoreGrowsThePageUntilEverythingIsShown() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = List(TransactionsViewModel.PAGE_SIZE + 10) { index ->
                item(occurredOn = LocalDate.of(2026, 11, 25))
            }
            val viewModel = loadedViewModel()

            viewModel.loadMore()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(TransactionsViewModel.PAGE_SIZE * 2, feedStore.requestedLimits.last())
            assertEquals(TransactionsViewModel.PAGE_SIZE + 10, state.items.size)
            assertFalse(state.hasMore)
            assertFalse(state.loadingMore)
        }

    @Test
    fun loadMoreDoesNothingWhenTheEndIsReached() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(item())
            val viewModel = loadedViewModel()

            viewModel.loadMore()
            advanceUntilIdle()

            assertEquals(listOf(TransactionsViewModel.PAGE_SIZE), feedStore.requestedLimits)
        }

    @Test
    fun selectingABankFiltersInSqlAndResetsThePage() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(bankId = "CIB"),
                item(bankId = "HSBC"),
                item(bankId = "CIB"),
            )
            feedStore.bankIds.value = listOf("CIB", "HSBC")
            val viewModel = loadedViewModel()

            viewModel.selectBank("HSBC")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals("HSBC", state.filter.bankId)
            assertEquals(listOf("HSBC"), state.items.map { it.transaction.bankId })
            assertEquals(1, state.totalCount)
            assertEquals(TransactionsViewModel.PAGE_SIZE, feedStore.requestedLimits.last())
        }

    @Test
    fun selectingThisMonthUsesTheBankLocalCalendar() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(occurredOn = LocalDate.of(2026, 10, 31)),
                item(occurredOn = LocalDate.of(2026, 11, 1)),
                item(occurredOn = LocalDate.of(2026, 11, 25)),
            )
            val viewModel = loadedViewModel()

            viewModel.selectDatePreset(
                preset = DateRangePreset.THIS_MONTH,
                today = LocalDate.of(2026, 11, 25),
            )
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(LocalDate.of(2026, 11, 1), state.filter.from)
            assertEquals(LocalDate.of(2026, 11, 25), state.filter.toInclusive)
            assertEquals(2, state.items.size)
            assertTrue(state.isFiltered)
        }

    @Test
    fun customRangeIsNormalizedWhenReversed() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.selectDatePreset(
                preset = DateRangePreset.CUSTOM,
                custom = DateRange(
                    from = LocalDate.of(2026, 11, 25),
                    toInclusive = LocalDate.of(2026, 11, 1),
                ),
            )
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(LocalDate.of(2026, 11, 1), state.filter.from)
            assertEquals(LocalDate.of(2026, 11, 25), state.filter.toInclusive)
            assertEquals(DateRangePreset.CUSTOM, state.preset)
        }

    @Test
    fun clearFiltersRestoresTheFullFeed() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(item(bankId = "CIB"), item(bankId = "HSBC"))
            val viewModel = loadedViewModel()
            viewModel.selectBank("CIB")
            advanceUntilIdle()

            viewModel.clearFilters()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.filter.bankId)
            assertNull(state.filter.from)
            assertEquals(DateRangePreset.ALL_TIME, state.preset)
            assertEquals(2, state.items.size)
        }

    @Test
    fun saveEditDelegatesThenQueuesASync() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            val edit = edit()

            viewModel.saveEdit(UUID.randomUUID(), edit)
            advanceUntilIdle()

            assertEquals(1, editor.updateCalls)
            assertEquals(edit, editor.lastEdit)
            assertFalse(viewModel.uiState.value.savingEdit)
            assertEquals("Transaction updated and queued for sync.", viewModel.uiState.value.notice?.message)
            assertEquals(1, syncScheduler.scheduleNowCalls)
        }

    @Test
    fun saveEditOnAMissingRowPublishesAnError() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            editor.result = false
            val viewModel = loadedViewModel()

            viewModel.saveEdit(UUID.randomUUID(), edit())
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.savingEdit)
            assertTrue(state.notice?.isError == true)
            assertEquals(0, syncScheduler.scheduleNowCalls)
        }

    @Test
    fun syncNowDelegatesToScheduler() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.syncNow()
            advanceUntilIdle()

            assertEquals(1, syncScheduler.scheduleNowCalls)
            assertFalse(viewModel.uiState.value.syncBusy)
        }

    @Test
    fun dismissNoticeClearsOnlyTheMatchingNotice() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            viewModel.saveEdit(UUID.randomUUID(), edit())
            advanceUntilIdle()

            val notice = requireNotNull(viewModel.uiState.value.notice)
            viewModel.dismissNotice(notice.id + 1)
            assertNotNull(viewModel.uiState.value.notice)

            viewModel.dismissNotice(notice.id)
            assertNull(viewModel.uiState.value.notice)
        }

    @Test
    fun feedIsPrecomputedFromTheSameItems() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(occurredOn = LocalDate.of(2026, 11, 25)),
                item(occurredOn = LocalDate.of(2026, 11, 24)),
            )

            val state = loadedViewModel().uiState.value

            assertEquals(4, state.feed.size)
            assertTrue(state.feed[0] is TransactionFeedEntry.DateHeader)
            assertEquals(
                "row-${state.items[0].transaction.id}",
                state.feed[1].key,
            )
            assertEquals("Flash Technolog", (state.feed[1] as TransactionFeedEntry.Row).display.merchant)
        }

    private fun edit(): TransactionEdit = TransactionEdit(
        amountMinor = 8721,
        currency = "EGP",
        direction = Direction.DEBIT,
        occurredOn = LocalDate.of(2026, 11, 25),
        occurredTime = LocalTime.of(11, 2),
        merchant = "Flash Technolog",
        category = Category.SHOPPING,
        instrumentType = InstrumentType.CREDIT_CARD,
        instrumentLast4 = "4017",
        reference = null,
    )

    private fun item(
        bankId: String = "CIB",
        occurredOn: LocalDate = LocalDate.of(2026, 11, 25),
    ): TransactionListItem = TransactionListItem(
        transaction = Transaction(
            id = UUID.randomUUID(),
            rawSmsId = 1L,
            bankId = bankId,
            occurredAt = occurredOn.atTime(9, 2).toInstant(java.time.ZoneOffset.UTC),
            occurredOn = occurredOn,
            occurredTime = LocalTime.of(11, 2),
            timePrecision = TimePrecision.EXACT,
            receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
            amountMinor = 8721,
            currency = "EGP",
            direction = Direction.DEBIT,
            merchant = "Flash Technolog",
            merchantNormalized = "FLASH TECHNOLOG",
            category = Category.SHOPPING,
            channel = Channel.CARD,
            instrumentType = InstrumentType.CREDIT_CARD,
            instrumentLast4 = "4017",
            reference = null,
            parseStatus = ParseStatus.PARSED,
            confidence = 0.75,
            parserMode = ParserMode.RULES,
            parserVersion = "rules-1",
            llmProvider = null,
            llmModel = null,
            promptVersion = null,
            serverId = null,
            createdAt = Instant.parse("2026-11-25T09:05:00Z"),
            updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
        ),
        sender = bankId,
        syncState = OutboxState.PENDING,
        syncAttemptCount = 0,
        syncLastError = null,
        syncNextAttemptAt = null,
    )
}

private class FakeTransactionFeedStore : TransactionFeedStore {
    val items = MutableStateFlow<List<TransactionListItem>>(emptyList())
    val bankIds = MutableStateFlow<List<String>>(emptyList())
    val requestedLimits = mutableListOf<Int>()
    val requestedFilters = mutableListOf<TransactionFilter>()

    override fun observeTransactions(
        filter: TransactionFilter,
        limit: Int,
    ): Flow<List<TransactionListItem>> {
        requestedFilters += filter
        requestedLimits += limit
        return items.map { all ->
            all.filter { filter.matches(it.transaction.bankId, it.transaction.occurredOn) }
                .take(limit)
        }
    }

    override fun observeTransactionCount(filter: TransactionFilter): Flow<Int> =
        items.map { all ->
            all.count { filter.matches(it.transaction.bankId, it.transaction.occurredOn) }
        }

    override fun observeBankIds(): Flow<List<String>> = bankIds
}

private class FakeTransactionEditor : TransactionEditor {
    var result: Boolean = true
    var updateCalls: Int = 0
    var lastId: UUID? = null
    var lastEdit: TransactionEdit? = null

    override suspend fun updateTransaction(
        id: UUID,
        edit: TransactionEdit,
        now: Instant,
    ): Boolean {
        updateCalls += 1
        lastId = id
        lastEdit = edit
        return result
    }
}

private class FakeSyncScheduler : SyncScheduler {
    var scheduleNowCalls: Int = 0

    override suspend fun scheduleNow() {
        scheduleNowCalls += 1
    }

    override fun ensurePeriodic() = Unit
}
