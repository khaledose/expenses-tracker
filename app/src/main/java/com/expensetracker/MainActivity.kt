package com.expensetracker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.expensetracker.notifications.NotificationIntentContract
import com.expensetracker.notifications.NotificationTarget
import com.expensetracker.ui.AppRoot
import com.expensetracker.ui.budgets.BudgetsViewModel
import com.expensetracker.ui.categories.CategoriesViewModel
import com.expensetracker.ui.dashboard.DashboardViewModel
import com.expensetracker.ui.merchants.MerchantsViewModel
import com.expensetracker.ui.profiles.ProfilesViewModel
import com.expensetracker.ui.review.ReviewDetailViewModel
import com.expensetracker.ui.review.ReviewQueueViewModel
import com.expensetracker.ui.settings.DataManagementViewModel
import com.expensetracker.ui.settings.NotificationsViewModel
import com.expensetracker.ui.settings.ProcessingStatusViewModel
import com.expensetracker.ui.settings.SettingsViewModel
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import com.expensetracker.ui.transactions.TransactionsViewModel
import dagger.hilt.android.AndroidEntryPoint

/**
 * The only activity. Hosts the transactions feed and setup/settings surfaces
 * behind a bottom navigation dock, and routes notification taps through the
 * shared [NotificationIntentContract].
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val transactionViewModel: TransactionsViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()
    private val budgetsViewModel: BudgetsViewModel by viewModels()
    private val dashboardViewModel: DashboardViewModel by viewModels()
    private val reviewQueueViewModel: ReviewQueueViewModel by viewModels()
    private val reviewDetailViewModel: ReviewDetailViewModel by viewModels()
    private val profilesViewModel: ProfilesViewModel by viewModels()
    private val merchantsViewModel: MerchantsViewModel by viewModels()
    private val categoriesViewModel: CategoriesViewModel by viewModels()
    private val processingStatusViewModel: ProcessingStatusViewModel by viewModels()
    private val notificationsViewModel: NotificationsViewModel by viewModels()
    private val dataManagementViewModel: DataManagementViewModel by viewModels()

    /**
     * The latest notification tap. Compose observes this; the surface that
     * claims the target clears it so a configuration change does not reopen it.
     */
    private var notificationTarget by mutableStateOf<NotificationTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        notificationTarget = NotificationIntentContract.readTarget(intent)
        enableEdgeToEdge()
        setContent {
            ExpensesTrackerTheme {
                AppRoot(
                    settingsViewModel = settingsViewModel,
                    transactionsViewModel = transactionViewModel,
                    budgetsViewModel = budgetsViewModel,
                    dashboardViewModel = dashboardViewModel,
                    reviewQueueViewModel = reviewQueueViewModel,
                    reviewDetailViewModel = reviewDetailViewModel,
                    profilesViewModel = profilesViewModel,
                    merchantsViewModel = merchantsViewModel,
                    categoriesViewModel = categoriesViewModel,
                    processingStatusViewModel = processingStatusViewModel,
                    notificationsViewModel = notificationsViewModel,
                    dataManagementViewModel = dataManagementViewModel,
                    notificationTarget = notificationTarget,
                    onNotificationTargetConsumed = { notificationTarget = null },
                )
            }
        }
    }

    /**
     * The notification intents use SINGLE_TOP, so an existing activity receives
     * the tap here instead of being re-created.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        NotificationIntentContract.readTarget(intent)?.let { notificationTarget = it }
    }
}
