package com.macrobase.app

import org.junit.After
import org.junit.Before
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.data.cache.CalendarMonthCodec
import com.macrobase.app.data.cache.FiguresCache
import com.macrobase.app.data.cache.SnapshotStore
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.HeatmapCellData
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.feature.statistics.HeatmapCellLook
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.statistics.heatmapCellLabel
import com.macrobase.app.feature.statistics.heatmapCellLook
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_END
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_START
import com.macrobase.app.feature.weight.WeightChangeTone
import com.macrobase.app.feature.weight.formatWeightDelta
import com.macrobase.app.feature.weight.weightChangeTone
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalTime

/** Weight and heatmap follow-ups from the review of 4e28038..8d2c60b (items 13 to 16). */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsReviewFollowUpTests {

    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val today = LocalDate.of(2026, 12, 12)

    // A 0.03 kg change printed "\u2191 0.1 lb" in the neutral colour: the arrow judged the printed
    // pounds, the colour 0.05 kg (item 13)
    @Test
    fun theChangeTilesColourFollowsTheNumberPrinted() {
        assertEquals("\u2191 0.1 lb", formatWeightDelta(0.03, isImperial = true))
        assertEquals(WeightChangeTone.TOWARD_GOAL, weightChangeTone(startKg = 70.0, currentKg = 70.03, targetKg = 75.0, isImperial = true))
        // The same change prints "0.0 kg" and is no change in kilograms
        assertEquals("0.0 kg", formatWeightDelta(0.03, isImperial = false))
        assertEquals(WeightChangeTone.NEUTRAL, weightChangeTone(startKg = 70.0, currentKg = 70.03, targetKg = 75.0, isImperial = false))
        // A change that prints "0.0 lb" stays neutral in pounds too
        assertEquals("0.0 lb", formatWeightDelta(0.01, isImperial = true))
        assertEquals(WeightChangeTone.NEUTRAL, weightChangeTone(startKg = 70.0, currentKg = 70.01, targetKg = 75.0, isImperial = true))
    }

    private fun pastDay(eligible: Boolean) = HeatmapCellData(
        date = today.minusDays(10),
        dayOfWeek = today.minusDays(10).dayOfWeek.value,
        caloriesLogged = 0.0,
        dailyGoalCalories = 2000.0,
        percentageOfGoal = 0,
        category = PerformanceCategory.EMPTY_MISSED,
        isEligible = eligible,
        isFuture = false
    )

    // Until the first log's day was read, every uncounted past day took the "before your first log"
    // look, as the first log was null (item 14)
    @Test
    fun noDayLooksBeforeTheFirstLogUntilItsDayIsKnown() {
        val uncounted = pastDay(eligible = false)

        assertEquals(HeatmapCellLook.TO_COME, heatmapCellLook(uncounted, today, firstLog = null, firstLogKnown = false))
        assertFalse(heatmapCellLabel(uncounted, today, firstLog = null, firstLogKnown = false).contains("before your first logged day"))
        // Once read: null means nothing with calories was ever logged, and a later first log is after this day
        assertEquals(HeatmapCellLook.BEFORE_FIRST_LOG, heatmapCellLook(uncounted, today, firstLog = null, firstLogKnown = true))
        assertEquals(HeatmapCellLook.BEFORE_FIRST_LOG, heatmapCellLook(uncounted, today, firstLog = today.minusDays(3)))
        assertEquals(HeatmapCellLook.FILLED, heatmapCellLook(pastDay(eligible = true), today, firstLog = null, firstLogKnown = false))
    }

    private object Goals : GoalsRepository {
        private val goal = Goal(dailyCalorieGoal = 2000.0)
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<Goal> = flowOf(goal)
        override suspend fun updateGoals(goals: Goal) {}
    }

    // Every Stats ViewModel test passed no calculation dispatcher, so the flowOn lane code never ran
    // in tests: here the weight figures are worked out on a (test) lane of their own (item 15)
    @Test
    fun statsWorksItsFiguresOutOnARealCalculationLane() = runTest {
        run {
            val clock = MutableTestClock(today, LocalTime.of(9, 0))
            val days = (1L..10L).map { DailyMacroAggregation(date = today.minusDays(it), calories = 1800.0, proteinGrams = 90.0, carbsGrams = 200.0, fatGrams = 60.0) }
            val weighIns = (0L..28L step 7L).map { WeightEntry(date = today.minusDays(it), weightKg = 80.0 + it * 0.05) }
            val statistics = StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(days), Goals, P2PhaseFourRankReplayTests.Weights(weighIns), clock)
            val lane = StandardTestDispatcher(testScheduler)
            val vm = StatisticsViewModel(GetStatisticsUseCase(statistics), FinishedDaysPrefs(), clock, calculationDispatcher = lane)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

            val shown = withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.weightLoaded } }

            assertEquals(5, shown.weightSummary.trend.size)
            assertNotNull(shown.weightSummary.pace)
            assertEquals(1800.0, shown.macroStats!!.averageCalories, 0.001)
        }
    }

    // Stats kept a copy of the whole weigh-in history for each range end, and the old ones stayed on
    // disk until the next weigh-in change (item 16)
    @Test
    fun theOldPerRangeWeightCopiesGoOnce() = runTest {
        val store = SnapshotStore(folder.newFolder("snapshots"), appVersion = 1L)
        val month = listOf(CalendarDaySummary(today, 900.0, 2000.0))
        val current = FiguresCache.weightKey(WEIGHT_HISTORY_START, WEIGHT_HISTORY_END)
        val old = listOf("weight_2000-01-01_2026-12-10", "weight_2000-01-01_2026-12-11")
        (old + current + "consistency_2026-11-13_2026-12-12").forEach { store.write(it, "", month, CalendarMonthCodec) }

        FiguresCache(backgroundScope, store).dropOldWeightFigures(current)

        old.forEach { assertNull(it, store.read(it, CalendarMonthCodec)) }
        assertNotNull(store.read(current, CalendarMonthCodec))
        assertNotNull(store.read("consistency_2026-11-13_2026-12-12", CalendarMonthCodec))
        assertTrue(current.endsWith("9999-12-31"))
    }
}
