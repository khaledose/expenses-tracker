package com.expensetracker.ui.transactions

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.data.repository.TransactionFilterOption
import com.expensetracker.data.repository.TransactionFilterOptions
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.InvoicePeriod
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
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.domain.model.TransactionSort
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose coverage for the v5 Transactions feed: the Needs Review banner, the
 * repository-driven filter sheet, row origin/profile/category rendering, the
 * removable chips, empty/loading states, and the review queue/detail back stack.
 * Screens are hosted with fake state/callbacks; no Hilt is involved.
 */
class TransactionsScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 11, 25)

    // --- Needs Review banner ------------------------------------------------

    @Test
    fun reviewBannerShowsThePendingCountAndOpensTheQueue() {
        var opened = false
        setFeed(
            state = feedState(
                pendingReviewCount = 3,
                items = listOf(item(profileName = "CIB 4017")),
            ),
            onOpenReviewQueue = { opened = true },
        )

        composeRule.onNodeWithTag("transactions_review_banner").assertIsDisplayed()
        composeRule.onNodeWithText("3 messages need review").assertIsDisplayed()

        composeRule.onNodeWithTag("transactions_review_banner").performClick()
        assertTrue(opened)
    }

    @Test
    fun reviewBannerIsHiddenAtZero() {
        setFeed(state = feedState(pendingReviewCount = 0, items = listOf(item())))

        composeRule.onNodeWithTag("transactions_review_banner").assertDoesNotExist()
        composeRule.onNodeWithText("1 message needs review").assertDoesNotExist()
    }

    @Test
    fun reviewBannerUsesSingularCopyForOneItem() {
        setFeed(state = feedState(pendingReviewCount = 1, items = listOf(item())))

        composeRule.onNodeWithText("1 message needs review").assertIsDisplayed()
    }

    // --- Rows ---------------------------------------------------------------

    @Test
    fun rowsRenderCategoryProfileAndOriginForSmsAndManual() {
        val sms = item(profileName = "CIB 4017", categoryName = "Shopping")
        val manual = item(
            origin = TransactionOrigin.MANUAL,
            bankId = null,
            profileName = "Cash",
            categoryName = "Dining",
            category = Category.DINING,
            merchant = null,
        )
        setFeed(state = feedState(items = listOf(sms, manual)))

        composeRule.onNodeWithTag("transaction_${sms.transaction.id}")
            .assertTextContains("Shopping · CIB 4017 · SMS")
        composeRule.onNodeWithTag("transaction_${manual.transaction.id}")
            .assertTextContains("Dining · Cash · Manual")
        // Manual rows with no merchant fall back to the category name.
        composeRule.onNodeWithText("Dining").assertIsDisplayed()
    }

    @Test
    fun unassignedProfileRendersAsAFirstClassLabel() {
        setFeed(state = feedState(items = listOf(item(profileName = null))))

        composeRule.onNodeWithText("Shopping · Unassigned · SMS").assertIsDisplayed()
    }

    // --- Transaction editor -------------------------------------------------

    @Test
    fun theEditFormShowsTypeAndWalletWithoutInstrumentControls() {
        var saved: TransactionEdit? = null
        val base = item(profileName = "CIB 4017")
        val original = base.transaction.copy(
            direction = Direction.CREDIT,
            profileId = "cash",
            categoryId = "cat-shopping",
        )
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionEditScreen(
                    item = base.copy(transaction = original),
                    options = editorOptions(),
                    saving = false,
                    onDismiss = {},
                    onSave = { saved = it },
                )
            }
        }

        composeRule.onNodeWithText("Type").assertIsDisplayed()
        composeRule.onNodeWithText("Wallet").assertIsDisplayed()
        composeRule.onNodeWithText("Profile").assertDoesNotExist()
        composeRule.onNodeWithTag("edit_reference").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edit_notes").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edit_last4").assertDoesNotExist()
        composeRule.onNodeWithTag("edit_instrument_credit_card").assertDoesNotExist()

        composeRule.onNodeWithTag("edit_save").performClick()

        val edit = requireNotNull(saved)
        assertEquals("an untouched CREDIT row stays Income", Direction.CREDIT, edit.direction)
        assertEquals("instrument provenance survives the edit", InstrumentType.CREDIT_CARD, edit.instrumentType)
        assertEquals("last4 provenance survives the edit", "4017", edit.instrumentLast4)
    }

    // --- States -------------------------------------------------------------

    @Test
    fun loadingStateShowsProgressWithoutAnEmptyState() {
        setFeed(state = TransactionsUiState(loading = true, pendingReviewCount = 0))

        composeRule.onNodeWithTag("transactions_empty").assertDoesNotExist()
    }

    @Test
    fun emptyStateIsExplicit() {
        setFeed(state = TransactionsUiState(loading = false, pendingReviewCount = 0))

        composeRule.onNodeWithTag("transactions_empty").assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.EMPTY_TITLE).assertIsDisplayed()
    }

    @Test
    fun filteredEmptyStateOffersClearingTheFilters() {
        var cleared = false
        setFeed(
            state = feedState(
                filter = TransactionFilter(profile = ProfileFilter.Unassigned),
                items = emptyList(),
            ),
            onClearFilters = { cleared = true },
        )

        composeRule.onNodeWithText(TransactionsText.EMPTY_FILTERED_TITLE).assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.CLEAR_FILTERS).performClick()
        assertTrue(cleared)
    }

    @Test
    fun defaultMonthEmptyStateReadsAsTheNormalView() {
        setFeed(
            state = feedState(
                items = emptyList(),
                filter = TransactionFilter(
                    from = LocalDate.of(2026, 11, 1),
                    toInclusive = today,
                ),
                preset = DateRangePreset.THIS_MONTH,
            ),
        )

        composeRule.onNodeWithTag("transactions_empty").assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.EMPTY_FILTERED_TITLE).assertDoesNotExist()
        composeRule.onNodeWithTag("transactions_summary")
            .assertTextContains(TransactionsText.defaultMonthCountLabel(0))
        composeRule.onNodeWithTag("transactions_filter_badge").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_active_date").assertDoesNotExist()
    }

    // --- Active chips -------------------------------------------------------

    @Test
    fun activeFilterChipsAreRemovable() {
        var profile: ProfileFilter? = null
        var category: String? = "unset"
        var merchant: String? = "unset"
        var syncState: OutboxState? = OutboxState.PENDING
        var clearedAmount = false
        var preset: DateRangePreset? = null

        setFeed(
            state = feedState(
                items = listOf(item()),
                filter = TransactionFilter(
                    profile = ProfileFilter.Selected("p1"),
                    categoryId = "c1",
                    merchantId = "m2",
                    minAmountMinor = 5_000,
                    maxAmountMinor = 50_000,
                    syncState = OutboxState.PENDING,
                    from = LocalDate.of(2026, 11, 1),
                    toInclusive = today,
                ),
                filterOptions = options(),
            ),
            onSelectProfile = { profile = it },
            onSelectCategory = { category = it },
            onSelectMerchant = { merchant = it },
            onSelectSyncState = { syncState = it },
            onApplyAmountRange = { min, max -> if (min == null && max == null) clearedAmount = true },
            onSelectDatePreset = { p, _ -> preset = p },
        )

        composeRule.onNodeWithTag("filter_active_profile").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_active_category").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_active_merchant").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("filter_active_amount").performScrollTo()
            .assertTextContains("Amount: EGP 50.00 - EGP 500.00")
        composeRule.onNodeWithTag("filter_active_sync").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("filter_active_bank").assertDoesNotExist()

        // The chips live in a horizontally scrolling row. Invoke their click
        // semantics directly so the assertion targets the removal callbacks
        // rather than the scroll container's gesture handling.
        listOf(
            "filter_active_profile",
            "filter_active_category",
            "filter_active_merchant",
            "filter_active_amount",
            "filter_active_sync",
            "filter_active_date",
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag)
                .performSemanticsAction(SemanticsActions.OnClick)
        }

        assertEquals(ProfileFilter.All, profile)
        assertEquals(null, category)
        assertEquals(null, merchant)
        assertEquals(null, syncState)
        assertTrue(clearedAmount)
        assertEquals(DateRangePreset.ALL_TIME, preset)
    }

    @Test
    fun theSummaryLineExposesSortAndAppliesTheChoice() {
        var selected: TransactionSort? = null
        setFeed(
            state = feedState(items = listOf(item())),
            onSelectSort = { selected = it },
        )

        composeRule.onNodeWithTag("transactions_summary").assertIsDisplayed()
        composeRule.onNodeWithTag("transactions_sort")
            .assertTextContains("Newest first")
            .performClick()
        composeRule.onNodeWithTag("transactions_sort_amount_desc")
            .assertIsDisplayed()
            .performClick()

        assertEquals(TransactionSort.AMOUNT_DESC, selected)
    }

    @Test
    fun invoicePeriodChipShowsTheBillingLabelAndClears() {
        var clearedPeriod = false
        val period = InvoicePeriod(
            profileId = "p1",
            label = "21 Oct - 20 Nov",
            from = LocalDate.of(2026, 10, 21),
            toInclusive = LocalDate.of(2026, 11, 20),
        )

        setFeed(
            state = feedState(
                items = listOf(item()),
                filter = TransactionFilter(
                    profile = ProfileFilter.Selected("p1"),
                    invoicePeriod = period,
                ),
                filterOptions = options(),
            ),
            onSelectInvoicePeriod = { if (it == null) clearedPeriod = true },
        )

        composeRule.onNodeWithTag("filter_active_invoice")
            .assertTextContains("Invoice period: 21 Oct - 20 Nov")
        composeRule.onNodeWithTag("filter_active_invoice").performClick()
        assertTrue(clearedPeriod)
    }

    // --- Filter sheet -------------------------------------------------------

    @Test
    fun filterSheetIsAnOrganizedDecisionListWithPickerRows() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionFilterSheetContent(
                    state = feedState(items = listOf(item()), filterOptions = options()),
                    actions = TransactionsActions(),
                    onDone = {},
                )
            }
        }

        composeRule.onNodeWithText(TransactionsText.FILTERS_TITLE).assertIsDisplayed()
        // Section order: Sort, Period, Wallet, Category, Merchant, Amount,
        // Sync status.
        composeRule.onNodeWithText(TransactionsText.SORT_SECTION).assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.PERIOD_SECTION).assertIsDisplayed()
        composeRule.onNodeWithTag("filter_wallet_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.WALLET_SECTION).performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.CATEGORY_SECTION).performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.MERCHANT_SECTION).performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.AMOUNT_SECTION).performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(TransactionsText.SYNC_SECTION).performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("filter_sync_blocked").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("filter_period_last_3_months").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_bank_all").assertDoesNotExist()
    }

    @Test
    fun walletCategoryAndMerchantPickersApplyOnSelection() {
        var profile: ProfileFilter? = null
        var category: String? = null
        var merchant: String? = null

        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionFilterSheetContent(
                    state = feedState(items = listOf(item()), filterOptions = options()),
                    actions = TransactionsActions(
                        selectProfile = { profile = it },
                        selectCategory = { category = it },
                        selectMerchant = { merchant = it },
                    ),
                    onDone = {},
                )
            }
        }

        composeRule.onNodeWithTag("filter_wallet_row").performScrollTo().performClick()
        composeRule.onNodeWithTag("filter_profile_p1").assertIsDisplayed().performClick()
        assertEquals(ProfileFilter.Selected("p1"), profile)

        composeRule.onNodeWithTag("filter_category_row").performScrollTo().performClick()
        composeRule.onNodeWithTag("filter_category_c1").assertIsDisplayed().performClick()
        assertEquals("c1", category)

        composeRule.onNodeWithTag("filter_merchant_row").performScrollTo().performClick()
        composeRule.onNodeWithTag("filter_merchant_m2").assertIsDisplayed().performClick()
        assertEquals("m2", merchant)
    }

    @Test
    fun merchantPickerSearchNarrowsTheList() {
        var merchant: String? = null

        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionFilterSheetContent(
                    state = feedState(items = listOf(item()), filterOptions = options()),
                    actions = TransactionsActions(selectMerchant = { merchant = it }),
                    onDone = {},
                )
            }
        }

        composeRule.onNodeWithTag("filter_merchant_row").performScrollTo().performClick()
        composeRule.onNodeWithTag("filter_merchant_search").performTextInput("ub")
        composeRule.onNodeWithTag("filter_merchant_m1").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_merchant_m2").assertIsDisplayed().performClick()
        assertEquals("m2", merchant)
    }

    @Test
    fun sortPickerAndSheetSortRowUseTheSameFiveOptions() {
        var selected: TransactionSort? = null

        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionFilterSheetContent(
                    state = feedState(items = listOf(item()), filterOptions = options()),
                    actions = TransactionsActions(selectSort = { selected = it }),
                    onDone = {},
                )
            }
        }

        composeRule.onNodeWithTag("filter_sort_row")
            .assertTextContains("Newest first")
            .performClick()
        composeRule.onNodeWithTag("filter_sort_oldest").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_sort_amount_asc").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_sort_merchant_asc").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_sort_amount_desc").performClick()

        assertEquals(TransactionSort.AMOUNT_DESC, selected)
    }

    @Test
    fun amountRangeValidatesConvertsToMinorUnitsAndClearsWithBlanks() {
        var applied: Pair<Long?, Long?>? = null

        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionFilterSheetContent(
                    state = feedState(
                        items = listOf(item()),
                        filter = TransactionFilter(
                            minAmountMinor = 1_000,
                            maxAmountMinor = 2_000,
                        ),
                        filterOptions = options(),
                    ),
                    actions = TransactionsActions(
                        applyAmountRange = { min, max -> applied = min to max },
                    ),
                    onDone = {},
                )
            }
        }

        composeRule.onNodeWithTag("filter_amount_min").performScrollTo()
            .performTextReplacement("50")
        composeRule.onNodeWithTag("filter_amount_max").performScrollTo()
            .performTextReplacement("500.50")
        composeRule.onNodeWithTag("filter_amount_apply").performScrollTo().performClick()

        assertEquals(5_000L to 50_050L, applied)

        composeRule.onNodeWithTag("filter_amount_min").performScrollTo()
            .performTextReplacement("600")
        composeRule.onNodeWithTag("filter_amount_apply").performScrollTo().performClick()
        composeRule.onNodeWithTag("filter_amount_error")
            .assertTextContains(TransactionsText.MAX_BELOW_MIN)

        composeRule.onNodeWithTag("filter_amount_min").performScrollTo()
            .performTextReplacement("abc")
        composeRule.onNodeWithTag("filter_amount_apply").performScrollTo().performClick()
        composeRule.onNodeWithTag("filter_amount_error")
            .assertTextContains(TransactionsText.INVALID_AMOUNT)

        composeRule.onNodeWithTag("filter_amount_min").performScrollTo()
            .performTextReplacement("")
        composeRule.onNodeWithTag("filter_amount_max").performScrollTo()
            .performTextReplacement("")
        composeRule.onNodeWithTag("filter_amount_apply").performScrollTo().performClick()

        assertEquals(null to null, applied)
    }

    @Test
    fun filterSheetShowsInvoiceCyclesInsideThePeriodSection() {
        val period = InvoicePeriod(
            profileId = "p1",
            label = "21 Oct 2026 - 20 Nov 2026",
            from = LocalDate.of(2026, 10, 21),
            toInclusive = LocalDate.of(2026, 11, 20),
            dueDate = LocalDate.of(2026, 11, 20),
        )
        var applied: InvoicePeriod? = null

        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionFilterSheetContent(
                    state = feedState(
                        items = listOf(item()),
                        filter = TransactionFilter(profile = ProfileFilter.Selected("p1")),
                        filterOptions = options(),
                        availableInvoicePeriods = listOf(period),
                    ),
                    actions = TransactionsActions(
                        selectInvoicePeriod = { applied = it },
                    ),
                    onDone = {},
                )
            }
        }

        // The invoice chips live inside Period; there is no separate heading.
        composeRule.onNodeWithText(TransactionsText.PERIOD_SECTION).assertIsDisplayed()
        composeRule.onNodeWithTag("invoice_filter_section").assertIsDisplayed()
        composeRule.onNodeWithTag("invoice_filter_due")
            .assertTextContains("Due 20 November 2026")
        composeRule.onNodeWithTag("filter_invoice_p1_2026-10-21").performClick()
        assertEquals(period, applied)
    }

    @Test
    fun invoiceHintsStaySilentForAllWalletsAndNonCreditWallets() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionFilterSheetContent(
                    state = feedState(
                        items = listOf(item()),
                        filterOptions = options(),
                        invoiceFilterHint = InvoiceFilterHint.SelectCreditProfile,
                    ),
                    actions = TransactionsActions(),
                    onDone = {},
                )
            }
        }

        composeRule.onNodeWithTag("invoice_hint_all_profiles").assertDoesNotExist()
        composeRule.onNodeWithTag("invoice_setup_action").assertDoesNotExist()
        composeRule.onNodeWithText(TransactionsText.INVOICE_CYCLE_LABEL).assertDoesNotExist()
    }

    @Test
    fun invoiceSetupPromptRoutesToTheSelectedWalletEditor() {
        var setupProfileId: String? = null
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionFilterSheetContent(
                    state = feedState(
                        items = listOf(item()),
                        filter = TransactionFilter(
                            profile = ProfileFilter.Selected("p1"),
                        ),
                        filterOptions = options(),
                        invoiceFilterHint = InvoiceFilterHint.SetupRequired(
                            profileId = "p1",
                            profileName = "CIB 4017",
                        ),
                    ),
                    actions = TransactionsActions(
                        openBillingSetup = { setupProfileId = it },
                    ),
                    onDone = {},
                )
            }
        }

        composeRule.onNodeWithTag("invoice_setup_prompt").performScrollTo()
            .assertTextContains(TransactionsText.invoiceSetupMessage("CIB 4017"))
        composeRule.onNodeWithTag("invoice_setup_action").performScrollTo()
            .assertTextContains(TransactionsText.SET_BILLING_CYCLE)
            .performClick()

        assertEquals("p1", setupProfileId)
    }

    // --- Review back stack --------------------------------------------------

    @Test
    fun reviewQueueAndDetailUnwindBackToTheFeed() {
        setReviewNavigation(initialReviewItemId = null)

        composeRule.onNodeWithTag("fake_feed").assertIsDisplayed()
        composeRule.onNodeWithTag("fake_open_queue").performClick()
        composeRule.onNodeWithTag("fake_queue").assertIsDisplayed()

        composeRule.onNodeWithTag("fake_open_r1").performClick()
        composeRule.onNodeWithTag("fake_detail_r1").assertIsDisplayed()

        composeRule.onNodeWithTag("fake_back_detail").performClick()
        composeRule.onNodeWithTag("fake_queue").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("fake_feed").assertIsDisplayed()
    }

    @Test
    fun systemBackFromDetailReturnsToTheQueue() {
        setReviewNavigation(initialReviewItemId = null)
        composeRule.onNodeWithTag("fake_open_queue").performClick()
        composeRule.onNodeWithTag("fake_open_r1").performClick()

        pressSystemBack()
        composeRule.onNodeWithTag("fake_queue").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("fake_feed").assertIsDisplayed()
    }

    @Test
    fun approvedDetailFinishesBackToTheQueue() {
        setReviewNavigation(initialReviewItemId = null)
        composeRule.onNodeWithTag("fake_open_queue").performClick()
        composeRule.onNodeWithTag("fake_open_r1").performClick()

        composeRule.onNodeWithTag("fake_finish").performClick()
        composeRule.onNodeWithTag("fake_queue").assertIsDisplayed()
    }

    @Test
    fun notificationDeepLinkOpensTheDetailAndIsConsumedOnce() {
        var consumed = 0
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionReviewNavigation(
                    initialReviewItemId = "r7",
                    onInitialReviewConsumed = { consumed += 1 },
                    feed = { openQueue -> FakeFeed(openQueue) },
                    queue = { onBack, onOpen -> FakeQueue(onBack, onOpen) },
                    detail = { id, onBack, onFinished -> FakeDetail(id, onBack, onFinished) },
                )
            }
        }

        composeRule.onNodeWithTag("fake_detail_r7").assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals(1, consumed)

        pressSystemBack()
        composeRule.onNodeWithTag("fake_queue").assertIsDisplayed()
    }

    @Test
    fun reselectingTheTransactionsTabResetsTheReviewStack() {
        val resetSignal = mutableIntStateOf(0)
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionReviewNavigation(
                    initialReviewItemId = null,
                    onInitialReviewConsumed = {},
                    resetSignal = resetSignal.intValue,
                    feed = { openQueue -> FakeFeed(openQueue) },
                    queue = { onBack, onOpen -> FakeQueue(onBack, onOpen) },
                    detail = { id, onBack, onFinished -> FakeDetail(id, onBack, onFinished) },
                )
            }
        }

        composeRule.onNodeWithTag("fake_open_queue").performClick()
        composeRule.onNodeWithTag("fake_open_r1").performClick()
        composeRule.onNodeWithTag("fake_detail_r1").assertIsDisplayed()

        composeRule.runOnIdle { resetSignal.intValue = 1 }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("fake_feed").assertIsDisplayed()
    }

    @Test
    fun reviewRouteSurvivesStateRestoration() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            ExpensesTrackerTheme {
                TransactionReviewNavigation(
                    initialReviewItemId = null,
                    onInitialReviewConsumed = {},
                    feed = { openQueue -> FakeFeed(openQueue) },
                    queue = { onBack, onOpen -> FakeQueue(onBack, onOpen) },
                    detail = { id, onBack, onFinished -> FakeDetail(id, onBack, onFinished) },
                )
            }
        }

        composeRule.onNodeWithTag("fake_open_queue").performClick()
        composeRule.onNodeWithTag("fake_open_r1").performClick()
        composeRule.onNodeWithTag("fake_detail_r1").assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithTag("fake_detail_r1").assertIsDisplayed()
    }

    // --- Harness ------------------------------------------------------------

    private fun setFeed(
        state: TransactionsUiState,
        onOpenReviewQueue: () -> Unit = {},
        onClearFilters: () -> Unit = {},
        onSelectProfile: (ProfileFilter) -> Unit = {},
        onSelectCategory: (String?) -> Unit = {},
        onSelectMerchant: (String?) -> Unit = {},
        onSelectSyncState: (OutboxState?) -> Unit = {},
        onSelectSort: (TransactionSort) -> Unit = {},
        onApplyAmountRange: (Long?, Long?) -> Unit = { _, _ -> },
        onSelectDatePreset: (DateRangePreset, DateRange) -> Unit = { _, _ -> },
        onSelectInvoicePeriod: (InvoicePeriod?) -> Unit = {},
    ) {
        val actions = TransactionsActions(
            clearFilters = onClearFilters,
            selectProfile = onSelectProfile,
            selectCategory = onSelectCategory,
            selectMerchant = onSelectMerchant,
            selectSyncState = onSelectSyncState,
            selectSort = onSelectSort,
            applyAmountRange = onApplyAmountRange,
            selectDatePreset = onSelectDatePreset,
            selectInvoicePeriod = onSelectInvoicePeriod,
        )
        composeRule.setContent {
            val snackbar = remember { SnackbarHostState() }
            ExpensesTrackerTheme {
                TransactionsContent(
                    state = state,
                    actions = actions,
                    snackbarHostState = snackbar,
                    onEdit = {},
                    onOpenReviewQueue = onOpenReviewQueue,
                )
            }
        }
    }

    private fun setReviewNavigation(initialReviewItemId: String?) {
        composeRule.setContent {
            ExpensesTrackerTheme {
                TransactionReviewNavigation(
                    initialReviewItemId = initialReviewItemId,
                    onInitialReviewConsumed = {},
                    feed = { openQueue -> FakeFeed(openQueue) },
                    queue = { onBack, onOpen -> FakeQueue(onBack, onOpen) },
                    detail = { id, onBack, onFinished -> FakeDetail(id, onBack, onFinished) },
                )
            }
        }
    }

    private fun pressSystemBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }

    private fun feedState(
        items: List<TransactionListItem>,
        filter: TransactionFilter = TransactionFilter.ALL,
        filterOptions: TransactionFilterOptions = TransactionFilterOptions(),
        pendingReviewCount: Int = 0,
        availableInvoicePeriods: List<InvoicePeriod> = emptyList(),
        invoiceFilterHint: InvoiceFilterHint? = null,
        preset: DateRangePreset = DateRangePreset.ALL_TIME,
    ): TransactionsUiState = TransactionsUiState(
        items = items,
        feed = TransactionFeedFormatter.build(items, today = today),
        totalCount = items.size,
        loading = false,
        filterOptions = filterOptions,
        filter = filter,
        preset = preset,
        pendingReviewCount = pendingReviewCount,
        availableInvoicePeriods = availableInvoicePeriods,
        invoiceFilterHint = invoiceFilterHint,
    )

    private fun options(): TransactionFilterOptions = TransactionFilterOptions(
        profiles = listOf(TransactionFilterOption("p1", "CIB 4017")),
        categories = listOf(
            TransactionFilterOption(
                id = "c1",
                label = "Shopping",
                iconKey = "bag",
                colorHex = "#4CAF50",
            ),
        ),
        merchants = listOf(
            TransactionFilterOption("m1", "Flash Technolog"),
            TransactionFilterOption("m2", "Uber"),
        ),
    )

    private fun editorOptions(): TransactionEditorOptions = TransactionEditorOptions(
        profiles = listOf(
            Profile(
                id = "cash",
                groupId = "profile-group-cash",
                type = ProfileType.CASH,
                name = "Cash",
                bankId = null,
                last4 = null,
                billingStartDay = null,
                billingCycleDays = null,
                autoCreated = false,
                needsSetup = false,
                createdAt = FIXED_INSTANT,
                updatedAt = FIXED_INSTANT,
            ),
        ),
        categories = listOf(
            CategoryRecord(
                id = "cat-shopping",
                systemKey = Category.SHOPPING.name,
                name = "Shopping",
                icon = "bag",
                color = "#4CAF50",
                createdAt = FIXED_INSTANT,
                updatedAt = FIXED_INSTANT,
            ),
        ),
    )

    private fun item(
        profileName: String? = null,
        categoryName: String? = null,
        category: Category = Category.SHOPPING,
        merchant: String? = "Flash Technolog",
        origin: TransactionOrigin = TransactionOrigin.SMS,
        bankId: String? = "CIB",
        date: LocalDate = today,
    ): TransactionListItem = TransactionListItem(
        transaction = Transaction(
            id = UUID.randomUUID(),
            rawSmsId = if (origin == TransactionOrigin.SMS) 1L else null,
            bankId = bankId,
            occurredAt = date.atTime(9, 2).atZone(TransactionFilter.BANK_LOCAL_ZONE).toInstant(),
            occurredOn = date,
            occurredTime = LocalTime.of(11, 2),
            timePrecision = TimePrecision.EXACT,
            receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
            amountMinor = 8721,
            currency = "EGP",
            direction = Direction.DEBIT,
            merchant = merchant,
            merchantNormalized = merchant?.uppercase(),
            category = category,
            categoryId = null,
            channel = Channel.CARD,
            instrumentType = InstrumentType.CREDIT_CARD,
            instrumentLast4 = "4017",
            reference = null,
            parseStatus = ParseStatus.PARSED,
            confidence = 0.9,
            parserMode = ParserMode.RULES,
            parserVersion = "rules-1",
            llmProvider = null,
            llmModel = null,
            promptVersion = null,
            serverId = null,
            origin = origin,
            notes = null,
            createdAt = Instant.parse("2026-11-25T09:05:00Z"),
            updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
        ),
        sender = bankId,
        syncState = OutboxState.SYNCED,
        syncAttemptCount = 0,
        syncLastError = null,
        syncNextAttemptAt = null,
        profileName = profileName,
        categoryName = categoryName,
    )

    private companion object {
        val FIXED_INSTANT: Instant = Instant.parse("2026-11-25T09:05:00Z")
    }
}

@Composable
private fun FakeFeed(onOpenQueue: () -> Unit) {
    Column(modifier = Modifier.testTag("fake_feed")) {
        Text("Feed")
        TextButton(onClick = onOpenQueue, modifier = Modifier.testTag("fake_open_queue")) {
            Text("Open queue")
        }
    }
}

@Composable
private fun FakeQueue(onBack: () -> Unit, onOpen: (String) -> Unit) {
    Column(modifier = Modifier.testTag("fake_queue")) {
        Text("Queue")
        TextButton(onClick = { onOpen("r1") }, modifier = Modifier.testTag("fake_open_r1")) {
            Text("Open r1")
        }
        TextButton(onClick = onBack, modifier = Modifier.testTag("fake_back_queue")) {
            Text("Back")
        }
    }
}

@Composable
private fun FakeDetail(id: String, onBack: () -> Unit, onFinished: () -> Unit) {
    Column(modifier = Modifier.testTag("fake_detail_$id")) {
        Text("Detail $id")
        TextButton(onClick = onBack, modifier = Modifier.testTag("fake_back_detail")) {
            Text("Back")
        }
        TextButton(onClick = onFinished, modifier = Modifier.testTag("fake_finish")) {
            Text("Approve")
        }
    }
}
