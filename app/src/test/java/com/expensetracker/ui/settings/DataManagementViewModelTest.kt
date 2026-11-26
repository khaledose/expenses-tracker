package com.expensetracker.ui.settings

import com.expensetracker.data.repository.DataReset
import com.expensetracker.data.repository.DataResetResult
import com.expensetracker.testing.MainDispatcherRule
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DataManagementViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeDataReset : DataReset {
        var calls: Int = 0
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun resetAllData(now: Instant): DataResetResult {
            calls += 1
            gate?.await()
            failure?.let { throw it }
            return DataResetResult(completedAt = now, seeded = true)
        }
    }

    private fun viewModel(reset: DataReset) =
        DataManagementViewModel(reset, mainDispatcherRule.testDispatcher)

    @Test
    fun typedPhraseIsRequiredBeforeAnythingIsDeleted() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val reset = FakeDataReset()
            val vm = viewModel(reset)
            advanceUntilIdle()

            vm.openDialog()
            assertTrue(vm.uiState.value.dialogOpen)

            vm.onConfirmationTextChange("delete")
            assertFalse(vm.uiState.value.confirmationMatches)
            vm.confirmDelete()
            advanceUntilIdle()
            assertEquals(0, reset.calls)
            assertTrue(vm.uiState.value.dialogOpen)

            vm.onConfirmationTextChange("DELETE")
            assertTrue(vm.uiState.value.confirmationMatches)
            vm.confirmDelete()
            advanceUntilIdle()

            assertEquals(1, reset.calls)
            assertFalse(vm.uiState.value.dialogOpen)
            assertNotNull(vm.uiState.value.completedAt)
            assertEquals("", vm.uiState.value.confirmationText)
        }

    @Test
    fun doubleTapRunsTheResetOnlyOnce() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val reset = FakeDataReset().apply { gate = CompletableDeferred() }
            val vm = viewModel(reset)
            advanceUntilIdle()

            vm.openDialog()
            vm.onConfirmationTextChange("DELETE")
            vm.confirmDelete()
            vm.confirmDelete()
            reset.gate?.complete(Unit)
            advanceUntilIdle()

            assertEquals(1, reset.calls)
            assertFalse(vm.uiState.value.deleting)
        }

    @Test
    fun failureKeepsTheDialogOpenAndExplainsThatNothingElseChanged() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val reset = FakeDataReset().apply { failure = IllegalStateException("disk") }
            val vm = viewModel(reset)
            advanceUntilIdle()

            vm.openDialog()
            vm.onConfirmationTextChange("DELETE")
            vm.confirmDelete()
            advanceUntilIdle()

            assertEquals(1, reset.calls)
            assertTrue(vm.uiState.value.dialogOpen)
            assertNull(vm.uiState.value.completedAt)
            assertTrue(vm.uiState.value.error!!.contains("Could not delete"))
        }

    @Test
    fun dismissingTheDialogDoesNotKeepThePhrase() =
        runTest(mainDispatcherRule.testDispatcher.scheduler) {
            val vm = viewModel(FakeDataReset())
            vm.openDialog()
            vm.onConfirmationTextChange("DELETE")
            vm.dismissDialog()

            assertFalse(vm.uiState.value.dialogOpen)
            assertEquals("", vm.uiState.value.confirmationText)
        }
}
