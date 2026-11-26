package com.expensetracker.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.data.repository.ProcessingListKind
import com.expensetracker.data.repository.ProcessingListRow
import com.expensetracker.data.repository.ProcessingTone
import com.expensetracker.ui.components.EmptyState
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Processing & sync status: six counters, each opening a bounded list. Received
 * and failed rows show sender, date, and state only; the SMS body never enters
 * this surface.
 */
@Composable
fun ProcessingStatusScreen(
    viewModel: ProcessingStatusViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val openList = state.openList

    // System Back closes the open list before the shell pops to the hub.
    BackHandler(enabled = openList != null) { viewModel.closeList() }

    if (openList == null) {
        SettingsSubpage(
            title = SettingsDestination.PROCESSING_STATUS.label,
            testTag = SettingsDestination.PROCESSING_STATUS.screenTag,
            onBack = onBack,
            modifier = modifier,
        ) {
            ProcessingCounters(state = state, onOpen = viewModel::openList)
        }
    } else {
        SettingsSubpage(
            title = openList.label,
            testTag = "screen_processing_list",
            onBack = viewModel::closeList,
            modifier = modifier,
        ) {
            ProcessingList(
                kind = openList,
                rows = state.rows,
                loading = state.rowsLoading,
            )
        }
    }
}

@Composable
internal fun ProcessingCounters(
    state: ProcessingStatusUiState,
    onOpen: (ProcessingListKind) -> Unit,
) {
    SettingsSection(
        title = "Counts",
        supporting = "Every count opens the rows behind it. Received messages show sender, " +
            "date, and state only.",
        modifier = Modifier.testTag("section_processing_counts"),
        showDivider = false,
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
            supporting = "Messages stored from SMS or import",
            count = state.counts.received,
            testTag = "processing_count_received",
            onClick = { onOpen(ProcessingListKind.RECEIVED) },
        )
        CounterRow(
            label = "Parsed",
            supporting = "Transactions created",
            count = state.counts.parsed,
            testTag = "processing_count_parsed",
            onClick = { onOpen(ProcessingListKind.PARSED) },
        )
        CounterRow(
            label = "Awaiting review",
            supporting = "Low-confidence parses",
            count = state.counts.awaitingReview,
            testTag = "processing_count_awaiting_review",
            onClick = { onOpen(ProcessingListKind.AWAITING_REVIEW) },
        )
        CounterRow(
            label = "Failed",
            supporting = "Messages the parser could not read",
            count = state.counts.failed,
            testTag = "processing_count_failed",
            onClick = { onOpen(ProcessingListKind.FAILED) },
        )
        CounterRow(
            label = "Synced",
            supporting = "Outbox rows accepted by the server",
            count = state.counts.synced,
            testTag = "processing_count_synced",
            onClick = { onOpen(ProcessingListKind.SYNCED) },
        )
        CounterRow(
            label = "Pending",
            supporting = "Outbox rows waiting for the network or a retry",
            count = state.counts.pending,
            testTag = "processing_count_pending",
            onClick = { onOpen(ProcessingListKind.PENDING) },
        )
    }
}

@Composable
private fun CounterRow(
    label: String,
    supporting: String,
    count: Int,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(testTag)
            .clickable(
                onClickLabel = "Open $label list",
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleLarge,
        )
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun ProcessingList(
    kind: ProcessingListKind,
    rows: List<ProcessingListRow>,
    loading: Boolean,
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
                ProcessingRow(row)
                if (index != rows.lastIndex) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
            Text(
                text = if (kind == ProcessingListKind.RECEIVED ||
                    kind == ProcessingListKind.FAILED ||
                    kind == ProcessingListKind.AWAITING_REVIEW
                ) {
                    "Message text is never shown here. Open the review detail to inspect and " +
                        "approve or reject a parse."
                } else {
                    "This list is a local status view; it never includes message text."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun ProcessingRow(row: ProcessingListRow) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.titleMedium,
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

    fun formatTimestamp(
        instant: java.time.Instant,
        zoneId: ZoneId = ZoneId.of("Africa/Cairo"),
    ): String = instant.atZone(zoneId).format(formatter)
}
