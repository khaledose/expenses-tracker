package com.expensetracker.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InvoicePeriod
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionSort
import com.expensetracker.ui.components.AmountText
import com.expensetracker.ui.components.AppOutlinedButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState
import com.expensetracker.ui.review.ReviewDetailScreen
import com.expensetracker.ui.review.ReviewDetailViewModel
import com.expensetracker.ui.review.ReviewQueueScreen
import com.expensetracker.ui.review.ReviewQueueViewModel
import java.util.UUID

/** How close to the end of the feed triggers the next page. */
private const val AUTO_LOAD_DISTANCE = 4

/** User intents from the transactions page, grouped for previews and tests. */
data class TransactionsActions(
    val syncNow: () -> Unit = {},
    val loadMore: () -> Unit = {},
    val selectProfile: (ProfileFilter) -> Unit = { _ -> },
    val selectCategory: (String?) -> Unit = { _ -> },
    val selectMerchant: (String?) -> Unit = { _ -> },
    val selectSyncState: (OutboxState?) -> Unit = { _ -> },
    val selectSort: (TransactionSort) -> Unit = { _ -> },
    val applyAmountRange: (Long?, Long?) -> Unit = { _, _ -> },
    val selectInvoicePeriod: (InvoicePeriod?) -> Unit = { _ -> },
    val openBillingSetup: (String) -> Unit = { _ -> },
    val selectDatePreset: (DateRangePreset, DateRange) -> Unit = { _, _ -> },
    val clearFilters: () -> Unit = {},
    val saveEdit: (UUID, TransactionEdit) -> Unit = { _, _ -> },
)

/**
 * Transactions surface: the filtered feed plus the review queue/detail back
 * stack. Review navigation is local state ([TransactionReviewNavigation]); the
 * notification deep link arrives as [initialReviewItemId] and is consumed once.
 */
@Composable
fun TransactionsScreen(
    viewModel: TransactionsViewModel,
    reviewQueueViewModel: ReviewQueueViewModel,
    reviewDetailViewModel: ReviewDetailViewModel,
    modifier: Modifier = Modifier,
    initialReviewItemId: String? = null,
    onInitialReviewConsumed: () -> Unit = {},
    resetSignal: Int = 0,
    onOpenSettings: () -> Unit = {},
    onOpenBillingSetup: (String) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<TransactionListItem?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var handledCreateSignal by rememberSaveable { mutableLongStateOf(0L) }

    // The ViewModel increments this only after the row and outbox row commit.
    // Closing on a *new* signal keeps the form open with inline errors when a
    // validation or storage failure leaves the draft unsaved, and keeps a
    // half-written draft open across configuration changes.
    LaunchedEffect(state.createCompletedSignal) {
        val signal = state.createCompletedSignal
        if (creating && signal > handledCreateSignal) {
            creating = false
        }
        handledCreateSignal = signal
    }

    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbarHostState.showSnackbar(
                message = notice.message,
                withDismissAction = true,
            )
            viewModel.dismissNotice(notice.id)
        }
    }

    val actions = TransactionsActions(
        syncNow = viewModel::syncNow,
        loadMore = viewModel::loadMore,
        selectProfile = viewModel::selectProfile,
        selectCategory = viewModel::selectCategory,
        selectMerchant = viewModel::selectMerchant,
        selectSyncState = viewModel::selectSyncState,
        selectSort = viewModel::selectSort,
        applyAmountRange = viewModel::applyAmountRange,
        selectInvoicePeriod = viewModel::selectInvoicePeriod,
        openBillingSetup = onOpenBillingSetup,
        selectDatePreset = { preset, custom -> viewModel.selectDatePreset(preset, custom) },
        clearFilters = viewModel::clearFilters,
        saveEdit = viewModel::saveEdit,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("transactions_surface"),
    ) {
        TransactionReviewNavigation(
            initialReviewItemId = initialReviewItemId,
            onInitialReviewConsumed = onInitialReviewConsumed,
            resetSignal = resetSignal,
            feed = { openReviewQueue ->
                TransactionsContent(
                    state = state,
                    actions = actions,
                    snackbarHostState = snackbarHostState,
                    onEdit = { editing = it },
                    onAdd = { creating = true },
                    onOpenFilters = { showFilters = true },
                    onOpenReviewQueue = openReviewQueue,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.fillMaxSize(),
                )
            },
            queue = { onBack, onOpenReview ->
                ReviewQueueScreen(
                    viewModel = reviewQueueViewModel,
                    onBack = onBack,
                    onOpenReview = onOpenReview,
                )
            },
            detail = { reviewItemId, onBack, onFinished ->
                ReviewDetailScreen(
                    viewModel = reviewDetailViewModel,
                    reviewItemId = reviewItemId,
                    onBack = onBack,
                    onFinished = onFinished,
                )
            },
        )

        if (showFilters) {
            TransactionFilterSheet(
                state = state,
                actions = actions,
                onDismiss = { showFilters = false },
            )
        }

        editing?.let { item ->
            TransactionEditScreen(
                item = item,
                options = state.editorOptions,
                saving = state.savingEdit,
                onDismiss = { editing = null },
                onSave = { edit ->
                    actions.saveEdit(item.transaction.id, edit)
                    editing = null
                },
            )
        }

        if (creating) {
            TransactionCreateScreen(
                options = state.editorOptions,
                saving = state.savingCreate,
                onDismiss = { creating = false },
                onSave = viewModel::saveManual,
            )
        }
    }
}

@Composable
internal fun TransactionsContent(
    state: TransactionsUiState,
    actions: TransactionsActions,
    snackbarHostState: SnackbarHostState,
    onEdit: (TransactionListItem) -> Unit,
    onAdd: () -> Unit = {},
    onOpenFilters: () -> Unit = {},
    onOpenReviewQueue: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()

    // A new query means a new list; showing it from the top avoids landing
    // mid-feed at an arbitrary scroll offset.
    LaunchedEffect(state.filter) {
        listState.scrollToItem(0)
    }

    // The feed starts empty and rows can arrive while it is open. Without this,
    // LazyColumn anchors to the old empty position and the first date header
    // ends up above the viewport.
    var hadFeed by remember { mutableStateOf(false) }
    LaunchedEffect(state.feed.isEmpty()) {
        if (!hadFeed && state.feed.isNotEmpty()) {
            listState.scrollToItem(0)
        }
        hadFeed = state.feed.isNotEmpty()
    }

    val nearEnd by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index
                ?: return@derivedStateOf false
            lastVisible >= info.totalItemsCount - 1 - AUTO_LOAD_DISTANCE
        }
    }

    LaunchedEffect(nearEnd, state.loading, state.loadingMore, state.hasMore, state.items.size) {
        if (nearEnd &&
            !state.loading &&
            !state.loadingMore &&
            state.hasMore &&
            state.items.isNotEmpty()
        ) {
            actions.loadMore()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_transactions"),
    ) {
        TransactionsTopBar(
            state = state,
            actions = actions,
            onOpenFilters = onOpenFilters,
            onAdd = onAdd,
        )

        NeedsReviewBanner(
            count = state.pendingReviewCount,
            onOpenQueue = onOpenReviewQueue,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when {
                    state.loading && state.totalCount == 0 -> ""
                    state.isDefaultMonthView ->
                        TransactionsText.defaultMonthCountLabel(state.totalCount)

                    else -> TransactionsText.countLabel(
                        state.totalCount,
                        filtered = state.isFiltered,
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .testTag("transactions_summary"),
            )

            TransactionSortMenu(
                sort = state.sort,
                onSelect = actions.selectSort,
            )
        }

        if (state.isFiltered) {
            ActiveFilterChips(
                state = state,
                onSelectProfile = actions.selectProfile,
                onSelectCategory = actions.selectCategory,
                onSelectMerchant = actions.selectMerchant,
                onSelectSyncState = actions.selectSyncState,
                onClearAmount = { actions.applyAmountRange(null, null) },
                onSelectInvoicePeriod = actions.selectInvoicePeriod,
                onSelectDatePreset = actions.selectDatePreset,
            )
        }

        val emptyTitle = when {
            state.isFiltered -> TransactionsText.EMPTY_FILTERED_TITLE
            state.isDefaultMonthView -> TransactionsText.EMPTY_MONTH_TITLE
            else -> TransactionsText.EMPTY_TITLE
        }
        val emptyMessage = when {
            state.isFiltered -> TransactionsText.EMPTY_FILTERED_MESSAGE
            state.isDefaultMonthView -> TransactionsText.EMPTY_MONTH_MESSAGE
            else -> TransactionsText.EMPTY_MESSAGE
        }
        val emptyActionLabel = if (state.isFiltered) {
            TransactionsText.CLEAR_FILTERS
        } else {
            TransactionsText.OPEN_SETTINGS
        }
        val emptyAction = if (state.isFiltered) actions.clearFilters else onOpenSettings

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                state.loading && state.items.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }

                state.items.isEmpty() -> EmptyState(
                    title = emptyTitle,
                    message = emptyMessage,
                    actionLabel = emptyActionLabel,
                    onAction = emptyAction,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag("transactions_empty"),
                )

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("transactions_list"),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(
                        items = state.feed,
                        key = { entry -> entry.key },
                        contentType = { entry ->
                            if (entry is TransactionFeedEntry.DateHeader) "header" else "row"
                        },
                    ) { entry ->
                        when (entry) {
                            is TransactionFeedEntry.DateHeader -> DateHeader(label = entry.label)
                            is TransactionFeedEntry.Row -> TransactionRow(
                                display = entry.display,
                                onClick = { onEdit(entry.display.item) },
                            )
                        }
                    }

                    item(key = "footer", contentType = "footer") {
                        FeedFooter(
                            state = state,
                            onLoadMore = actions.loadMore,
                        )
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun TransactionsTopBar(
    state: TransactionsUiState,
    actions: TransactionsActions,
    onOpenFilters: () -> Unit,
    onAdd: () -> Unit,
) {
    AppTopAppBar(
        title = TransactionsText.TITLE,
        actions = {
            IconButton(
                onClick = onOpenFilters,
                modifier = Modifier.testTag("transactions_filter"),
            ) {
                BadgedBox(
                    badge = {
                        if (state.isFiltered) {
                            Badge(modifier = Modifier.testTag("transactions_filter_badge"))
                        }
                    },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_filter_list),
                        contentDescription = if (state.isFiltered) {
                            TransactionsText.FILTER_ACTION_ACTIVE
                        } else {
                            TransactionsText.FILTER_ACTION
                        },
                    )
                }
            }
            IconButton(
                onClick = actions.syncNow,
                enabled = !state.syncBusy,
                modifier = Modifier.testTag("transactions_sync_now"),
            ) {
                if (state.syncBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_sync),
                        contentDescription = TransactionsText.SYNC_NOW,
                    )
                }
            }
            IconButton(
                onClick = onAdd,
                modifier = Modifier.testTag("transactions_add"),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = TransactionsText.ADD_TRANSACTION,
                )
            }
        },
    )
}

/**
 * One-line amber banner. Tertiary is the design-system signal for "needs
 * review"; the row is hidden entirely at zero so a clean feed has no chrome.
 */
@Composable
private fun NeedsReviewBanner(
    count: Int,
    onOpenQueue: () -> Unit,
) {
    if (count <= 0) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .clickable(
                onClickLabel = TransactionsText.REVIEW_BANNER_ACTION,
                role = Role.Button,
                onClick = onOpenQueue,
            )
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("transactions_review_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_pending),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = TransactionsText.reviewBannerLabel(count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ActiveFilterChips(
    state: TransactionsUiState,
    onSelectProfile: (ProfileFilter) -> Unit,
    onSelectCategory: (String?) -> Unit,
    onSelectMerchant: (String?) -> Unit,
    onSelectSyncState: (OutboxState?) -> Unit,
    onClearAmount: () -> Unit,
    onSelectInvoicePeriod: (InvoicePeriod?) -> Unit,
    onSelectDatePreset: (DateRangePreset, DateRange) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (val profile = state.filter.profile) {
            ProfileFilter.All -> Unit

            ProfileFilter.Unassigned -> FilterChipContent(
                label = TransactionsText.walletChipLabel(null),
                contentDescription = TransactionsText.REMOVE_WALLET_FILTER,
                tag = "filter_active_profile",
                onClick = { onSelectProfile(ProfileFilter.All) },
            )

            is ProfileFilter.Selected -> {
                val name = state.filterOptions.profiles
                    .firstOrNull { it.id == profile.profileId }
                    ?.label
                FilterChipContent(
                    // A wallet that disappeared (deleted/merged) still needs a
                    // truthful chip; never call it Unassigned.
                    label = name?.let { TransactionsText.walletChipLabel(it) }
                        ?: TransactionsText.WALLET_SECTION,
                    contentDescription = TransactionsText.REMOVE_WALLET_FILTER,
                    tag = "filter_active_profile",
                    onClick = { onSelectProfile(ProfileFilter.All) },
                )
            }
        }

        state.filter.categoryId?.let { categoryId ->
            val name = state.filterOptions.categories
                .firstOrNull { it.id == categoryId }
                ?.label
            FilterChipContent(
                label = TransactionsText.categoryChipLabel(name),
                contentDescription = TransactionsText.REMOVE_CATEGORY_FILTER,
                tag = "filter_active_category",
                onClick = { onSelectCategory(null) },
            )
        }

        state.filter.merchantId?.let { merchantId ->
            val name = state.filterOptions.merchants
                .firstOrNull { it.id == merchantId }
                ?.label
            FilterChipContent(
                label = TransactionsText.merchantChipLabel(name),
                contentDescription = TransactionsText.REMOVE_MERCHANT_FILTER,
                tag = "filter_active_merchant",
                onClick = { onSelectMerchant(null) },
            )
        }

        if (state.filter.hasAmountRange) {
            FilterChipContent(
                label = TransactionsText.amountChipLabel(
                    minMinor = state.filter.minAmountMinor,
                    maxMinor = state.filter.maxAmountMinor,
                ),
                contentDescription = TransactionsText.REMOVE_AMOUNT_FILTER,
                tag = "filter_active_amount",
                tabular = true,
                onClick = onClearAmount,
            )
        }

        state.filter.syncState?.let { syncState ->
            FilterChipContent(
                label = TransactionsText.syncChipLabel(syncState),
                contentDescription = TransactionsText.REMOVE_SYNC_FILTER,
                tag = "filter_active_sync",
                onClick = { onSelectSyncState(null) },
            )
        }

        if (state.filter.hasDateRange && state.filter.invoicePeriod == null) {
            FilterChipContent(
                label = TransactionsText.dateRangeLabel(
                    from = state.filter.effectiveFrom,
                    toInclusive = state.filter.effectiveToInclusive,
                ),
                contentDescription = TransactionsText.REMOVE_DATE_FILTER,
                tag = "filter_active_date",
                onClick = {
                    onSelectDatePreset(DateRangePreset.ALL_TIME, state.customRange)
                },
            )
        }

        state.filter.invoicePeriod?.let { period ->
            FilterChipContent(
                label = TransactionsText.invoiceChipLabel(period.label),
                contentDescription = TransactionsText.REMOVE_INVOICE_FILTER,
                tag = "filter_active_invoice",
                onClick = { onSelectInvoicePeriod(null) },
            )
        }
    }
}

@Composable
private fun FilterChipContent(
    label: String,
    contentDescription: String,
    tag: String,
    tabular: Boolean = false,
    onClick: () -> Unit,
) {
    InputChip(
        selected = true,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = if (tabular) {
                    MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                } else {
                    MaterialTheme.typography.labelMedium
                },
            )
        },
        trailingIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = contentDescription,
                modifier = Modifier.size(16.dp),
            )
        },
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun DateHeader(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun TransactionRow(
    display: TransactionRowDisplay,
    onClick: () -> Unit,
) {
    val amountColor = when (display.item.transaction.direction) {
        Direction.CREDIT -> MaterialTheme.colorScheme.primary
        Direction.DEBIT -> MaterialTheme.colorScheme.onSurface
        Direction.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val timeModifier = if (display.timePrecisionInferred) {
        Modifier.semantics {
            contentDescription = "Approximate time ${display.time.removePrefix("~")}"
        }
    } else {
        Modifier
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 72.dp)
                .clickable(
                    onClickLabel = TransactionsText.EDIT_TRANSACTION,
                    role = Role.Button,
                    onClick = onClick,
                )
                .testTag("transaction_${display.id}")
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = display.merchant,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = display.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("transaction_detail_${display.id}"),
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                AmountText(
                    amount = display.amount,
                    color = amountColor,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = display.time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = timeModifier,
                    )
                    display.status.label?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (display.status == TransactionRowStatus.BLOCKED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            maxLines = 1,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(start = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

@Composable
private fun FeedFooter(
    state: TransactionsUiState,
    onLoadMore: () -> Unit,
) {
    // A finished list needs no footer; the last divider is the end.
    if (!state.hasMore && !state.loadingMore) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = TransactionsText.showingLabel(
                shown = state.items.size,
                total = state.totalCount,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when {
            state.loadingMore -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )

            state.hasMore -> AppOutlinedButton(
                onClick = onLoadMore,
                modifier = Modifier.testTag("transactions_load_more"),
            ) {
                Text(TransactionsText.LOAD_MORE)
            }
        }
    }
}
