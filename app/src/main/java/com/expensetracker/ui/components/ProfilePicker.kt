package com.expensetracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileType

/** One row in a [ProfilePicker]. A null [id] is the Unassigned row. */
data class ProfilePickerOption(
    val id: String?,
    val label: String,
    val supporting: String?,
)

/**
 * Shared profile chooser for manual entry, review approval, and filters.
 *
 * The picker is two-level: the wallet is the selectable value and the
 * supporting line names its parent profile (Cash, a bank, a mobile wallet, or
 * another account). Cash is listed first when present, then live wallets by
 * name. Unassigned is opt-in because an editor such as a merge target must not
 * offer it. Excluded ids let the current wallet be omitted from a merge target
 * list. Passing no [groups] keeps the flat v5 behaviour for callers that have
 * not loaded the hierarchy yet.
 */
@Composable
fun ProfilePicker(
    profiles: List<Profile>,
    selectedProfileId: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Profile",
    includeUnassigned: Boolean = true,
    includeCash: Boolean = true,
    excludeProfileIds: Set<String> = emptySet(),
    groups: List<ProfileGroup> = emptyList(),
    enabled: Boolean = true,
    error: String? = null,
    testTag: String = "profile_picker",
) {
    val options = remember(
        profiles,
        groups,
        includeUnassigned,
        includeCash,
        excludeProfileIds,
    ) {
        buildProfilePickerOptions(
            profiles = profiles,
            groups = groups,
            includeUnassigned = includeUnassigned,
            includeCash = includeCash,
            excludeProfileIds = excludeProfileIds,
        )
    }
    val selected = options.firstOrNull { it.id == selectedProfileId }
    val value = selected?.label ?: if (selectedProfileId == null && includeUnassigned) {
        "Unassigned"
    } else {
        "Choose a profile"
    }

    var expanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(testTag)
                    .semantics { contentDescription = "$label: $value" },
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    selected?.supporting?.let { supporting ->
                        Text(
                            text = supporting,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(option.label)
                                option.supporting?.let { supporting ->
                                    Text(
                                        text = supporting,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        onClick = {
                            onSelect(option.id)
                            expanded = false
                        },
                        modifier = Modifier.testTag(
                            "${testTag}_option_${option.id ?: "unassigned"}",
                        ),
                    )
                }
            }
        }
        error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** Pure option builder, also used by tests and the merge dialog. */
fun buildProfilePickerOptions(
    profiles: List<Profile>,
    groups: List<ProfileGroup> = emptyList(),
    includeUnassigned: Boolean = true,
    includeCash: Boolean = true,
    excludeProfileIds: Set<String> = emptySet(),
): List<ProfilePickerOption> {
    val groupNames = groups.associate { it.id to it.name }
    val cash = profiles
        .filter { includeCash && it.type == ProfileType.CASH && it.id !in excludeProfileIds }
        .sortedBy { it.name.lowercase() }
        .map { profile ->
            ProfilePickerOption(
                id = profile.id,
                label = profile.name,
                supporting = groupNames[profile.groupId]
                    ?.let { groupName -> "$groupName · Built-in" }
                    ?: "Built-in profile",
            )
        }
    val others = profiles
        .filter { it.type != ProfileType.CASH && it.id !in excludeProfileIds }
        .sortedBy { it.name.lowercase() }
        .map { profile ->
            ProfilePickerOption(
                id = profile.id,
                label = profile.name,
                supporting = profilePickerSupporting(
                    profile = profile,
                    groupName = groupNames[profile.groupId],
                ),
            )
        }
    return buildList {
        addAll(cash)
        addAll(others)
        if (includeUnassigned) {
            add(
                ProfilePickerOption(
                    id = null,
                    label = "Unassigned",
                    supporting = "No profile",
                ),
            )
        }
    }
}

/**
 * Short supporting line shared by the picker and the profile list. When the
 * parent profile is known it leads the line so every option reads
 * "group · wallet detail".
 */
fun profilePickerSupporting(
    profile: Profile,
    groupName: String? = null,
): String = buildList {
    groupName?.let { add(it) }
    add(profileTypeLabel(profile.type))
    profile.last4?.let { add(maskedLast4(it)) }
}.joinToString(" · ")

fun profileTypeLabel(type: ProfileType): String = when (type) {
    ProfileType.CASH -> "Cash"
    ProfileType.DEBIT -> "Debit card"
    ProfileType.CREDIT -> "Credit card"
    ProfileType.PREPAID -> "Prepaid card"
    ProfileType.WALLET -> "Wallet"
    ProfileType.UNSPECIFIED -> "Unspecified"
}

/** Last four digits only; the stored identifier is never shown in full. */
fun maskedLast4(last4: String): String = "•••• $last4"
