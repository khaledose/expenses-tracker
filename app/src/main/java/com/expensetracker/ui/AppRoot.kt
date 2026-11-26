package com.expensetracker.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.ui.budgets.BudgetsScreen
import com.expensetracker.ui.budgets.BudgetsViewModel
import com.expensetracker.ui.components.PlaceholderScreen
import com.expensetracker.ui.dashboard.DashboardScreen
import com.expensetracker.ui.profiles.BanksProfilesScreen
import com.expensetracker.ui.profiles.ProfilesViewModel
import com.expensetracker.ui.settings.SettingsDestination
import com.expensetracker.ui.settings.SettingsHubScreen
import com.expensetracker.ui.settings.SettingsScreen
import com.expensetracker.ui.settings.SettingsSubpagePlaceholder
import com.expensetracker.ui.settings.SettingsViewModel
import com.expensetracker.ui.transactions.TransactionsScreen
import com.expensetracker.ui.transactions.TransactionsViewModel

/** Top-level pages reachable from the bottom dock, in display order. */
enum class AppDestination(
    val label: String,
    @DrawableRes val iconRes: Int,
) {
    DASHBOARD("Dashboard", R.drawable.ic_dashboard),
    TRANSACTIONS("Transactions", R.drawable.ic_receipt_long),
    BUDGETS("Budgets", R.drawable.ic_budget),
    SETTINGS("Settings", R.drawable.ic_settings),
}

/** One Settings tab's tiny back stack; there are no nested fragment graphs. */
sealed interface SettingsRoute {
    data object Root : SettingsRoute

    data class Subpage(val destination: SettingsDestination) : SettingsRoute
}

private val SettingsRouteSaver: Saver<SettingsRoute, String> = Saver(
    save = { route ->
        when (route) {
            SettingsRoute.Root -> "root"
            is SettingsRoute.Subpage -> "sub:${route.destination.name}"
        }
    },
    restore = { saved ->
        when {
            saved == "root" -> SettingsRoute.Root
            saved.startsWith("sub:") -> {
                val name = saved.removePrefix("sub:")
                SettingsDestination.entries
                    .firstOrNull { it.name == name }
                    ?.let { SettingsRoute.Subpage(it) }
                    ?: SettingsRoute.Root
            }

            else -> SettingsRoute.Root
        }
    },
)

/**
 * The app shell. Keeps the four top-level surfaces under one Scaffold and owns
 * the dock selection plus the Settings back stack, so no navigation library is
 * required. Each destination keeps its own saved state, and Back unwinds the
 * Settings stack before leaving the selected tab.
 */
@Composable
fun AppRoot(
    settingsViewModel: SettingsViewModel,
    transactionsViewModel: TransactionsViewModel,
    budgetsViewModel: BudgetsViewModel,
    profilesViewModel: ProfilesViewModel,
) {
    AppShell(
        transactionsContent = { modifier, onOpenSettings ->
            TransactionsScreen(
                viewModel = transactionsViewModel,
                modifier = modifier,
                onOpenSettings = onOpenSettings,
            )
        },
        budgetsContent = { modifier ->
            BudgetsScreen(viewModel = budgetsViewModel, modifier = modifier)
        },
        // Temporary T07 bridge: the existing setup surface stays reachable
        // under Parser until T16 splits parser, sync, and status controls.
        parserContent = { modifier, onBack ->
            SettingsScreen(
                viewModel = settingsViewModel,
                modifier = modifier,
                title = SettingsDestination.PARSER.label,
                onBack = onBack,
            )
        },
        banksProfilesContent = { modifier, onBack ->
            BanksProfilesScreen(
                viewModel = profilesViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
    )
}

/**
 * Stateful shell with the feature content injected. Keeping the Transactions
 * and Parser bodies as lambdas lets Compose UI tests exercise dock selection,
 * the Settings hub, Back, and state restoration without Hilt or a real feed.
 */
@Composable
internal fun AppShell(
    transactionsContent: @Composable (Modifier, onOpenSettings: () -> Unit) -> Unit,
    parserContent: @Composable (Modifier, onBack: () -> Unit) -> Unit,
    budgetsContent: @Composable (Modifier) -> Unit = { modifier ->
        // Shell tests and previews without a Budgets ViewModel still get the
        // destination and its stable tag; the app injects the real screen.
        PlaceholderScreen(
            title = "Budgets",
            explanation = "Category budgets with periods, limits, and progress against spending.",
            testTag = "screen_budgets",
            modifier = modifier,
        )
    },
    banksProfilesContent: @Composable (Modifier, onBack: () -> Unit) -> Unit = { modifier, onBack ->
        SettingsSubpagePlaceholder(
            destination = SettingsDestination.BANKS_PROFILES,
            onBack = onBack,
            modifier = modifier,
        )
    },
    startDestination: AppDestination = AppDestination.TRANSACTIONS,
) {
    var selectedIndex by rememberSaveable { mutableIntStateOf(startDestination.ordinal) }
    var settingsRoute by rememberSaveable(stateSaver = SettingsRouteSaver) {
        mutableStateOf<SettingsRoute>(SettingsRoute.Root)
    }
    val destinations = AppDestination.entries
    val current = destinations[selectedIndex.coerceIn(0, destinations.lastIndex)]
    val hasSettingsSubpage =
        current == AppDestination.SETTINGS && settingsRoute is SettingsRoute.Subpage

    fun select(destination: AppDestination) {
        if (destination == current) {
            // Re-selecting the current destination returns it to its root.
            if (destination == AppDestination.SETTINGS) {
                settingsRoute = SettingsRoute.Root
            }
        } else {
            selectedIndex = destination.ordinal
        }
    }

    BackHandler(enabled = hasSettingsSubpage || current != startDestination) {
        when {
            hasSettingsSubpage -> settingsRoute = SettingsRoute.Root
            current != startDestination -> selectedIndex = startDestination.ordinal
        }
    }

    val saveableStateHolder = rememberSaveableStateHolder()
    val stateKey = when {
        current == AppDestination.SETTINGS && settingsRoute is SettingsRoute.Subpage ->
            "settings_${(settingsRoute as SettingsRoute.Subpage).destination.name}"

        else -> current.name
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // Each page owns a top app bar that consumes the status-bar inset; the
        // dock consumes the navigation-bar inset. A second system inset here
        // would double the gap above the titles.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(
                modifier = Modifier.testTag("app_bottom_dock"),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp,
            ) {
                destinations.forEach { destination ->
                    NavigationBarItem(
                        selected = current == destination,
                        onClick = { select(destination) },
                        icon = {
                            Icon(
                                painter = painterResource(destination.iconRes),
                                // The visible label already names the item.
                                contentDescription = null,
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
        saveableStateHolder.SaveableStateProvider(stateKey) {
            when (current) {
                AppDestination.DASHBOARD -> DashboardScreen(contentModifier)

                AppDestination.TRANSACTIONS -> transactionsContent(contentModifier) {
                    select(AppDestination.SETTINGS)
                }

                AppDestination.BUDGETS -> budgetsContent(contentModifier)

                AppDestination.SETTINGS -> when (val route = settingsRoute) {
                    SettingsRoute.Root -> SettingsHubScreen(
                        onOpenDestination = { settingsRoute = SettingsRoute.Subpage(it) },
                        modifier = contentModifier,
                    )

                    is SettingsRoute.Subpage -> {
                        val onBack = { settingsRoute = SettingsRoute.Root }
                        when (route.destination) {
                            SettingsDestination.PARSER -> parserContent(contentModifier, onBack)

                            SettingsDestination.BANKS_PROFILES ->
                                banksProfilesContent(contentModifier, onBack)

                            else -> SettingsSubpagePlaceholder(
                                destination = route.destination,
                                onBack = onBack,
                                modifier = contentModifier,
                            )
                        }
                    }
                }
            }
        }
    }
}
