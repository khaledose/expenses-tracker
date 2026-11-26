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
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Captures light/dark/font-scale-1.3 evidence for the profiles list, the
 * read-only detail, and both full-screen editors. Files are written to the
 * app's external files directory and pulled by the validation run.
 */
class ProfilesScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private data class Shot(
        val dark: Boolean,
        val fontScale: Float,
    )

    private enum class Scene {
        List,
        Detail,
        ProfileEditor,
        WalletEditor,
    }

    private val config = mutableStateOf(Shot(dark = false, fontScale = 1f))
    private val scene = mutableStateOf(Scene.List)

    private val now = Instant.parse("2026-11-25T10:00:00Z")
    private val today = LocalDate.of(2026, 11, 26)

    private fun setContent() {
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
                            state = sceneState(scene.value),
                            actions = ProfilesActions(),
                            onBack = {},
                            modifier = Modifier,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun capturesTheProfilesListInLightDarkAndLargeFont() {
        setContent()
        scene.value = Scene.List
        capture("profiles_list_light.png", Shot(dark = false, fontScale = 1f))
        capture("profiles_list_dark.png", Shot(dark = true, fontScale = 1f))
        capture("profiles_list_font1.3.png", Shot(dark = false, fontScale = 1.3f))
    }

    @Test
    fun capturesTheProfileDetailInLightDarkAndLargeFont() {
        setContent()
        scene.value = Scene.Detail
        capture("profile_detail_light.png", Shot(dark = false, fontScale = 1f))
        capture("profile_detail_dark.png", Shot(dark = true, fontScale = 1f))
        capture("profile_detail_font1.3.png", Shot(dark = false, fontScale = 1.3f))
    }

    @Test
    fun capturesTheProfileEditorInLightDarkAndLargeFont() {
        setContent()
        scene.value = Scene.ProfileEditor
        capture("profile_editor_light.png", Shot(dark = false, fontScale = 1f))
        capture("profile_editor_dark.png", Shot(dark = true, fontScale = 1f))
        capture("profile_editor_font1.3.png", Shot(dark = false, fontScale = 1.3f))
    }

    @Test
    fun capturesTheWalletEditorInLightDarkAndLargeFont() {
        setContent()
        scene.value = Scene.WalletEditor
        capture("wallet_editor_light.png", Shot(dark = false, fontScale = 1f))
        capture("wallet_editor_dark.png", Shot(dark = true, fontScale = 1f))
        capture("wallet_editor_font1.3.png", Shot(dark = false, fontScale = 1.3f))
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

    private fun screenshotFile(name: String): File {
        val directory = File(
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getExternalFilesDir(null),
            "profiles-screens",
        ).apply { mkdirs() }
        return File(directory, name)
    }

    private fun sceneState(scene: Scene): ProfilesUiState {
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
        val hsbcGroup = ProfileGroup(
            id = SeedData.bankProfileGroupId("HSBC"),
            type = ProfileGroupType.BANK,
            name = "HSBC Egypt",
            bankId = "HSBC",
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val cashWallet = Profile(
            id = "profile-pocket-cash",
            groupId = cashGroup.id,
            type = ProfileType.CASH,
            name = "Pocket cash",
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
            closingDate = LocalDate.of(2026, 11, 20),
            dueDate = LocalDate.of(2026, 11, 25),
            autoCreated = true,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val debitCard = Profile(
            id = "profile-debit-9999",
            groupId = bankGroup.id,
            type = ProfileType.DEBIT,
            name = "Everyday card",
            bankId = "CIB",
            last4 = "9999",
            closingDate = null,
            dueDate = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = now,
            updatedAt = now,
        )
        val hsbcCard = Profile(
            id = "profile-hsbc-1111",
            groupId = hsbcGroup.id,
            type = ProfileType.DEBIT,
            name = "HSBC card",
            bankId = "HSBC",
            last4 = "1111",
            closingDate = null,
            dueDate = null,
            autoCreated = false,
            needsSetup = false,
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
            BankSender(id = 2, bankId = "HSBC", sender = "HSBC", normalizedSender = "HSBC"),
            BankSender(id = 3, bankId = "auto-voda", sender = "VODA", normalizedSender = "VODA"),
        )
        val overrides = listOf(
            ProfileSenderOverride(
                id = 1,
                profileId = wallet.id,
                sender = "VODA-VIP",
                normalizedSender = "VODA-VIP",
            ),
        )
        val groups = listOf(cashGroup, autoGroup, bankGroup, hsbcGroup)
        val profiles = listOf(cashWallet, autoCard, debitCard, hsbcCard, wallet)
        val usage = mapOf(
            autoCard.id to 12,
            debitCard.id to 4,
            wallet.id to 2,
            hsbcCard.id to 0,
        )
        val state = ProfilesUiState(
            loading = false,
            groups = ProfileGroups.build(
                groups = groups,
                profiles = profiles,
                senders = senders,
                overrides = overrides,
                usage = usage,
                today = today,
            ),
            profileGroups = groups,
            profiles = profiles,
            overrides = overrides,
            senders = senders,
            unassignedCount = 4,
        )

        return when (scene) {
            Scene.List -> state

            Scene.Detail -> state.copy(
                route = ProfilesRoute.Detail(bankGroup.id),
            )

            Scene.ProfileEditor -> state.copy(
                route = ProfilesRoute.ProfileEditor(bankGroup.id),
                groupForm = ProfileGroupFormState(
                    groupId = bankGroup.id,
                    type = ProfileGroupType.BANK,
                    name = bankGroup.name,
                    senders = listOf("CIB"),
                    walletCount = 2,
                    autoCreated = false,
                    needsSetup = false,
                ),
            )

            Scene.WalletEditor -> state.copy(
                route = ProfilesRoute.WalletEditor(autoCard.groupId, autoCard.id),
                walletForm = WalletFormState(
                    profileId = autoCard.id,
                    groupId = bankGroup.id,
                    groupType = ProfileGroupType.BANK,
                    groupName = bankGroup.name,
                    type = ProfileType.CREDIT,
                    name = autoCard.name,
                    last4 = "4017",
                    overrideSender = "CIB-4017-VIP",
                    closingDate = LocalDate.of(2026, 11, 20),
                    dueDate = LocalDate.of(2026, 11, 25),
                ),
            )
        }
    }
}
