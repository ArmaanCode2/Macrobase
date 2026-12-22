package com.macrobase.app

import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.HeatmapCellData
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.PatternFinding
import com.macrobase.app.domain.model.PatternsReport
import com.macrobase.app.domain.model.findPatterns
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.LoggedMealNutrients
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.statistics.WeekdayCalories
import com.macrobase.app.feature.statistics.patternNumbers
import com.macrobase.app.feature.statistics.weekdayCalorieAverages
import com.macrobase.app.feature.statistics.weekdayReading
import com.macrobase.app.feature.statistics.weekdayStripDescription
import com.macrobase.app.feature.statistics.weekdayStripTarget
import com.macrobase.app.feature.statistics.weekdayStripTop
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/** The numbers under each pattern and the weekday strip (Phase 5, step 5.8). */
@OptIn(ExperimentalCoroutinesApi::class)
class PatternsWeekdaysTests {

    /** A Friday; the window is the 28 days up to Thursday 8 Oct. */
    private val today = LocalDate.of(2026, 10, 9)

    private fun cell(date: LocalDate, kcal: Double, goal: Double = 2000.0) = HeatmapCellData(
        date = date,
        dayOfWeek = date.dayOfWeek.value,
        caloriesLogged = kcal,
        dailyGoalCalories = goal,
        percentageOfGoal = (kcal / goal * 100.0).roundToInt(),
        category = CalendarPerformanceConfig.evaluatePerformance(kcal, goal),
        isEligible = true,
        isFuture = false
    )

    /** Monday 5 Oct and the days around it. */
    private val mon = LocalDate.of(2026, 10, 5)
    private val sat = LocalDate.of(2026, 10, 3)

    // ----- The weekday averages

    @Test
    fun eachWeekdayAveragesItsLoggedDaysMondayFirst() {
        val cells = listOf(
            cell(mon, 1800.0),
            cell(mon.minusWeeks(1), 2200.0),
            cell(sat, 2600.0, goal = 2200.0),
            cell(sat.minusWeeks(1), 2400.0, goal = 1800.0),
            // Nothing logged: not a day of the average
            cell(mon.plusDays(1), 0.0)
        )

        val weekdays = weekdayCalorieAverages(cells, finishedDays = null)

        assertEquals(DayOfWeek.entries, weekdays.map { it.weekday })
        val monday = weekdays[0]
        assertEquals(2, monday.days)
        assertEquals(2000.0, monday.averageCalories!!, 1e-9)
        assertEquals(PerformanceCategory.OPTIMAL_TARGET, monday.category)
        val saturday = weekdays[5]
        assertEquals(2500.0, saturday.averageCalories!!, 1e-9)
        // Against the average of those days' own targets
        assertEquals(2000.0, saturday.averageTarget!!, 1e-9)
        assertEquals(PerformanceCategory.HIGH_OVER_TARGET, saturday.category)
        val tuesday = weekdays[1]
        assertEquals(0, tuesday.days)
        assertNull(tuesday.averageCalories)
        assertNull(tuesday.category)
    }

    // "Finished days" counts the days marked done, as the findings do
    @Test
    fun theFinishedDaysSwitchCountsOnlyTheMarkedDays() {
        val cells = listOf(cell(mon, 1800.0), cell(mon.minusWeeks(1), 2200.0), cell(sat, 2600.0))

        val weekdays = weekdayCalorieAverages(cells, finishedDays = setOf(mon, sat.minusDays(1)))

        assertEquals(1, weekdays[0].days)
        assertEquals(1800.0, weekdays[0].averageCalories!!, 1e-9)
        assertEquals(0, weekdays[5].days)
        assertEquals(0, weekdays[4].days)
    }

    @Test
    fun theTargetLineIsTheAverageTargetOfEveryCountedDay() {
        val weekdays = listOf(
            WeekdayCalories(DayOfWeek.MONDAY, 3, 1900.0, 2000.0),
            WeekdayCalories(DayOfWeek.SATURDAY, 1, 2600.0, 2400.0),
            WeekdayCalories(DayOfWeek.SUNDAY, 0, null, null)
        )

        assertEquals(2100.0, weekdayStripTarget(weekdays)!!, 1e-9)
        assertNull(weekdayStripTarget(listOf(WeekdayCalories(DayOfWeek.MONDAY, 0, null, null))))
        // The top leaves room over the tallest bar
        assertEquals(2600.0 * 1.15, weekdayStripTop(weekdays, 2100.0), 1e-9)
    }

    @Test
    fun aPickedDayReadsItsAverageDaysAndTarget() {
        assertEquals(
            "Saturday: 2,450 kcal on average over 4 days, target 2,000",
            weekdayReading(WeekdayCalories(DayOfWeek.SATURDAY, 4, 2449.6, 2000.0))
        )
        assertEquals("Monday: 1,800 kcal on average over 1 day", weekdayReading(WeekdayCalories(DayOfWeek.MONDAY, 1, 1800.0, null)))
        assertEquals("Tuesday: no logged days", weekdayReading(WeekdayCalories(DayOfWeek.TUESDAY, 0, null, null)))
    }

    @Test
    fun aScreenReaderHearsTheSevenAveragesAndTheTarget() {
        val weekdays = DayOfWeek.entries.map { day ->
            if (day == DayOfWeek.SUNDAY) WeekdayCalories(day, 0, null, null) else WeekdayCalories(day, 2, 2000.0 + day.value, 2000.0)
        }

        assertEquals(
            "Average calories by weekday: Monday 2,001, Tuesday 2,002, Wednesday 2,003, Thursday 2,004, " +
                "Friday 2,005, Saturday 2,006, Sunday none; target 2,000",
            weekdayStripDescription(weekdays, 2000.0)
        )
    }

    // ----- The numbers under each finding

    private val report = PatternsReport(
        countedDays = 20,
        findings = emptyList(),
        weekdayDays = mapOf(DayOfWeek.SATURDAY to 4, DayOfWeek.SUNDAY to 1),
        mealDays = mapOf(MealType.BREAKFAST to 12, MealType.DINNER to 19)
    )

    private val bullet = Typography.bullet

    @Test
    fun eachFindingShowsTheAveragesItComparesAndTheDaysItRestsOn() {
        assertEquals(
            "2,450 vs 2,010 kcal a day $bullet 4 Saturdays of 20 days",
            patternNumbers(PatternFinding.HighCalorieWeekday(DayOfWeek.SATURDAY, 2450.0, 2010.0), report)
        )
        assertEquals(
            "9 g vs 24 g protein on the days each meal was logged $bullet breakfast on 12 of 20 days",
            patternNumbers(PatternFinding.LowProteinMeal(MealType.BREAKFAST, 9.0, MealType.LUNCH, 24.0), report)
        )
        assertEquals(
            "20 g vs 16 g sugar per 1,000 kcal $bullet 1 Sunday of 20 days",
            patternNumbers(PatternFinding.SugarPeakWeekday(DayOfWeek.SUNDAY, 20.0, 16.0), report)
        )
        assertEquals(
            "1,250 mg vs 800 mg sodium per 1,000 kcal $bullet dinner on 19 of 20 days",
            patternNumbers(PatternFinding.SodiumPeakMeal(MealType.DINNER, 1249.6, 800.0), report)
        )
    }

    // The report counts each weekday's and each meal's days among the days it counts
    @Test
    fun theReportCountsTheDaysEachWeekdayAndMealWasLogged() {
        val days = (1L..12L).map { today.minusDays(it) }
        val entries = days.map { LoggedMealNutrients(it, MealType.LUNCH, 700.0, 30.0) } +
            days.take(5).map { LoggedMealNutrients(it, MealType.BREAKFAST, 300.0, 10.0) } +
            // A day with nothing eaten does not count
            LoggedMealNutrients(today.minusDays(20), MealType.DINNER, 0.0, 0.0)

        val counted = findPatterns(entries, finishedDays = null)

        assertEquals(12, counted.countedDays)
        assertEquals(mapOf(MealType.LUNCH to 12, MealType.BREAKFAST to 5), counted.mealDays)
        assertEquals(12, counted.weekdayDays.values.sum())
        assertEquals(2, counted.weekdayDays[DayOfWeek.THURSDAY])
    }

    // ----- The view model

    private object Goals : GoalsRepository {
        private val goal = Goal(dailyCalorieGoal = 2000.0, carbPercentage = 50.0, proteinPercentage = 25.0, fatPercentage = 25.0)
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<Goal> = flowOf(goal)
        override suspend fun updateGoals(goals: Goal) {}
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun thePatternsViewCarriesTheWindowsWeekdaysForTheSwitch() = runTest {
        val clock = MutableTestClock(today, LocalTime.of(9, 0))
        // Thursday 8 Oct (in the window), Thursday 1 Oct, today (not in the window: it has not ended)
        val days = listOf(today.minusDays(1) to 2400.0, today.minusDays(8) to 1600.0, today to 900.0)
            .map { (date, kcal) -> DailyMacroAggregation(date = date, calories = kcal, proteinGrams = 0.0, carbsGrams = 0.0, fatGrams = 0.0) }
        val prefs = FinishedDaysPrefs(days = setOf(today.minusDays(8)))
        val vm = StatisticsViewModel(
            GetStatisticsUseCase(StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(days), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock)),
            prefs,
            clock
        )

        val logged = withTimeout(5_000) { vm.patterns.first { !it.isLoading } }
        val thursday = logged.weekdays.single { it.weekday == DayOfWeek.THURSDAY }
        assertEquals(2, thursday.days)
        assertEquals(2000.0, thursday.averageCalories!!, 1e-9)
        // Today has not ended, so it is not in the window
        assertEquals(2, logged.weekdays.sumOf { it.days })

        vm.onSetFinishedDaysOnly(true)
        val finished = withTimeout(5_000) { vm.patterns.first { it.finishedDaysOnly && !it.isReloading } }
        val markedThursday = finished.weekdays.single { it.weekday == DayOfWeek.THURSDAY }
        assertEquals(1, markedThursday.days)
        assertEquals(1600.0, markedThursday.averageCalories!!, 1e-9)
    }
}
