package com.expensetracker.ui.settings

import com.expensetracker.data.repository.ProcessingActions
import com.expensetracker.data.repository.ProcessingActionResult
import com.expensetracker.data.repository.ProcessingCounts
import com.expensetracker.data.repository.ProcessingDetail
import com.expensetracker.data.repository.ProcessingListKind
import com.expensetracker.data.repository.ProcessingListRow
import com.expensetracker.data.repository.ProcessingStatusStore
import com.expensetracker.data.repository.ProcessingTarget
import com.expensetracker.data.repository.ProcessingTone
import com.expensetracker.data.repository.ReviewApprovalGateway
import com.expensetracker.data.repository.ReviewApprovalResult
import com.expensetracker.data.repository.ReviewRejectionResult
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.testing.MainDispatcherRule
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProcessingStatusViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val store = FakeProcessingStatusStore()
    private val actions = FakeProcessingActions()
    private val gateway = FakeReviewGateway()

    private fun viewModel(): ProcessingStatusViewModel = ProcessingStatusViewModel(
        store = store,
        actions = actions,
        gateway = gateway,
        ioDispatcher = mainDispatcherRule.testDispatcher,
    )

    @Test
    fun countersLoadFromTheStore() = runTest(mainDispatcherRule.testDispatcher.scheduler) {
        store.counts.value = ProcessingCounts(
            received = 5,
            parsed = 4,
            awaitingReview = 2,
            failed = 1,
            synced = 3,
            pending = 6,
        )

        val vm = viewModel()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(5, state.counts.received)
        assertEquals(4, state.counts.parsed)
        assertEquals(2, state.counts.awaitingReview)
        assertEquals(1, state.counts.failed)
        assertEquals(3, state.counts.synced)
        assertEquals(6, state.counts.pending)
        assertFalse(state.countsLoading)
    }

    @Test
    fun openingACounterLoadsItsListAndCloseReturnsToCounters() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            store.lists[ProcessingListKind.FAILED] = listOf(
                ProcessingListRow(
                    id = "r1",
                    title = "CIB",
                    supporting = "Confidence 0%",
                    timestamp = Instant.parse("2026-11-25T09:00:00Z"),
                    status = "Failed",
                    tone = ProcessingTone.ERROR,
                    target = ProcessingTarget.ReviewItem("r1"),
                ),
            )
            val vm = viewModel()
            advanceUntilIdle()

            vm.openList(ProcessingListKind.FAILED)
            advanceUntilIdle()

            assertEquals(ProcessingListKind.FAILED, vm.uiState.value.openList)
            assertEquals(1, vm.uiState.value.rows.size)
            assertEquals("CIB", vm.uiState.value.rows.single().title)
            assertEquals(1, store.listRequests[ProcessingListKind.FAILED])

            vm.closeList()
            advanceUntilIdle()

            assertNull(vm.uiState.value.openList)
            assertEquals(emptyList<ProcessingListRow>(), vm.uiState.value.rows)
        }

    @Test
    fun openingADetailUsesTheTargetAndKeepsItsListForBack() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val target = ProcessingTarget.ReceivedMessage(rawSmsId = 7L)
            store.details[target] = detail(target, ProcessingListKind.RECEIVED)
            val vm = viewModel()
            advanceUntilIdle()

            vm.openDetail(target)
            advanceUntilIdle()

            assertEquals(target, vm.uiState.value.detail?.target)
            assertEquals(ProcessingListKind.RECEIVED, vm.uiState.value.openList)
            assertFalse(vm.uiState.value.detailLoading)

            vm.closeDetail()
            assertEquals(null, vm.uiState.value.detail)
        }

    @Test
    fun notificationEntryPointOpensTheReviewDetail() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val target = ProcessingTarget.ReviewItem("r1")
            store.details[target] = detail(
                target,
                ProcessingListKind.AWAITING_REVIEW,
                review = reviewDetail(),
            )
            val vm = viewModel()
            advanceUntilIdle()

            vm.openReviewDetail("r1")
            advanceUntilIdle()

            assertEquals(target, vm.uiState.value.detail?.target)
            assertEquals(ProcessingListKind.AWAITING_REVIEW, vm.uiState.value.openList)
        }

    @Test
    fun approvingClosesTheDetailAndQueuesTheTransaction() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val target = ProcessingTarget.ReviewItem("r1")
            store.details[target] = detail(
                target,
                ProcessingListKind.AWAITING_REVIEW,
                review = reviewDetail(),
            )
            gateway.result = ReviewApprovalResult.Approved(UUID.randomUUID())
            val vm = viewModel()
            advanceUntilIdle()
            vm.openDetail(target)
            advanceUntilIdle()

            vm.approve(edit())
            advanceUntilIdle()

            assertEquals(1, gateway.approveCalls)
            assertNull(vm.uiState.value.detail)
            assertTrue(vm.uiState.value.notice?.message?.startsWith("Transaction approved") == true)
        }

    @Test
    fun deletingAMessageCallsTheActionAndClosesTheDetail() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val target = ProcessingTarget.ReceivedMessage(rawSmsId = 9L)
            store.details[target] = detail(target, ProcessingListKind.RECEIVED)
            val vm = viewModel()
            advanceUntilIdle()
            vm.openDetail(target)
            advanceUntilIdle()

            vm.deleteMessage(9L)
            advanceUntilIdle()

            assertEquals(listOf(9L), actions.deletedMessages)
            assertNull(vm.uiState.value.detail)
        }

    @Test
    fun aMissingRowClosesTheDetailWithAnErrorNotice() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val target = ProcessingTarget.ParsedTransaction("t1", rawSmsId = null)
            store.details[target] = detail(target, ProcessingListKind.PARSED)
            actions.result = ProcessingActionResult.MISSING
            val vm = viewModel()
            advanceUntilIdle()
            vm.openDetail(target)
            advanceUntilIdle()

            vm.deleteTransaction("t1")
            advanceUntilIdle()

            assertNull(vm.uiState.value.detail)
            assertTrue(vm.uiState.value.notice?.isError == true)
        }

    private fun detail(
        target: ProcessingTarget,
        kind: ProcessingListKind,
        review: com.expensetracker.data.repository.ReviewDetail? = null,
    ): ProcessingDetail = ProcessingDetail(
        target = target,
        kind = kind,
        title = "CIB",
        supporting = null,
        timestamp = Instant.parse("2026-11-25T09:00:00Z"),
        status = "Queued",
        tone = ProcessingTone.NEUTRAL,
        sender = "CIB",
        body = "Synthetic body",
        transaction = null,
        review = review,
    )

    private fun reviewDetail(): com.expensetracker.data.repository.ReviewDetail {
        val item = com.expensetracker.domain.model.ReviewItem(
            id = "r1",
            rawSmsId = 1L,
            reason = com.expensetracker.domain.model.ReviewReason.LOW_CONFIDENCE,
            confidence = 0.5,
            parsedJson = null,
            createdAt = Instant.parse("2026-11-25T09:00:00Z"),
        )
        return com.expensetracker.data.repository.ReviewDetail(
            item = item,
            sender = "CIB",
            body = "Synthetic body",
            receivedAt = item.createdAt,
            parsed = null,
        )
    }

    private fun edit(): TransactionEdit = TransactionEdit(
        amountMinor = 8721,
        currency = "EGP",
        direction = com.expensetracker.domain.model.Direction.DEBIT,
        occurredOn = java.time.LocalDate.of(2026, 11, 25),
        occurredTime = java.time.LocalTime.of(11, 2),
        merchant = "Flash Technolog",
        category = com.expensetracker.domain.model.Category.SHOPPING,
        instrumentType = com.expensetracker.domain.model.InstrumentType.CREDIT_CARD,
        instrumentLast4 = "4017",
        reference = null,
    )
}

private class FakeProcessingStatusStore : ProcessingStatusStore {
    val counts = MutableStateFlow(ProcessingCounts())
    val lists = mutableMapOf<ProcessingListKind, List<ProcessingListRow>>()
    val listRequests = mutableMapOf<ProcessingListKind, Int>()
    val details = mutableMapOf<ProcessingTarget, ProcessingDetail>()

    override fun observeCounts(): Flow<ProcessingCounts> = counts

    override fun observeList(kind: ProcessingListKind): Flow<List<ProcessingListRow>> {
        listRequests[kind] = (listRequests[kind] ?: 0) + 1
        return MutableStateFlow(lists[kind].orEmpty())
    }

    override suspend fun loadDetail(target: ProcessingTarget): ProcessingDetail? = details[target]
}

private class FakeProcessingActions : ProcessingActions {
    var result: ProcessingActionResult = ProcessingActionResult.DONE
    val deletedMessages = mutableListOf<Long>()
    val deletedTransactions = mutableListOf<String>()
    val reprocessed = mutableListOf<Long>()
    var retries: Int = 0
    val removedOutbox = mutableListOf<Long>()

    override suspend fun deleteMessage(rawSmsId: Long): ProcessingActionResult {
        deletedMessages += rawSmsId
        return result
    }

    override suspend fun deleteTransaction(transactionId: String): ProcessingActionResult {
        deletedTransactions += transactionId
        return result
    }

    override suspend fun reprocessMessage(rawSmsId: Long): ProcessingActionResult {
        reprocessed += rawSmsId
        return result
    }

    override suspend fun retrySync(): ProcessingActionResult {
        retries += 1
        return result
    }

    override suspend fun removeFromSyncQueue(outboxId: Long): ProcessingActionResult {
        removedOutbox += outboxId
        return result
    }
}

private class FakeReviewGateway : ReviewApprovalGateway {
    var result: ReviewApprovalResult = ReviewApprovalResult.ReviewItemMissing
    var approveCalls: Int = 0

    override suspend fun approve(
        reviewItemId: String,
        edit: TransactionEdit,
        now: Instant,
    ): ReviewApprovalResult {
        approveCalls += 1
        return result
    }

    override suspend fun reject(
        reviewItemId: String,
        now: Instant,
    ): ReviewRejectionResult = ReviewRejectionResult.ReviewItemMissing
}
