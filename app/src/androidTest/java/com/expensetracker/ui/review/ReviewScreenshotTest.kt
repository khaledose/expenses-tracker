package com.expensetracker.ui.review

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.expensetracker.data.repository.ReviewDetail
import com.expensetracker.data.repository.ReviewQueueEntry
import com.expensetracker.domain.model.ReviewItem
import com.expensetracker.domain.model.ReviewParsedDraft
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Captures light/dark/font-scale-1.3 evidence for the review surfaces while
 * they are not yet wired into T11 navigation. Files are written to the app's
 * external files directory and pulled by the validation script.
 */
class ReviewScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private data class Shot(
        val detail: Boolean,
        val dark: Boolean,
        val fontScale: Float,
    )

    private val config = mutableStateOf(Shot(detail = false, dark = false, fontScale = 1f))

    @Test
    fun capturesReviewSurfacesInLightDarkAndLargeFont() {
        composeRule.setContent {
            val shot = config.value
            ExpensesTrackerTheme(darkTheme = shot.dark) {
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = LocalDensity.current.density,
                        fontScale = shot.fontScale,
                    ),
                ) {
                    if (shot.detail) {
                        ReviewDetailContent(
                            state = ReviewDetailUiState(loading = false, detail = detail()),
                            onBack = {},
                            onApprove = {},
                            onReject = {},
                        )
                    } else {
                        ReviewQueueContent(
                            state = ReviewQueueUiState(
                                loading = false,
                                entries = listOf(
                                    entry("r1", ReviewReason.LOW_CONFIDENCE, 0.6),
                                    entry("r2", ReviewReason.PARSE_FAILURE, 0.0),
                                ),
                            ),
                            onBack = {},
                            onOpenReview = {},
                        )
                    }
                }
            }
        }

        capture("review_queue_light.png", Shot(detail = false, dark = false, fontScale = 1f))
        capture("review_queue_dark.png", Shot(detail = false, dark = true, fontScale = 1f))
        capture("review_queue_font1.3.png", Shot(detail = false, dark = false, fontScale = 1.3f))
        capture("review_detail_light.png", Shot(detail = true, dark = false, fontScale = 1f))
        capture("review_detail_dark.png", Shot(detail = true, dark = true, fontScale = 1f))
        capture("review_detail_font1.3.png", Shot(detail = true, dark = false, fontScale = 1.3f))
    }

    private fun capture(name: String, shot: Shot) {
        config.value = shot
        composeRule.waitForIdle()
        val directory = File(
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getExternalFilesDir(null),
            "review-screens",
        ).apply { mkdirs() }
        val file = File(directory, name)
        file.outputStream().use { output ->
            composeRule.onRoot().captureToImage().asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }

    private fun entry(
        id: String,
        reason: ReviewReason,
        confidence: Double,
    ): ReviewQueueEntry = ReviewQueueEntry(
        reviewItemId = id,
        rawSmsId = id.removePrefix("r").toLong(),
        reason = reason,
        confidence = confidence,
        sender = "CIB",
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        merchant = if (reason == ReviewReason.LOW_CONFIDENCE) "Flash Technolog" else null,
        createdAt = Instant.parse("2026-11-25T09:05:00Z"),
    )

    private fun detail(): ReviewDetail = ReviewDetail(
        item = ReviewItem(
            id = "r1",
            rawSmsId = 1L,
            reason = ReviewReason.LOW_CONFIDENCE,
            confidence = 0.6,
            parsedJson = null,
            createdAt = Instant.parse("2026-11-25T09:05:00Z"),
        ),
        sender = "CIB",
        body = "Dear customer, your credit card ending 4017 was charged for EGP 87.21 " +
            "at FLASH TECHNOLOG on 25/11/26 11:02. Available limit EGP 4,500.00.",
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        parsed = ReviewParsedDraft(
            bankId = "CIB",
            occurredAt = "2026-11-25T09:02:00Z",
            occurredOn = "2026-11-25",
            occurredTime = "11:02",
            timePrecision = "EXACT",
            receivedAt = "2026-11-25T09:05:00Z",
            amountMinor = 8721L,
            currency = "EGP",
            direction = "DEBIT",
            merchant = "Flash Technolog",
            merchantNormalized = "FLASH TECHNOLOG",
            category = "SHOPPING",
            categoryId = null,
            channel = "CARD",
            instrumentType = "CREDIT_CARD",
            instrumentLast4 = "4017",
            reference = null,
            parseStatus = "PARSED",
            confidence = 0.6,
            parserMode = "RULES",
            parserVersion = "rules-1.0",
            llmProvider = null,
            llmModel = null,
            promptVersion = null,
            origin = "SMS",
        ),
    )
}
