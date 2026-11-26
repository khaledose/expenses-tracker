package com.expensetracker.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.ui.settings.SettingsScreen
import com.expensetracker.ui.settings.SettingsViewModel
import com.expensetracker.ui.transactions.TransactionsScreen
import com.expensetracker.ui.transactions.TransactionsViewModel

/** Top-level pages reachable from the bottom dock. */
enum class AppDestination(
    val label: String,
    @DrawableRes val iconRes: Int,
) {
    TRANSACTIONS("Transactions", R.drawable.ic_receipt_long),
    SETTINGS("Settings", R.drawable.ic_settings),
}

/**
 * The app shell. Keeps the two surfaces alive under one Scaffold and owns the
 * bottom navigation selection, so no navigation library is required.
 */
@Composable
fun AppRoot(
    settingsViewModel: SettingsViewModel,
    transactionsViewModel: TransactionsViewModel,
) {
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    val destinations = AppDestination.entries
    val current = destinations[selectedIndex.coerceIn(0, destinations.lastIndex)]

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // Each page owns a top app bar that consumes the status-bar inset; the
        // dock consumes the navigation-bar inset. A second system inset here
        // would double the gap above the titles.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp,
            ) {
                destinations.forEachIndexed { index, destination ->
                    NavigationBarItem(
                        selected = current == destination,
                        onClick = { selectedIndex = index },
                        icon = {
                            Icon(
                                painter = painterResource(destination.iconRes),
                                contentDescription = destination.label,
                            )
                        },
                        label = { Text(destination.label) },
                        modifier = Modifier.testTag(
                            "nav_${destination.name.lowercase()}",
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        val contentModifier = Modifier.padding(innerPadding)
        when (current) {
            AppDestination.TRANSACTIONS -> TransactionsScreen(
                viewModel = transactionsViewModel,
                modifier = contentModifier,
                onOpenSettings = { selectedIndex = AppDestination.SETTINGS.ordinal },
            )

            AppDestination.SETTINGS -> SettingsScreen(
                viewModel = settingsViewModel,
                modifier = contentModifier,
            )
        }
    }
}
