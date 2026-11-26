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
import androidx.compose.runtime.LaunchedEffect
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
import com.expensetracker.notifications.NotificationDestination
import com.expensetracker.notifications.NotificationTarget
import com.expensetracker.ui.budgets.BudgetsScreen
import com.expensetracker.ui.budgets.BudgetsViewModel
import com.expensetracker.ui.categories.CategoriesScreen
import com.expensetracker.ui.categories.CategoriesViewModel
import com.expensetracker.ui.components.PlaceholderScreen
import com.expensetracker.ui.dashboard.DashboardScreen
import com.expensetracker.ui.dashboard.DashboardViewModel
import com.expensetracker.ui.merchants.MerchantsScreen
import com.expensetracker.ui.merchants.MerchantsViewModel
import com.expensetracker.ui.profiles.BanksProfilesScreen
import com.expensetracker.ui.profiles.ProfilesViewModel
import com.expensetracker.ui.review.ReviewDetailViewModel
import com.expensetracker.ui.review.ReviewQueueViewModel
import com.expensetracker.ui.settings.DataManagementScreen
import com.expensetracker.ui.settings.DataManagementViewModel
import com.expensetracker.ui.settings.NotificationsScreen
import com.expensetracker.ui.settings.NotificationsViewModel
import com.expensetracker.ui.settings.ParserScreen
import com.expensetracker.ui.settings.ProcessingStatusScreen
import com.expensetracker.ui.settings.ProcessingStatusViewModel
import com.expensetracker.ui.settings.SettingsDestination
import com.expensetracker.ui.settings.SettingsHubScreen
import com.expensetracker.ui.settings.SettingsSubpagePlaceholder
import com.expensetracker.ui.settings.SettingsViewModel
import com.expensetracker.ui.settings.SmsAccessScreen
import com.expensetracker.ui.settings.SyncServerScreen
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
 * What the shell hands the Transactions surface: the one-shot review deep link
 * and a reset counter that increments when the user re-selects the current tab.
 */
data class TransactionsEntryPoint(
    val reviewItemId: String? = null,
    val resetSignal: Int = 0,
)

/**
 * The app shell. Keeps the four top-level surfaces under one Scaffold and owns
 * the dock selection plus the Settings back stack, so no navigation library is
 * required. Each destination keeps its own saved state, and Back unwinds the
 * Settings stack before leaving the selected tab.
 *
 * Review notification taps arrive as [notificationTarget] and are routed to the
 * Transactions review detail by the surface that owns that back stack. Other
 * destinations (budget, invoice, new card) are T14/T16 hooks: the shell already
 * has the target, but no surface claims it yet.
 */
@Composable
fun AppRoot(
    settingsViewModel: SettingsViewModel,
    transactionsViewModel: TransactionsViewModel,
    budgetsViewModel: BudgetsViewModel,
    dashboardViewModel: DashboardViewModel,
    reviewQueueViewModel: ReviewQueueViewModel,
    reviewDetailViewModel: ReviewDetailViewModel,
    profilesViewModel: ProfilesViewModel,
    merchantsViewModel: MerchantsViewModel,
    categoriesViewModel: CategoriesViewModel,
    processingStatusViewModel: ProcessingStatusViewModel,
    notificationsViewModel: NotificationsViewModel,
    dataManagementViewModel: DataManagementViewModel,
    notificationTarget: NotificationTarget? = null,
    onNotificationTargetConsumed: () -> Unit = {},
) {
    val reviewItemId = notificationTarget
        ?.takeIf { target ->
            target.destination == NotificationDestination.REVIEW ||
                target.destination == NotificationDestination.REVIEW_FAILURE
        }
        ?.entityId

    AppShell(
        dashboardContent = { modifier, onOpenBudgets ->
            DashboardScreen(
                viewModel = dashboardViewModel,
                onOpenBudgets = onOpenBudgets,
                modifier = modifier,
            )
        },
        transactionsContent = { modifier, entryPoint, onOpenSettings, onOpenBillingSetup ->
            TransactionsScreen(
                viewModel = transactionsViewModel,
                reviewQueueViewModel = reviewQueueViewModel,
                reviewDetailViewModel = reviewDetailViewModel,
                modifier = modifier,
                initialReviewItemId = entryPoint.reviewItemId,
                onInitialReviewConsumed = onNotificationTargetConsumed,
                resetSignal = entryPoint.resetSignal,
                onOpenSettings = onOpenSettings,
                onOpenBillingSetup = onOpenBillingSetup,
            )
        },
        budgetsContent = { modifier ->
            BudgetsScreen(viewModel = budgetsViewModel, modifier = modifier)
        },
        parserContent = { modifier, onBack ->
            ParserScreen(
                viewModel = settingsViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
        notificationReviewItemId = reviewItemId,
        profilesContent = { modifier, onBack ->
            BanksProfilesScreen(
                viewModel = profilesViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
        merchantsContent = { modifier, onBack ->
            MerchantsScreen(
                viewModel = merchantsViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
        onOpenProfileEditor = profilesViewModel::openEditProfile,
        categoriesContent = { modifier, onBack ->
            CategoriesScreen(
                viewModel = categoriesViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
        smsAccessContent = { modifier, onBack ->
            SmsAccessScreen(
                viewModel = settingsViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
        syncServerContent = { modifier, onBack ->
            SyncServerScreen(
                viewModel = settingsViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
        processingStatusContent = { modifier, onBack ->
            ProcessingStatusScreen(
                viewModel = processingStatusViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
        notificationsContent = { modifier, onBack ->
            NotificationsScreen(
                viewModel = notificationsViewModel,
                onBack = onBack,
                modifier = modifier,
            )
        },
        dataManagementContent = { modifier, onBack ->
            DataManagementScreen(
                viewModel = dataManagementViewModel,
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
    dashboardContent: @Composable (Modifier, onOpenBudgets: () -> Unit) -> Unit = { modifier, _ ->
        // Shell tests and previews without a Dashboard ViewModel still get the
        // destination and its stable tag; the app injects the real screen.
        PlaceholderScreen(
            title = "Dashboard",
            explanation = "Spending totals, category trends, and budget status for the selected period.",
            testTag = "screen_dashboard",
            modifier = modifier,
        )
    },
    transactionsContent: @Composable (
        Modifier,
        TransactionsEntryPoint,
        onOpenSettings: () -> Unit,
        onOpenProfileEditor: (String) -> Unit,
    ) -> Unit,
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
    notificationReviewItemId: String? = null,
    profilesContent: @Composable (Modifier, onBack: () -> Unit) -> Unit = { modifier, onBack ->
        SettingsSubpagePlaceholder(
            destination = SettingsDestination.PROFILES,
            onBack = onBack,
            modifier = modifier,
        )
    },
    merchantsContent: @Composable (Modifier, onBack: () -> Unit) -> Unit = { modifier, onBack ->
        SettingsSubpagePlaceholder(
            destination = SettingsDestination.MERCHANTS,
            onBack = onBack,
            modifier = modifier,
        )
    },
    /** Applies a profile editor request before the Settings subpage is shown. */
    onOpenProfileEditor: (String) -> Unit = {},
    categoriesContent: @Composable (Modifier, onBack: () -> Unit) -> Unit = { modifier, onBack ->
        SettingsSubpagePlaceholder(
            destination = SettingsDestination.CATEGORIES,
            onBack = onBack,
            modifier = modifier,
        )
    },
    smsAccessContent: @Composable (Modifier, onBack: () -> Unit) -> Unit = { modifier, onBack ->
        SettingsSubpagePlaceholder(
            destination = SettingsDestination.SMS_ACCESS,
            onBack = onBack,
            modifier = modifier,
        )
    },
    syncServerContent: @Composable (Modifier, onBack: () -> Unit) -> Unit = { modifier, onBack ->
        SettingsSubpagePlaceholder(
            destination = SettingsDestination.SYNC_SERVER,
            onBack = onBack,
            modifier = modifier,
        )
    },
    processingStatusContent: @Composable (Modifier, onBack: () -> Unit) -> Unit =
        { modifier, onBack ->
            SettingsSubpagePlaceholder(
                destination = SettingsDestination.PROCESSING_STATUS,
                onBack = onBack,
                modifier = modifier,
            )
        },
    notificationsContent: @Composable (Modifier, onBack: () -> Unit) -> Unit =
        { modifier, onBack ->
            SettingsSubpagePlaceholder(
                destination = SettingsDestination.NOTIFICATIONS,
                onBack = onBack,
                modifier = modifier,
            )
        },
    dataManagementContent: @Composable (Modifier, onBack: () -> Unit) -> Unit =
        { modifier, onBack ->
            SettingsSubpagePlaceholder(
                destination = SettingsDestination.DATA_MANAGEMENT,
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
    var transactionsResetSignal by rememberSaveable { mutableIntStateOf(0) }
    val destinations = AppDestination.entries
    val current = destinations[selectedIndex.coerceIn(0, destinations.lastIndex)]
    val hasSettingsSubpage =
        current == AppDestination.SETTINGS && settingsRoute is SettingsRoute.Subpage

    // A review notification must land on the Transactions tab even when the
    // user was elsewhere; the surface then opens its detail route.
    LaunchedEffect(notificationReviewItemId) {
        if (notificationReviewItemId != null) {
            selectedIndex = AppDestination.TRANSACTIONS.ordinal
        }
    }

    fun select(destination: AppDestination) {
        if (destination == current) {
            // Re-selecting the current destination returns it to its root.
            when (destination) {
                AppDestination.SETTINGS -> settingsRoute = SettingsRoute.Root
                // The feed itself is the root; this pops review queue/detail.
                AppDestination.TRANSACTIONS -> transactionsResetSignal += 1
                else -> Unit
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

    // T14 invoice setup: stage the requested profile editor, then open the
    // Profiles subpage so the user lands on the form, not the hub.
    val openProfileEditor: (String) -> Unit = { profileId ->
        onOpenProfileEditor(profileId)
        selectedIndex = AppDestination.SETTINGS.ordinal
        settingsRoute = SettingsRoute.Subpage(SettingsDestination.PROFILES)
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
                AppDestination.DASHBOARD ->
                    dashboardContent(contentModifier) { select(AppDestination.BUDGETS) }

                AppDestination.TRANSACTIONS -> transactionsContent(
                    contentModifier,
                    TransactionsEntryPoint(
                        reviewItemId = notificationReviewItemId,
                        resetSignal = transactionsResetSignal,
                    ),
                    { select(AppDestination.SETTINGS) },
                    openProfileEditor,
                )

                AppDestination.BUDGETS -> budgetsContent(contentModifier)

                AppDestination.SETTINGS -> when (val route = settingsRoute) {
                    SettingsRoute.Root -> SettingsHubScreen(
                        onOpenDestination = { settingsRoute = SettingsRoute.Subpage(it) },
                        modifier = contentModifier,
                    )

                    is SettingsRoute.Subpage -> {
                        val onBack = { settingsRoute = SettingsRoute.Root }
                        when (route.destination) {
                            SettingsDestination.SMS_ACCESS ->
                                smsAccessContent(contentModifier, onBack)

                            SettingsDestination.PARSER -> parserContent(contentModifier, onBack)

                            SettingsDestination.SYNC_SERVER ->
                                syncServerContent(contentModifier, onBack)

                            SettingsDestination.PROCESSING_STATUS ->
                                processingStatusContent(contentModifier, onBack)

                            SettingsDestination.PROFILES ->
                                profilesContent(contentModifier, onBack)

                            SettingsDestination.MERCHANTS ->
                                merchantsContent(contentModifier, onBack)

                            SettingsDestination.CATEGORIES ->
                                categoriesContent(contentModifier, onBack)

                            SettingsDestination.NOTIFICATIONS ->
                                notificationsContent(contentModifier, onBack)

                            SettingsDestination.DATA_MANAGEMENT ->
                                dataManagementContent(contentModifier, onBack)
                        }
                    }
                }
            }
        }
    }
}
