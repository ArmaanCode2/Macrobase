package com.macrobase.app

import org.junit.Assert.assertSame
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.MutableStateFlow
import com.macrobase.app.feature.statistics.MacroInterval
import com.macrobase.app.feature.statistics.ConsistencyInterval
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_END
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.StatisticsRepository
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_START
import com.macrobase.app.domain.repository.WeightRepository
import com.macrobase.app.domain.usecase.AddWeightEntryUseCase
import com.macrobase.app.domain.usecase.DeleteWeightEntryUseCase
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.domain.usecase.GetWeightForDateUseCase
import com.macrobase.app.domain.usecase.GetWeightHistoryUseCase
import com.macrobase.app.feature.statistics.StatisticsUiState
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.weight.WeightGraphPanel
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.feature.weight.WeightViewModel
import com.macrobase.app.feature.weight.weightGraphPanel
import com.macrobase.app.feature.weight.weightTrend
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/**
 * Stats' weight and calories views over the days (Phase 5 review fixes): the day Stats works its
 * figures out on moves on when the screen is shown again after midnight, the weight view waits
 * quietly for its first answer, and Stats and the Weight screen show one trend.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsChartDayTests {

    private val today = LocalDate.of(2026, 10, 9)
    private val clock = MutableTestClock(today, LocalTime.of(9, 0))

    private object Goals : GoalsRepository {
        private val goal = Goal(dailyCalorieGoal = 2000.0, carbPercentage = 50.0, proteinPercentage = 25.0, fatPercentage = 25.0)
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<Goal> = flowOf(goal)
        override suspend fun updateGoals(goals: Goal) {}
    }

    /** A weigh-in a week for 15 weeks up to today, losing 0.4 kg a week: most of them before "Last 30 days". */
    private val weighIns = (98L downTo 0L step 7).map { daysAgo ->
        WeightEntry(id = 99L - daysAgo, date = today.minusDays(daysAgo), weightKg = 86.0 - (98L - daysAgo) * 0.4 / 7.0)
    }

    private fun statsScreen(weights: WeightRepository = P2PhaseFourRankReplayTests.Weights(emptyList())) = StatisticsViewModel(
        GetStatisticsUseCase(StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(emptyList()), Goals, weights, clock)),
        P2PhaseFourRankReplayTests.Prefs(),
        clock
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // Left open past midnight, Stats kept yesterday's calories bar "in progress"
    @Test
    fun statsShownAgainAfterMidnightMovesEveryRangeToTheNewDay() = runTest {
        val vm = statsScreen()
        val before = withTimeout(5_000) { vm.uiState.first { !it.isLoading } }
        assertEquals(today, before.today)

        clock.advanceBy(Duration.ofHours(16))
        // Nothing fires at midnight: until the screen is shown again it is still yesterday's
        assertEquals(today, vm.uiState.value.today)

        vm.refreshDay()
        val after = withTimeout(5_000) { vm.uiState.first { it.today == today.plusDays(1) } }

        assertEquals(today.plusDays(1), after.weightToDate)
        assertEquals(today.plusDays(1), after.consistencyStats!!.endDate)
        // The averages end on the last day that has ended: the old today
        assertEquals(today, after.macroStats!!.endDate)
    }

    // Each range end had its own key: a full copy of the weigh-ins for each new day and custom end date
    @Test
    fun statsReadsEveryWeighInUnderOneKeyWhateverTheRange() = runTest {
        val repository = WeightReads(StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(emptyList()), Goals, P2PhaseFourRankReplayTests.Weights(weighIns), clock))
        val vm = StatisticsViewModel(GetStatisticsUseCase(repository), P2PhaseFourRankReplayTests.Prefs(), clock)

        withTimeout(5_000) { vm.uiState.first { it.weightLoaded } }
        vm.onSelectWeightInterval(WeightTimeInterval.LAST_3_MONTHS)
        withTimeout(5_000) { vm.uiState.first { it.weightInterval == WeightTimeInterval.LAST_3_MONTHS } }
        vm.onSetWeightCustomRange(today.minusDays(60), today.minusDays(10))
        val custom = withTimeout(5_000) { vm.uiState.first { it.weightInterval == WeightTimeInterval.CUSTOM } }

        assertEquals(List(3) { WEIGHT_HISTORY_START to WEIGHT_HISTORY_END }, repository.reads)
        // Cut at the range's end all the same
        assertEquals(today.minusDays(14), custom.weightSummary.trend.last().date)
    }

    // The whole-history trend ran again for the Consistency and Averages chips and the switch
    @Test
    fun otherViewsChoicesWorkTheWeightOutNoMore() = runTest {
        val repository = WeightReads(StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(emptyList()), Goals, P2PhaseFourRankReplayTests.Weights(weighIns), clock))
        val prefs = FinishedDaysPrefs()
        val vm = StatisticsViewModel(GetStatisticsUseCase(repository), prefs, clock)
        val loaded = withTimeout(5_000) { vm.uiState.first { it.weightLoaded && !it.isLoading } }

        vm.onSelectConsistencyInterval(ConsistencyInterval.DAYS_90)
        withTimeout(5_000) { vm.uiState.first { it.consistencyInterval == ConsistencyInterval.DAYS_90 } }
        vm.onSelectMacroInterval(MacroInterval.DAYS_7)
        withTimeout(5_000) { vm.uiState.first { it.macroInterval == MacroInterval.DAYS_7 } }
        vm.onSetFinishedDaysOnly(true)
        val after = withTimeout(5_000) { vm.uiState.first { it.finishedDaysOnly } }

        assertEquals(1, repository.reads.size)
        assertSame(loaded.weightSummary, after.weightSummary)
    }

    /** Records each weight range asked for. */
    private class WeightReads(private val inner: StatisticsRepository) : StatisticsRepository by inner {
        val reads = mutableListOf<Pair<LocalDate, LocalDate>>()

        override fun observeWeightStatistics(startDate: LocalDate, endDate: LocalDate) =
            inner.observeWeightStatistics(startDate, endDate).also { reads += startDate to endDate }
    }

    /** The weigh-ins answer only once [open]; everything else at once. */
    private class HeldWeights(private val inner: StatisticsRepository) : StatisticsRepository by inner {
        val open = MutableStateFlow(false)

        override fun observeWeightStatistics(startDate: LocalDate, endDate: LocalDate) =
            open.filter { it }.flatMapLatest { inner.observeWeightStatistics(startDate, endDate) }
    }

    // It tested the default state only, and the weight panel's loading look it named could never show:
    // the view waited for every figure. The Weight view now waits for its own weigh-ins, and only for them
    @Test
    fun theWeightViewWaitsForItsOwnWeighInsAndNotForTheOthers() = runTest {
        val repository = HeldWeights(StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(emptyList()), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock))
        val vm = StatisticsViewModel(GetStatisticsUseCase(repository), P2PhaseFourRankReplayTests.Prefs(), clock)
        assertFalse(vm.uiState.value.weightLoaded)

        // Consistency and Averages are in; the Weight view still shows its first-load look
        val others = withTimeout(5_000) { vm.uiState.first { !it.isLoading } }
        assertFalse(others.weightLoaded)

        repository.open.value = true
        val loaded = withTimeout(5_000) { vm.uiState.first { it.weightLoaded } }
        // Only a range known to hold no weigh-in says so
        assertEquals(WeightGraphPanel.NEEDS_MORE, weightGraphPanel(loaded.weightLoaded, loaded.weightSummary.trend.size))
    }

    @Test
    fun statsAndTheWeightScreenShowTheSameTrendOnEveryRange() = runTest {
        val weights = P2PhaseFourRankReplayTests.Weights(weighIns)
        val stats = statsScreen(weights)
        val weight = WeightViewModel(
            GetWeightHistoryUseCase(weights),
            GetWeightForDateUseCase(weights),
            AddWeightEntryUseCase(weights),
            DeleteWeightEntryUseCase(weights),
            P2PhaseFourRankReplayTests.Prefs(),
            clock
        )

        val onStats = withTimeout(5_000) { stats.uiState.first { !it.isLoading } }
        val onWeight = withTimeout(5_000) { weight.uiState.first { it.isLoaded } }
        assertEquals(onWeight.summary, onStats.weightSummary)
        // The trend of every weigh-in, not of the 30 days' five alone
        assertEquals(weightTrend(weighIns).last().trendKg, onStats.weightSummary.currentKg!!, 1e-9)

        stats.onSelectWeightInterval(WeightTimeInterval.ALL_TIME)
        weight.onSelectInterval(WeightTimeInterval.ALL_TIME)
        val allOnStats = withTimeout(5_000) { stats.uiState.first { it.weightInterval == WeightTimeInterval.ALL_TIME } }
        val allOnWeight = withTimeout(5_000) { weight.uiState.first { it.selectedInterval == WeightTimeInterval.ALL_TIME } }
        assertEquals(allOnWeight.summary, allOnStats.weightSummary)
        assertEquals(onStats.weightSummary.currentKg!!, allOnStats.weightSummary.currentKg!!, 0.0)
    }
}
