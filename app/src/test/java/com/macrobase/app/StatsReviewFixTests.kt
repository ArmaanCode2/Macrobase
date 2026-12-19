package com.macrobase.app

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

        assertTrue(heatmapCellLabel(cell, LocalDate.of(2027, 1, 2)).startsWith("Wednesday, 30 Dec 2026: "))
        assertTrue(heatmapCellLabel(cell, LocalDate.of(2026, 12, 31)).startsWith("Wednesday, 30 Dec: "))
    }

    // The From / To buttons read the phone's clock and cut a long date off without an ellipsis
    @Test
    fun theWeightRangeDatesUseStatsDayAndEndInAnEllipsis() {
        val stats = source("feature/statistics/StatisticsScreen.kt")
        val button = stats.substring(stats.indexOf("private fun StatsDateButton("), stats.indexOf("/** The heatmap's cell size for a range"))

        assertTrue(stats.contains("text = \"From \${AppDates.day(uiState.weightFromDate, uiState.today)}\","))
        assertTrue(stats.contains("text = \"To \${AppDates.day(uiState.weightToDate, uiState.today)}\","))
        assertFalse(stats.contains("AppDates.day(uiState.weightFromDate)}"))
        assertTrue(button.contains("maxLines = 1,"))
        assertTrue(button.contains("overflow = TextOverflow.Ellipsis"))
        // A custom range lights both borders, as on the Weight screen
        assertTrue(button.contains("if (highlighted) AppColors.ChipOnBorder else AppColors.FieldBorder"))
        assertTrue(stats.contains("title = AppDates.fullWeekdayAndDay(cell.date, today),"))
    }
}
