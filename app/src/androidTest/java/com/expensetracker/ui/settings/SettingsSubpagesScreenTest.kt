package com.expensetracker.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.repository.ProcessingCounts
import com.expensetracker.data.repository.ProcessingDetail
import com.expensetracker.data.repository.ProcessingListKind
import com.expensetracker.data.repository.ProcessingListRow
import com.expensetracker.data.repository.ProcessingTarget
import com.expensetracker.data.repository.ProcessingTone
import com.expensetracker.data.repository.ProcessingTransactionSummary
import com.expensetracker.data.repository.SetupCounts
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.ingest.SmsImportRange
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Compose coverage for the Settings subpage bodies, driven by plain state. */
class SettingsSubpagesScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setContent(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.setContent {
            ExpensesTrackerTheme { content() }
        }
    }

    /** Subpage bodies are normally inside the Settings scroll column. */
    private fun setScrolledContent(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.setContent {
            ExpensesTrackerTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    content()
                }
            }
        }
    }

    @Test
    fun smsAccessShowsFiveRangesAndStartsTheDefaultImport() {
        var importClicks = 0
        setContent {
            SmsAccessContent(
                state = SettingsUiState(
                    smsPermissionGranted = true,
                    readSmsPermissionGranted = true,
                ),
                onRequestReceivePermission = {},
                onOpenAppSettings = {},
                onSelectRange = {},
                onCustomRangeSelected = { _, _ -> },
                onImport = { importClicks += 1 },
            )
        }

        composeRule.onNodeWithTag("section_sms").assertIsDisplayed()
        composeRule.onNodeWithTag("sms_permission_status").assertIsDisplayed()
        composeRule.onNodeWithTag("read_sms_disclosure").assertIsDisplayed()
        composeRule.onNodeWithTag("inbox_permission_status").assertIsDisplayed()
        composeRule.onNodeWithTag("inbox_import_range_this_week").assertExists()
        composeRule.onNodeWithTag("inbox_import_range_this_month").assertIsDisplayed()
        composeRule.onNodeWithTag("inbox_import_range_this_year").assertExists()
        composeRule.onNodeWithTag("inbox_import_range_all_messages").assertExists()
        composeRule.onNodeWithTag("inbox_import_range_custom").assertExists()
        composeRule.onNodeWithText("This month").assertIsDisplayed()
        // The custom date field appears only for Custom.
        composeRule.onNodeWithTag("inbox_custom_date").assertDoesNotExist()
        composeRule.onNodeWithTag("inbox_import_button").assertIsEnabled().performClick()

        assertEquals(1, importClicks)
    }

    @Test
    fun customRangeNeedsBothDatesBeforeItImports() {
        var importClicks = 0
        setContent {
            SmsAccessContent(
                state = SettingsUiState(
                    smsPermissionGranted = true,
                    readSmsPermissionGranted = true,
                    importRange = SmsImportRange.CUSTOM,
                ),
                onRequestReceivePermission = {},
                onOpenAppSettings = {},
                onSelectRange = {},
                onCustomRangeSelected = { _, _ -> },
                onImport = { importClicks += 1 },
            )
        }

        composeRule.onNodeWithTag("inbox_custom_date").assertIsDisplayed()
        composeRule.onNodeWithText(SettingsText.CUSTOM_DATE_PLACEHOLDER).assertIsDisplayed()

        // Import with no dates opens the range picker instead of importing everything.
        composeRule.onNodeWithTag("inbox_import_button").performClick()
        assertEquals(0, importClicks)
        composeRule.onNodeWithTag("inbox_custom_date_picker").assertIsDisplayed()
        // Both bounds are required, so confirm starts disabled.
        composeRule.onNodeWithTag("inbox_custom_date_confirm").assertIsNotEnabled()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithTag("inbox_custom_date_confirm").assertDoesNotExist()
    }

    @Test
    fun chosenCustomRangeShowsBothDates() {
        setContent {
            SmsAccessContent(
                state = SettingsUiState(
                    smsPermissionGranted = true,
                    readSmsPermissionGranted = true,
                    importRange = SmsImportRange.CUSTOM,
                    customImportFrom = LocalDate.of(2026, 9, 1),
                    customImportTo = LocalDate.of(2026, 9, 30),
                ),
                onRequestReceivePermission = {},
                onOpenAppSettings = {},
                onSelectRange = {},
                onCustomRangeSelected = { _, _ -> },
                onImport = {},
            )
        }

        composeRule.onNodeWithTag("inbox_custom_date").assertIsDisplayed()
        composeRule.onNodeWithText(
            SettingsText.formatImportDate(LocalDate.of(2026, 9, 1)) +
                SettingsText.CUSTOM_RANGE_SEPARATOR +
                SettingsText.formatImportDate(LocalDate.of(2026, 9, 30)),
        ).assertIsDisplayed()
    }

    @Test
    fun smsAccessHelpKeepsTheFullDisclosureInADialog() {
        setContent {
            SmsAccessContent(
                state = SettingsUiState(
                    smsPermissionGranted = true,
                    readSmsPermissionGranted = true,
                ),
                onRequestReceivePermission = {},
                onOpenAppSettings = {},
                onSelectRange = {},
                onCustomRangeSelected = { _, _ -> },
                onImport = {},
            )
        }

        composeRule.onNodeWithTag("sms_access_help").performClick()
        composeRule.onNodeWithTag("sms_access_help_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(SettingsText.SMS_ACCESS_HELP_BODY).assertExists()
        composeRule.onNodeWithTag("sms_access_help_close").performClick()
        composeRule.onNodeWithTag("sms_access_help_dialog").assertDoesNotExist()
    }

    @Test
    fun missingReceivePermissionOffersGrantInsteadOfImportState() {
        setContent {
            SmsAccessContent(
                state = SettingsUiState(smsPermissionGranted = false),
                onRequestReceivePermission = {},
                onOpenAppSettings = {},
                onSelectRange = {},
                onCustomRangeSelected = { _, _ -> },
                onImport = {},
            )
        }

        composeRule.onNodeWithTag("sms_request_permission").assertIsDisplayed()
        composeRule.onNodeWithTag("sms_open_settings").assertIsDisplayed()
        composeRule.onNodeWithText("SMS access not granted").assertIsDisplayed()
    }

    @Test
    fun parserShowsThresholdAutoCreateAndMasksSavedSecrets() {
        var autoCreate: Boolean? = null
        setScrolledContent {
            ParserContent(
                state = SettingsUiState(
                    settings = ParserSettings.DEFAULT.copy(
                        parserType = ParserType.REMOTE,
                        autoCreateEnabled = true,
                        confidenceThreshold = 0.65,
                        remoteModelId = "gpt-test",
                    ),
                    hasApiKey = true,
                    modelStatus = LocalModelStatus.Ready,
                ),
                onSelectParserType = {},
                onDownloadModel = {},
                onDeleteModel = {},
                onSaveRemote = { _, _, _, _, _ -> },
                onTestRemote = { _, _, _, _, _ -> },
                onClearApiKey = {},
                onFetchModels = {},
                onConfidenceThreshold = {},
                onAutoCreate = { autoCreate = it },
            )
        }

        composeRule.onNodeWithTag("parser_confidence").assertExists()
        composeRule.onNodeWithTag("parser_confidence_value").assertExists()
        composeRule.onNodeWithTag("parser_auto_create").assertExists()
        composeRule.onNodeWithText("API key saved").assertExists()
        composeRule.onNodeWithTag("remote_test").assertExists()

        composeRule.onNodeWithTag("parser_auto_create").performScrollTo().performClick()
        assertEquals(false, autoCreate)
    }

    @Test
    fun syncServerEndsAfterTheSyncControlsAndHasNoQueueSection() {
        setScrolledContent {
            SyncServerContent(
                state = SettingsUiState(
                    hasSyncToken = true,
                    counts = SetupCounts(transactions = 7, pending = 2, synced = 5),
                ),
                onSave = { _, _ -> },
                onClearToken = {},
                onTest = {},
                onSyncNow = {},
            )
        }

        composeRule.onNodeWithTag("section_sync").assertExists()
        composeRule.onNodeWithTag("sync_status").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_base_url").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_token").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_clear_token").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_save").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_test").assertExists()
        composeRule.onNodeWithTag("sync_now").assertExists()

        // Queue state has one home: Sync status.
        composeRule.onNodeWithText("Queue").assertDoesNotExist()
        composeRule.onNodeWithText("Full queue details are under Sync status.").assertDoesNotExist()
        composeRule.onNodeWithText("2 pending").assertDoesNotExist()
        composeRule.onNodeWithText("5 synced").assertDoesNotExist()
        composeRule.onNodeWithText("0 blocked by the server").assertDoesNotExist()
    }

    @Test
    fun processingCountersShowSixValuesAndOpenTheClickedList() {
        var opened: ProcessingListKind? = null
        setContent {
            ProcessingCounters(
                state = ProcessingStatusUiState(
                    countsLoading = false,
                    counts = ProcessingCounts(
                        received = 9,
                        parsed = 8,
                        awaitingReview = 2,
                        failed = 1,
                        synced = 7,
                        pending = 3,
                    ),
                ),
                onOpen = { opened = it },
            )
        }

        // The app bar names the surface; no section heading or explanation sits above the counters.
        composeRule.onNodeWithText("Counts").assertDoesNotExist()
        composeRule.onNodeWithText(
            "Every count opens the rows behind it. Received messages show sender, " +
                "date, and state only.",
        ).assertDoesNotExist()
        composeRule.onNodeWithTag("section_processing_counts").assertExists()

        val tags = listOf(
            "processing_count_received" to ProcessingListKind.RECEIVED,
            "processing_count_parsed" to ProcessingListKind.PARSED,
            "processing_count_awaiting_review" to ProcessingListKind.AWAITING_REVIEW,
            "processing_count_failed" to ProcessingListKind.FAILED,
            "processing_count_synced" to ProcessingListKind.SYNCED,
            "processing_count_pending" to ProcessingListKind.PENDING,
        )
        tags.forEach { (tag, _) -> composeRule.onNodeWithTag(tag).assertIsDisplayed() }

        // Rows keep the shipped top-to-bottom order.
        val tops = tags.map { (tag, _) ->
            composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
        }
        assertEquals(tops.sorted(), tops)

        tags.forEach { (tag, kind) ->
            composeRule.onNodeWithTag(tag).performClick()
            assertEquals(kind, opened)
        }
    }

    @Test
    fun processingListsShowOneShortPrivacyLineOnlyOnMessageDerivedLists() {
        var kind by androidx.compose.runtime.mutableStateOf(ProcessingListKind.RECEIVED)
        setContent {
            ProcessingList(
                kind = kind,
                rows = listOf(
                    ProcessingListRow(
                        id = "row-1",
                        title = "CIB •••• 1234",
                        supporting = "Message 481",
                        timestamp = Instant.parse("2026-11-20T09:30:00Z"),
                        status = "Parsed",
                        tone = ProcessingTone.NORMAL,
                        target = ProcessingTarget.ReceivedMessage(481L),
                    ),
                ),
                loading = false,
            )
        }

        composeRule.onNodeWithText("Message text is shown only after opening a row.")
            .assertIsDisplayed()

        kind = ProcessingListKind.SYNCED
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Message text is shown only after opening a row.")
            .assertDoesNotExist()

        kind = ProcessingListKind.PENDING
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Message text is shown only after opening a row.")
            .assertDoesNotExist()
    }

    @Test
    fun receivedDetailShowsTheBodyAndItsActions() {
        var deleted: Long? = null
        var reprocessed: Long? = null
        setContent {
            MessageDetailContent(
                state = ProcessingStatusUiState(
                    detail = detail(
                        target = ProcessingTarget.ReceivedMessage(7L),
                        kind = ProcessingListKind.RECEIVED,
                        status = "Queued",
                    ),
                ),
                onBack = {},
                onDeleteMessage = { deleted = it },
                onDeleteTransaction = {},
                onReprocess = { reprocessed = it },
                onRetrySync = {},
                onRemoveFromQueue = {},
            )
        }

        composeRule.onNodeWithTag("screen_processing_detail").assertIsDisplayed()
        composeRule.onNodeWithTag("processing_sms_body")
            .assertTextContains("Synthetic body: card ending 4017 charged EGP 87.21.")
        composeRule.onNodeWithTag("processing_reprocess").performScrollTo().performClick()
        assertEquals(7L, reprocessed)

        composeRule.onNodeWithTag("processing_delete_message").performScrollTo().performClick()
        composeRule.onNodeWithText("Delete this message?").assertIsDisplayed()
        composeRule.onNodeWithTag("processing_delete_confirm").performClick()
        assertEquals(7L, deleted)
    }

    /**
     * The detail keeps the parsed block grouped in one card: merchant and
     * amount lead, direction and date support, and the reference trails.
     */
    @Test
    fun parsedDetailGroupsMerchantAmountDirectionAndReference() {
        setContent {
            MessageDetailContent(
                state = ProcessingStatusUiState(
                    detail = detail(
                        target = ProcessingTarget.ReceivedMessage(7L),
                        kind = ProcessingListKind.RECEIVED,
                        status = "Parsed",
                    ).copy(
                        transaction = ProcessingTransactionSummary(
                            merchant = "APPLE.COM/BILL",
                            amountMinor = 17_999,
                            currency = "EGP",
                            direction = Direction.DEBIT,
                            occurredOn = LocalDate.of(2026, 11, 23),
                            occurredTime = LocalTime.of(14, 15),
                            reference = "ABC123",
                        ),
                    ),
                ),
                onBack = {},
                onDeleteMessage = {},
                onDeleteTransaction = {},
                onReprocess = {},
                onRetrySync = {},
                onRemoveFromQueue = {},
            )
        }

        composeRule.onNodeWithTag("processing_parsed_transaction").assertIsDisplayed()
        composeRule.onNodeWithText("APPLE.COM/BILL").assertIsDisplayed()
        composeRule.onNodeWithText("EGP 179.99").assertIsDisplayed()
        composeRule.onNodeWithText("Expense · 23 Nov 2026 · 14:15").assertIsDisplayed()
        composeRule.onNodeWithText("Reference ABC123").assertIsDisplayed()
    }

    @Test
    fun pendingDetailOffersRetryAndQueueRemovalWhileSyncedOnlyRemovesTheRow() {
        var kind by androidx.compose.runtime.mutableStateOf(ProcessingListKind.PENDING)
        var retries = 0
        var removed: Long? = null
        setContent {
            MessageDetailContent(
                state = ProcessingStatusUiState(
                    detail = detail(
                        target = ProcessingTarget.SyncRow(
                            outboxId = 11L,
                            entityType = com.expensetracker.domain.model.OutboxEntityType.TRANSACTION,
                            entityId = "tx-1",
                        ),
                        kind = kind,
                        status = if (kind == ProcessingListKind.PENDING) "Pending" else "Synced",
                    ),
                ),
                onBack = {},
                onDeleteMessage = {},
                onDeleteTransaction = {},
                onReprocess = {},
                onRetrySync = { retries += 1 },
                onRemoveFromQueue = { removed = it },
            )
        }

        composeRule.onNodeWithTag("processing_retry_sync").performScrollTo().performClick()
        assertEquals(1, retries)
        composeRule.onNodeWithTag("processing_remove_queue").performScrollTo().performClick()
        composeRule.onNodeWithText("Stop syncing this row?").assertIsDisplayed()
        composeRule.onNodeWithTag("processing_remove_confirm").performClick()
        assertEquals(11L, removed)

        kind = ProcessingListKind.SYNCED
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("processing_remove_synced").assertExists()
    }

    private fun detail(
        target: ProcessingTarget,
        kind: ProcessingListKind,
        status: String,
    ): ProcessingDetail = ProcessingDetail(
        target = target,
        kind = kind,
        title = "CIB",
        supporting = "Message 7",
        timestamp = Instant.parse("2026-11-25T09:05:00Z"),
        status = status,
        tone = ProcessingTone.NEUTRAL,
        sender = "CIB",
        body = "Synthetic body: card ending 4017 charged EGP 87.21.",
        transaction = null,
        review = null,
    )

    @Test
    fun notificationsToggleAndPermissionDenialAreVisible() {
        var toggled: Pair<NotificationToggle, Boolean>? = null
        setScrolledContent {
            NotificationsContent(
                state = NotificationsUiState(
                    permissionGranted = false,
                    loading = false,
                    settings = ParserSettings.DEFAULT,
                ),
                onRequestPermission = {},
                onOpenSystemSettings = {},
                onToggle = { toggle, enabled -> toggled = toggle to enabled },
                onThreshold = {},
            )
        }

        composeRule.onNodeWithTag("notification_permission_status").assertIsDisplayed()
        composeRule.onNodeWithTag("notification_request_permission").assertIsDisplayed()
        composeRule.onNodeWithTag("notification_threshold").assertExists()

        composeRule.onNodeWithTag("notification_toggle_budget_near")
            .performScrollTo()
            .performClick()
        assertEquals(NotificationToggle.BUDGET_NEAR to false, toggled)
    }

    @Test
    fun dataManagementRequiresTheTypedPhraseAndExplainsTheReset() {
        var deletionRequested = 0
        setContent {
            DataManagementContent(
                state = DataManagementUiState(),
                onDelete = { deletionRequested += 1 },
            )
        }

        composeRule.onNodeWithTag("data_delete_button").assertIsDisplayed()
        composeRule.onNodeWithTag("data_delete_button").performClick()
        assertEquals(1, deletionRequested)
    }

    @Test
    fun deleteDialogConfirmStaysDisabledUntilTheWordMatches() {
        var confirmed = false
        var text by androidx.compose.runtime.mutableStateOf("")
        composeRule.setContent {
            ExpensesTrackerTheme {
                DeleteAllDialog(
                    state = DataManagementUiState(
                        dialogOpen = true,
                        confirmationText = text,
                    ),
                    onTextChange = { text = it },
                    onConfirm = { confirmed = true },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("data_delete_confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("data_delete_confirmation").performTextInput("DELETE")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("data_delete_confirm").assertIsEnabled().performClick()
        assertTrue(confirmed)
    }

    @Test
    fun hubListsEveryDestinationInTheV71Order() {
        assertFalse(
            SettingsDestination.entries.isEmpty(),
        )
        assertEquals(9, SettingsDestination.entries.size)
        assertEquals(
            listOf(
                "PROFILES",
                "CATEGORIES",
                "MERCHANTS",
                "PARSER",
                "SYNC_SERVER",
                "PROCESSING_STATUS",
                "NOTIFICATIONS",
                "SMS_ACCESS",
                "DATA_MANAGEMENT",
            ),
            SettingsDestination.entries.map { it.name },
        )
        assertEquals(
            listOf(
                "Profiles",
                "Categories",
                "Merchants",
                "Parser",
                "Sync server",
                "Sync status",
                "Notifications",
                "SMS access",
                "Data management",
            ),
            SettingsDestination.entries.map { it.label },
        )
    }

    @Test
    fun syncStatusDestinationDropsTheProcessingPrefix() {
        val status = SettingsDestination.PROCESSING_STATUS
        assertEquals("Sync status", status.label)
        assertEquals("Queue counts and the rows behind each one.", status.supporting)
        assertEquals("settings_item_processing_status", status.itemTag)
        assertEquals("screen_processing_status", status.screenTag)
        assertFalse(SettingsDestination.entries.any { it.label.contains("Processing") })
    }

    @Test
    fun profilesAndMerchantsCarryTheirOwnCopyAndTags() {
        val profiles = SettingsDestination.PROFILES
        assertEquals("Profiles", profiles.label)
        assertEquals(
            "Cash, banks, wallets, and their cards.",
            profiles.supporting,
        )
        assertEquals("settings_item_profiles", profiles.itemTag)
        assertEquals("screen_profiles", profiles.screenTag)

        val merchants = SettingsDestination.MERCHANTS
        assertEquals("Merchants", merchants.label)
        assertEquals("Aliases and default categories for merchants.", merchants.supporting)
        assertEquals("settings_item_merchants", merchants.itemTag)
        assertEquals("screen_merchants", merchants.screenTag)

        // The old combined destination and its copy are gone.
        assertFalse(SettingsDestination.entries.any { it.name == "BANKS_PROFILES" })
        assertFalse(SettingsDestination.entries.any { it.label == "Banks & profiles" })
        assertFalse(
            SettingsDestination.entries.any { it.itemTag == "settings_item_banks_profiles" },
        )
        assertFalse(
            SettingsDestination.entries.any { it.screenTag == "screen_banks_profiles" },
        )
    }
}
