package com.expensetracker.ui.review

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.expensetracker.data.repository.ReviewDetail
import com.expensetracker.data.repository.ReviewQueueEntry
import com.expensetracker.domain.model.ReviewItem
import com.expensetracker.domain.model.ReviewParsedDraft
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose coverage for the review surfaces. The screens are hosted directly
 * with fake state/callbacks so the test does not need Hilt or the app shell
 * (T11 owns navigation wiring).
 */
class ReviewScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val body = "Synthetic body: card ending 4017 charged EGP 87.21."

    @Test
    fun queueShowsReasonSenderDateConfidenceAndMerchantButNoBody() {
        var opened: String? = null
        composeRule.setContent {
            ExpensesTrackerTheme {
                ReviewQueueContent(
                    state = ReviewQueueUiState(
                        loading = false,
                        entries = listOf(
                            entry("r1", ReviewReason.LOW_CONFIDENCE, confidence = 0.6),
                        ),
                    ),
                    onBack = {},
                    onOpenReview = { opened = it },
                )
            }
        }

        composeRule.onNodeWithTag("review_queue_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("review_queue_count")
            .assertTextContains("1 message needs review")
        composeRule.onNodeWithText("Low confidence").assertIsDisplayed()
        composeRule.onNodeWithText("60% confidence").assertIsDisplayed()
        composeRule.onNodeWithText("Flash Technolog").assertIsDisplayed()
        composeRule.onNodeWithText("CIB · 25 Nov 2026, 11:05").assertIsDisplayed()
        composeRule.onAllNodesWithText(body).assertCountEquals(0)

        composeRule.onNodeWithTag("review_item_r1").performClick()
        assertEquals("r1", opened)
    }

    @Test
    fun queueEmptyStateIsExplicit() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                ReviewQueueContent(
                    state = ReviewQueueUiState(loading = false, entries = emptyList()),
                    onBack = {},
                    onOpenReview = {},
                )
            }
        }

        composeRule.onNodeWithTag("review_queue_empty").assertIsDisplayed()
        composeRule.onNodeWithText(ReviewText.EMPTY_TITLE).assertIsDisplayed()
    }

    @Test
    fun detailShowsTheOnlyRawBodyAndPrefillsParsedFields() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                ReviewDetailContent(
                    state = ReviewDetailUiState(loading = false, detail = detail()),
                    onBack = {},
                    onApprove = {},
                    onReject = {},
                )
            }
        }

        composeRule.onNodeWithTag("review_detail_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("review_sms_body").assertTextContains(body)
        composeRule.onNodeWithText("Low confidence").assertIsDisplayed()
        composeRule.onNodeWithTag("review_confidence").assertTextContains("60% confidence")
        composeRule.onNodeWithTag("review_amount").assertTextContains("87.21")
        composeRule.onNodeWithTag("review_merchant").assertTextContains("Flash Technolog")
    }

    @Test
    fun approveIsThePrimaryActionAndReturnsAValidatedEdit() {
        var approved: TransactionEdit? = null
        composeRule.setContent {
            ExpensesTrackerTheme {
                ReviewDetailContent(
                    state = ReviewDetailUiState(loading = false, detail = detail()),
                    onBack = {},
                    onApprove = { approved = it },
                    onReject = {},
                )
            }
        }

        composeRule.onNodeWithTag("review_approve").performClick()

        assertNotNull(approved)
        val edit = requireNotNull(approved)
        assertEquals(8721L, edit.amountMinor)
        assertEquals("EGP", edit.currency)
        assertEquals("Flash Technolog", edit.merchant)
    }

    @Test
    fun approveShowsSavingStateAndIsDisabled() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                ReviewDetailContent(
                    state = ReviewDetailUiState(
                        loading = false,
                        detail = detail(),
                        saving = true,
                    ),
                    onBack = {},
                    onApprove = {},
                    onReject = {},
                )
            }
        }

        composeRule.onNodeWithTag("review_approve").assertIsNotEnabled()
        composeRule.onNodeWithTag("review_approve").assertTextContains(ReviewText.APPROVING)
    }

    @Test
    fun typeIsExpenseOrIncomeWhileInstrumentProvenanceStays() {
        composeRule.setContent {
            ExpensesTrackerTheme {
                ReviewDetailContent(
                    state = ReviewDetailUiState(loading = false, detail = detail()),
                    onBack = {},
                    onApprove = {},
                    onReject = {},
                )
            }
        }

        composeRule.onNodeWithText("Type").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("review_direction_debit").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("review_direction_credit").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("review_direction_unknown").assertDoesNotExist()
        composeRule.onNodeWithTag("review_instrument_credit_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("review_last4").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun rejectRequiresConfirmation() {
        var rejected = false
        composeRule.setContent {
            ExpensesTrackerTheme {
                ReviewDetailContent(
                    state = ReviewDetailUiState(loading = false, detail = detail()),
                    onBack = {},
                    onApprove = {},
                    onReject = { rejected = true },
                )
            }
        }

        composeRule.onNodeWithTag("review_reject").performClick()
        composeRule.onNodeWithText(ReviewText.REJECT_DIALOG_TITLE).assertIsDisplayed()
        assertFalse(rejected)

        composeRule.onNodeWithTag("review_reject_cancel").performClick()
        assertFalse(rejected)

        composeRule.onNodeWithTag("review_reject").performClick()
        composeRule.onNodeWithTag("review_reject_confirm").performClick()
        assertTrue(rejected)
    }

    @Test
    fun validationKeepsApproveFromSubmittingAnEmptyParseFailure() {
        var approved: TransactionEdit? = null
        composeRule.setContent {
            ExpensesTrackerTheme {
                ReviewDetailContent(
                    state = ReviewDetailUiState(
                        loading = false,
                        detail = detail(parsed = null, reason = ReviewReason.PARSE_FAILURE),
                    ),
                    onBack = {},
                    onApprove = { approved = it },
                    onReject = {},
                )
            }
        }

        composeRule.onNodeWithTag("review_amount").performScrollTo()
        composeRule.onNodeWithTag("review_approve").performClick()

        assertEquals(null, approved)
        composeRule.onNodeWithText("Enter a positive amount, for example 87.21.")
            .assertIsDisplayed()
    }

    private fun entry(
        id: String,
        reason: ReviewReason,
        confidence: Double,
    ): ReviewQueueEntry = ReviewQueueEntry(
        reviewItemId = id,
        rawSmsId = 1L,
        reason = reason,
        confidence = confidence,
        sender = "CIB",
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        merchant = "Flash Technolog",
        createdAt = Instant.parse("2026-11-25T09:05:00Z"),
    )

    private fun detail(
        parsed: ReviewParsedDraft? = parsed(),
        reason: ReviewReason = ReviewReason.LOW_CONFIDENCE,
    ): ReviewDetail = ReviewDetail(
        item = ReviewItem(
            id = "r1",
            rawSmsId = 1L,
            reason = reason,
            confidence = parsed?.confidence ?: 0.0,
            parsedJson = null,
            createdAt = Instant.parse("2026-11-25T09:05:00Z"),
        ),
        sender = "CIB",
        body = body,
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        parsed = parsed,
    )

    private fun parsed(): ReviewParsedDraft = ReviewParsedDraft(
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
    )
}
