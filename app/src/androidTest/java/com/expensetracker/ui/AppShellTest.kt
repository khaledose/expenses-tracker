package com.expensetracker.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.settings.SettingsDestination
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Shell-level Compose tests. The Transactions and Parser bodies are replaced by
 * tagged fakes so the test covers only the shell, dock, Settings hub, Back
 * handling, and saved state rather than the feature screens of other tasks.
 */
class AppShellTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setShell() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, onOpenSettings, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) {
                            Text("Transactions")
                            androidx.compose.material3.TextButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.testTag("test_open_settings"),
                            ) {
                                Text("Open settings")
                            }
                        }
                    },
                    parserContent = { modifier, onBack ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag(SettingsDestination.PARSER.screenTag),
                        ) {
                            AppTopAppBar(
                                title = SettingsDestination.PARSER.label,
                                navigationIcon = { AppBackButton(onBack = onBack) },
                            )
                            Text("Parser")
                        }
                    },
                )
            }
        }
    }

    private fun pressSystemBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }

    @Test
    fun dockHasExactlyFourDestinationsAndSelectsEach() {
        setShell()

        composeRule.onAllNodes(
            hasClickAction() and hasAnyAncestor(hasTestTag("app_bottom_dock")),
        ).assertCountEquals(4)

        // The app opens on the transaction feed.
        composeRule.onNodeWithTag("test_transactions").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_dashboard").performClick()
        composeRule.onNodeWithTag("screen_dashboard").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_budgets").performClick()
        composeRule.onNodeWithTag("screen_budgets").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_transactions").performClick()
        composeRule.onNodeWithTag("test_transactions").assertIsDisplayed()
    }

    @Test
    fun settingsHubOpensEveryDestination() {
        setShell()
        composeRule.onNodeWithTag("nav_settings").performClick()

        SettingsDestination.entries.forEach { destination ->
            composeRule.onNodeWithTag(destination.itemTag).performClick()
            composeRule.onNodeWithTag(destination.screenTag).assertIsDisplayed()

            composeRule.onNodeWithContentDescription("Back").performClick()
            composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()
        }
    }

    @Test
    fun systemBackReturnsToTheHubThenToTheStartTab() {
        setShell()
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag(SettingsDestination.CATEGORIES.itemTag).performClick()
        composeRule.onNodeWithTag("screen_categories").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("test_transactions").assertIsDisplayed()
    }

    @Test
    fun reselectingSettingsReturnsToTheHub() {
        setShell()
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag(SettingsDestination.NOTIFICATIONS.itemTag).performClick()
        composeRule.onNodeWithTag("screen_notifications").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()
    }

    @Test
    fun reselectingTransactionsIncrementsItsResetSignal() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, entryPoint, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) {
                            Text(
                                text = "reset=${entryPoint.resetSignal}",
                                modifier = Modifier.testTag("test_reset_signal"),
                            )
                        }
                    },
                    parserContent = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithTag("test_reset_signal").assertTextContains("reset=0")

        composeRule.onNodeWithTag("nav_transactions").performClick()

        composeRule.onNodeWithTag("test_reset_signal").assertTextContains("reset=1")
    }

    @Test
    fun reviewNotificationLandsOnTransactionsWithItsItem() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, entryPoint, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) {
                            Text(
                                text = "review=${entryPoint.reviewItemId}",
                                modifier = Modifier.testTag("test_review_item"),
                            )
                        }
                    },
                    parserContent = { _, _ -> },
                    notificationReviewItemId = "r9",
                    startDestination = AppDestination.SETTINGS,
                )
            }
        }

        composeRule.onNodeWithTag("screen_settings_hub").assertDoesNotExist()
        composeRule.onNodeWithTag("test_review_item").assertTextContains("review=r9")
    }

    @Test
    fun banksProfilesDestinationUsesTheInjectedScreenAndBackReturnsToTheHub() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) { Text("Transactions") }
                    },
                    parserContent = { modifier, onBack ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag(SettingsDestination.PARSER.screenTag),
                        ) {
                            AppTopAppBar(
                                title = SettingsDestination.PARSER.label,
                                navigationIcon = { AppBackButton(onBack = onBack) },
                            )
                        }
                    },
                    banksProfilesContent = { modifier, onBack ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_banks_profiles"),
                        ) {
                            AppTopAppBar(
                                title = SettingsDestination.BANKS_PROFILES.label,
                                navigationIcon = { AppBackButton(onBack = onBack) },
                            )
                            Text("Banks & profiles")
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag(SettingsDestination.BANKS_PROFILES.itemTag).performClick()
        composeRule.onNodeWithTag("test_banks_profiles").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()
    }

    @Test
    fun invoiceSetupOpensBanksProfilesAndStagesTheProfileEditor() {
        val requested = mutableListOf<String>()
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _, openProfileEditor ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) {
                            TextButton(
                                onClick = { openProfileEditor("profile-1") },
                                modifier = Modifier.testTag("test_open_profile_editor"),
                            ) {
                                Text("Set billing days")
                            }
                        }
                    },
                    parserContent = { _, _ -> },
                    banksProfilesContent = { modifier, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_banks_profiles"),
                        ) {
                            Text("Banks & profiles")
                        }
                    },
                    onOpenProfileEditor = { requested += it },
                )
            }
        }

        composeRule.onNodeWithTag("test_open_profile_editor").performClick()

        composeRule.onNodeWithTag("test_banks_profiles").assertIsDisplayed()
        assertEquals(listOf("profile-1"), requested)
    }

    @Test
    fun selectedTabAndSettingsSubpageSurviveStateRestoration() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) {
                            Text("Transactions")
                        }
                    },
                    parserContent = { modifier, onBack ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag(SettingsDestination.PARSER.screenTag),
                        ) {
                            AppTopAppBar(
                                title = SettingsDestination.PARSER.label,
                                navigationIcon = { AppBackButton(onBack = onBack) },
                            )
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("nav_budgets").performClick()
        composeRule.onNodeWithTag("screen_budgets").assertIsDisplayed()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithTag("screen_budgets").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag(SettingsDestination.CATEGORIES.itemTag).performClick()
        composeRule.onNodeWithTag("screen_categories").assertIsDisplayed()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithTag("screen_categories").assertIsDisplayed()
    }
}
