package com.expensetracker.ui.settings

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.expensetracker.data.llm.local.LocalModelStatus
import com.expensetracker.data.repository.ProcessingCounts
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ParserType
import com.expensetracker.ingest.SmsImportRange
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Light / dark / font-1.3 evidence for the Settings hub and representative
 * subpages. The test hosts the stateless bodies directly so it can render the
 * same surface in three configurations without a live Hilt graph.
 */
class SettingsScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private enum class Surface { HUB, SMS, SMS_CUSTOM, PARSER, STATUS, NOTIFICATIONS, DATA }

    private data class Shot(val dark: Boolean, val fontScale: Float)

    private var surface by mutableStateOf(Surface.HUB)
    private var shot by mutableStateOf(Shot(dark = false, fontScale = 1f))

    @Test
    fun capturesHubAndSubpagesInLightDarkAndLargeFont() {
        composeRule.setContent {
            ExpensesTrackerTheme(darkTheme = shot.dark) {
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = LocalDensity.current.density,
                        fontScale = shot.fontScale,
                    ),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        when (surface) {
                            Surface.HUB -> SettingsHubScreen(onOpenDestination = {})
                            Surface.SMS -> SettingsSubpage(
                                title = SettingsDestination.SMS_ACCESS.label,
                                testTag = SettingsDestination.SMS_ACCESS.screenTag,
                                onBack = {},
                            ) {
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

                            Surface.SMS_CUSTOM -> SettingsSubpage(
                                title = SettingsDestination.SMS_ACCESS.label,
                                testTag = SettingsDestination.SMS_ACCESS.screenTag,
                                onBack = {},
                            ) {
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

                            Surface.PARSER -> SettingsSubpage(
                                title = SettingsDestination.PARSER.label,
                                testTag = SettingsDestination.PARSER.screenTag,
                                onBack = {},
                            ) {
                                ParserContent(
                                    state = SettingsUiState(
                                        settings = ParserSettings.DEFAULT.copy(
                                            parserType = ParserType.REMOTE,
                                            remoteModelId = "gpt-4.1-mini",
                                            confidenceThreshold = 0.65,
                                        ),
                                        hasApiKey = true,
                                        modelStatus = LocalModelStatus.NotDownloaded,
                                    ),
                                    onSelectParserType = {},
                                    onDownloadModel = {},
                                    onDeleteModel = {},
                                    onSaveRemote = { _, _, _, _, _ -> },
                                    onTestRemote = { _, _, _, _, _ -> },
                                    onClearApiKey = {},
                                    onFetchModels = {},
                                    onConfidenceThreshold = {},
                                    onAutoCreate = {},
                                )
                            }

                            Surface.STATUS -> SettingsSubpage(
                                title = SettingsDestination.PROCESSING_STATUS.label,
                                testTag = SettingsDestination.PROCESSING_STATUS.screenTag,
                                onBack = {},
                            ) {
                                ProcessingCounters(
                                    state = ProcessingStatusUiState(
                                        countsLoading = false,
                                        counts = ProcessingCounts(
                                            received = 24,
                                            parsed = 19,
                                            awaitingReview = 2,
                                            failed = 1,
                                            synced = 17,
                                            pending = 2,
                                        ),
                                    ),
                                    onOpen = {},
                                )
                            }

                            Surface.NOTIFICATIONS -> SettingsSubpage(
                                title = SettingsDestination.NOTIFICATIONS.label,
                                testTag = SettingsDestination.NOTIFICATIONS.screenTag,
                                onBack = {},
                            ) {
                                NotificationsContent(
                                    state = NotificationsUiState(
                                        permissionGranted = false,
                                        loading = false,
                                        settings = ParserSettings.DEFAULT,
                                    ),
                                    onRequestPermission = {},
                                    onOpenSystemSettings = {},
                                    onToggle = { _, _ -> },
                                    onThreshold = {},
                                )
                            }

                            Surface.DATA -> SettingsSubpage(
                                title = SettingsDestination.DATA_MANAGEMENT.label,
                                testTag = SettingsDestination.DATA_MANAGEMENT.screenTag,
                                onBack = {},
                            ) {
                                DataManagementContent(
                                    state = DataManagementUiState(),
                                    onDelete = {},
                                )
                            }
                        }
                    }
                }
            }
        }

        val shots = listOf(
            "light" to Shot(dark = false, fontScale = 1f),
            "dark" to Shot(dark = true, fontScale = 1f),
            "font1.3" to Shot(dark = false, fontScale = 1.3f),
        )
        // The hub shot must cover the nine-destination list, including the two
        // v6 destinations, in every theme/font configuration below.
        composeRule.onNodeWithTag(SettingsDestination.PROFILES.itemTag).assertExists()
        composeRule.onNodeWithTag(SettingsDestination.MERCHANTS.itemTag).assertExists()
        Surface.entries.forEach { current ->
            surface = current
            shots.forEach { (suffix, config) ->
                shot = config
                composeRule.waitForIdle()
                capture("${current.name.lowercase()}_$suffix.png")
            }
        }
    }

    private fun capture(name: String) {
        val directory = File(
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getExternalFilesDir(null),
            "settings-screens",
        ).apply { mkdirs() }
        val file = File(directory, name)
        file.outputStream().use { output ->
            composeRule.onRoot().captureToImage().asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }
}
