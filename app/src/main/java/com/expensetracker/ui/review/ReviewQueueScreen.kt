package com.expensetracker.ui.review

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expensetracker.R
import com.expensetracker.data.repository.ReviewQueueEntry
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState

/**
 * Review queue entry point for T11. The list shows reason, sender, received
 * date, confidence, and a short parsed merchant only; raw SMS text is never
 * part of [ReviewQueueEntry].
 */
@Composable
fun ReviewQueueScreen(
    viewModel: ReviewQueueViewModel,
    onBack: () -> Unit,
    onOpenReview: (reviewItemId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ReviewQueueContent(
        state = state,
        onBack = onBack,
        onOpenReview = onOpenReview,
        modifier = modifier,
    )
}

@Composable
internal fun ReviewQueueContent(
    state: ReviewQueueUiState,
    onBack: () -> Unit,
    onOpenReview: (reviewItemId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("review_queue_screen"),
        topBar = {
            AppTopAppBar(
                title = ReviewText.QUEUE_TITLE,
                navigationIcon = { AppBackButton(onBack = onBack) },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.loading -> CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(32.dp),
                )

                state.failed -> EmptyState(
                    title = "Could not load the review queue",
                    message = "Try again from the transactions screen.",
                    showIcon = false,
                )

                state.entries.isEmpty() -> EmptyState(
                    title = ReviewText.EMPTY_TITLE,
                    message = ReviewText.EMPTY_MESSAGE,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag("review_queue_empty"),
                )

                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item(key = "summary") {
                        Text(
                            text = ReviewText.queueCountLabel(state.entries.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .testTag("review_queue_count"),
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    items(state.entries, key = { it.reviewItemId }) { entry ->
                        ReviewRow(entry = entry, onClick = { onOpenReview(entry.reviewItemId) })
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(start = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewRow(
    entry: ReviewQueueEntry,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("review_item_${entry.reviewItemId}"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = ReviewText.reasonLabel(entry.reason),
                style = MaterialTheme.typography.labelSmall,
                color = when (entry.reason) {
                    ReviewReason.LOW_CONFIDENCE -> MaterialTheme.colorScheme.tertiary
                    ReviewReason.PARSE_FAILURE -> MaterialTheme.colorScheme.error
                },
            )
            if (entry.reason == ReviewReason.LOW_CONFIDENCE) {
                Text(
                    text = ReviewText.confidenceLabel(entry.confidence),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(modifier = Modifier.weight(1f))
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = entry.merchant?.takeIf { it.isNotBlank() } ?: "No merchant parsed",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${entry.sender} · ${ReviewText.receivedLabel(entry)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
