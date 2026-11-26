package com.expensetracker.ui.settings

import com.expensetracker.data.repository.ProcessingCounts
import com.expensetracker.data.repository.ProcessingListKind
import com.expensetracker.data.repository.ProcessingListRow
import com.expensetracker.data.repository.ProcessingStatusStore
import com.expensetracker.data.repository.ProcessingTone
import com.expensetracker.testing.MainDispatcherRule
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProcessingStatusViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val store = FakeProcessingStatusStore()

    private fun viewModel(): ProcessingStatusViewModel {
        val vm = ProcessingStatusViewModel(store, mainDispatcherRule.testDispatcher)
        return vm
    }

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
        assertEquals(false, state.countsLoading)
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
}

private class FakeProcessingStatusStore : ProcessingStatusStore {
    val counts = MutableStateFlow(ProcessingCounts())
    val lists = mutableMapOf<ProcessingListKind, List<ProcessingListRow>>()
    val listRequests = mutableMapOf<ProcessingListKind, Int>()

    override fun observeCounts(): Flow<ProcessingCounts> = counts

    override fun observeList(kind: ProcessingListKind): Flow<List<ProcessingListRow>> {
        listRequests[kind] = (listRequests[kind] ?: 0) + 1
        return MutableStateFlow(lists[kind].orEmpty())
    }
}
