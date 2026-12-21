package com.expensetracker.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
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
import androidx.compose.ui.test.performScrollTo
import com.expensetracker.ui.components.AppBackButton
import com.expensetracker.ui.components.AppTopAppBar
import com.expensetracker.ui.settings.SettingsDestination
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import org.junit.Assert.assertTrue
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
                    transactionsContent = { modifier, onOpenSettings, _ ->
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
    fun dashboardUsesInjectedContentAndItsBudgetBandOpensBudgets() {
        var budgetOpened = false
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    dashboardContent = { modifier, onOpenBudgets ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_dashboard"),
                        ) {
                            Text("Dashboard")
                            Button(
                                onClick = {
                                    budgetOpened = true
                                    onOpenBudgets()
                                },
                                modifier = Modifier.testTag("test_dashboard_budget"),
                            ) {
                                Text("Open budgets")
                            }
                        }
                    },
                    transactionsContent = { modifier, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) {
                            Text("Transactions")
                        }
                    },
                    parserContent = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithTag("nav_dashboard").performClick()
        composeRule.onNodeWithTag("test_dashboard").assertIsDisplayed()

        composeRule.onNodeWithTag("test_dashboard_budget").performClick()
        assertTrue(budgetOpened)
        composeRule.onNodeWithTag("screen_budgets").assertIsDisplayed()
    }

    @Test
    fun settingsHubOpensEveryDestination() {
        setShell()
        composeRule.onNodeWithTag("nav_settings").performClick()

        SettingsDestination.entries.forEach { destination ->
            composeRule.onNodeWithTag(destination.itemTag).performScrollTo().performClick()
            composeRule.onNodeWithTag(destination.screenTag).assertIsDisplayed()

            composeRule.onNodeWithContentDescription("Back").performClick()
            composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()
        }
    }

    @Test
    fun systemBackReturnsToTheHubThenToTheStartTab() {
        setShell()
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag(SettingsDestination.CATEGORIES.itemTag).performScrollTo().performClick()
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
        composeRule.onNodeWithTag(SettingsDestination.NOTIFICATIONS.itemTag)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("screen_notifications").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()
    }

    @Test
    fun reselectingTransactionsKeepsTheFeed() {
        var opened = 0
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _ ->
                        opened += 1
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) {
                            Text("Transactions")
                        }
                    },
                    parserContent = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithTag("test_transactions").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_transactions").performClick()
        composeRule.onNodeWithTag("test_transactions").assertIsDisplayed()
    }

    @Test
    fun reviewNotificationOpensSyncStatusWithItsItem() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) { Text("Transactions") }
                    },
                    parserContent = { _, _ -> },
                    processingStatusContent = { modifier, _, reviewItemId, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_status_slot"),
                        ) {
                            Text(
                                text = "review=$reviewItemId",
                                modifier = Modifier.testTag("test_review_item"),
                            )
                        }
                    },
                    notificationReviewItemId = "r9",
                    startDestination = AppDestination.TRANSACTIONS,
                )
            }
        }

        composeRule.onNodeWithTag("test_status_slot").assertIsDisplayed()
        composeRule.onNodeWithTag("test_review_item").assertTextContains("review=r9")
        composeRule.onNodeWithTag("screen_settings_hub").assertDoesNotExist()
    }

    @Test
    fun settingsHubListsNineDestinationsIncludingProfilesAndMerchants() {
        setShell()
        composeRule.onNodeWithTag("nav_settings").performClick()

        composeRule.onAllNodes(
            hasClickAction() and hasAnyAncestor(hasTestTag("screen_settings_hub")),
        ).assertCountEquals(9)

        // The setup surfaces sit after Profiles, Categories, and Merchants;
        // the exact order is asserted in hubListsEveryDestinationInTheV71Order.
        composeRule.onNodeWithTag(SettingsDestination.PROFILES.itemTag).assertExists()
        composeRule.onNodeWithTag(SettingsDestination.MERCHANTS.itemTag).assertExists()
        composeRule.onNodeWithTag(SettingsDestination.PROFILES.itemTag)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(SettingsDestination.MERCHANTS.itemTag)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun profilesAndMerchantsUseTheirInjectedScreensAndBackReturnsToTheHub() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) { Text("Transactions") }
                    },
                    parserContent = { _, _ -> },
                    profilesContent = { modifier, onBack ->
                        TaggedSubpage(
                            "test_profiles",
                            SettingsDestination.PROFILES.label,
                            modifier,
                            onBack,
                        )
                    },
                    merchantsContent = { modifier, onBack ->
                        TaggedSubpage(
                            "test_merchants",
                            SettingsDestination.MERCHANTS.label,
                            modifier,
                            onBack,
                        )
                    },
                )
            }
        }

        composeRule.onNodeWithTag("nav_settings").performClick()

        composeRule.onNodeWithTag(SettingsDestination.PROFILES.itemTag)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("test_profiles").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()

        composeRule.onNodeWithTag(SettingsDestination.MERCHANTS.itemTag)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("test_merchants").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("test_transactions").assertIsDisplayed()
    }

    @Test
    fun categoriesDestinationUsesTheInjectedScreenAndBackReturnsToTheHub() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) { Text("Transactions") }
                    },
                    parserContent = { _, _ -> },
                    categoriesContent = { modifier, onBack ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_categories"),
                        ) {
                            AppTopAppBar(
                                title = SettingsDestination.CATEGORIES.label,
                                navigationIcon = { AppBackButton(onBack = onBack) },
                            )
                            Text("Categories")
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag(SettingsDestination.CATEGORIES.itemTag).performScrollTo().performClick()
        composeRule.onNodeWithTag("test_categories").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("test_transactions").assertIsDisplayed()
    }

    @Test
    fun everySubpageContentSlotIsReachedFromTheHub() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _ ->
                        Column(
                            modifier = modifier
                                .fillMaxSize()
                                .testTag("test_transactions"),
                        ) { Text("Transactions") }
                    },
                    parserContent = { modifier, onBack ->
                        TaggedSubpage("test_parser_slot", "Parser", modifier, onBack)
                    },
                    smsAccessContent = { modifier, onBack ->
                        TaggedSubpage("test_sms_slot", "SMS access", modifier, onBack)
                    },
                    syncServerContent = { modifier, onBack ->
                        TaggedSubpage("test_sync_slot", "Sync server", modifier, onBack)
                    },
                    processingStatusContent = { modifier, onBack, _, _ ->
                        TaggedSubpage("test_status_slot", "Status", modifier, onBack)
                    },
                    notificationsContent = { modifier, onBack ->
                        TaggedSubpage("test_notifications_slot", "Notifications", modifier, onBack)
                    },
                    dataManagementContent = { modifier, onBack ->
                        TaggedSubpage("test_data_slot", "Data", modifier, onBack)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("nav_settings").performClick()
        val slots = mapOf(
            SettingsDestination.SMS_ACCESS to "test_sms_slot",
            SettingsDestination.PARSER to "test_parser_slot",
            SettingsDestination.SYNC_SERVER to "test_sync_slot",
            SettingsDestination.PROCESSING_STATUS to "test_status_slot",
            SettingsDestination.NOTIFICATIONS to "test_notifications_slot",
            SettingsDestination.DATA_MANAGEMENT to "test_data_slot",
        )
        slots.forEach { (destination, tag) ->
            composeRule.onNodeWithTag(destination.itemTag).performScrollTo().performClick()
            composeRule.onNodeWithTag(tag).assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Back").performClick()
            composeRule.onNodeWithTag("screen_settings_hub").assertIsDisplayed()
        }
    }

    @Test
    fun selectedTabAndSettingsSubpageSurviveStateRestoration() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            ExpensesTrackerTheme {
                AppShell(
                    transactionsContent = { modifier, _, _ ->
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
        composeRule.onNodeWithTag(SettingsDestination.CATEGORIES.itemTag).performScrollTo().performClick()
        composeRule.onNodeWithTag("screen_categories").assertIsDisplayed()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithTag("screen_categories").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithTag(SettingsDestination.MERCHANTS.itemTag).performScrollTo().performClick()
        composeRule.onNodeWithTag(SettingsDestination.MERCHANTS.screenTag).assertIsDisplayed()
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithTag(SettingsDestination.MERCHANTS.screenTag).assertIsDisplayed()
    }
}

@androidx.compose.runtime.Composable
private fun TaggedSubpage(
    tag: String,
    title: String,
    modifier: Modifier,
    onBack: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(tag),
    ) {
        AppTopAppBar(
            title = title,
            navigationIcon = { AppBackButton(onBack = onBack) },
        )
        Text(title)
    }
}
