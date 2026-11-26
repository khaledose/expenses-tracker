package com.expensetracker.notifications

import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyNotificationRunnerTest {

    private val today = LocalDate.of(2026, 11, 26)

    @Test
    fun disabledDailyCheckSkipsEveryEvaluator() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferencesDataStore())
        settings.setDailyCheckEnabled(false)
        val evaluator = RecordingEvaluator()
        val runner = runner(settings, evaluator)

        assertFalse(runner.run())
        assertEquals(0, evaluator.calls)
    }

    @Test
    fun enabledDailyCheckRunsEachEvaluatorOnceWithBankLocalToday() = runBlocking {
        val settings = SettingsRepository(InMemoryPreferencesDataStore())
        val first = RecordingEvaluator()
        val second = RecordingEvaluator()
        val runner = DailyNotificationRunner(
            settingsRepository = settings,
            evaluators = setOf(first, second),
            dateProvider = NotificationDateProvider { today },
        )

        assertTrue(runner.run())
        assertEquals(1, first.calls)
        assertEquals(1, second.calls)
        assertEquals(today, first.today)
        assertEquals(today, second.today)
    }

    private fun runner(
        settings: SettingsRepository,
        vararg evaluators: DailyNotificationEvaluator,
    ): DailyNotificationRunner = DailyNotificationRunner(
        settingsRepository = settings,
        evaluators = evaluators.toSet(),
        dateProvider = NotificationDateProvider { today },
    )

    private class RecordingEvaluator : DailyNotificationEvaluator {
        var calls: Int = 0
        var today: LocalDate? = null

        override suspend fun evaluate(today: LocalDate) {
            calls += 1
            this.today = today
        }
    }
}
