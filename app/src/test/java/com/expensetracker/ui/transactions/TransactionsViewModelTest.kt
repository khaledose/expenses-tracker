package com.expensetracker.ui.transactions

import com.expensetracker.data.repository.InvoiceProfile
import com.expensetracker.data.repository.InvoiceRepository
import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.data.repository.TransactionEditorOptionsStore
import com.expensetracker.data.repository.ReviewDetail
import com.expensetracker.data.repository.ReviewQueueEntry
import com.expensetracker.data.repository.ReviewQueueStore
import com.expensetracker.data.repository.TransactionEditor
import com.expensetracker.data.repository.TransactionFeedStore
import com.expensetracker.data.repository.TransactionFilterOption
import com.expensetracker.data.repository.TransactionFilterOptions
import com.expensetracker.data.repository.TransactionFilterOptionsStore
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.billing.BillingClock
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.InvoicePeriod
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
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
    private lateinit var filterOptionsStore: FakeFilterOptionsStore
    private lateinit var invoiceRepository: FakeInvoiceRepository
    private lateinit var editorOptionsStore: FakeEditorOptionsStore
    private lateinit var reviewQueueStore: FakeReviewQueueStore
    private lateinit var editor: FakeTransactionEditor
    private lateinit var manualAlerts: FakeManualAlertHook
    private lateinit var syncScheduler: FakeSyncScheduler

    private val today = LocalDate.of(2026, 11, 26)

    @Before
    fun setUp() {
        feedStore = FakeTransactionFeedStore()
        filterOptionsStore = FakeFilterOptionsStore()
        invoiceRepository = FakeInvoiceRepository()
        editorOptionsStore = FakeEditorOptionsStore()
        reviewQueueStore = FakeReviewQueueStore()
        editor = FakeTransactionEditor()
        manualAlerts = FakeManualAlertHook()
        syncScheduler = FakeSyncScheduler()
    }

    private fun createViewModel(): TransactionsViewModel = TransactionsViewModel(
        feedStore = feedStore,
        filterOptionsStore = filterOptionsStore,
        invoiceRepository = invoiceRepository,
        billingClock = BillingClock { today },
        editorOptionsStore = editorOptionsStore,
        reviewQueueStore = reviewQueueStore,
        editor = editor,
        manualAlerts = manualAlerts,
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
    fun selectingAProfileFiltersInSql() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(profileId = "profile-cib"),
                item(profileId = "profile-hsbc"),
                item(profileId = null),
            )
            val viewModel = loadedViewModel()

            viewModel.selectProfile(ProfileFilter.Selected("profile-cib"))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(ProfileFilter.Selected("profile-cib"), state.filter.profile)
            assertEquals(listOf("profile-cib"), state.items.map { it.transaction.profileId })
            assertEquals(1, state.totalCount)
            assertTrue(state.isFiltered)
            assertEquals(TransactionsViewModel.PAGE_SIZE, feedStore.requestedLimits.last())
        }

    @Test
    fun unassignedProfileIsAFirstClassFilter() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(profileId = "profile-cib"),
                item(profileId = null),
                item(profileId = null),
            )
            val viewModel = loadedViewModel()

            viewModel.selectProfile(ProfileFilter.Unassigned)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(ProfileFilter.Unassigned, state.filter.profile)
            assertEquals(2, state.items.size)
            assertTrue(state.items.all { it.transaction.profileId == null })
        }

    @Test
    fun selectingACategoryFiltersInSql() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(categoryId = "cat-shopping"),
                item(categoryId = "cat-dining"),
                item(categoryId = null),
            )
            val viewModel = loadedViewModel()

            viewModel.selectCategory("cat-dining")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals("cat-dining", state.filter.categoryId)
            assertEquals(listOf("cat-dining"), state.items.map { it.transaction.categoryId })
            assertTrue(state.isFiltered)
        }

    @Test
    fun profileCategoryAndBankCombineIntoOneSqlFilter() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(bankId = "CIB", profileId = "p1", categoryId = "c1"),
                item(bankId = "CIB", profileId = "p1", categoryId = "c2"),
                item(bankId = "HSBC", profileId = "p1", categoryId = "c1"),
                item(bankId = "CIB", profileId = "p2", categoryId = "c1"),
            )
            val viewModel = loadedViewModel()

            viewModel.selectBank("CIB")
            viewModel.selectProfile(ProfileFilter.Selected("p1"))
            viewModel.selectCategory("c1")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(1, state.items.size)
            assertEquals(1, state.totalCount)
            assertEquals("p1", state.items.single().transaction.profileId)
            assertEquals("c1", state.items.single().transaction.categoryId)
        }

    @Test
    fun reviewCountDrivesTheBannerAndHidesAtZero() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            reviewQueueStore.count.value = 3

            val viewModel = loadedViewModel()
            assertEquals(3, viewModel.uiState.value.pendingReviewCount)
            assertTrue(viewModel.uiState.value.showReviewBanner)

            reviewQueueStore.count.value = 0
            advanceUntilIdle()

            assertEquals(0, viewModel.uiState.value.pendingReviewCount)
            assertFalse(viewModel.uiState.value.showReviewBanner)
        }

    @Test
    fun filterOptionsAreCollectedFromTheStore() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            filterOptionsStore.options.value = TransactionFilterOptions(
                banks = listOf(TransactionFilterOption("CIB", "CIB")),
                profiles = listOf(TransactionFilterOption("p1", "CIB 4017")),
                categories = listOf(TransactionFilterOption("c1", "Shopping")),
            )

            val state = loadedViewModel().uiState.value

            assertEquals(listOf("CIB"), state.filterOptions.banks.map { it.id })
            assertEquals("CIB 4017", state.filterOptions.profiles.single().label)
            assertEquals("Shopping", state.filterOptions.categories.single().label)
        }

    @Test
    fun invoicePeriodHookAppliesConcreteBillingDates() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(occurredOn = LocalDate.of(2026, 10, 25), profileId = "p1"),
                item(occurredOn = LocalDate.of(2026, 11, 10), profileId = "p1"),
                item(occurredOn = LocalDate.of(2026, 11, 25), profileId = "p1"),
            )
            val viewModel = loadedViewModel()
            val period = InvoicePeriod(
                profileId = "p1",
                label = "21 Oct - 20 Nov",
                from = LocalDate.of(2026, 10, 21),
                toInclusive = LocalDate.of(2026, 11, 20),
            )

            viewModel.selectProfile(ProfileFilter.Selected("p1"))
            viewModel.selectInvoicePeriod(period)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(period, state.filter.invoicePeriod)
            assertEquals(LocalDate.of(2026, 10, 21), state.filter.effectiveFrom)
            assertEquals(LocalDate.of(2026, 11, 20), state.filter.effectiveToInclusive)
            assertEquals(2, state.items.size)
            assertTrue(state.isFiltered)

            viewModel.selectInvoicePeriod(null)
            advanceUntilIdle()
            assertEquals(null, viewModel.uiState.value.filter.invoicePeriod)
        }

    @Test
    fun clearingFiltersResetsProfileCategoryAndInvoiceState() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()
            viewModel.selectProfile(ProfileFilter.Unassigned)
            viewModel.selectCategory("c1")
            viewModel.selectDatePreset(
                preset = DateRangePreset.THIS_MONTH,
                today = LocalDate.of(2026, 11, 25),
            )
            advanceUntilIdle()

            viewModel.clearFilters()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(ProfileFilter.All, state.filter.profile)
            assertNull(state.filter.categoryId)
            assertNull(state.filter.from)
            assertNull(state.filter.invoicePeriod)
            assertFalse(state.isFiltered)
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

    @Test
    fun invoiceFilterIsExplainedForAllProfilesAndUnassigned() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            assertEquals(InvoiceFilterHint.SelectCreditProfile, viewModel.uiState.value.invoiceFilterHint)
            assertTrue(viewModel.uiState.value.availableInvoicePeriods.isEmpty())

            viewModel.selectProfile(ProfileFilter.Unassigned)
            advanceUntilIdle()

            assertEquals(InvoiceFilterHint.Unassigned, viewModel.uiState.value.invoiceFilterHint)
            assertTrue(viewModel.uiState.value.availableInvoicePeriods.isEmpty())
        }

    @Test
    fun creditProfileWithDaysOffersCurrentAndPreviousCycles() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            invoiceRepository.profiles.value = listOf(
                InvoiceProfile(
                    id = "p1",
                    name = "CIB Credit",
                    type = ProfileType.CREDIT,
                    closingDate = LocalDate.of(2026, 11, 20),
                    dueDate = LocalDate.of(2026, 12, 15),
                ),
            )
            feedStore.items.value = listOf(
                item(occurredOn = LocalDate.of(2026, 10, 20), profileId = "p1"),
                item(occurredOn = LocalDate.of(2026, 10, 21), profileId = "p1"),
                item(occurredOn = LocalDate.of(2026, 11, 20), profileId = "p1"),
                item(occurredOn = LocalDate.of(2026, 11, 21), profileId = "p1"),
            )
            val viewModel = loadedViewModel()

            viewModel.selectProfile(ProfileFilter.Selected("p1"))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(2, state.availableInvoicePeriods.size)
            val current = state.availableInvoicePeriods[0]
            assertEquals(LocalDate.of(2026, 11, 21), current.from)
            assertEquals(LocalDate.of(2026, 12, 20), current.toInclusive)
            assertEquals(LocalDate.of(2027, 1, 15), current.dueDate)
            assertEquals("21 Nov 2026 - 20 Dec 2026", current.label)

            val previous = state.availableInvoicePeriods[1]
            assertEquals(LocalDate.of(2026, 10, 21), previous.from)
            assertEquals(LocalDate.of(2026, 11, 20), previous.toInclusive)
            assertEquals(LocalDate.of(2026, 12, 15), previous.dueDate)

            viewModel.selectInvoicePeriod(previous)
            advanceUntilIdle()

            val filtered = viewModel.uiState.value
            assertEquals(previous, filtered.filter.invoicePeriod)
            assertEquals(
                setOf(LocalDate.of(2026, 10, 21), LocalDate.of(2026, 11, 20)),
                filtered.items.map { it.transaction.occurredOn }.toSet(),
            )
            assertEquals(2, filtered.items.size)
            assertEquals(2, filtered.totalCount)
        }

    @Test
    fun nonCreditProfileAndMissingDaysExplainWhyInvoiceFilterIsUnavailable() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            invoiceRepository.profiles.value = listOf(
                InvoiceProfile(
                    id = "debit",
                    name = "HSBC Debit",
                    type = ProfileType.DEBIT,
                    closingDate = null,
                    dueDate = null,
                ),
                InvoiceProfile(
                    id = "credit",
                    name = "CIB Credit",
                    type = ProfileType.CREDIT,
                    closingDate = LocalDate.of(2026, 11, 20),
                    dueDate = null,
                ),
            )
            val viewModel = loadedViewModel()

            viewModel.selectProfile(ProfileFilter.Selected("debit"))
            advanceUntilIdle()
            assertEquals(
                InvoiceFilterHint.NotCredit("HSBC Debit"),
                viewModel.uiState.value.invoiceFilterHint,
            )
            assertTrue(viewModel.uiState.value.availableInvoicePeriods.isEmpty())

            viewModel.selectProfile(ProfileFilter.Selected("credit"))
            advanceUntilIdle()
            assertEquals(
                InvoiceFilterHint.SetupRequired(profileId = "credit", profileName = "CIB Credit"),
                viewModel.uiState.value.invoiceFilterHint,
            )
            assertTrue(viewModel.uiState.value.availableInvoicePeriods.isEmpty())
        }

    @Test
    fun aPeriodFromAnotherProfileIsIgnored() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            invoiceRepository.profiles.value = listOf(
                InvoiceProfile(
                    id = "p1",
                    name = "CIB Credit",
                    type = ProfileType.CREDIT,
                    closingDate = LocalDate.of(2026, 11, 20),
                    dueDate = LocalDate.of(2026, 12, 15),
                ),
            )
            val viewModel = loadedViewModel()
            viewModel.selectProfile(ProfileFilter.Selected("p1"))
            advanceUntilIdle()

            viewModel.selectInvoicePeriod(
                InvoicePeriod(
                    profileId = "p2",
                    label = "21 Oct - 20 Nov",
                    from = LocalDate.of(2026, 10, 21),
                    toInclusive = LocalDate.of(2026, 11, 20),
                ),
            )
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.filter.invoicePeriod)
        }

    @Test
    fun staleSelectedProfileHidesTheInvoiceSectionInsteadOfGuessing() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = loadedViewModel()

            viewModel.selectProfile(ProfileFilter.Selected("deleted-profile"))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.invoiceFilterHint)
            assertTrue(state.availableInvoicePeriods.isEmpty())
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
        profileId: String? = null,
        categoryId: String? = null,
    ): TransactionListItem = TransactionListItem(
        transaction = Transaction(
            id = UUID.randomUUID(),
            rawSmsId = 1L,
            bankId = bankId,
            profileId = profileId,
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
            categoryId = categoryId,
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
            all.filter {
                filter.matches(
                    bankId = it.transaction.bankId,
                    profileId = it.transaction.profileId,
                    categoryId = it.transaction.categoryId,
                    occurredOn = it.transaction.occurredOn,
                )
            }.take(limit)
        }
    }

    override fun observeTransactionCount(filter: TransactionFilter): Flow<Int> =
        items.map { all ->
            all.count {
                filter.matches(
                    bankId = it.transaction.bankId,
                    profileId = it.transaction.profileId,
                    categoryId = it.transaction.categoryId,
                    occurredOn = it.transaction.occurredOn,
                )
            }
        }

    override fun observeBankIds(): Flow<List<String>> = bankIds
}

private class FakeFilterOptionsStore : TransactionFilterOptionsStore {
    val options = MutableStateFlow(TransactionFilterOptions())

    override fun observeOptions(): Flow<TransactionFilterOptions> = options
}

private class FakeInvoiceRepository : InvoiceRepository {
    val profiles = MutableStateFlow<List<InvoiceProfile>>(emptyList())

    override fun observeProfiles(): Flow<List<InvoiceProfile>> = profiles

    override suspend fun listProfiles(): List<InvoiceProfile> = profiles.value
}

private class FakeEditorOptionsStore : TransactionEditorOptionsStore {
    override fun observeOptions(): Flow<TransactionEditorOptions> =
        MutableStateFlow(TransactionEditorOptions())
}

private class FakeReviewQueueStore : ReviewQueueStore {
    val count = MutableStateFlow(0)

    override fun observeQueue(): Flow<List<ReviewQueueEntry>> = MutableStateFlow(emptyList())

    override fun observeCount(): Flow<Int> = count

    override suspend fun loadDetail(reviewItemId: String): ReviewDetail? = null
}

private class FakeManualAlertHook : ManualTransactionAlertHook {
    var calls: Int = 0
    var lastTransaction: Transaction? = null

    override suspend fun onTransactionCreated(transaction: Transaction) {
        calls += 1
        lastTransaction = transaction
    }
}

private class FakeTransactionEditor : TransactionEditor {
    var result: Boolean = true
    var updateCalls: Int = 0
    var lastId: UUID? = null
    var lastEdit: TransactionEdit? = null

    override suspend fun createManualTransaction(
        manual: ManualTransaction,
        now: Instant,
    ): Transaction = throw UnsupportedOperationException("not used by this test file")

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
