package com.expensetracker.ui.review

import com.expensetracker.data.repository.ReviewApprovalGateway
import com.expensetracker.data.repository.ReviewApprovalResult
import com.expensetracker.data.repository.ReviewDetail
import com.expensetracker.data.repository.ReviewQueueEntry
import com.expensetracker.data.repository.ReviewQueueStore
import com.expensetracker.data.repository.ReviewRejectionResult
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ReviewItem
import com.expensetracker.domain.model.ReviewParsedDraft
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.testing.MainDispatcherRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelsTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var store: FakeReviewQueueStore
    private lateinit var gateway: FakeReviewApprovalGateway

    @Before
    fun setUp() {
        store = FakeReviewQueueStore()
        gateway = FakeReviewApprovalGateway()
    }

    @Test
    fun queueViewModelObservesEntries() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            store.entries.value = listOf(entry("r1"), entry("r2"))
            val viewModel = ReviewQueueViewModel(store, mainDispatcherRule.testDispatcher)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(listOf("r1", "r2"), state.entries.map { it.reviewItemId })
            assertFalse(state.loading)
            assertFalse(state.failed)
        }

    @Test
    fun queueFailureShowsAnErrorState() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            store.fail = true
            val viewModel = ReviewQueueViewModel(store, mainDispatcherRule.testDispatcher)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.failed)
            assertFalse(viewModel.uiState.value.loading)
        }

    @Test
    fun detailLoadsBodyOnlyForTheDetailSurface() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            store.detail = detail("r1", body = "A synthetic raw body")
            val viewModel = detailViewModel()

            viewModel.load("r1")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.loading)
            assertEquals("A synthetic raw body", state.detail?.body)
            assertEquals(ReviewReason.LOW_CONFIDENCE, state.detail?.item?.reason)
        }

    @Test
    fun missingDetailReportsMissing() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            store.detail = null
            val viewModel = detailViewModel()

            viewModel.load("gone")
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.missing)
            assertNull(viewModel.uiState.value.detail)
        }

    @Test
    fun approvePublishesSuccessAndPassesTheValidatedEdit() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = detailViewModel()
            val edit = edit()

            viewModel.approve("r1", edit)
            advanceUntilIdle()

            assertEquals(listOf("r1" to edit), gateway.approved)
            assertEquals(ReviewText.SAVED, viewModel.uiState.value.outcome?.message)
            assertFalse(viewModel.uiState.value.saving)
        }

    @Test
    fun alreadyApprovedAndMissingBothFinishTheDetail() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            gateway.approveResult = ReviewApprovalResult.AlreadyApproved(UUID.randomUUID())
            val viewModel = detailViewModel()

            viewModel.approve("r1", edit())
            advanceUntilIdle()
            assertEquals(ReviewText.ALREADY_APPROVED, viewModel.uiState.value.outcome?.message)

            gateway.approveResult = ReviewApprovalResult.ReviewItemMissing
            viewModel.approve("r1", edit())
            advanceUntilIdle()
            assertEquals(ReviewText.MISSING_NOTICE, viewModel.uiState.value.outcome?.message)
        }

    @Test
    fun approveFailureShowsAnErrorNoticeAndKeepsTheScreenOpen() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            gateway.throwOnApprove = true
            val viewModel = detailViewModel()

            viewModel.approve("r1", edit())
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.outcome)
            assertTrue(requireNotNull(state.notice).isError)
            assertEquals(ReviewText.APPROVE_FAILED, state.notice?.message)
            assertFalse(state.saving)
        }

    @Test
    fun rejectPublishesSuccess() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val viewModel = detailViewModel()

            viewModel.reject("r1")
            advanceUntilIdle()

            assertEquals(listOf("r1"), gateway.rejected)
            assertEquals(ReviewText.REJECTED, viewModel.uiState.value.outcome?.message)
        }

    private fun TestScope.detailViewModel(): ReviewDetailViewModel {
        val viewModel = ReviewDetailViewModel(
            store = store,
            gateway = gateway,
            ioDispatcher = mainDispatcherRule.testDispatcher,
        )
        advanceUntilIdle()
        return viewModel
    }

    private fun entry(id: String): ReviewQueueEntry = ReviewQueueEntry(
        reviewItemId = id,
        rawSmsId = 1L,
        reason = ReviewReason.LOW_CONFIDENCE,
        confidence = 0.6,
        sender = "CIB",
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        merchant = "Flash Technolog",
        createdAt = Instant.parse("2026-11-25T09:05:00Z"),
    )

    private fun detail(id: String, body: String): ReviewDetail = ReviewDetail(
        item = ReviewItem(
            id = id,
            rawSmsId = 1L,
            reason = ReviewReason.LOW_CONFIDENCE,
            confidence = 0.6,
            parsedJson = null,
            createdAt = Instant.parse("2026-11-25T09:05:00Z"),
        ),
        sender = "CIB",
        body = body,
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

    private fun edit(): TransactionEdit = TransactionEdit(
        amountMinor = 8721L,
        currency = "EGP",
        direction = Direction.DEBIT,
        occurredOn = LocalDate.of(2026, 11, 25),
        occurredTime = LocalTime.of(11, 2),
        merchant = "Flash Technolog",
        category = Category.SHOPPING,
        instrumentType = InstrumentType.CREDIT_CARD,
        instrumentLast4 = "4017",
        reference = null,
    )

    private class FakeReviewQueueStore : ReviewQueueStore {
        val entries = MutableStateFlow<List<ReviewQueueEntry>>(emptyList())
        var detail: ReviewDetail? = null
        var fail: Boolean = false

        override fun observeQueue(): Flow<List<ReviewQueueEntry>> =
            if (fail) kotlinx.coroutines.flow.flow { error("read failed") } else entries

        override fun observeCount(): Flow<Int> = entries.map { it.size }

        override suspend fun loadDetail(reviewItemId: String): ReviewDetail? = detail
    }

    private class FakeReviewApprovalGateway : ReviewApprovalGateway {
        var approveResult: ReviewApprovalResult =
            ReviewApprovalResult.Approved(UUID.randomUUID())
        var rejectResult: ReviewRejectionResult = ReviewRejectionResult.Rejected("hash")
        var throwOnApprove: Boolean = false
        val approved = mutableListOf<Pair<String, TransactionEdit>>()
        val rejected = mutableListOf<String>()

        override suspend fun approve(
            reviewItemId: String,
            edit: TransactionEdit,
            now: Instant,
        ): ReviewApprovalResult {
            if (throwOnApprove) error("approve failed")
            approved += reviewItemId to edit
            return approveResult
        }

        override suspend fun reject(
            reviewItemId: String,
            now: Instant,
        ): ReviewRejectionResult {
            rejected += reviewItemId
            return rejectResult
        }
    }
}
