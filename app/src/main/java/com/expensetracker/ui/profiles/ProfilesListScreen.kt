package com.expensetracker.ui.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.components.EmptyState

/**
 * Profiles list: one flat row per profile group. Wallets live on the detail
 * surface, never here. Unassigned stays a summary row at the bottom.
 */
@Composable
internal fun ProfilesListScreen(
    state: ProfilesUiState,
    actions: ProfilesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_profiles"),
    ) {
        AppTopAppBar(
            title = ProfilesText.TITLE,
            navigationIcon = { AppBackButton(onBack = onBack) },
            actions = {
                IconButton(
                    onClick = actions.onAddProfile,
                    modifier = Modifier.testTag("profile_add"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = ProfilesText.ADD_PROFILE,
                    )
                }
            },
        )

        when {
            state.loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("profiles_loading"),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            }

            state.loadError != null -> EmptyState(
                title = "Profiles unavailable",
                message = state.loadError,
                showIcon = false,
                modifier = Modifier.testTag("profiles_error"),
            )

            else -> ProfilesList(
                state = state,
                actions = actions,
            )
        }
    }
}

@Composable
private fun ProfilesList(
    state: ProfilesUiState,
    actions: ProfilesActions,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("profiles_list"),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (state.groups.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = ProfilesText.NO_PROFILES_TITLE,
                    message = ProfilesText.NO_PROFILES,
                    showIcon = false,
                    modifier = Modifier.testTag("profiles_empty"),
                )
            }
        }

        state.groups.forEachIndexed { index, group ->
            item(key = "group_${group.group.id}") {
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                ProfileGroupRow(
                    display = group,
                    onOpen = actions.onOpenDetail,
                )
            }
        }

        item(key = "unassigned") {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            UnassignedRow(count = state.unassignedCount)
        }
    }
}

@Composable
private fun ProfileGroupRow(
    display: ProfileGroupDisplay,
    onOpen: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag(display.testTag)
            .clickable(
                onClickLabel = "Open ${display.group.name}",
                role = Role.Button,
            ) { onOpen(display.group.id) }
            .semantics(mergeDescendants = true) {}
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = display.group.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${display.typeLabel} · ${ProfilesText.walletCountLabel(display.walletCount)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!display.group.isCash) {
                Text(
                    text = display.senderLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("profile_sender_${display.group.id}"),
                )
            }
            StatusBadges(
                autoCreated = display.group.autoCreated,
                needsSetup = display.group.needsSetup,
                testId = display.group.id,
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun UnassignedRow(count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_unassigned")
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = ProfilesText.UNASSIGNED,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = ProfilesText.unassignedSummary(count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
