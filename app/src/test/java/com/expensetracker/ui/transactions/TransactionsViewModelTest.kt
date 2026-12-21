package com.expensetracker.ui.transactions

import com.expensetracker.data.repository.InvoiceProfile
import com.expensetracker.data.repository.InvoiceRepository
import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.data.repository.TransactionEditorOptionsStore
import com.expensetracker.data.repository.TransactionEditor
import com.expensetracker.data.repository.TransactionFeedStore
import com.expensetracker.data.repository.TransactionFilterOption
import com.expensetracker.data.repository.TransactionFilterOptions
import com.expensetracker.data.repository.TransactionFilterOptionsStore
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.billing.BillingClock
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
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
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionSort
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

    /**
     * Regression: an approved or imported row often carries a bank date from
     * an earlier month. The first view must show it without the user changing
     * a filter, otherwise a just-parsed transaction looks lost.
     */
    @Test
    fun defaultViewShowsEveryDateNewestFirst() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(occurredOn = LocalDate.of(2026, 10, 31)),
                item(occurredOn = LocalDate.of(2026, 11, 2)),
                item(occurredOn = LocalDate.of(2026, 11, 25)),
            )

            val state = loadedViewModel().uiState.value

            assertEquals(DateRangePreset.ALL_TIME, state.preset)
            assertNull(state.filter.from)
            assertNull(state.filter.toInclusive)
            assertEquals(TransactionSort.NEWEST, state.filter.sort)
            assertEquals(3, state.items.size)
            assertEquals(3, state.totalCount)
            assertFalse(state.isFiltered)
        }

    @Test
    fun selectingAMerchantFiltersInSqlAndResetsThePage() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(merchantId = "m-flash"),
                item(merchantId = "m-uber"),
                item(merchantId = "m-flash"),
            )
            val viewModel = loadedViewModel()

            viewModel.selectMerchant("m-uber")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals("m-uber", state.filter.merchantId)
            assertEquals(listOf("m-uber"), state.items.map { it.transaction.merchantId })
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
    fun selectingASyncStateFiltersOnTheOutboxState() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(syncState = OutboxState.PENDING),
                item(syncState = OutboxState.SYNCED),
                item(syncState = OutboxState.BLOCKED),
            )
            val viewModel = loadedViewModel()

            viewModel.selectSyncState(OutboxState.BLOCKED)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(OutboxState.BLOCKED, state.filter.syncState)
            assertEquals(listOf(OutboxState.BLOCKED), state.items.map { it.syncState })
            assertEquals(1, state.totalCount)

            viewModel.selectSyncState(null)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.filter.syncState)
            assertEquals(3, viewModel.uiState.value.items.size)
        }

    @Test
    fun applyingAnAmountRangeFiltersEgpRowsAndClearsWithNulls() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = listOf(
                item(amountMinor = 1_000),
                item(amountMinor = 5_000),
                item(amountMinor = 9_000),
                item(amountMinor = 5_000, currency = "USD"),
            )
            val viewModel = loadedViewModel()

            viewModel.applyAmountRange(4_000, 6_000)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(4_000L, state.filter.minAmountMinor)
            assertEquals(6_000L, state.filter.maxAmountMinor)
            assertEquals(listOf(5_000L), state.items.map { it.transaction.amountMinor })
            assertTrue(state.isFiltered)

            viewModel.applyAmountRange(null, null)
            advanceUntilIdle()

            val cleared = viewModel.uiState.value
            assertNull(cleared.filter.minAmountMinor)
            assertFalse(cleared.filter.hasAmountRange)
            assertEquals(4, cleared.items.size)
        }

    @Test
    fun selectingASortAppliesImmediatelyAndResetsThePage() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            feedStore.items.value = List(TransactionsViewModel.PAGE_SIZE + 10) { index ->
                item(
                    occurredOn = LocalDate.of(2026, 11, 1).plusDays((index % 20).toLong()),
                    amountMinor = (index + 1).toLong() * 100,
                )
            }
            val viewModel = loadedViewModel()
            viewModel.loadMore()
            advanceUntilIdle()
            assertEquals(TransactionsViewModel.PAGE_SIZE * 2, feedStore.requestedLimits.last())

            viewModel.selectSort(TransactionSort.AMOUNT_DESC)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(TransactionSort.AMOUNT_DESC, state.sort)
            assertEquals(TransactionsViewModel.PAGE_SIZE, feedStore.requestedLimits.last())
            assertEquals(
                state.items.map { it.transaction.amountMinor }.sortedDescending(),
                state.items.map { it.transaction.amountMinor },
            )
            assertTrue(state.feed.all { it is TransactionFeedEntry.Row })
        }

    @Test
    fun filterOptionsAreCollectedFromTheStore() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            filterOptionsStore.options.value = TransactionFilterOptions(
                profiles = listOf(TransactionFilterOption("p1", "CIB 4017")),
                categories = listOf(
                    TransactionFilterOption("c1", "Shopping", iconKey = "bag", colorHex = "#4CAF50"),
                ),
                merchants = listOf(TransactionFilterOption("m1", "Uber")),
            )

            val state = loadedViewModel().uiState.value

            assertEquals("CIB 4017", state.filterOptions.profiles.single().label)
            assertEquals("Shopping", state.filterOptions.categories.single().label)
            assertEquals("bag", state.filterOptions.categories.single().iconKey)
            assertEquals("#4CAF50", state.filterOptions.categories.single().colorHex)
            assertEquals("Uber", state.filterOptions.merchants.single().label)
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
            feedStore.items.value = listOf(
                item(merchantId = "m-flash", occurredOn = LocalDate.of(2026, 10, 2)),
                item(merchantId = "m-uber", occurredOn = LocalDate.of(2026, 11, 25)),
            )
            val viewModel = loadedViewModel()
            viewModel.selectMerchant("m-flash")
            viewModel.selectCategory("c1")
            viewModel.applyAmountRange(1_000, 5_000)
            viewModel.selectSyncState(OutboxState.PENDING)
            viewModel.selectSort(TransactionSort.AMOUNT_DESC)
            advanceUntilIdle()

            viewModel.clearFilters()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.filter.merchantId)
            assertNull(state.filter.categoryId)
            assertNull(state.filter.from)
            assertNull(state.filter.minAmountMinor)
            assertNull(state.filter.syncState)
            assertEquals(TransactionSort.NEWEST, state.filter.sort)
            assertEquals(DateRangePreset.ALL_TIME, state.preset)
            assertFalse(state.isFiltered)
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
                    billingStartDay = 21,
                    billingCycleDays = 31,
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
            assertEquals(LocalDate.of(2026, 12, 21), current.toInclusive)
            assertEquals(LocalDate.of(2026, 12, 21), current.dueDate)
            assertEquals("21 Nov 2026 - 21 Dec 2026", current.label)

            val previous = state.availableInvoicePeriods[1]
            assertEquals(LocalDate.of(2026, 10, 21), previous.from)
            assertEquals(LocalDate.of(2026, 11, 20), previous.toInclusive)
            assertEquals(LocalDate.of(2026, 11, 20), previous.dueDate)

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
    fun nonCreditProfileAndMissingCycleInputsExplainWhyInvoiceFilterIsUnavailable() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            invoiceRepository.profiles.value = listOf(
                InvoiceProfile(
                    id = "debit",
                    name = "HSBC Debit",
                    type = ProfileType.DEBIT,
                    billingStartDay = null,
                    billingCycleDays = null,
                ),
                InvoiceProfile(
                    id = "credit",
                    name = "CIB Credit",
                    type = ProfileType.CREDIT,
                    billingStartDay = 21,
                    billingCycleDays = null,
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
                    billingStartDay = 21,
                    billingCycleDays = 31,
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

    /**
     * Regression: the editor options used to be collected in the same
     * coroutine as the never-completing invoice-profiles flow, so the pickers
     * stayed empty for the whole session.
     */
    @Test
    fun editorPickerOptionsReachTheStateWhileInvoiceProfilesKeepEmitting() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            editorOptionsStore.options.value = TransactionEditorOptions(
                profiles = listOf(
                    Profile(
                        id = "cash-1",
                        groupId = "group-cash",
                        type = ProfileType.CASH,
                        name = "Cash wallet",
                        bankId = null,
                        last4 = null,
                        billingStartDay = null,
                        billingCycleDays = null,
                        autoCreated = false,
                        needsSetup = false,
                        createdAt = Instant.parse("2026-11-01T00:00:00Z"),
                        updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
                    ),
                ),
                categories = listOf(
                    CategoryRecord(
                        id = "cat-groceries",
                        systemKey = Category.GROCERIES.name,
                        name = "Groceries",
                        icon = "cart",
                        color = "#006B57",
                        createdAt = Instant.parse("2026-11-01T00:00:00Z"),
                        updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
                    ),
                ),
            )

            val viewModel = loadedViewModel()

            val state = viewModel.uiState.value
            assertEquals(1, state.editorOptions.categories.size)
            assertEquals("Groceries", state.editorOptions.categories.single().name)
            assertEquals("cash-1", state.editorOptions.cashProfileId)

            // A fresh invoice emission must not starve the pickers any more.
            invoiceRepository.profiles.value = listOf(
                InvoiceProfile(
                    id = "card-1",
                    name = "Visa",
                    type = ProfileType.CREDIT,
                    billingStartDay = 21,
                    billingCycleDays = 30,
                ),
            )
            advanceUntilIdle()

            assertEquals(1, viewModel.uiState.value.editorOptions.categories.size)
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
        merchantId: String? = null,
        merchant: String? = "Flash Technolog",
        merchantName: String? = null,
        merchantAlias: String? = null,
        amountMinor: Long = 8721,
        currency: String = "EGP",
        syncState: OutboxState? = OutboxState.PENDING,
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
            amountMinor = amountMinor,
            currency = currency,
            direction = Direction.DEBIT,
            merchant = merchant,
            merchantNormalized = merchant?.uppercase(),
            merchantId = merchantId,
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
        syncState = syncState,
        syncAttemptCount = 0,
        syncLastError = null,
        syncNextAttemptAt = null,
        merchantName = merchantName,
        merchantAlias = merchantAlias,
    )
}

private class FakeTransactionFeedStore : TransactionFeedStore {
    val items = MutableStateFlow<List<TransactionListItem>>(emptyList())
    val requestedLimits = mutableListOf<Int>()
    val requestedFilters = mutableListOf<TransactionFilter>()

    override fun observeTransactions(
        filter: TransactionFilter,
        limit: Int,
    ): Flow<List<TransactionListItem>> {
        requestedFilters += filter
        requestedLimits += limit
        return items.map { all ->
            all.filter { matches(filter, it) }
                .sortedWith(comparatorFor(filter.sort))
                .take(limit)
        }
    }

    override fun observeTransactionCount(filter: TransactionFilter): Flow<Int> =
        items.map { all -> all.count { matches(filter, it) } }

    private fun matches(filter: TransactionFilter, item: TransactionListItem): Boolean =
        filter.matches(
            profileId = item.transaction.profileId,
            categoryId = item.transaction.categoryId,
            merchantId = item.transaction.merchantId,
            amountMinor = item.transaction.amountMinor,
            currency = item.transaction.currency,
            syncState = item.syncState,
            occurredOn = item.transaction.occurredOn,
        )

    private fun comparatorFor(
        sort: TransactionSort,
    ): Comparator<TransactionListItem> {
        val byDateDesc =
            compareByDescending<TransactionListItem> { it.transaction.occurredAt }
                .thenByDescending { it.transaction.id }
        return when (sort) {
            TransactionSort.NEWEST -> byDateDesc
            TransactionSort.OLDEST ->
                compareBy<TransactionListItem> { it.transaction.occurredAt }
                    .thenByDescending { it.transaction.id }

            TransactionSort.AMOUNT_DESC ->
                compareByDescending<TransactionListItem> { it.transaction.amountMinor }
                    .then(byDateDesc)

            TransactionSort.AMOUNT_ASC ->
                compareBy<TransactionListItem> { it.transaction.amountMinor }
                    .then(byDateDesc)

            TransactionSort.MERCHANT_ASC ->
                compareBy<TransactionListItem> { item ->
                    (item.merchantAlias?.takeIf { it.isNotBlank() }
                        ?: item.transaction.merchant
                        ?: item.merchantName
                        ?: "").lowercase()
                }.then(byDateDesc)
        }
    }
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
    val options = MutableStateFlow(TransactionEditorOptions())

    override fun observeOptions(): Flow<TransactionEditorOptions> = options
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
