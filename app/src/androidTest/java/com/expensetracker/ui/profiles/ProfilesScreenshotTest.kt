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
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileSenderOverride
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Captures light/dark/font-scale-1.3 evidence for the two-level Profiles
 * surface, both editors, and the sender picker. Files are written to the app's
 * external files directory and pulled by the validation run.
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
    fun capturesProfilesInLightDarkAndLargeFont() {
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

    @Test
    fun capturesGroupAndWalletEditorsInLightAndDark() {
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
                            state = state(
                                groupForm = ProfileGroupFormState(
                                    groupId = "profile-group-bank-auto-voda",
                                    type = ProfileGroupType.MOBILE_WALLET,
                                    name = "Vodafone Cash",
                                    senders = listOf("VODA"),
                                    autoCreated = true,
                                ),
                            ),
                            actions = ProfilesActions(),
                            onBack = {},
                        )
                    }
                }
            }
        }

        captureDialog("group_editor_light.png", Shot(dark = false, fontScale = 1f))
        captureDialog("group_editor_dark.png", Shot(dark = true, fontScale = 1f))
    }

    @Test
    fun capturesWalletEditorInLightAndDark() {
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
                            state = state(
                                walletForm = WalletFormState(
                                    profileId = "profile-voda-wallet",
                                    groupId = "profile-group-mobile",
                                    groupType = ProfileGroupType.MOBILE_WALLET,
                                    groupName = "Vodafone Cash",
                                    type = ProfileType.WALLET,
                                    name = "Vodafone wallet",
                                    last4 = "7788",
                                    overrideSender = "VODA-VIP",
                                ),
                            ),
                            actions = ProfilesActions(),
                            onBack = {},
                        )
                    }
                }
            }
        }

        captureDialog("wallet_editor_light.png", Shot(dark = false, fontScale = 1f))
        captureDialog("wallet_editor_dark.png", Shot(dark = true, fontScale = 1f))
    }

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
     * Editors are dialog windows, so the activity root is not the right bitmap.
     * Capture the dialog root explicitly.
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

    private fun state(
        groupForm: ProfileGroupFormState? = null,
        walletForm: WalletFormState? = null,
    ): ProfilesUiState {
        val now = Instant.parse("2026-11-25T10:00:00Z")
        val cashGroup = ProfileGroup(
            id = SeedData.CASH_PROFILE_GROUP_ID,
            type = ProfileGroupType.CASH,
            name = "Cash",
            bankId = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val autoGroup = ProfileGroup(
            id = "profile-group-bank-auto-voda",
            type = ProfileGroupType.MOBILE_WALLET,
            name = "Vodafone Cash",
            bankId = "auto-voda",
            autoCreated = true,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val bankGroup = ProfileGroup(
            id = SeedData.bankProfileGroupId("CIB"),
            type = ProfileGroupType.BANK,
            name = "Commercial International Bank (CIB)",
            bankId = "CIB",
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val cash = Profile(
            id = SeedData.CASH_PROFILE_ID,
            groupId = cashGroup.id,
            type = ProfileType.CASH,
            name = "Cash",
            bankId = null,
            last4 = null,
            closingDate = null,
            dueDate = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val autoCard = Profile(
            id = "profile-auto-4017",
            groupId = bankGroup.id,
            type = ProfileType.CREDIT,
            name = "CIB 4017",
            bankId = "CIB",
            last4 = "4017",
            closingDate = java.time.LocalDate.of(2026, 11, 20),
            dueDate = java.time.LocalDate.of(2026, 12, 15),
            autoCreated = true,
            needsSetup = true,
            createdAt = now,
            updatedAt = now,
        )
        val wallet = Profile(
            id = "profile-voda-wallet",
            groupId = autoGroup.id,
            type = ProfileType.WALLET,
            name = "Vodafone wallet",
            bankId = "auto-voda",
            last4 = "7788",
            closingDate = null,
            dueDate = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val senders = listOf(
            BankSender(id = 1, bankId = "CIB", sender = "CIB", normalizedSender = "CIB"),
            BankSender(id = 2, bankId = "auto-voda", sender = "VODA", normalizedSender = "VODA"),
        )
        val overrides = listOf(
            ProfileSenderOverride(
                id = 1,
                profileId = wallet.id,
                sender = "VODA-VIP",
                normalizedSender = "VODA-VIP",
            ),
        )
        val profiles = listOf(cash, autoCard, wallet)
        return ProfilesUiState(
            loading = false,
            groups = ProfileGroups.build(
                groups = listOf(cashGroup, autoGroup, bankGroup),
                profiles = profiles,
                senders = senders,
                overrides = overrides,
            ),
            profileGroups = listOf(cashGroup, autoGroup, bankGroup),
            profiles = profiles,
            overrides = overrides,
            senders = senders,
            unassignedCount = 4,
            groupForm = groupForm,
            walletForm = walletForm,
        )
    }

    private fun pickerState(): ProfilesUiState {
        val now = Instant.parse("2026-11-25T10:00:00Z")
        return ProfilesUiState(
            loading = false,
            groupForm = ProfileGroupFormState(
                groupId = "profile-group-bank-auto-voda",
                type = ProfileGroupType.MOBILE_WALLET,
                name = "Vodafone Cash",
                senders = listOf("VODA"),
            ),
            senderPicker = SenderPickerState(
                channels = listOf(
                    SenderChannelOption(
                        address = "VODA",
                        normalizedAddress = "VODA",
                        messageCount = 8,
                        lastReceivedAt = now,
                        alreadyAdded = true,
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
                        ownedByName = "Commercial International Bank (CIB)",
                    ),
                ),
                selected = setOf("VODA-CASH"),
            ),
        )
    }
}
