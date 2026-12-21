package com.expensetracker.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.data.repository.ProcessingListKind
import com.expensetracker.data.repository.ProcessingListRow
import com.expensetracker.data.repository.ProcessingTarget
import com.expensetracker.data.repository.ProcessingTone
import com.expensetracker.ui.components.AppButton
import com.expensetracker.ui.components.AppListRow
import com.expensetracker.ui.components.AppOutlinedButton
import com.expensetracker.ui.components.EmptyState
import com.expensetracker.ui.components.SectionHeader
import com.expensetracker.ui.review.ReviewDetailContent
import com.expensetracker.ui.review.ReviewDetailUiState
import com.expensetracker.ui.theme.AmountTextStyle
import com.expensetracker.ui.theme.moneyColor
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Sync status: six counters directly under the app bar, each opening a bounded
 * list, then one detail surface per row. Received and failed list rows show
 * sender, date, and state only; the message body appears only after the user
 * opens a row, and only in that detail.
 */
@Composable
fun ProcessingStatusScreen(
    viewModel: ProcessingStatusViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialReviewItemId: String? = null,
    onInitialReviewConsumed: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val openList = state.openList
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(initialReviewItemId) {
        if (initialReviewItemId != null) {
            viewModel.openReviewDetail(initialReviewItemId)
            onInitialReviewConsumed()
        }
    }

    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            snackbarHostState.showSnackbar(notice.message, withDismissAction = true)
            viewModel.dismissNotice(notice.id)
        }
    }

    val showingDetail = state.detail != null || state.detailLoading || state.detailMissing

    // System Back closes the detail, then the open list, then the shell pops.
    BackHandler(enabled = showingDetail || openList != null) {
        when {
            showingDetail -> viewModel.closeDetail()
            openList != null -> viewModel.closeList()
        }
    }

    when {
        showingDetail -> ProcessingDetailRoute(
            state = state,
            snackbarHostState = snackbarHostState,
            viewModel = viewModel,
            modifier = modifier,
        )

        openList == null -> SettingsSubpage(
            title = SettingsDestination.PROCESSING_STATUS.label,
            testTag = SettingsDestination.PROCESSING_STATUS.screenTag,
            onBack = onBack,
            snackbarHostState = snackbarHostState,
            modifier = modifier,
        ) {
            ProcessingCounters(state = state, onOpen = viewModel::openList)
        }

        else -> SettingsSubpage(
            title = openList.label,
            testTag = "screen_processing_list",
            onBack = viewModel::closeList,
            snackbarHostState = snackbarHostState,
            modifier = modifier,
        ) {
            ProcessingList(
                kind = openList,
                rows = state.rows,
                loading = state.rowsLoading,
                onOpen = viewModel::openDetail,
            )
        }
    }
}

@Composable
private fun ProcessingDetailRoute(
    state: ProcessingStatusUiState,
    snackbarHostState: SnackbarHostState,
    viewModel: ProcessingStatusViewModel,
    modifier: Modifier,
) {
    val detail = state.detail
    when {
        state.detailLoading -> SettingsSubpage(
            title = "Message detail",
            testTag = "screen_processing_detail",
            onBack = viewModel::closeDetail,
            snackbarHostState = snackbarHostState,
            modifier = modifier,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            }
        }

        detail == null || state.detailMissing -> SettingsSubpage(
            title = "Message detail",
            testTag = "screen_processing_detail",
            onBack = viewModel::closeDetail,
            snackbarHostState = snackbarHostState,
            modifier = modifier,
        ) {
            EmptyState(
                title = "This row no longer exists",
                message = "It may have been approved, rejected, or deleted already.",
                showIcon = false,
            )
        }

        detail.review != null -> ReviewDetailContent(
            state = ReviewDetailUiState(
                loading = false,
                detail = detail.review,
                saving = state.saving,
            ),
            onBack = viewModel::closeDetail,
            onApprove = viewModel::approve,
            onReject = viewModel::reject,
            modifier = modifier,
            snackbarHostState = snackbarHostState,
        )

        else -> MessageDetailContent(
            state = state,
            onBack = viewModel::closeDetail,
            onDeleteMessage = viewModel::deleteMessage,
            onDeleteTransaction = viewModel::deleteTransaction,
            onReprocess = viewModel::reprocessMessage,
            onRetrySync = viewModel::retrySync,
            onRemoveFromQueue = viewModel::removeFromSyncQueue,
            modifier = modifier,
            snackbarHostState = snackbarHostState,
        )
    }
}

@Composable
internal fun ProcessingCounters(
    state: ProcessingStatusUiState,
    onOpen: (ProcessingListKind) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("section_processing_counts"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (state.countsLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("processing_progress"),
            )
        }
        CounterRow(
            label = "Received",
            count = state.counts.received,
            testTag = "processing_count_received",
            onClick = { onOpen(ProcessingListKind.RECEIVED) },
        )
        CounterRow(
            label = "Parsed",
            count = state.counts.parsed,
            testTag = "processing_count_parsed",
            onClick = { onOpen(ProcessingListKind.PARSED) },
        )
        CounterRow(
            label = "Awaiting review",
            count = state.counts.awaitingReview,
            testTag = "processing_count_awaiting_review",
            onClick = { onOpen(ProcessingListKind.AWAITING_REVIEW) },
        )
        CounterRow(
            label = "Failed",
            count = state.counts.failed,
            testTag = "processing_count_failed",
            onClick = { onOpen(ProcessingListKind.FAILED) },
        )
        CounterRow(
            label = "Synced",
            count = state.counts.synced,
            testTag = "processing_count_synced",
            onClick = { onOpen(ProcessingListKind.SYNCED) },
        )
        CounterRow(
            label = "Pending",
            count = state.counts.pending,
            testTag = "processing_count_pending",
            onClick = { onOpen(ProcessingListKind.PENDING) },
        )
    }
}

@Composable
private fun CounterRow(
    label: String,
    count: Int,
    testTag: String,
    onClick: () -> Unit,
) {
    AppListRow(
        title = label,
        onClick = onClick,
        onClickLabel = "Open $label list",
        testTag = testTag,
        // SettingsSubpage already applies the 16 dp gutter.
        horizontalPadding = 0.dp,
        trailing = {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleLarge,
            )
        },
    )
}

@Composable
internal fun ProcessingList(
    kind: ProcessingListKind,
    rows: List<ProcessingListRow>,
    loading: Boolean,
    onOpen: (ProcessingTarget) -> Unit = {},
) {
    Column(modifier = Modifier.testTag("processing_list")) {
        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (!loading && rows.isEmpty()) {
            EmptyState(
                title = kind.emptyTitle,
                message = "Rows appear here as messages and sync work move through the app.",
            )
        } else {
            rows.forEachIndexed { index, row ->
                ProcessingRow(row = row, onOpen = { onOpen(row.target) })
                if (index != rows.lastIndex) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
            // Message-derived rows carry one short privacy line; the other lists omit it.
            if (kind == ProcessingListKind.RECEIVED ||
                kind == ProcessingListKind.FAILED ||
                kind == ProcessingListKind.AWAITING_REVIEW ||
                kind == ProcessingListKind.PARSED
            ) {
                Text(
                    text = "Message text is shown only after opening a row.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun ProcessingRow(
    row: ProcessingListRow,
    onOpen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(
                onClickLabel = "Open ${row.title}",
                role = Role.Button,
                onClick = onOpen,
            )
            .testTag("processing_row_${row.id}")
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = row.status,
                    style = MaterialTheme.typography.labelMedium,
                    color = row.tone.color(),
                )
            }
            Text(
                text = listOfNotNull(
                    row.supporting,
                    ProcessingStatusText.formatTimestamp(row.timestamp),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Read-only body of a non-review status row: the original message (only here),
 * a parsed summary, and the actions that make sense for that status.
 */
@Composable
internal fun MessageDetailContent(
    state: ProcessingStatusUiState,
    onBack: () -> Unit,
    onDeleteMessage: (Long) -> Unit,
    onDeleteTransaction: (String) -> Unit,
    onReprocess: (Long) -> Unit,
    onRetrySync: () -> Unit,
    onRemoveFromQueue: (Long) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val detail = state.detail ?: return
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    val deleteTarget = when (val target = detail.target) {
        is ProcessingTarget.ReceivedMessage -> DeleteTarget.Message(target.rawSmsId)
        is ProcessingTarget.ParsedTransaction -> DeleteTarget.Transaction(target.transactionId)
        is ProcessingTarget.SyncRow -> DeleteTarget.Queue(target.outboxId)
        is ProcessingTarget.ReviewItem -> null
    }

    if (confirmDelete && deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(deleteTitle(deleteTarget)) },
            text = { Text(deleteMessage(deleteTarget)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        when (deleteTarget) {
                            is DeleteTarget.Message -> onDeleteMessage(deleteTarget.rawSmsId)
                            is DeleteTarget.Transaction ->
                                onDeleteTransaction(deleteTarget.transactionId)

                            is DeleteTarget.Queue ->
                                onRemoveFromQueue(deleteTarget.outboxId)
                        }
                    },
                    modifier = Modifier.testTag("processing_delete_confirm"),
                ) {
                    Text(
                        text = "Delete",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Stop syncing this row?") },
            text = {
                Text(
                    "The local transaction stays, but it will not be sent to the sync " +
                        "server unless you edit and save it again.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        (detail.target as? ProcessingTarget.SyncRow)?.let {
                            onRemoveFromQueue(it.outboxId)
                        }
                    },
                    modifier = Modifier.testTag("processing_remove_confirm"),
                ) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("Cancel") }
            },
        )
    }

    SettingsSubpage(
        title = "Message detail",
        testTag = "screen_processing_detail",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    ) {
        // Status header: one tight block so the state and receipt time read as
        // a caption, not as two unrelated paragraphs.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("processing_detail_header"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = detail.status,
                    style = MaterialTheme.typography.titleSmall,
                    color = detail.tone.color(),
                    modifier = Modifier.testTag("processing_detail_status"),
                )
                Text(
                    text = ProcessingStatusText.formatTimestamp(detail.timestamp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            detail.supporting?.let { supporting ->
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        detail.body?.let { body ->
            SectionHeader(title = "Original message")
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    detail.sender?.let { sender ->
                        Text(
                            text = sender,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SelectionContainer {
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("processing_sms_body"),
                        )
                    }
                }
            }
        }

        detail.transaction?.let { transaction ->
            SectionHeader(title = "Parsed transaction")
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("processing_parsed_transaction"),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = transaction.merchant?.takeIf { it.isNotBlank() }
                                ?: "No merchant",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = ProcessingStatusText.formatAmount(
                                amountMinor = transaction.amountMinor,
                                currency = transaction.currency,
                            ),
                            style = AmountTextStyle,
                            color = moneyColor(transaction.direction),
                        )
                    }
                    Text(
                        text = listOf(
                            ProcessingStatusText.directionLabel(transaction.direction),
                            ProcessingStatusText.formatOccurred(
                                date = transaction.occurredOn,
                                time = transaction.occurredTime,
                            ),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    transaction.reference?.takeIf { it.isNotBlank() }?.let { reference ->
                        Text(
                            text = "Reference $reference",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (detail.body == null && detail.transaction == null) {
            Text(
                text = "This row has no message copy or parsed transaction attached.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }

        if (detail.target !is ProcessingTarget.ReviewItem) {
            // A divider gives the destructive actions their own zone instead of
            // letting them sit flush against the parsed values.
            HorizontalDivider(
                modifier = Modifier.padding(top = 24.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            val actionsEnabled = !state.saving
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val target = detail.target) {
                    is ProcessingTarget.ReceivedMessage -> {
                        AppButton(
                            onClick = { onReprocess(target.rawSmsId) },
                            enabled = actionsEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("processing_reprocess"),
                        ) {
                            Text("Parse again")
                        }
                        AppOutlinedButton(
                            onClick = { confirmDelete = true },
                            enabled = actionsEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("processing_delete_message"),
                        ) {
                            Text("Delete message", color = MaterialTheme.colorScheme.error)
                        }
                    }

                    is ProcessingTarget.ParsedTransaction -> {
                        AppOutlinedButton(
                            onClick = { confirmDelete = true },
                            enabled = actionsEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("processing_delete_transaction"),
                        ) {
                            Text("Delete transaction", color = MaterialTheme.colorScheme.error)
                        }
                    }

                    is ProcessingTarget.SyncRow -> {
                        if (detail.kind == ProcessingListKind.PENDING) {
                            AppButton(
                                onClick = onRetrySync,
                                enabled = actionsEnabled,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("processing_retry_sync"),
                            ) {
                                Text("Sync now")
                            }
                            AppOutlinedButton(
                                onClick = { confirmRemove = true },
                                enabled = actionsEnabled,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("processing_remove_queue"),
                            ) {
                                Text("Remove from queue", color = MaterialTheme.colorScheme.error)
                            }
                        } else {
                            AppOutlinedButton(
                                onClick = { confirmDelete = true },
                                enabled = actionsEnabled,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("processing_remove_synced"),
                            ) {
                                Text("Remove from list", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    is ProcessingTarget.ReviewItem -> Unit
                }
            }
        }
    }
}

private sealed interface DeleteTarget {
    data class Message(val rawSmsId: Long) : DeleteTarget
    data class Transaction(val transactionId: String) : DeleteTarget
    data class Queue(val outboxId: Long) : DeleteTarget
}

private fun deleteTitle(target: DeleteTarget): String = when (target) {
    is DeleteTarget.Message -> "Delete this message?"
    is DeleteTarget.Transaction -> "Delete this transaction?"
    is DeleteTarget.Queue -> "Remove this row from the list?"
}

private fun deleteMessage(target: DeleteTarget): String = when (target) {
    is DeleteTarget.Message ->
        "The message copy is removed. A transaction parsed from it is kept."

    is DeleteTarget.Transaction ->
        "The transaction and its sync queue row are removed. This cannot be undone."

    is DeleteTarget.Queue ->
        "The synced row is removed from the list. The transaction itself stays."
}

/** Tone maps to theme roles only; the status word remains the primary signal. */
@Composable
private fun ProcessingTone.color() = when (this) {
    ProcessingTone.NORMAL -> MaterialTheme.colorScheme.primary
    ProcessingTone.ATTENTION -> MaterialTheme.colorScheme.tertiary
    ProcessingTone.ERROR -> MaterialTheme.colorScheme.error
    ProcessingTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Pure, testable formatting for the status lists. */
object ProcessingStatusText {

    private val formatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())
    private val dateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun formatTimestamp(
        instant: java.time.Instant,
        zoneId: ZoneId = ZoneId.of("Africa/Cairo"),
    ): String = instant.atZone(zoneId).format(formatter)

    fun formatOccurred(
        date: java.time.LocalDate,
        time: java.time.LocalTime,
    ): String = "${date.format(dateFormatter)} · ${time.format(timeFormatter)}"

    /** Direction is stated in words so colour is never the only signal. */
    fun directionLabel(direction: com.expensetracker.domain.model.Direction): String =
        when (direction) {
            com.expensetracker.domain.model.Direction.DEBIT -> "Expense"
            com.expensetracker.domain.model.Direction.CREDIT -> "Income"
            com.expensetracker.domain.model.Direction.UNKNOWN -> "Direction unknown"
        }

    /** Minor units only; no floating point. */
    fun formatAmount(amountMinor: Long, currency: String): String {
        val sign = if (amountMinor < 0) "-" else ""
        val absolute = kotlin.math.abs(amountMinor)
        val major = absolute / 100
        val minor = absolute % 100
        val grouped = String.format(Locale.US, "%,d", major)
        return "$sign$currency $grouped.${minor.toString().padStart(2, '0')}"
    }
}
