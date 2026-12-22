package com.macrobase.app

import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import org.junit.rules.TemporaryFolder
import org.junit.Rule
import java.io.DataOutputStream
import java.io.DataInputStream
import com.macrobase.app.data.cache.SnapshotCodec
import com.macrobase.app.data.cache.SnapshotStore
import com.macrobase.app.core.util.AppDates
import androidx.room.Room
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.data.cache.ConsistencyCodec
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.data.repository.consistencyFirstLogDay
import com.macrobase.app.data.repository.isConsistencyEligible
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.ConsistencyStatistics
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.HeatmapCellData
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.StatisticsRepository
import com.macrobase.app.domain.usecase.GetCalendarAdherenceUseCase
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.feature.calendar.CalendarDayCellModel
import com.macrobase.app.feature.calendar.CalendarViewModel
import com.macrobase.app.feature.calendar.calendarCellColors
import com.macrobase.app.feature.calendar.onTargetRuleText
import com.macrobase.app.feature.calendar.withFinishedDays
import com.macrobase.app.feature.statistics.BEFORE_FIRST_LOG_TEXT
import com.macrobase.app.feature.statistics.HeatmapCellLook
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.statistics.heatmapCellLabel
import com.macrobase.app.feature.statistics.heatmapCellLook
import com.macrobase.app.feature.statistics.heatmapDoneMarkColor
import com.macrobase.app.feature.statistics.heatmapDoneMarkRadius
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * Consistency does not count the days before the first diary entry as missed, finished days carry
 * a mark, and "on target" is explained (Phase 5, step 5.10).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConsistencyFirstLogTests {

    @get:Rule
    val snapshots = TemporaryFolder()

    /** A Saturday. */
    private val today = LocalDate.of(2026, 12, 12)
    private val clock = MutableTestClock(today, LocalTime.of(9, 0))

    private object Goals : GoalsRepository {
        private val goal = Goal(dailyCalorieGoal = 2000.0, carbPercentage = 50.0, proteinPercentage = 25.0, fatPercentage = 25.0)
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<Goal> = flowOf(goal)
        override suspend fun updateGoals(goals: Goal) {}
    }

    private fun day(date: LocalDate, kcal: Double = 2000.0) = DailyMacroAggregation(date = date, calories = kcal, proteinGrams = 100.0, carbsGrams = 250.0, fatGrams = 60.0)

    private fun statistics(days: List<DailyMacroAggregation>) =
        StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(days), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ----- The rule

    @Test
    fun aDayCountsFromTheFirstEntryEverAndTodayOnceLogged() {
        val first = today.minusDays(10)

        assertFalse(isConsistencyEligible(first.minusDays(1), today, 0.0, first))
        assertTrue(isConsistencyEligible(first, today, 0.0, first))
        assertTrue(isConsistencyEligible(today.minusDays(1), today, 0.0, first))
        assertFalse(isConsistencyEligible(today, today, 0.0, first))
        assertTrue(isConsistencyEligible(today, today, 300.0, first))
        // With no entry at all, every day is before the first one
        assertFalse(isConsistencyEligible(today.minusDays(1), today, 0.0, null))
    }

    @Test
    fun theFirstLogIsTheFirstEntryOrAnEarlierDayTheRangeShows() {
        val first = today.minusDays(40)

        assertEquals(first, consistencyFirstLogDay(first, listOf(today.minusDays(3))))
        // A new entry the range already shows before the first-entry read has caught up
        assertEquals(today.minusDays(50), consistencyFirstLogDay(first, listOf(today.minusDays(50))))
        assertEquals(today.minusDays(3), consistencyFirstLogDay(null, listOf(today.minusDays(3), today.minusDays(1))))
        assertNull(consistencyFirstLogDay(null, emptyList()))
    }

    @Test
    fun aNewUserFiveDaysInHasFiveCountedDaysNotThirty() = runBlocking {
        val logged = (1L..5L).filter { it != 3L }.map { day(today.minusDays(it)) }

        val stats = statistics(logged).getNutritionConsistency(today.minusDays(29), today)

        assertEquals(5, stats.totalEligibleDays)
        assertEquals(4, stats.loggedDaysCount)
        assertEquals(80, stats.consistencyScorePercentage)
        // The 24 days before the first entry are neither counted nor to come
        val before = stats.allCells.filter { it.date.isBefore(today.minusDays(5)) }
        assertEquals(24, before.size)
        assertTrue(before.all { !it.isEligible && !it.isFuture && it.category == PerformanceCategory.EMPTY_MISSED })
        assertTrue(before.all { heatmapCellLook(it, today, firstLog = today.minusDays(5)) == HeatmapCellLook.BEFORE_FIRST_LOG })
    }

    // A first entry before the range: every day of the range counts, as before
    @Test
    fun aFirstEntryBeforeTheRangeCountsEveryDayOfIt() = runBlocking {
        val stats = statistics(listOf(day(today.minusDays(90)), day(today.minusDays(2)))).getNutritionConsistency(today.minusDays(29), today)

        assertEquals(29, stats.totalEligibleDays)
        assertEquals(1, stats.loggedDaysCount)
    }

    @Test
    fun noEntryAtAllCountsNoDay() = runBlocking {
        val stats = statistics(emptyList()).getNutritionConsistency(today.minusDays(29), today)

        assertEquals(0, stats.totalEligibleDays)
        assertEquals(0, stats.consistencyScorePercentage)
        // Today, empty, still looks like a day to come, and the rest are not drawn as missed
        assertEquals(HeatmapCellLook.TO_COME, heatmapCellLook(stats.allCells.last(), today, firstLog = null))
        assertTrue(stats.allCells.dropLast(1).all { heatmapCellLook(it, today, firstLog = null) == HeatmapCellLook.BEFORE_FIRST_LOG })
    }

    // Saved figures that counted those days as missed are worked out again. It only read the version
    // number; now a snapshot saved under the version before is written and read back as nothing
    @Test
    fun theSavedConsistencyFiguresAreWorkedOutAgain() {
        val store = SnapshotStore(snapshots.root, appVersion = 7L)
        val figures = ConsistencyStatistics(startDate = today.minusDays(29), endDate = today, totalEligibleDays = 30, loggedDaysCount = 4, consistencyScorePercentage = 13)
        // Version 2 is the layout saved while a 0 kcal first entry started the count
        val before = object : SnapshotCodec<ConsistencyStatistics> {
            override val version = 2
            override fun write(out: DataOutputStream, value: ConsistencyStatistics) = ConsistencyCodec.write(out, value)
            override fun read(input: DataInputStream) = ConsistencyCodec.read(input)
        }
        store.write("consistency", "", figures, before)
        assertEquals(figures, store.read("consistency", before)!!.value)

        assertNull(store.read("consistency", ConsistencyCodec))
        // Saved under the current version, they read back
        store.write("consistency", "", figures, ConsistencyCodec)
        assertEquals(figures, store.read("consistency", ConsistencyCodec)!!.value)
    }

    // A first entry of 0 kcal (black coffee) started the count, while Rank and Patterns start at the
    // first day with calories
    @Test
    fun aDayWithOnly0KcalDoesNotStartTheCount() = runBlocking {
        val coffee = day(today.minusDays(9), kcal = 0.0)
        val firstMeal = day(today.minusDays(4))
        // The fake's first log is the first day with any entry: the range read must still not start there
        val diary = object : com.macrobase.app.domain.repository.DiaryRepository by P2PhaseFourRankReplayTests.Diary(listOf(coffee, firstMeal)) {
            override fun observeFirstLogDate(): Flow<LocalDate?> = flowOf(null)
        }
        val stats = StatisticsRepositoryImpl(diary, Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock)
            .getNutritionConsistency(today.minusDays(29), today)

        // From the first meal, 4 days ago, to yesterday
        assertEquals(4, stats.totalEligibleDays)
        assertFalse(stats.allCells.single { it.date == coffee.date }.isEligible)
    }

    // ----- How a day looks and reads

    private fun cell(date: LocalDate, kcal: Double, eligible: Boolean, future: Boolean = false) = HeatmapCellData(
        date = date,
        dayOfWeek = date.dayOfWeek.value,
        caloriesLogged = kcal,
        dailyGoalCalories = 2000.0,
        percentageOfGoal = 0,
        category = if (future) PerformanceCategory.EMPTY_MISSED else CalendarPerformanceConfig.evaluatePerformance(kcal, 2000.0),
        isEligible = eligible,
        isFuture = future
    )

    // The look is told from the first log's day, loaded with the figures, not guessed from a past day
    // being uncounted
    @Test
    fun eachDayIsDrawnFilledToComeOrBeforeTheFirstLog() {
        val firstLog = today.minusDays(5)

        assertEquals(HeatmapCellLook.FILLED, heatmapCellLook(cell(today.minusDays(1), 1900.0, eligible = true), today, firstLog))
        // A missed day keeps the "Missed" fill
        assertEquals(HeatmapCellLook.FILLED, heatmapCellLook(cell(today.minusDays(1), 0.0, eligible = true), today, firstLog))
        assertEquals(HeatmapCellLook.TO_COME, heatmapCellLook(cell(today, 0.0, eligible = false), today, firstLog))
        assertEquals(HeatmapCellLook.TO_COME, heatmapCellLook(cell(today.plusDays(1), 0.0, eligible = false, future = true), today, firstLog))
        assertEquals(HeatmapCellLook.BEFORE_FIRST_LOG, heatmapCellLook(cell(today.minusDays(9), 0.0, eligible = false), today, firstLog))
        // Nothing logged ever: every past day is before the first log, today is still to come
        assertEquals(HeatmapCellLook.BEFORE_FIRST_LOG, heatmapCellLook(cell(today.minusDays(1), 0.0, eligible = false), today, firstLog = null))
        assertEquals(HeatmapCellLook.TO_COME, heatmapCellLook(cell(today, 0.0, eligible = false), today, firstLog = null))
    }

    @Test
    fun aScreenReaderHearsADayBeforeTheFirstLogAndAFinishedDay() {
        val before = cell(today.minusDays(9), 0.0, eligible = false)
        val logged = cell(today.minusDays(1), 1900.0, eligible = true)

        val firstLog = today.minusDays(5)
        assertEquals("${AppDates.fullWeekdayAndDay(before.date, today)}: before your first logged day, not counted", heatmapCellLabel(before, today, firstLog))
        assertEquals("${heatmapCellLabel(logged, today, firstLog)}, marked done", heatmapCellLabel(logged, today, firstLog, finished = true))
        assertEquals("Before your first logged day, so not counted.", BEFORE_FIRST_LOG_TEXT)
    }

    // The mark takes the day number's ink, so it shows on the bright green; the cell colours stay as they were
    @Test
    fun theDoneMarkShowsOnEveryFill() {
        val onTarget = cell(today.minusDays(1), 1900.0, eligible = true)
        val missed = cell(today.minusDays(2), 0.0, eligible = true)

        assertEquals(AppColors.CalendarOptimalInk, heatmapDoneMarkColor(onTarget, HeatmapCellLook.FILLED))
        assertEquals(AppColors.TextPrimary, heatmapDoneMarkColor(missed, HeatmapCellLook.FILLED))
        assertEquals(AppColors.TextSecondary, heatmapDoneMarkColor(cell(today, 0.0, eligible = false), HeatmapCellLook.TO_COME))
        assertEquals(AppColors.CalendarGreenOptimal, CalendarPerformanceConfig.getColorForCategory(PerformanceCategory.OPTIMAL_TARGET))
        assertEquals(3f, heatmapDoneMarkRadius(30f, minRadius = 2f), 0.001f)
        assertEquals(2f, heatmapDoneMarkRadius(12f, minRadius = 2f), 0.001f)
    }

    @Test
    fun onTargetIsExplainedByTheRuleTheColoursFollow() {
        assertEquals("On target means over 85% and up to 105% of the day's calorie target.", onTargetRuleText())
        // The rule itself is unchanged: 85% is under, 105% is on target
        assertEquals(PerformanceCategory.UNDER_BUDGET, CalendarPerformanceConfig.evaluatePerformance(1700.0, 2000.0))
        assertEquals(PerformanceCategory.OPTIMAL_TARGET, CalendarPerformanceConfig.evaluatePerformance(2100.0, 2000.0))
    }

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun bothViewsExplainOnTargetUnderTheirLegend() {
        val stats = source("feature/statistics/StatisticsScreen.kt")
        val calendar = source("feature/calendar/CalendarScreen.kt")
        val tab = stats.substring(stats.indexOf("private fun NutritionConsistencyTab("), stats.indexOf("/** The heatmap's weekday rows. */"))
        val grid = calendar.substring(calendar.indexOf("fun FoodLoggingCalendar("), calendar.indexOf("fun CalendarMonthHeader("))

        assertTrue(tab.indexOf("CalendarLegend()") < tab.indexOf("text = onTargetRuleText(),"))
        assertTrue(grid.indexOf("CalendarLegend()") < grid.indexOf("text = onTargetRuleText(),"))
        assertTrue(calendar.contains("\"Marked done\""))
    }

    // ----- Finished days join the views in their ViewModels

    @Test
    fun theCalendarMarksTheFinishedDaysOfTheMonth() = runTest {
        val prefs = FinishedDaysPrefs(days = setOf(today.minusDays(1)))
        val vm = CalendarViewModel(GetCalendarAdherenceUseCase(P2PhaseFourRankReplayTests.Diary(emptyList())), clock, prefs)

        val month = withTimeout(5_000) { vm.uiState.first { it.isLoaded } }
        assertEquals(listOf(today.minusDays(1)), month.dayCells.filter { it.isFinished }.map { it.date })

        prefs.setDayFinished(today.minusDays(3), true)
        val more = withTimeout(5_000) { vm.uiState.first { state -> state.dayCells.count { it.isFinished } == 2 } }
        assertEquals(YearMonth.from(today), more.displayedYearMonth)
    }

    @Test
    fun aFinishedMarkLeavesTheDaysColoursAsTheyWere() {
        val dayCell = CalendarDayCellModel(today.minusDays(1), 11, true, false, false, 1900.0, 2000.0, PerformanceCategory.OPTIMAL_TARGET)
        val marked = withFinishedDays(listOf(dayCell), setOf(today.minusDays(1))).single()

        assertTrue(marked.isFinished)
        assertEquals(calendarCellColors(dayCell), calendarCellColors(marked))
        assertFalse(withFinishedDays(listOf(marked), emptySet()).single().isFinished)
    }

    /** Counts the consistency reads. */
    private class CountingStatistics(private val inner: StatisticsRepository) : StatisticsRepository by inner {
        var consistencyReads = 0
        override fun observeNutritionConsistency(startDate: LocalDate, endDate: LocalDate): Flow<ConsistencyStatistics> =
            inner.observeNutritionConsistency(startDate, endDate).also { consistencyReads++ }
    }

    // The marks come from the setting, joined in the ViewModel: marking a day does not work the figures out again
    @Test
    fun statsMarksTheFinishedDaysWithoutReloadingTheFigures() = runTest {
        val repository = CountingStatistics(statistics(listOf(day(today.minusDays(2)))))
        val prefs = FinishedDaysPrefs()
        val vm = StatisticsViewModel(GetStatisticsUseCase(repository), prefs, clock)
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading } }
        val reads = repository.consistencyReads

        prefs.setDayFinished(today.minusDays(2), true)
        val marked = withTimeout(5_000) { vm.uiState.first { it.finishedDays.isNotEmpty() } }

        assertEquals(setOf(today.minusDays(2)), marked.finishedDays)
        assertEquals(reads, repository.consistencyReads)
        assertTrue(loaded.consistencyStats === marked.consistencyStats)
    }
}

/** The first-entry query on the diary table, through the repository. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FirstLogQueryTests {

    private lateinit var db: UserDatabase

    private object Goals : GoalsRepository {
        override suspend fun getGoals() = Goal()
        override fun observeGoals(): Flow<Goal> = flowOf(Goal())
        override suspend fun updateGoals(goals: Goal) {}
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun entity(uuid: String, date: LocalDate, kcal: Double = 250.0) = DiaryEntryEntity(
        uuid = uuid, dateEpochDay = date.toEpochDay(), mealType = MealType.LUNCH.name, foodId = 1L, foodName = uuid,
        userQuantity = 1.0, servingDescription = "100 g", gramWeight = 100.0,
        loggedCalories = kcal, loggedProtein = 12.0, loggedCarbs = 30.0, loggedFat = 8.0
    )

    @Test
    fun theFirstLogIsTheEarliestEntryAndNoneWithoutAny() = runBlocking {
        val diary = DiaryRepositoryImpl(db, Goals)
        assertNull(diary.observeFirstLogDate().first())

        val day = LocalDate.of(2026, 11, 10)
        db.diaryDao().insertEntries(listOf(entity("a", day.plusDays(4)), entity("b", day), entity("c", day.plusDays(1), kcal = 0.0)))

        assertEquals(day, diary.observeFirstLogDate().first())
    }

    // A 0 kcal entry (black coffee, water) is no first log: Rank and Patterns start at the first day with calories
    @Test
    fun anEntryOf0KcalIsNotTheFirstLog() = runBlocking {
        val diary = DiaryRepositoryImpl(db, Goals)
        val day = LocalDate.of(2026, 11, 10)
        db.diaryDao().insertEntries(listOf(entity("coffee", day.minusDays(5), kcal = 0.0), entity("lunch", day)))

        assertEquals(day, diary.observeFirstLogDate().first())
    }

    // Watched, not read again: the screens keep this flow open, so a deleted first entry must move it on
    @Test
    fun theFirstLogMovesOnWhenTheFirstEntryIsDeleted() = runBlocking {
        val diary = DiaryRepositoryImpl(db, Goals)
        val day = LocalDate.of(2026, 11, 10)
        val firstId = db.diaryDao().insertEntry(entity("first", day))
        val secondId = db.diaryDao().insertEntry(entity("second", day.plusDays(3)))
        val seen = Channel<LocalDate?>(Channel.UNLIMITED)
        val watching = launch(Dispatchers.IO) { diary.observeFirstLogDate().collect { seen.send(it) } }
        suspend fun awaitSeen(expected: LocalDate?) = withTimeout(5_000) { while (seen.receive() != expected) Unit }

        awaitSeen(day)
        db.diaryDao().deleteEntry(firstId)
        awaitSeen(day.plusDays(3))
        db.diaryDao().deleteEntry(secondId)
        awaitSeen(null)
        watching.cancel()
    }
}
