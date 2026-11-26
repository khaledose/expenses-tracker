package com.expensetracker.ui.profiles

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.expensetracker.data.local.SeedData
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Captures light/dark/font-scale-1.3 evidence for the Banks & profiles surface.
 * Files are written to the app's external files directory and pulled by the
 * validation run, like the review screenshots.
 */
class ProfilesScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private data class Shot(
        val dark: Boolean,
        val fontScale: Float,
    )

    private val config = mutableStateOf(Shot(dark = false, fontScale = 1f))

    @Test
    fun capturesBanksProfilesInLightDarkAndLargeFont() {
        composeRule.setContent {
            val shot = config.value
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
                        ProfilesContent(
                            state = state(),
                            actions = ProfilesActions(),
                            onBack = {},
                            modifier = Modifier,
                        )
                    }
                }
            }
        }

        capture("profiles_light.png", Shot(dark = false, fontScale = 1f))
        capture("profiles_dark.png", Shot(dark = true, fontScale = 1f))
        capture("profiles_font1.3.png", Shot(dark = false, fontScale = 1.3f))
    }

    /**
     * The picker is a dialog window, so the activity density override used by
     * the list screenshots does not reach it. Large-font evidence for this
     * surface is captured from the installed app instead.
     */
    @Test
    fun capturesSenderPickerInLightAndDark() {
        composeRule.setContent {
            val shot = config.value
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
                        ProfilesContent(
                            state = pickerState(),
                            actions = ProfilesActions(),
                            onBack = {},
                            modifier = Modifier,
                        )
                    }
                }
            }
        }

        captureDialog("sender_picker_light.png", Shot(dark = false, fontScale = 1f))
        captureDialog("sender_picker_dark.png", Shot(dark = true, fontScale = 1f))
    }

    private fun capture(name: String, shot: Shot) {
        config.value = shot
        composeRule.waitForIdle()
        val file = screenshotFile(name)
        file.outputStream().use { output ->
            composeRule.onRoot().captureToImage().asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }

    /**
     * The picker is a dialog window, so the activity root is not the right
     * bitmap. Capture the dialog root explicitly.
     */
    private fun captureDialog(name: String, shot: Shot) {
        config.value = shot
        composeRule.waitForIdle()
        val file = screenshotFile(name)
        file.outputStream().use { output ->
            composeRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }

    private fun screenshotFile(name: String): File {
        val directory = File(
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getExternalFilesDir(null),
            "profiles-screens",
        ).apply { mkdirs() }
        return File(directory, name)
    }

    private fun state(): ProfilesUiState {
        val now = Instant.parse("2026-11-25T10:00:00Z")
        val bank = Bank(
            id = "auto-voda",
            name = "VODA",
            autoCreated = true,
            needsSetup = true,
            createdAt = now,
            updatedAt = now,
        )
        val cash = Profile(
            id = SeedData.CASH_PROFILE_ID,
            groupId = SeedData.CASH_PROFILE_GROUP_ID,
            type = ProfileType.CASH,
            name = "Cash",
            bankId = null,
            last4 = null,
            closingDay = null,
            dueDay = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val autoCard = Profile(
            id = "profile-auto-4017",
            groupId = SeedData.bankProfileGroupId(bank.id),
            type = ProfileType.CREDIT,
            name = "VODA 4017",
            bankId = bank.id,
            last4 = "4017",
            closingDay = null,
            dueDay = null,
            autoCreated = true,
            needsSetup = true,
            createdAt = now,
            updatedAt = now,
        )
        val wallet = Profile(
            id = "profile-wallet",
            groupId = SeedData.bankProfileGroupId(bank.id),
            type = ProfileType.WALLET,
            name = "Vodafone wallet",
            bankId = bank.id,
            last4 = "7788",
            closingDay = null,
            dueDay = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val senders = listOf(
            BankSender(
                id = 1,
                bankId = bank.id,
                sender = "VODA",
                normalizedSender = "VODA",
            ),
        )
        return ProfilesUiState(
            loading = false,
            groups = ProfileRows.build(
                banks = listOf(bank),
                profiles = listOf(cash, autoCard, wallet),
                senders = senders,
            ),
            banks = listOf(bank),
            profiles = listOf(cash, autoCard, wallet),
            senders = senders,
            unassignedCount = 4,
        )
    }

    private fun pickerState(): ProfilesUiState {
        val now = Instant.parse("2026-11-25T10:00:00Z")
        return ProfilesUiState(
            loading = false,
            bankForm = BankFormState(
                bankId = "auto-voda",
                name = "VODA",
                senders = listOf("VODA"),
            ),
            senderPicker = SenderPickerState(
                channels = listOf(
                    SenderChannelOption(
                        address = "VODA",
                        normalizedAddress = "VODA",
                        messageCount = 8,
                        lastReceivedAt = now,
                        alreadyOnThisBank = true,
                    ),
                    SenderChannelOption(
                        address = "VODA-CASH",
                        normalizedAddress = "VODA-CASH",
                        messageCount = 3,
                        lastReceivedAt = now,
                    ),
                    SenderChannelOption(
                        address = "CIB",
                        normalizedAddress = "CIB",
                        messageCount = 12,
                        lastReceivedAt = now,
                        ownedByBankName = "Commercial International Bank (CIB)",
                    ),
                ),
                selected = setOf("VODA-CASH"),
            ),
        )
    }
}
