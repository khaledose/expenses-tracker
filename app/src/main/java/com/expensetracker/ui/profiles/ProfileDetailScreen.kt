package com.expensetracker.ui.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import com.expensetracker.ui.components.SectionHeader

/**
 * Read-only profile detail. Fixed order: profile name, type, sender ID, then
 * the Wallets section (the only place a wallet is added) and its wallet rows.
 */
@Composable
internal fun ProfileDetailScreen(
    display: ProfileGroupDisplay,
    actions: ProfilesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_profile_detail"),
    ) {
        AppTopAppBar(
            title = display.group.name,
            navigationIcon = { AppBackButton(onBack = onBack) },
            actions = {
                IconButton(
                    onClick = { actions.onEditProfile(display.group.id) },
                    modifier = Modifier.testTag("profile_edit"),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_edit),
                        contentDescription = ProfilesText.EDIT_PROFILE,
                    )
                }
            },
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("profile_detail_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            item(key = "name") {
                ProfileValueRow(
                    label = ProfilesText.PROFILE_NAME_LABEL,
                    value = display.group.name,
                    modifier = Modifier.testTag("profile_detail_name"),
                )
            }
            item(key = "name_divider") {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
            item(key = "type") {
                ProfileValueRow(
                    label = ProfilesText.PROFILE_TYPE_LABEL,
                    value = display.typeLabel,
                    modifier = Modifier.testTag("profile_detail_type"),
                )
            }
            item(key = "type_divider") {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
            item(key = "sender") {
                ProfileValueRow(
                    label = ProfilesText.SENDER_ID_LABEL,
                    value = if (display.group.isCash) {
                        ProfilesText.NOT_USED_FOR_CASH
                    } else {
                        display.senderLabel
                    },
                    modifier = Modifier.testTag("profile_detail_sender"),
                )
            }
            item(key = "wallets_header") {
                SectionHeader(
                    title = ProfilesText.walletsHeading(display.walletCount),
                    trailing = {
                        IconButton(
                            onClick = { actions.onAddWallet(display.group.id) },
                            modifier = Modifier.testTag("wallet_add"),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = ProfilesText.ADD_WALLET,
                            )
                        }
                    },
                )
            }

            if (display.wallets.isEmpty()) {
                item(key = "no_wallets") {
                    Text(
                        text = ProfilesText.NO_WALLETS,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .testTag("profile_detail_no_wallets"),
                    )
                }
            }

            display.wallets.forEachIndexed { index, wallet ->
                item(key = wallet.profile.id) {
                    if (index > 0) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    WalletRow(
                        display = wallet,
                        onEdit = actions.onEditWallet,
                    )
                }
            }
        }
    }
}

@Composable
private fun WalletRow(
    display: WalletRowDisplay,
    onEdit: (String) -> Unit,
) {
    val profile = display.profile
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag(display.testTag)
            .clickable(
                onClickLabel = "Edit ${profile.name}",
                role = Role.Button,
            ) { onEdit(profile.id) }
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = profile.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = display.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            display.billing?.let { billing ->
                Text(
                    text = billing,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("wallet_billing_${profile.id}"),
                )
            }
            display.overrideSender?.let { sender ->
                Text(
                    text = "Override · $sender",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("wallet_override_${profile.id}"),
                )
            }
            Text(
                text = display.transactionCountLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("wallet_count_${profile.id}"),
            )
            StatusBadges(
                autoCreated = profile.autoCreated,
                needsSetup = profile.needsSetup,
                testId = profile.id,
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
