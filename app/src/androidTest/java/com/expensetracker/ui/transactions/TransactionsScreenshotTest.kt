package com.expensetracker.ui.transactions

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.expensetracker.data.repository.TransactionFilterOption
import com.expensetracker.data.repository.TransactionFilterOptions
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.InvoicePeriod
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.domain.model.TransactionSort
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Captures light/dark/font-scale-1.3 evidence for the Transactions feed (with
 * the Needs Review banner) and the filter sheet. Uses a device screenshot so
 * the modal sheet's separate window is included, then writes PNGs to the app's
 * external files directory for the validation script to pull.
 */
class TransactionsScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private data class Shot(
        val sheet: Boolean,
        val dark: Boolean,
        val fontScale: Float,
        val setup: Boolean = false,
        val bottom: Boolean = false,
    )

    private val config = mutableStateOf(Shot(sheet = false, dark = false, fontScale = 1f))

    /** Shared so the sheet can be captured at the top and scrolled bottom. */
    private val sheetScroll = ScrollState(0)

    @Test
    fun capturesFeedAndFilterSheetInLightDarkAndLargeFont() {
        composeRule.setContent {
            val shot = config.value
            ExpensesTrackerTheme(darkTheme = shot.dark) {
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = LocalDensity.current.density,
                        fontScale = shot.fontScale,
                    ),
                ) {
                    if (shot.sheet) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                        ) {
                            TransactionFilterSheetContent(
                                state = state(shot),
                                actions = TransactionsActions(),
                                onDone = {},
                                scrollState = sheetScroll,
                            )
                        }
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            TransactionsContent(
                                state = state(shot),
                                actions = TransactionsActions(),
                                snackbarHostState = remember { SnackbarHostState() },
                                onEdit = {},
                                onOpenReviewQueue = {},
                            )
                        }
                    }
                }
            }
        }

        capture("feed_light.png", Shot(sheet = false, dark = false, fontScale = 1f))
        capture("feed_dark.png", Shot(sheet = false, dark = true, fontScale = 1f))
        capture("feed_font1.3.png", Shot(sheet = false, dark = false, fontScale = 1.3f))
        capture("filter_sheet_top_light.png", Shot(sheet = true, dark = false, fontScale = 1f))
        capture("filter_sheet_top_dark.png", Shot(sheet = true, dark = true, fontScale = 1f))
        capture("filter_sheet_top_font1.3.png", Shot(sheet = true, dark = false, fontScale = 1.3f))
        capture(
            "filter_sheet_bottom_light.png",
            Shot(sheet = true, dark = false, fontScale = 1f, bottom = true),
        )
        capture(
            "filter_sheet_bottom_dark.png",
            Shot(sheet = true, dark = true, fontScale = 1f, bottom = true),
        )
        capture(
            "filter_sheet_bottom_font1.3.png",
            Shot(sheet = true, dark = false, fontScale = 1.3f, bottom = true),
        )
        capture(
            "invoice_setup_light.png",
            Shot(sheet = true, dark = false, fontScale = 1f, setup = true),
        )
        capture(
            "invoice_setup_dark.png",
            Shot(sheet = true, dark = true, fontScale = 1f, setup = true),
        )
        capture(
            "invoice_setup_font1.3.png",
            Shot(sheet = true, dark = false, fontScale = 1.3f, setup = true),
        )
    }

    private fun capture(name: String, shot: Shot) {
        config.value = shot
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            sheetScroll.dispatchRawDelta(if (shot.sheet && shot.bottom) 10_000f else -10_000f)
        }
        composeRule.waitForIdle()
        val bitmap: Bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val directory = File(
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getExternalFilesDir(null),
            "transaction-screens",
        ).apply { mkdirs() }
        val file = File(directory, name)
        file.outputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }

    private fun state(shot: Shot): TransactionsUiState {
        val items = listOf(
            item(
                merchant = "Flash Technolog",
                profileName = "CIB 4017",
                categoryName = "Shopping",
                date = LocalDate.of(2026, 11, 25),
            ),
            item(
                merchant = null,
                category = Category.DINING,
                profileName = "HSBC 8801",
                categoryName = "Dining",
                date = LocalDate.of(2026, 11, 25),
            ),
            item(
                merchant = "Uber",
                profileName = "Cash",
                categoryName = "Transport",
                origin = TransactionOrigin.MANUAL,
                bankId = null,
                date = LocalDate.of(2026, 11, 24),
            ),
        )
        val periods = listOf(
            InvoicePeriod(
                profileId = "profile-cib",
                label = "21 Nov 2026 - 20 Dec 2026",
                from = LocalDate.of(2026, 11, 21),
                toInclusive = LocalDate.of(2026, 12, 20),
                dueDate = LocalDate.of(2027, 1, 15),
            ),
            InvoicePeriod(
                profileId = "profile-cib",
                label = "21 Oct 2026 - 20 Nov 2026",
                from = LocalDate.of(2026, 10, 21),
                toInclusive = LocalDate.of(2026, 11, 20),
                dueDate = LocalDate.of(2026, 12, 15),
            ),
        )
        val selectedFilter = if (shot.sheet) {
            TransactionFilter(
                profile = ProfileFilter.Selected("profile-cib"),
                categoryId = "cat-shopping",
                merchantId = "merchant-flash",
                minAmountMinor = 5_000,
                maxAmountMinor = 50_000,
                syncState = OutboxState.PENDING,
                invoicePeriod = periods.getOrNull(1).takeUnless { shot.setup },
                sort = TransactionSort.AMOUNT_DESC,
            )
        } else {
            TransactionFilter(profile = ProfileFilter.All)
        }
        return TransactionsUiState(
            items = items,
            feed = TransactionFeedFormatter.build(items, today = LocalDate.of(2026, 11, 25)),
            totalCount = items.size,
            loading = false,
            filterOptions = TransactionFilterOptions(
                profiles = listOf(
                    TransactionFilterOption("profile-cib", "CIB 4017"),
                    TransactionFilterOption("profile-hsbc", "HSBC 8801"),
                ),
                categories = listOf(
                    TransactionFilterOption(
                        id = "cat-shopping",
                        label = "Shopping",
                        iconKey = "bag",
                        colorHex = "#4CAF50",
                    ),
                    TransactionFilterOption(
                        id = "cat-dining",
                        label = "Dining",
                        iconKey = "food",
                        colorHex = "#EF6C00",
                    ),
                ),
                merchants = listOf(
                    TransactionFilterOption("merchant-flash", "Flash Technolog"),
                    TransactionFilterOption("merchant-uber", "Uber"),
                ),
            ),
            filter = selectedFilter,
            preset = DateRangePreset.CUSTOM,
            customRange = DateRange(
                from = LocalDate.of(2026, 11, 1),
                toInclusive = LocalDate.of(2026, 11, 25),
            ),
            pendingReviewCount = 2,
            availableInvoicePeriods = if (shot.setup) emptyList() else periods,
            invoiceFilterHint = if (shot.setup) {
                InvoiceFilterHint.SetupRequired(
                    profileId = "profile-cib",
                    profileName = "CIB 4017",
                )
            } else {
                null
            },
        )
    }

    private fun item(
        merchant: String?,
        category: Category = Category.SHOPPING,
        profileName: String?,
        categoryName: String?,
        origin: TransactionOrigin = TransactionOrigin.SMS,
        bankId: String? = "CIB",
        date: LocalDate,
    ): TransactionListItem = TransactionListItem(
        transaction = Transaction(
            id = UUID.randomUUID(),
            rawSmsId = if (origin == TransactionOrigin.SMS) 1L else null,
            bankId = bankId,
            occurredAt = date.atTime(9, 2).atZone(TransactionFilter.BANK_LOCAL_ZONE).toInstant(),
            occurredOn = date,
            occurredTime = LocalTime.of(11, 2),
            timePrecision = TimePrecision.EXACT,
            receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
            amountMinor = 8721,
            currency = "EGP",
            direction = Direction.DEBIT,
            merchant = merchant,
            merchantNormalized = merchant?.uppercase(),
            category = category,
            channel = Channel.CARD,
            instrumentType = InstrumentType.CREDIT_CARD,
            instrumentLast4 = "4017",
            reference = null,
            parseStatus = ParseStatus.PARSED,
            confidence = 0.9,
            parserMode = ParserMode.RULES,
            parserVersion = "rules-1",
            llmProvider = null,
            llmModel = null,
            promptVersion = null,
            serverId = null,
            origin = origin,
            notes = null,
            createdAt = Instant.parse("2026-11-25T09:05:00Z"),
            updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
        ),
        sender = bankId,
        syncState = OutboxState.SYNCED,
        syncAttemptCount = 0,
        syncLastError = null,
        syncNextAttemptAt = null,
        profileName = profileName,
        categoryName = categoryName,
    )
}
