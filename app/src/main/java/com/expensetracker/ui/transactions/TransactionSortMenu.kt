package com.expensetracker.ui.transactions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.domain.model.TransactionSort

/**
 * The compact, always-visible sort control in the Transactions summary line:
 * the current order as a text button that opens a Material dropdown menu.
 * Selecting an order applies immediately; the sheet offers the same five
 * choices through a picker row.
 */
@Composable
internal fun TransactionSortMenu(
    sort: TransactionSort,
    onSelect: (TransactionSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        TextButton(
            onClick = { expanded = true },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("transactions_sort"),
        ) {
            Text(
                text = TransactionsText.sortLabel(sort),
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(
                painter = painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(18.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            TransactionSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(TransactionsText.sortLabel(option)) },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                    leadingIcon = if (option == sort) {
                        {
                            Icon(
                                painter = painterResource(R.drawable.ic_check),
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.testTag("transactions_sort_${option.name.lowercase()}"),
                )
            }
        }
    }
}
