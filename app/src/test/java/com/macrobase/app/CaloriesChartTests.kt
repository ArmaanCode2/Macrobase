package com.macrobase.app

import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.domain.model.HeatmapCellData
import com.macrobase.app.feature.statistics.CaloriesAxis
import com.macrobase.app.feature.statistics.ConsistencyInterval
import com.macrobase.app.feature.statistics.calorieAverage
import com.macrobase.app.feature.statistics.calorieAverageLabel
import com.macrobase.app.feature.statistics.calorieBarHeight
import com.macrobase.app.feature.statistics.calorieBarWidth
import com.macrobase.app.feature.statistics.calorieSlotCenter
import com.macrobase.app.feature.statistics.calorieTarget
import com.macrobase.app.feature.statistics.calorieTargetLabel
import com.macrobase.app.feature.statistics.caloriesAxis
import com.macrobase.app.feature.statistics.caloriesChart
import com.macrobase.app.feature.statistics.caloriesChartDescription
import com.macrobase.app.feature.statistics.caloriesChartIsWeekly
import com.macrobase.app.feature.statistics.dailyCalorieBars
import com.macrobase.app.feature.statistics.heatmapWeekStart
import com.macrobase.app.feature.statistics.weeklyCalorieBars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt

/** The Consistency view's calories per day chart (Phase 5, step 5.1). */
class CaloriesChartTests {

    /** A Saturday. */
    private val today = LocalDate.of(2026, 12, 12)

    /** A heatmap day as the repository builds it, judged against [goal]. */
    private fun cell(date: LocalDate, kcal: Double, goal: Double = 2000.0) = HeatmapCellData(
        date = date,
        dayOfWeek = date.dayOfWeek.value,
        caloriesLogged = kcal,
        dailyGoalCalories = goal,
        percentageOfGoal = if (goal > 0.0) (kcal / goal * 100.0).roundToInt() else 0,
        category = if (date.isAfter(today)) PerformanceCategory.EMPTY_MISSED else CalendarPerformanceConfig.evaluatePerformance(kcal, goal),
        isEligible = date.isBefore(today) || (date == today && kcal > 0.0),
        isFuture = date.isAfter(today)
    )

    /** Consecutive days from [first], one kcal value each. */
    private fun days(first: LocalDate, vararg kcal: Double) = kcal.mapIndexed { i, k -> cell(first.plusDays(i.toLong()), k) }

    // ----- Daily bars

    @Test
    fun aBarForEachLoggedDayAndNoneForEmptyOrFutureDays() {
        // 8 to 13 Dec: 1,800, nothing, 2,500, 1,000, today 500, tomorrow
        val bars = dailyCalorieBars(days(LocalDate.of(2026, 12, 8), 1800.0, 0.0, 2500.0, 1000.0, 500.0, 0.0), today)

        assertEquals(listOf(0, 2, 3, 4), bars.map { it.slot })
        assertEquals(listOf(1800.0, 2500.0, 1000.0, 500.0), bars.map { it.calories })
    }

    @Test
    fun onlyTodaysBarIsStillInProgress() {
        val bars = dailyCalorieBars(days(LocalDate.of(2026, 12, 10), 2000.0, 1500.0, 700.0), today)

        assertEquals(listOf(false, false, true), bars.map { it.inProgress })
    }

    @Test
    fun todayWithNothingLoggedHasNoBar() {
        assertTrue(dailyCalorieBars(days(today, 0.0), today).isEmpty())
    }

    @Test
    fun aBarHasItsHeatmapDaysColour() {
        val cells = days(LocalDate.of(2026, 12, 8), 1000.0, 1900.0, 2200.0, 2600.0)
        val bars = dailyCalorieBars(cells, today)

        assertEquals(cells.map { it.category }, bars.map { it.category })
        assertEquals(
            listOf(PerformanceCategory.UNDER_BUDGET, PerformanceCategory.OPTIMAL_TARGET, PerformanceCategory.MODERATE_OVER, PerformanceCategory.HIGH_OVER_TARGET),
            bars.map { it.category }
        )
    }

    // ----- Weekly bars

    @Test
    fun weeksStartOnSundayAsTheHeatmapsColumnsDo() {
        val sunday = LocalDate.of(2026, 12, 6)

        assertEquals(sunday, heatmapWeekStart(today))
        assertEquals(sunday, heatmapWeekStart(sunday))
        assertEquals(sunday, heatmapWeekStart(sunday.plusDays(1)))
    }

    @Test
    fun aWeeksBarIsTheAverageOfItsLoggedDaysAndAnEmptyWeekHasNone() {
        // Thu 26 Nov to Sat 12 Dec: a part week, an empty week, then this week with today
        val cells = days(LocalDate.of(2026, 11, 26), 2000.0, 0.0, 1000.0) +
            days(LocalDate.of(2026, 11, 29), 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0) +
            days(LocalDate.of(2026, 12, 6), 2200.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1800.0)
        val bars = weeklyCalorieBars(cells, today)

        assertEquals(listOf(0, 2), bars.map { it.slot })
        assertEquals(listOf(1500.0, 2000.0), bars.map { it.calories })
        assertEquals(listOf(2, 2), bars.map { it.loggedDays })
        assertEquals(listOf(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 12, 6)), bars.map { it.start })
        assertEquals(listOf(LocalDate.of(2026, 11, 28), today), bars.map { it.end })
        assertEquals(listOf(false, true), bars.map { it.inProgress })
        assertEquals(listOf(PerformanceCategory.UNDER_BUDGET, PerformanceCategory.OPTIMAL_TARGET), bars.map { it.category })
        assertEquals(3, caloriesChart(cells, weekly = true, today = today).slots)
    }

    @Test
    fun aWeeksColourComparesItsAverageWithTheAverageOfItsGoals() {
        val week = listOf(cell(LocalDate.of(2026, 11, 30), 2200.0, goal = 2000.0), cell(LocalDate.of(2026, 12, 1), 2400.0, goal = 2400.0))
        val bar = weeklyCalorieBars(week, today).single()

        assertEquals(2300.0, bar.calories, 1e-9)
        assertEquals(2200.0, bar.goal, 1e-9)
        // 2,300 of 2,200 is 105%: on target
        assertEquals(PerformanceCategory.OPTIMAL_TARGET, bar.category)
    }

    @Test
    fun onlyTheLongerRangesShowABarAWeek() {
        assertEquals(
            listOf(false, false, true, true),
            ConsistencyInterval.entries.map(::caloriesChartIsWeekly)
        )
    }

    // ----- The lines

    @Test
    fun theAverageIsOfTheLoggedDaysTodayIncludedOnceItHasFood() {
        val cells = days(LocalDate.of(2026, 12, 9), 2000.0, 0.0, 1600.0, 900.0) + cell(today.plusDays(1), 0.0)

        assertEquals(1500.0, calorieAverage(cells)!!, 1e-9)
        assertNull(calorieAverage(days(LocalDate.of(2026, 12, 9), 0.0, 0.0)))
    }

    @Test
    fun theTargetIsTheLatestDaysGoal() {
        val cells = listOf(
            cell(LocalDate.of(2026, 12, 10), 1500.0, goal = 2000.0),
            cell(LocalDate.of(2026, 12, 11), 0.0, goal = 1800.0),
            cell(today.plusDays(1), 0.0, goal = 2500.0)
        )

        assertEquals(1800.0, calorieTarget(cells)!!, 0.0)
        assertNull(calorieTarget(listOf(cell(LocalDate.of(2026, 12, 10), 1500.0, goal = 0.0))))
        assertNull(calorieTarget(emptyList()))
    }

    @Test
    fun theLinesAreLabelledWithThousandsSeparators() {
        assertEquals("Target 2,000", calorieTargetLabel(2000.0))
        assertEquals("Avg 1,850", calorieAverageLabel(1849.6))
    }

    // ----- The axis and the bars' size

    @Test
    fun theAxisRunsFromZeroToARoundMaximumInTwoOrThreeGridlines() {
        assertEquals(CaloriesAxis(1000.0, 3), caloriesAxis(2300.0))
        assertEquals(CaloriesAxis(1000.0, 2), caloriesAxis(2000.0))
        assertEquals(CaloriesAxis(500.0, 3), caloriesAxis(1500.0))
        assertEquals(CaloriesAxis(500.0, 2), caloriesAxis(800.0))
        assertEquals(CaloriesAxis(2000.0, 2), caloriesAxis(3001.0))
        assertEquals(CaloriesAxis(100.0, 2), caloriesAxis(0.0))
        assertEquals(listOf("1,000", "2,000", "3,000"), (1..3).map(CaloriesAxis(1000.0, 3)::label))
    }

    @Test
    fun theAxisAlwaysReachesTheHighestValue() {
        for (highest in listOf(1.0, 99.0, 450.0, 1234.0, 2999.0, 4100.0, 7600.0, 12000.0, 40000.0, 123456.0)) {
            val axis = caloriesAxis(highest)
            assertTrue("$highest", axis.max >= highest)
            assertTrue("$highest", axis.lines in 2..3)
        }
    }

    @Test
    fun theAxisCoversTheTargetAndTheAverageAsWellAsTheBars() {
        val chart = caloriesChart(days(LocalDate.of(2026, 12, 10), 1500.0, 1400.0), weekly = false, today = today)

        assertEquals(2000.0, chart.target!!, 0.0)
        assertTrue(chart.axis.max >= 2000.0)
    }

    @Test
    fun aBarsHeightIsItsShareOfTheAxis() {
        assertEquals(50f, calorieBarHeight(1000.0, 2000.0, 100f), 0.001f)
        assertEquals(100f, calorieBarHeight(2600.0, 2000.0, 100f), 0.001f)
        assertEquals(0f, calorieBarHeight(500.0, 0.0, 100f), 0.0f)
    }

    @Test
    fun eachBarSitsInTheMiddleOfItsSlot() {
        assertEquals(5f, calorieSlotCenter(0, 10, 0f, 100f), 0.001f)
        assertEquals(95f, calorieSlotCenter(9, 10, 0f, 100f), 0.001f)
        assertEquals(20f, calorieBarWidth(10, 300f, minWidth = 1f, maxWidth = 40f), 0.001f)
        assertEquals(14f, calorieBarWidth(10, 300f, minWidth = 1f, maxWidth = 14f), 0.001f)
        assertEquals(1f, calorieBarWidth(366, 200f, minWidth = 1f, maxWidth = 14f), 0.001f)
    }

    // ----- What a screen reader says

    @Test
    fun theChartIsDescribedInOneLine() {
        val cells = days(LocalDate.of(2026, 12, 9), 1700.0, 2000.0)
        val monthly = caloriesChart(cells, weekly = false, today = today)

        assertEquals("Calories per day, 30 days, average 1,850 of 2,000", caloriesChartDescription(monthly, "30 days"))
        assertEquals(
            "Calories per day by week, 1 year, average 1,850 of 2,000",
            caloriesChartDescription(caloriesChart(cells, weekly = true, today = today), "1 year")
        )
        assertEquals(
            "Calories per day, 30 days, nothing logged",
            caloriesChartDescription(caloriesChart(days(LocalDate.of(2026, 12, 9), 0.0), weekly = false, today = today), "30 days")
        )
        assertEquals("Calories per day, 30 days, average 1,850", caloriesChartDescription(monthly.copy(target = null), "30 days"))
    }

    // ----- Where it sits

    @Test
    fun theChartSitsBetweenTheScoreAndTheHeatmap() {
        val source = listOf(File("src/main/java/com/macrobase/app/feature/statistics/StatisticsScreen.kt"), File("app/src/main/java/com/macrobase/app/feature/statistics/StatisticsScreen.kt"))
            .first { it.isFile }.readText().replace("\r\n", "\n")
        val tab = source.substring(source.indexOf("private fun NutritionConsistencyTab("), source.indexOf("/** The heatmap's weekday rows. */"))

        val score = tab.indexOf("text = \"\$score%\"")
        val chart = tab.indexOf("CaloriesChartSection(")
        val heatmap = tab.indexOf("ConsistencyHeatmap(")
        assertTrue(score in 0 until chart)
        assertTrue(chart < heatmap)
        assertFalse(tab.contains("observeNutritionConsistency"))
    }
}
