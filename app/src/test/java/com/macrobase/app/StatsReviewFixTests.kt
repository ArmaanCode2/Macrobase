package com.macrobase.app

import com.macrobase.app.feature.calendar.BEFORE_FIRST_LOG_LEGEND
import com.macrobase.app.feature.calendar.calendarCellIsBeforeFirstLog
import com.macrobase.app.feature.calendar.calendarShowsChosenMonth
import com.macrobase.app.feature.statistics.weekdayReading
import com.macrobase.app.feature.statistics.heatmapPercentOfTarget
import com.macrobase.app.feature.statistics.STATS_NO_DAY
import com.macrobase.app.feature.statistics.StatisticsUiState
import androidx.compose.ui.graphics.Color
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.HeatmapCellData
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.usecase.GetCalendarAdherenceUseCase
import com.macrobase.app.feature.calendar.CalendarViewModel
import com.macrobase.app.feature.calendar.calendarCellColors
import com.macrobase.app.feature.calendar.calendarDayCounts
import com.macrobase.app.feature.calendar.calendarFirstLogDay
import com.macrobase.app.feature.statistics.STATS_GO_HOME
import com.macrobase.app.feature.statistics.STATS_LOG_FOOD
import com.macrobase.app.feature.statistics.StatsActions
import com.macrobase.app.feature.statistics.StatsEmptyAction
import com.macrobase.app.feature.statistics.heatmapCellLabel
import com.macrobase.app.feature.statistics.statsEmptyAction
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * Stats and the Calendar after the chart review: the Calendar view counts days from the first log
 * as the Consistency view does, an empty view counting finished days sends the user to Home, and
 * Stats names its dates by its own day (audit BUG-014).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsReviewFixTests {

    private val today = LocalDate.of(2026, 10, 20)
    private val clock = MutableTestClock(today, LocalTime.of(9, 0))

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ----- The Calendar view and the first log

    /** A month with these days logged, and the first entry ever on [firstLog]. */
    private class MonthDiary(private val days: List<CalendarDaySummary>, private val firstLog: LocalDate?) :
        DiaryRepository by P2PhaseFourRankReplayTests.Diary(emptyList()) {
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = days
        override fun observeMonthlyAdherence(year: Int, month: Int): Flow<List<CalendarDaySummary>> = flowOf(days)
        override fun observeFirstLogDate(): Flow<LocalDate?> = flowOf(firstLog)
    }

    private val logged = listOf(
        CalendarDaySummary(LocalDate.of(2026, 10, 12), 1900.0, 2000.0),
        CalendarDaySummary(LocalDate.of(2026, 10, 15), 2100.0, 2000.0)
    )

    // The Consistency view stopped counting the days before the first log; the Calendar view still
    // counted them, and drew them, as missed
    @Test
    fun theCalendarCountsNoDayBeforeTheFirstLogAsMissed() = runTest {
        val vm = CalendarViewModel(GetCalendarAdherenceUseCase(MonthDiary(logged, firstLog = LocalDate.of(2026, 10, 10))), clock)

        val month = withTimeout(5_000) { vm.uiState.first { it.isLoaded } }

        // The 10th to the 19th count; the 12th and the 15th were logged
        assertEquals(8, month.daysMissed)
        val days = month.dayCells.filter { it.isCurrentMonth }
        assertTrue(days.filter { it.dayNumber < 10 }.all { it.isBeforeFirstLog })
        assertTrue(days.filter { it.dayNumber >= 10 }.none { it.isBeforeFirstLog })
        // Not the "Missed" fill: no fill at all
        val before = days.single { it.dayNumber == 5 }
        assertEquals(Color.Transparent to AppColors.TextMuted, calendarCellColors(before))
        assertEquals(CalendarPerformanceConfig.getColorForCategory(PerformanceCategory.EMPTY_MISSED), calendarCellColors(days.single { it.dayNumber == 11 }).first)
    }

    @Test
    fun withNoFirstEntryReadTheMonthsFirstLoggedDayStartsTheCount() = runTest {
        val vm = CalendarViewModel(GetCalendarAdherenceUseCase(MonthDiary(logged, firstLog = null)), clock)

        val month = withTimeout(5_000) { vm.uiState.first { it.isLoaded } }

        // The 12th to the 19th, minus the two logged days
        assertEquals(6, month.daysMissed)
    }

    @Test
    fun nothingEverLoggedMissesNoDay() = runTest {
        val vm = CalendarViewModel(GetCalendarAdherenceUseCase(MonthDiary(emptyList(), firstLog = null)), clock)

        val month = withTimeout(5_000) { vm.uiState.first { it.isLoaded } }

        assertEquals(0, month.daysMissed)
        assertTrue(month.dayCells.filter { it.isCurrentMonth && it.date.isBefore(today) }.all { it.isBeforeFirstLog })
        assertFalse(month.dayCells.single { it.isCurrentMonth && it.date == today }.isBeforeFirstLog)
    }

    @Test
    fun aDayCountsFromTheFirstLogUpToTodayOnceLogged() {
        val first = LocalDate.of(2026, 10, 10)

        assertFalse(calendarDayCounts(first.minusDays(1), today, 0.0, first))
        assertTrue(calendarDayCounts(first, today, 0.0, first))
        assertTrue(calendarDayCounts(today.minusDays(1), today, 0.0, first))
        assertFalse(calendarDayCounts(today, today, 0.0, first))
        assertTrue(calendarDayCounts(today, today, 300.0, first))
        assertFalse(calendarDayCounts(today.minusDays(1), today, 0.0, firstLog = null))
        assertEquals(LocalDate.of(2026, 10, 12), calendarFirstLogDay(null, logged))
        assertEquals(LocalDate.of(2026, 10, 10), calendarFirstLogDay(first, logged))
        // A day with only 0 kcal logged does not start it
        assertNull(calendarFirstLogDay(null, listOf(CalendarDaySummary(first, 0.0, 2000.0))))
    }

    // ----- Finished days: the empty states' button goes to Home

    // "Mark days as done on Home" sat above a "Log food" button that opened the food search
    @Test
    fun anEmptyViewCountingFinishedDaysSendsTheUserToHome() {
        assertEquals(StatsEmptyAction.GO_HOME, statsEmptyAction(finishedDaysOnly = true))
        assertEquals(StatsEmptyAction.LOG_FOOD, statsEmptyAction(finishedDaysOnly = false))
        assertEquals("Go to Home", STATS_GO_HOME)
        assertEquals(STATS_GO_HOME, StatsEmptyAction.GO_HOME.text)
        assertEquals(STATS_LOG_FOOD, StatsEmptyAction.LOG_FOOD.text)

        val calls = mutableListOf<String>()
        val actions = StatsActions(onLogFood = { calls += "search" }, onLogWeight = { calls += "weight" }, onGoHome = { calls += "home" })
        actions.forEmptyState(StatsEmptyAction.GO_HOME)()
        actions.forEmptyState(StatsEmptyAction.LOG_FOOD)()
        assertEquals(listOf("home", "search"), calls)
    }

    @Test
    fun goToHomeOpensTodaysHomeAsTheHomeTabDoes() {
        val graph = source("core/navigation/NavGraph.kt")

        assertTrue(graph.contains("onGoHome = { navController.navigateToTodayDashboard(homeViewModel, keepTabLeft = true) }"))
    }

    // ----- Stats names its dates by its own day (audit BUG-014)

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    // Whatever day the phone's clock says, a day of last year names its year on 2 January
    @Test
    fun aHeatmapDayIsNamedByTheViewModelsDay() {
        val cell = HeatmapCellData(
            date = LocalDate.of(2026, 12, 30),
            dayOfWeek = 3,
            caloriesLogged = 1900.0,
            dailyGoalCalories = 2000.0,
            percentageOfGoal = 95,
            category = PerformanceCategory.OPTIMAL_TARGET,
            isEligible = true,
            isFuture = false
        )

        assertTrue(heatmapCellLabel(cell, LocalDate.of(2027, 1, 2), firstLog = LocalDate.of(2026, 1, 1)).startsWith("Wednesday, 30 Dec 2026: "))
        assertTrue(heatmapCellLabel(cell, LocalDate.of(2026, 12, 31), firstLog = LocalDate.of(2026, 1, 1)).startsWith("Wednesday, 30 Dec: "))
    }

    // The From / To buttons read the phone's clock and cut a long date off without an ellipsis
    @Test
    fun theWeightRangeDatesUseStatsDayAndEndInAnEllipsis() {
        val stats = source("feature/statistics/StatisticsScreen.kt")
        val button = stats.substring(stats.indexOf("private fun StatsDateButton("), stats.indexOf("/** The heatmap's cell size for a range"))

        // The weight figures' own day, not the other views' (review of 8d2c60b, item 6)
        assertTrue(stats.contains("text = \"From \${AppDates.day(uiState.weightFromDate, uiState.weightSummary.today)}\","))
        assertTrue(stats.contains("text = \"To \${AppDates.day(uiState.weightToDate, uiState.weightSummary.today)}\","))
        assertFalse(stats.contains("AppDates.day(uiState.weightFromDate)}"))
        assertTrue(button.contains("maxLines = 1,"))
        assertTrue(button.contains("overflow = TextOverflow.Ellipsis"))
        // A custom range lights both borders, as on the Weight screen
        assertTrue(button.contains("if (highlighted) AppColors.ChipOnBorder else AppColors.FieldBorder"))
        assertTrue(stats.contains("title = AppDates.fullWeekdayAndDay(cell.date, today),"))
    }

    // ----- Stats after the review's second round

    // A state made without the ViewModel read the phone's clock for its dates
    @Test
    fun statsStateDefaultsNeverReadThePhonesClock() {
        val state = StatisticsUiState()

        assertEquals(STATS_NO_DAY, state.today)
        assertEquals(STATS_NO_DAY, state.weightFromDate)
        assertEquals(STATS_NO_DAY, state.weightToDate)
        val stats = source("feature/statistics/StatisticsScreen.kt")
        val fields = stats.substring(stats.indexOf("data class StatisticsUiState("), stats.indexOf("internal val STATS_NO_DAY"))
        assertFalse(fields.contains("LocalDate.now("))
    }

    // After an arrow or a swipe the header named January over December's days: the tiles showed
    // December's figures in full and a tap on "15" opened 15 December
    @Test
    fun theOldMonthsTilesDimAndItsDaysOpenNothingUntilTheNewMonthArrives() {
        val december = java.time.YearMonth.of(2026, 12)
        val january = java.time.YearMonth.of(2027, 1)

        assertTrue(calendarShowsChosenMonth(chosenMonth = null, shownMonth = december))
        assertTrue(calendarShowsChosenMonth(chosenMonth = december, shownMonth = december))
        assertFalse(calendarShowsChosenMonth(chosenMonth = january, shownMonth = december))

        val calendar = source("feature/calendar/CalendarScreen.kt")
        assertTrue(calendar.contains("val monthMatches = calendarShowsChosenMonth(chosenMonth, uiState.displayedYearMonth)"))
        assertTrue(calendar.contains("onClick = { if (monthMatches) onDateClick(cell.date) },"))
        assertTrue(calendar.contains("enabled = monthMatches,"))
        assertTrue(calendar.contains(".mbClickable(enabled = enabled && cell.isCurrentMonth, pressedScale = 0.92f, onClick = onClick)"))
        assertTrue(calendar.contains("modifier = Modifier.statsReloading(!monthMatches)"))
        // The grid keeps its own dimming, unchanged
        assertTrue(calendar.contains(".statsReloading(chosenMonth != null && chosenMonth != uiState.displayedYearMonth)"))
    }

    // Plain rounding had 85.3% read "85% of your target" on a green day, and 105.4% read "105%" on
    // an over day, while the line under the legend says on target is over 85% and up to 105%
    @Test
    fun thePercentOfTargetNeverContradictsTheDaysColour() {
        assertEquals(86, heatmapPercentOfTarget(1706.0, 2000.0))   // 85.3%, on target
        assertEquals(85, heatmapPercentOfTarget(1700.0, 2000.0))   // 85.0%, under
        assertEquals(85, heatmapPercentOfTarget(1692.0, 2000.0))   // 84.6%, under
        assertEquals(106, heatmapPercentOfTarget(2108.0, 2000.0))  // 105.4%, over
        assertEquals(105, heatmapPercentOfTarget(2100.0, 2000.0))  // 105.0%, on target
        assertEquals(105, heatmapPercentOfTarget(2099.0, 2000.0))  // 104.95%, on target
        assertEquals(95, heatmapPercentOfTarget(1900.0, 2000.0))
        assertEquals(150, heatmapPercentOfTarget(3000.0, 2000.0))
        assertEquals(0, heatmapPercentOfTarget(0.0, 2000.0))
        assertEquals(0, heatmapPercentOfTarget(500.0, 0.0))
        // Every whole kcal from 1 to 3,000 against 2,000: the number agrees with the colour
        for (kcal in 1..3000) {
            val percent = heatmapPercentOfTarget(kcal.toDouble(), 2000.0)
            when (CalendarPerformanceConfig.evaluatePerformance(kcal.toDouble(), 2000.0)) {
                PerformanceCategory.UNDER_BUDGET -> assertTrue("$kcal", percent <= 85)
                PerformanceCategory.OPTIMAL_TARGET -> assertTrue("$kcal", percent in 86..105)
                else -> assertTrue("$kcal", percent >= 106)
            }
            assertTrue("$kcal", kotlin.math.abs(percent - kcal / 20.0) < 1.0)
        }
        // The day sheet and the screen reader both use it, not the saved whole percent
        val stats = source("feature/statistics/StatisticsScreen.kt")
        assertTrue(stats.contains("Text(\"\${heatmapPercentOfTarget(cell.caloriesLogged, cell.dailyGoalCalories)}% of your target\""))
        assertTrue(stats.contains("kcal, \${heatmapPercentOfTarget(cell.caloriesLogged, cell.dailyGoalCalories)}% of target\""))
        assertFalse(stats.contains("cell.percentageOfGoal}%"))
    }

    // The days before the first log were drawn as padding (heatmap) or as missed (Calendar)
    @Test
    fun daysBeforeTheFirstLogHaveTheirOwnFaintOutlineAndLegend() {
        val before = com.macrobase.app.feature.calendar.CalendarDayCellModel(
            date = LocalDate.of(2026, 10, 5), dayNumber = 5, isCurrentMonth = true, isToday = false,
            isFuture = false, loggedCalories = 0.0, calorieGoal = 2000.0, performanceCategory = PerformanceCategory.EMPTY_MISSED,
            isBeforeFirstLog = true
        )
        assertTrue(calendarCellIsBeforeFirstLog(before))
        // Padding from another month, and a day of the month after the first log, are not
        assertFalse(calendarCellIsBeforeFirstLog(before.copy(isCurrentMonth = false)))
        assertFalse(calendarCellIsBeforeFirstLog(before.copy(isBeforeFirstLog = false)))
        assertEquals("Before your first log", BEFORE_FIRST_LOG_LEGEND)

        val calendar = source("feature/calendar/CalendarScreen.kt")
        val legend = calendar.substring(calendar.indexOf("fun CalendarLegend("))
        assertTrue(legend.contains("Text(text = BEFORE_FIRST_LOG_LEGEND"))
        assertTrue(legend.contains("drawBeforeFirstLogOutline(corner = 3.dp.toPx())"))
        assertTrue(calendar.contains(".then(if (calendarCellIsBeforeFirstLog(cell)) Modifier.drawBehind { drawBeforeFirstLogOutline() } else Modifier)"))
        // The heatmap draws the same dashed outline, and the Consistency view shows the same legend
        val stats = source("feature/statistics/StatisticsScreen.kt")
        assertTrue(stats.contains("style = Stroke(width = strokePx, pathEffect = beforeFirstLogDashes)"))
        assertTrue(stats.contains("CalendarLegend()"))
        assertTrue(stats.contains("firstLog = uiState.firstLogDate,"))
    }

    @Test
    fun statsCarriesTheFirstLogDay() = runTest {
        val first = LocalDate.of(2026, 10, 3)

        assertEquals(first, withTimeout(5_000) { stats(flowOf(first)).uiState.first { !it.isLoading && it.firstLogDate != null } }.firstLogDate)
    }

    // The figures show without the first log's day: until it comes, the heatmap tells the days
    // before the first log from their being uncounted
    @Test
    fun statsShowsItsFiguresWithoutWaitingForTheFirstLogDay() = runTest {
        val shown = withTimeout(5_000) { stats(kotlinx.coroutines.flow.flow { kotlinx.coroutines.awaitCancellation() }).uiState.first { !it.isLoading } }

        assertNull(shown.firstLogDate)
        assertTrue(shown.consistencyStats != null)
    }

    /** Stats over an empty diary, with the first log's day as Stats reads it from [firstLog]. */
    private fun stats(firstLog: Flow<LocalDate?>): com.macrobase.app.feature.statistics.StatisticsViewModel {
        val figures = com.macrobase.app.data.repository.StatisticsRepositoryImpl(
            P2PhaseFourRankReplayTests.Diary(emptyList()), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock
        )
        val statistics = object : com.macrobase.app.domain.repository.StatisticsRepository by figures {
            override fun observeFirstLogDate(): Flow<LocalDate?> = firstLog
        }
        return com.macrobase.app.feature.statistics.StatisticsViewModel(
            com.macrobase.app.domain.usecase.GetStatisticsUseCase(statistics),
            FinishedDaysPrefs(),
            clock
        )
    }

    private object Goals : com.macrobase.app.domain.repository.GoalsRepository {
        private val goal = com.macrobase.app.domain.model.Goal(dailyCalorieGoal = 2000.0, carbPercentage = 50.0, proteinPercentage = 25.0, fatPercentage = 25.0)
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<com.macrobase.app.domain.model.Goal> = flowOf(goal)
        override suspend fun updateGoals(goals: com.macrobase.app.domain.model.Goal) {}
    }

    // In Finished-days mode a weekday with no finished day read "no logged days"
    @Test
    fun aWeekdayWithNoFinishedDayReadsSo() {
        val none = com.macrobase.app.feature.statistics.WeekdayCalories(java.time.DayOfWeek.TUESDAY, 0, null, null)

        assertEquals("Tuesday: no logged days", weekdayReading(none))
        assertEquals("Tuesday: no finished days", weekdayReading(none, finishedDaysOnly = true))
        val patterns = source("feature/statistics/PatternsTab.kt")
        assertTrue(patterns.contains("WeekdayStrip(weekdays = weekdays, finishedDaysOnly = finishedDaysOnly)"))
        assertEquals(2, Regex("PatternsWeekdaysSection\\(weekdays = state.weekdays, finishedDaysOnly = state.finishedDaysOnly\\)").findAll(patterns).count())
    }
}
