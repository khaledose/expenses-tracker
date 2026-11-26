package com.expensetracker.ui.transactions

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
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.ui.components.AmountText
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState
import java.util.UUID

/** How close to the end of the feed triggers the next page. */
private const val AUTO_LOAD_DISTANCE = 4

/** User intents from the transactions page, grouped for previews and tests. */
data class TransactionsActions(
    val syncNow: () -> Unit = {},
    val loadMore: () -> Unit = {},
    val selectBank: (String?) -> Unit = { _ -> },
    val selectDatePreset: (DateRangePreset, DateRange) -> Unit = { _, _ -> },
    val clearFilters: () -> Unit = {},
    val saveEdit: (UUID, TransactionEdit) -> Unit = { _, _ -> },
)

@Composable
fun TransactionsScreen(
    viewModel: TransactionsViewModel,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<TransactionListItem?>(null) }
    var showFilters by remember { mutableStateOf(false) }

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
        selectBank = viewModel::selectBank,
        selectDatePreset = { preset, custom -> viewModel.selectDatePreset(preset, custom) },
        clearFilters = viewModel::clearFilters,
        saveEdit = viewModel::saveEdit,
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
            saving = state.savingEdit,
            onDismiss = { editing = null },
            onSave = { edit ->
                actions.saveEdit(item.transaction.id, edit)
                editing = null
            },
        )
    }

    TransactionsContent(
        state = state,
        actions = actions,
        snackbarHostState = snackbarHostState,
        onEdit = { editing = it },
        onOpenFilters = { showFilters = true },
        onOpenSettings = onOpenSettings,
        modifier = modifier,
    )
}

@Composable
internal fun TransactionsContent(
    state: TransactionsUiState,
    actions: TransactionsActions,
    snackbarHostState: SnackbarHostState,
    onEdit: (TransactionListItem) -> Unit,
    onOpenFilters: () -> Unit = {},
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
        )

        Text(
            text = if (state.loading && state.totalCount == 0) {
                ""
            } else {
                TransactionsText.countLabel(state.totalCount, filtered = state.isFiltered)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
                .testTag("transactions_summary"),
        )

        if (state.isFiltered) {
            ActiveFilterChips(state = state, actions = actions)
        }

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
                    title = if (state.isFiltered) {
                        TransactionsText.EMPTY_FILTERED_TITLE
                    } else {
                        TransactionsText.EMPTY_TITLE
                    },
                    message = if (state.isFiltered) {
                        TransactionsText.EMPTY_FILTERED_MESSAGE
                    } else {
                        TransactionsText.EMPTY_MESSAGE
                    },
                    actionLabel = if (state.isFiltered) {
                        TransactionsText.CLEAR_FILTERS
                    } else {
                        TransactionsText.OPEN_SETTINGS
                    },
                    onAction = if (state.isFiltered) actions.clearFilters else onOpenSettings,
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
        },
    )
}

@Composable
private fun ActiveFilterChips(
    state: TransactionsUiState,
    actions: TransactionsActions,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.filter.bankId?.let { bankId ->
            InputChip(
                selected = true,
                onClick = { actions.selectBank(null) },
                label = { Text(bankId) },
                trailingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = TransactionsText.REMOVE_BANK_FILTER,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag("filter_active_bank"),
            )
        }

        if (state.filter.hasDateRange) {
            InputChip(
                selected = true,
                onClick = {
                    actions.selectDatePreset(DateRangePreset.ALL_TIME, state.customRange)
                },
                label = {
                    Text(
                        text = TransactionsText.dateRangeLabel(
                            from = state.filter.from,
                            toInclusive = state.filter.toInclusive,
                        ),
                    )
                },
                trailingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = TransactionsText.REMOVE_DATE_FILTER,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag("filter_active_date"),
            )
        }

    }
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

            state.hasMore -> OutlinedButton(
                onClick = onLoadMore,
                modifier = Modifier.testTag("transactions_load_more"),
            ) {
                Text(TransactionsText.LOAD_MORE)
            }
        }
    }
}

