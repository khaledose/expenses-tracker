package com.expensetracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.expensetracker.ui.AppRoot
import com.expensetracker.ui.budgets.BudgetsViewModel
import com.expensetracker.ui.profiles.ProfilesViewModel
import com.expensetracker.ui.settings.SettingsViewModel
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import com.expensetracker.ui.transactions.TransactionsViewModel
import dagger.hilt.android.AndroidEntryPoint

/**
 * The only activity. Hosts the transactions feed and setup/settings surfaces
 * behind a bottom navigation dock.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val transactionViewModel: TransactionsViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()
    private val budgetsViewModel: BudgetsViewModel by viewModels()
    private val profilesViewModel: ProfilesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ExpensesTrackerTheme {
                AppRoot(
                    settingsViewModel = settingsViewModel,
                    transactionsViewModel = transactionViewModel,
                    budgetsViewModel = budgetsViewModel,
                    profilesViewModel = profilesViewModel,
                )
            }
        }
    }
}
