package com.macrobase.app

import com.macrobase.app.data.cache.CachedDiaryRepository
import com.macrobase.app.data.cache.CachedStatisticsRepository
import com.macrobase.app.data.cache.CalendarMonthCodec
import com.macrobase.app.data.cache.FiguresCache
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.ConsistencyStatistics
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.repository.StatisticsRepository
import com.macrobase.app.domain.usecase.GetCalendarAdherenceUseCase
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.feature.calendar.CalendarUiState
import com.macrobase.app.feature.calendar.CalendarViewModel
import com.macrobase.app.feature.statistics.PatternsUiState
import com.macrobase.app.feature.statistics.STATS_CHOICES_WAIT_MS
import com.macrobase.app.feature.statistics.StatisticsUiState
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
 * Stats, Patterns and the Calendar after a restore or a long absence: figures kept while the
 * screen was away show dimmed once the data behind them has changed, until the new ones arrive,
 * never at full strength first (review of 4e28038..8d2c60b, items 1 to 5).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsDataGenerationTests {

    private val today = LocalDate.of(2026, 10, 9)
    private val clock = MutableTestClock(today, LocalTime.of(9, 0))

    private object Goals : GoalsRepository {
        private val goal = Goal(dailyCalorieGoal = 2000.0, carbPercentage = 50.0, proteinPercentage = 25.0, fatPercentage = 25.0)
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<Goal> = flowOf(goal)
        override suspend fun updateGoals(goals: Goal) {}
    }

    private fun days(kcal: Double) = (1L..20L).map {
        DailyMacroAggregation(date = today.minusDays(it), calories = kcal, proteinGrams = 100.0, carbsGrams = 220.0, fatGrams = 60.0)
    }

    /** Day totals that a restore can replace, with each month's days from them; counts the first-log reads. */
    private class ChangingDiary(days: List<DailyMacroAggregation>) : DiaryRepository {
        val days = MutableStateFlow(days)
        var firstLogReads = 0
        override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
        override fun observeDiaryForDate(date: LocalDate) = flowOf(DailyNutritionSummary(date = date))
        override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
        override suspend fun addEntry(entry: DiaryEntry): Long = 1L
        override suspend fun addEntries(entries: List<DiaryEntry>) {}
        override suspend fun updateEntry(entry: DiaryEntry) {}
        override suspend fun deleteEntry(entryId: Long) {}
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = observeMonthlyAdherence(year, month).first()
        override fun observeMonthlyAdherence(year: Int, month: Int): Flow<List<CalendarDaySummary>> = days.map { list ->
            list.filter { it.date.year == year && it.date.monthValue == month }.map { CalendarDaySummary(it.date, it.calories, 2000.0) }
        }
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate): Flow<List<DailyMacroAggregation>> =
            days.map { list -> list.filter { !it.date.isBefore(startDate) && !it.date.isAfter(endDate) }.sortedBy { it.date } }
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = observeNutritionAggregations(startDate, endDate).first()
        override fun observeFirstLogDate(): Flow<LocalDate?> {
            firstLogReads++
            return days.map { list -> list.filter { it.calories > 0.0 }.minOfOrNull { it.date } }
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ----- The figures cache

    // figures() handed out a range that a restore could let go before anything collected it: the
    // screen then waited on figures that never came
    @Test
    fun figuresAskedForJustBeforeARestoreAreWorkedOutNotWaitedOn() = runTest {
        val cache = FiguresCache(backgroundScope + StandardTestDispatcher(testScheduler), null)
        val month = listOf(CalendarDaySummary(today, 900.0, 2000.0))

        val figures = cache.figures(FiguresCache.calendarKey(2026, 10), CalendarMonthCodec) { flowOf(month) }
        cache.clearAll()

        assertEquals(month, withTimeout(5_000) { figures.first() })
    }

    @Test
    fun everyChangeToTheDataMovesTheGeneration() = runTest {
        val cache = FiguresCache(backgroundScope, null)
        val seen = mutableListOf(cache.generation.value)

        cache.onDiaryChanged()
        seen += cache.generation.value
        cache.onWeightChanged()
        seen += cache.generation.value
        cache.onGoalsChanged()
        seen += cache.generation.value
        cache.clearAll()
        seen += cache.generation.value

        assertEquals(listOf(0L, 1L, 2L, 3L, 4L), seen)
    }

    // ----- Stats and Patterns

    // Profile > Import & Export > Overwrite > back to Stats showed the pre-restore figures at full
    // opacity, as the reloading flags compared only the ranges asked for, which had not changed
    @Test
    fun afterARestoreWhileAwayTheKeptFiguresShowDimmedUntilTheNewOnesArrive() = runTest {
        val diary = ChangingDiary(days(1900.0))
        val cache = FiguresCache(backgroundScope + StandardTestDispatcher(testScheduler), null)
        val statistics = CachedStatisticsRepository(
            StatisticsRepositoryImpl(diary, Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock),
            cache
        )
        val vm = StatisticsViewModel(GetStatisticsUseCase(statistics), FinishedDaysPrefs(), clock)
        val watching = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        val patternsWatching = launch(UnconfinedTestDispatcher(testScheduler)) { vm.patterns.collect {} }
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.weightLoaded } }
        val report = withTimeout(5_000) { vm.patterns.first { !it.isLoading } }
        assertFalse(loaded.macroReloading || loaded.consistencyReloading || loaded.weightReloading)
        watching.cancel()
        patternsWatching.cancel()
        // Away past the 5 seconds Stats is kept up to date
        advanceTimeBy(11_000)
        runCurrent()

        // A restore replaces the data, then lets go of every range no screen shows
        diary.days.value = days(2400.0)
        cache.clearAll()
        runCurrent()

        // The first frame back is already dimmed
        val first = vm.uiState.value
        assertEquals(loaded.macroStats, first.macroStats)
        assertTrue(first.macroReloading && first.consistencyReloading && first.weightReloading)
        assertTrue(vm.patterns.value.isReloading)

        val seen = mutableListOf<StatisticsUiState>()
        val back = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect { seen += it } }
        val patternsBack = launch(UnconfinedTestDispatcher(testScheduler)) { vm.patterns.collect {} }
        val fresh = withTimeout(5_000) { vm.uiState.first { it.macroStats != loaded.macroStats && !it.macroReloading } }
        val freshPatterns = withTimeout(5_000) { vm.patterns.first { !it.isReloading } }

        assertEquals(2400.0, fresh.macroStats!!.averageCalories, 0.001)
        assertFalse(fresh.consistencyReloading)
        // Never the old figures at full strength
        assertTrue(seen.filter { it.macroStats == loaded.macroStats }.all { it.macroReloading })
        assertTrue(seen.filter { it.consistencyStats == loaded.consistencyStats }.all { it.consistencyReloading })
        assertFalse(freshPatterns.isLoading)
        assertTrue(report.report != null)
        back.cancel()
        patternsBack.cancel()
    }

    // Nothing changed while away: the kept figures come back as they were, not dimmed
    @Test
    fun comingBackWithNoChangeShowsTheKeptFiguresUndimmed() = runTest {
        val diary = ChangingDiary(days(1900.0))
        val cache = FiguresCache(backgroundScope + StandardTestDispatcher(testScheduler), null)
        val statistics = CachedStatisticsRepository(
            StatisticsRepositoryImpl(diary, Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock),
            cache
        )
        val vm = StatisticsViewModel(GetStatisticsUseCase(statistics), FinishedDaysPrefs(), clock)
        val watching = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        withTimeout(5_000) { vm.uiState.first { !it.isLoading && it.weightLoaded } }
        watching.cancel()
        advanceTimeBy(11_000)
        runCurrent()

        val first = vm.uiState.value
        assertFalse(first.macroReloading || first.consistencyReloading || first.weightReloading)
    }

    // A store that never answered the switch or the finished days left Stats and Patterns on spinners for good
    @Test
    fun aSwitchStoreThatNeverAnswersShowsTheFiguresOfEveryLoggedDay() = runTest {
        val silent = object : PreferencesRepository by FinishedDaysPrefs() {
            override fun observeStatsFinishedDaysOnly(): Flow<Boolean> = flow { awaitCancellation() }
            override fun observeFinishedDays(): Flow<Set<LocalDate>> = flow { awaitCancellation() }
        }
        val statistics = StatisticsRepositoryImpl(ChangingDiary(days(1900.0)), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock)
        val vm = StatisticsViewModel(GetStatisticsUseCase(statistics), silent, clock)

        val shown = withTimeout(STATS_CHOICES_WAIT_MS * 3) { vm.uiState.first { !it.isLoading } }
        val patterns = withTimeout(STATS_CHOICES_WAIT_MS * 3) { vm.patterns.first { !it.isLoading } }

        assertFalse(shown.finishedDaysOnly)
        assertEquals(1900.0, shown.macroStats!!.averageCalories, 0.001)
        assertTrue(shown.finishedDays.isEmpty())
        assertFalse(patterns.finishedDaysOnly)
    }

    // Patterns' weekday strip blinked out and back each time its window was read again
    @Test
    fun theWeekdayStripStaysWhileANewOneIsOnItsWay() = runTest {
        val inner = StatisticsRepositoryImpl(ChangingDiary(days(1900.0)), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock)
        val open = MutableStateFlow(false)
        var windowReads = 0
        // The first window answers at once; every later one waits
        val statistics = object : StatisticsRepository by inner {
            override fun observeNutritionConsistency(startDate: LocalDate, endDate: LocalDate): Flow<ConsistencyStatistics> =
                if (++windowReads == 1) inner.observeNutritionConsistency(startDate, endDate)
                else open.filter { it }.flatMapLatest { inner.observeNutritionConsistency(startDate, endDate) }
        }
        val vm = StatisticsViewModel(GetStatisticsUseCase(statistics), FinishedDaysPrefs(), clock)
        val seen = mutableListOf<PatternsUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.patterns.collect { seen += it } }
        val first = withTimeout(5_000) { vm.patterns.first { !it.isLoading && it.weekdays.isNotEmpty() } }
        val shownBefore = seen.size

        // Shown the next day: a new window, read again, and slowly
        clock.advanceBy(Duration.ofDays(1))
        vm.refreshDay()
        runCurrent()

        // The report of the new window came while its strip waited: no state since has an empty strip
        assertTrue(windowReads >= 2)
        assertTrue(seen.drop(shownBefore).all { it.weekdays.isNotEmpty() })
        assertEquals(first.weekdays, seen.last().weekdays)
    }

    // ----- The Calendar

    @Test
    fun afterARestoreWhileAwayTheCalendarsMonthShowsDimmedUntilTheNewOneArrives() = runTest {
        val diary = ChangingDiary(days(1900.0))
        val cache = FiguresCache(backgroundScope + StandardTestDispatcher(testScheduler), null)
        val vm = CalendarViewModel(GetCalendarAdherenceUseCase(CachedDiaryRepository(diary, cache)), clock, FinishedDaysPrefs())
        val watching = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        val loaded = withTimeout(5_000) { vm.uiState.first { it.isLoaded } }
        assertFalse(loaded.isReloading)
        watching.cancel()
        advanceTimeBy(11_000)
        runCurrent()

        diary.days.value = days(2400.0)
        cache.clearAll()
        runCurrent()

        assertTrue(vm.uiState.value.isReloading)
        val seen = mutableListOf<CalendarUiState>()
        val back = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect { seen += it } }
        val fresh = withTimeout(5_000) { vm.uiState.first { state -> !state.isReloading && state.dayCells.any { it.loggedCalories == 2400.0 } } }
        assertTrue(fresh.isLoaded)
        assertTrue(seen.filter { state -> state.dayCells.any { it.loggedCalories == 1900.0 } }.all { it.isReloading })
        back.cancel()
    }

    // Each month change read the first entry with calories again, a query no cache holds
    @Test
    fun theCalendarReadsTheFirstLogOnceAcrossMonths() = runTest {
        val diary = ChangingDiary(days(1900.0))
        val vm = CalendarViewModel(GetCalendarAdherenceUseCase(diary), clock, FinishedDaysPrefs())
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        withTimeout(5_000) { vm.uiState.first { it.isLoaded } }

        vm.onPreviousMonth()
        withTimeout(5_000) { vm.uiState.first { it.displayedYearMonth == java.time.YearMonth.of(2026, 9) } }
        vm.onNextMonth()
        withTimeout(5_000) { vm.uiState.first { it.displayedYearMonth == java.time.YearMonth.of(2026, 10) } }

        assertEquals(1, diary.firstLogReads)
    }
}
