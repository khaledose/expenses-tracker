package com.expensetracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.expensetracker.ui.settings.SettingsScreen
import com.expensetracker.ui.settings.SettingsViewModel
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * The only activity: hosts the setup/settings surface. There is deliberately
 * no transaction list or navigation graph in this phase.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ExpensesTrackerTheme {
                SettingsScreen(viewModel = viewModel)
            }
        }
    }
}
