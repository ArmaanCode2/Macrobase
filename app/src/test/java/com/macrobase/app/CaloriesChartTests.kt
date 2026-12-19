package com.macrobase.app

import com.macrobase.app.feature.statistics.caloriesChartTargetLabel
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.domain.model.HeatmapCellData
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.feature.statistics.CALORIE_IN_PROGRESS_FILL_ALPHA
import com.macrobase.app.feature.statistics.CalorieInProgressOutline
import com.macrobase.app.feature.statistics.CalorieTargetStep
import com.macrobase.app.feature.statistics.InProgressBarShape
import com.macrobase.app.feature.statistics.calorieAxisCap
import com.macrobase.app.feature.statistics.calorieAxisDateLabel
import com.macrobase.app.feature.statistics.calorieBarColor
import com.macrobase.app.feature.statistics.calorieBarIsClipped
import com.macrobase.app.feature.statistics.calorieInProgressBar
import com.macrobase.app.feature.statistics.calorieTargetSteps
import com.macrobase.app.feature.statistics.calorieTooltipLines
import com.macrobase.app.feature.statistics.caloriesChartTopPadding
import com.macrobase.app.feature.statistics.CalorieBar
import com.macrobase.app.feature.statistics.chartBottomPadding
import com.macrobase.app.feature.statistics.chartTopPadding
import com.macrobase.app.feature.statistics.nearestRankPercentile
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
        // This week: today's 1,800 so far is left out, so its bar is Sunday's 2,200 alone
        assertEquals(listOf(1500.0, 2200.0), bars.map { it.calories })
        assertEquals(listOf(2, 1), bars.map { it.loggedDays })
        assertEquals(listOf(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 12, 6)), bars.map { it.start })
        assertEquals(listOf(LocalDate.of(2026, 11, 28), today), bars.map { it.end })
        assertEquals(listOf(false, true), bars.map { it.inProgress })
        assertEquals(listOf(PerformanceCategory.UNDER_BUDGET, PerformanceCategory.MODERATE_OVER), bars.map { it.category })
        assertEquals(3, caloriesChart(cells, weekly = true, today = today).slots)
    }

    // Today is only part of a day: it would colour the week under budget every morning
    @Test
    fun todaysPartialTotalCountsInNeitherTheWeeksAverageNorItsColour() {
        val week = days(LocalDate.of(2026, 12, 6), 2000.0, 2000.0, 0.0, 0.0, 0.0, 0.0, 300.0)
        val bar = weeklyCalorieBars(week, today).single()

        assertEquals(2000.0, bar.calories, 1e-9)
        assertEquals(PerformanceCategory.OPTIMAL_TARGET, bar.category)
        assertEquals(2, bar.loggedDays)
        assertTrue(bar.inProgress)
    }

    @Test
    fun aWeekWithOnlyTodayLoggedShowsTodaySoFar() {
        val week = days(LocalDate.of(2026, 12, 6), 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 600.0)
        val bar = weeklyCalorieBars(week, today).single()

        assertEquals(600.0, bar.calories, 1e-9)
        assertEquals(0, bar.loggedDays)
        assertTrue(bar.inProgress)
        assertEquals(listOf("Week of 6 Dec", "600 kcal so far", "of 2,000"), calorieTooltipLines(bar, weekly = true, today = today))
        assertNull(calorieAverage(week, today))
        assertEquals(
            "Calories per day by week, 1 year, only today so far of 2,000",
            caloriesChartDescription(caloriesChart(week, weekly = true, today = today), "1 year")
        )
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

    // The Averages view leaves today out on purpose; the line does too, and today's bar still shows
    @Test
    fun theAverageIsOfTheLoggedDaysThatHaveEndedTodayLeftOut() {
        val cells = days(LocalDate.of(2026, 12, 9), 2000.0, 0.0, 1600.0, 900.0) + cell(today.plusDays(1), 0.0)

        assertEquals(1800.0, calorieAverage(cells, today)!!, 1e-9)
        assertEquals(1800.0, caloriesChart(cells, weekly = false, today = today).average!!, 1e-9)
        assertEquals(900.0, dailyCalorieBars(cells, today).last().calories, 0.0)
        assertNull(calorieAverage(days(LocalDate.of(2026, 12, 9), 0.0, 0.0), today))
        assertNull(calorieAverage(days(today, 900.0), today))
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
    fun aSingleGoalOverTheRangeIsOneFlatTargetLine() {
        val cells = days(LocalDate.of(2026, 12, 8), 1800.0, 0.0, 2500.0, 1000.0, 500.0) + cell(today.plusDays(1), 0.0)

        assertEquals(listOf(CalorieTargetStep(0, 6, 2000.0)), caloriesChart(cells, weekly = false, today = today).targetSteps)
    }

    // Bars are coloured by their own day's goal; one line at today's goal would contradict them
    @Test
    fun aGoalThatChangedWithinTheRangeIsATargetLineInSteps() {
        val cells = listOf(
            cell(LocalDate.of(2026, 12, 8), 2100.0, goal = 2000.0),
            cell(LocalDate.of(2026, 12, 9), 0.0, goal = 2000.0),
            cell(LocalDate.of(2026, 12, 10), 1700.0, goal = 1800.0),
            cell(LocalDate.of(2026, 12, 11), 1750.0, goal = 1800.0),
            cell(today, 400.0, goal = 1800.0),
            // Tomorrow carries today's goal to the end of the line
            cell(today.plusDays(1), 0.0, goal = 0.0)
        )

        assertEquals(
            listOf(CalorieTargetStep(0, 2, 2000.0), CalorieTargetStep(2, 6, 1800.0)),
            calorieTargetSteps(cells, weekly = false, today = today)
        )
        assertEquals(1800.0, calorieTarget(cells)!!, 0.0)
    }

    @Test
    fun aWeeksPieceOfTheTargetIsTheGoalItsBarIsJudgedAgainst() {
        // Last week at 2,000; this week 1,800, with today out of the bar's goal as out of its kcal
        val cells = (0L..6L).map { cell(LocalDate.of(2026, 11, 29).plusDays(it), 2000.0, goal = 2000.0) } +
            (0L..5L).map { cell(LocalDate.of(2026, 12, 6).plusDays(it), 1800.0, goal = 1800.0) } +
            cell(today, 500.0, goal = 1700.0)

        assertEquals(
            listOf(CalorieTargetStep(0, 1, 2000.0), CalorieTargetStep(1, 2, 1800.0)),
            calorieTargetSteps(cells, weekly = true, today = today)
        )
        assertEquals(weeklyCalorieBars(cells, today).map { it.goal }, calorieTargetSteps(cells, weekly = true, today = today).map { it.goal })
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

    // One mis-logged 12,000 kcal day must not squash a month of 2,000 kcal days to the floor
    @Test
    fun oneMisLoggedDayIsClippedInsteadOfFlatteningTheChart() {
        val kcal = DoubleArray(29) { 2000.0 } + 12000.0
        val cells = days(today.minusDays(30), *kcal)
        val chart = caloriesChart(cells, weekly = false, today = today)

        assertEquals(2000.0, nearestRankPercentile(kcal.toList(), 0.95)!!, 0.0)
        assertEquals(2500.0, calorieAxisCap(kcal.toList(), goal = 2000.0)!!, 0.0)
        assertEquals(CaloriesAxis(1000.0, 3), chart.axis)
        assertTrue(calorieBarIsClipped(12000.0, chart.axis.max))
        assertFalse(calorieBarIsClipped(2000.0, chart.axis.max))
        // A 2,000 kcal day stands two thirds of the plot high, not a sixth
        assertEquals(2f / 3f, calorieBarHeight(2000.0, chart.axis.max, 1f), 0.001f)
    }

    // Over 19 bars or fewer the 95th percentile is the tallest bar: one 12,000 kcal day among ten
    // 2,000 kcal days still set the axis at 15,000, a 2,000 kcal bar an eighth of the plot
    @Test
    fun oneMisLoggedDayAmongTenIsClippedToo() {
        val kcal = DoubleArray(10) { 2000.0 } + 12000.0
        val cells = days(today.minusDays(11), *kcal)
        val chart = caloriesChart(cells, weekly = false, today = today)

        assertEquals(12000.0, nearestRankPercentile(kcal.toList(), 0.95)!!, 0.0)
        // The usual bars reach at most twice the larger of the goal and the median: 4,000, and 5,000 with room
        assertEquals(5000.0, calorieAxisCap(kcal.toList(), goal = 2000.0)!!, 0.0)
        assertEquals(CaloriesAxis(2000.0, 3), chart.axis)
        assertTrue(calorieBarIsClipped(12000.0, chart.axis.max))
        assertFalse(calorieBarIsClipped(2000.0, chart.axis.max))
        assertEquals(1f / 3f, calorieBarHeight(2000.0, chart.axis.max, 1f), 0.001f)
    }

    @Test
    fun howManyBarsThereAreNeverLetsOneDaySetTheAxis() {
        // From 3 bars up, where the median is a usual day (of two bars, neither is the odd one out)
        for (count in listOf(3, 5, 11, 19, 20, 30, 90)) {
            val kcal = List(count - 1) { 2000.0 } + 12000.0
            val cap = calorieAxisCap(kcal, goal = 2000.0)!!
            assertTrue("$count bars: $cap", cap <= 5000.0)
            // Never under the goal with its room
            assertTrue("$count bars: $cap", cap >= 2500.0)
        }
        // With no goal, the median stands in for it
        assertEquals(5000.0, calorieAxisCap(List(10) { 2000.0 } + 12000.0, goal = null)!!, 0.0)
    }

    // Of two bars the middle of 2,000 and 12,000 was 7,000, so the cap did nothing: the lower one
    // counts now (review of 8d2c60b, item 11)
    @Test
    fun ofTwoBarsTheSmallerSetsTheCap() {
        assertEquals(5000.0, calorieAxisCap(listOf(2000.0, 12000.0), goal = 2000.0)!!, 0.0)
        assertEquals(5000.0, calorieAxisCap(listOf(12000.0, 2000.0), goal = null)!!, 0.0)
        val chart = caloriesChart(days(today.minusDays(2), 2000.0, 12000.0), weekly = false, today = today)
        assertTrue(chart.axis.max <= 6000.0)
        assertTrue(calorieBarIsClipped(12000.0, chart.axis.max))
    }

    // One 120,000 kcal day lifted the average line over every usual bar, and the axis with it: the
    // average is capped as the bars are, its line drawn at the top (review of 8d2c60b, item 9)
    @Test
    fun aHugeMisLogDoesNotLiftTheAxisThroughTheAverage() {
        val kcal = DoubleArray(7) { 2000.0 } + 120000.0
        val chart = caloriesChart(days(today.minusDays(8), *kcal), weekly = false, today = today)

        assertEquals(16_750.0, chart.average!!, 1e-9)
        assertTrue("axis ${chart.axis}", chart.axis.max <= 6000.0)
        // The line stops at the top of the plot; its label still names the real average
        assertEquals(1f, calorieBarHeight(chart.average!!, chart.axis.max, 1f), 0f)
        assertEquals("Avg 16,750", calorieAverageLabel(chart.average!!))
        // A 2,000 kcal day keeps a third or more of the plot
        assertTrue(calorieBarHeight(2000.0, chart.axis.max, 1f) >= 1f / 3f)
    }

    // A week whose goal changed drew "Target 1,900", a number that was never a goal, while the screen
    // reader said "of 1,800"
    @Test
    fun theWeeklyTargetLabelNamesTheCurrentGoalAsTheScreenReaderDoes() {
        val week = (0L..2L).map { cell(LocalDate.of(2026, 12, 6).plusDays(it), 1900.0, goal = 2000.0) } +
            (3L..5L).map { cell(LocalDate.of(2026, 12, 6).plusDays(it), 1900.0, goal = 1800.0) } +
            cell(today, 500.0, goal = 1800.0)
        val chart = caloriesChart(week, weekly = true, today = today)

        // The week's piece of the line stays at the goal its bar is judged against
        assertEquals(1900.0, chart.targetSteps.last().goal, 1e-9)
        assertEquals("Target 1,800", caloriesChartTargetLabel(chart))
        assertTrue(caloriesChartDescription(chart, "1 year").endsWith("of 1,800"))
        assertNull(caloriesChartTargetLabel(chart.copy(target = null)))
    }

    // On target, the average line's dark edge hid the dashed target line: the target is drawn over it,
    // and both labels over both lines. Drawing order is read from the source: Robolectric draws nothing
    @Test
    fun theTargetLineIsDrawnOverTheAverageAndTheLabelsOverBoth() {
        val chart = listOf(File("src/main/java/com/macrobase/app/feature/statistics/CaloriesChart.kt"), File("app/src/main/java/com/macrobase/app/feature/statistics/CaloriesChart.kt"))
            .first { it.isFile }.readText().replace("\r\n", "\n")
        val average = chart.indexOf("drawLine(AppColors.ChartLine, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = lineWidth)")
        val target = chart.indexOf("drawPath(path, AppColors.TextSecondary, style = Stroke(width = lineWidth, pathEffect = dashes))")
        val averageLabel = chart.indexOf("drawLineLabel(label, rightX = null, leftX = paddingLeft + 2.dp.toPx(), lineY = yOf(average))")
        // At the height of the number it names, the current goal (review of 8d2c60b, item 10)
        val targetLabel = chart.indexOf("drawLineLabel(label, rightX = plotRight, leftX = null, lineY = yOf(target))")
        assertFalse(chart.contains("lineY = yOf(lastStep.goal)"))

        assertTrue(average in 0 until target)
        assertTrue(target < averageLabel)
        assertTrue(target < targetLabel)
    }

    @Test
    fun theCapReachesTheGoalAndLeavesUsualRangesAlone() {
        // A goal above every bar: the axis still reaches it
        assertEquals(3125.0, calorieAxisCap(listOf(1000.0, 1200.0), goal = 2500.0)!!, 0.0)
        assertNull(calorieAxisCap(emptyList(), goal = 2000.0))
        // An ordinary month: nothing is clipped
        val cells = days(today.minusDays(5), 1800.0, 2300.0, 2600.0, 1500.0, 2100.0)
        val chart = caloriesChart(cells, weekly = false, today = today)
        assertTrue(chart.bars.none { calorieBarIsClipped(it.calories, chart.axis.max) })
        assertEquals(3000.0, chart.axis.max, 0.0)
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

    // At 1.3x font the unit and the top gridline's label ran together
    @Test
    fun theRoomAboveThePlotGrowsWithTheLabelSoTheUnitAndTheTopLabelNeverMeet() {
        for (labelHeight in listOf(12f, 15.6f, 24f)) {
            val top = caloriesChartTopPadding(labelHeight, gap = 2f)
            // The unit spans 0 to its height; the top gridline's label is centred on the plot's top
            assertTrue("$labelHeight", top - labelHeight / 2f >= labelHeight + 2f - 0.001f)
        }
        assertEquals(20f, caloriesChartTopPadding(12f, gap = 2f), 0.001f)
    }

    // At 1.3x font the dates under a fixed 18 dp could reach into the plot
    @Test
    fun theRoomUnderThePlotGrowsWithTheDatesSoTheyNeverMeetIt() {
        for (labelHeight in listOf(12f, 15.6f, 24f)) {
            val bottom = chartBottomPadding(labelHeight, gap = 6f)
            // The dates sit on the chart's bottom edge: their top stays the gap under the plot
            assertEquals("$labelHeight", 6f, bottom - labelHeight, 0.001f)
        }
        // At the usual size, the 18 dp it had
        assertEquals(18f, chartBottomPadding(12f, gap = 6f), 0.001f)
    }

    // The weight chart's fixed 22 dp could run its unit into the top weight at 1.3x font, as here
    @Test
    fun theWeightChartTakesTheSameRoomAboveItsPlotFromItsLabel() {
        for (labelHeight in listOf(12f, 15.6f, 24f)) {
            assertEquals(caloriesChartTopPadding(labelHeight, gap = 2f), chartTopPadding(labelHeight, gap = 2f), 0f)
        }
        val chart = listOf(File("src/main/java/com/macrobase/app/feature/weight/WeightChart.kt"), File("app/src/main/java/com/macrobase/app/feature/weight/WeightChart.kt"))
            .first { it.isFile }.readText()
        assertTrue(chart.contains("val paddingTop = chartTopPadding(unitLabel.size.height.toFloat(), gap = 2.dp.toPx())"))
        assertFalse(chart.contains("val paddingTop = 22.dp.toPx()"))
    }

    // On a year's range a week in the year before read "Week of 14 Dec", the same as this year's
    @Test
    fun aTooltipOfAnotherYearNamesItsYear() {
        val lastYear = CalorieBar(
            slot = 0,
            start = LocalDate.of(2025, 12, 14),
            end = LocalDate.of(2025, 12, 20),
            calories = 1850.0,
            goal = 2000.0,
            category = PerformanceCategory.OPTIMAL_TARGET,
            inProgress = false,
            loggedDays = 5
        )

        assertEquals(listOf("Week of 14 Dec 2025", "1,850 kcal a day", "of 2,000"), calorieTooltipLines(lastYear, weekly = true, today = today))
        assertEquals("14 Dec 2025", calorieTooltipLines(lastYear, weekly = false, today = today).first())
        assertEquals("Week of 14 Dec", calorieTooltipLines(lastYear, weekly = true, today = LocalDate.of(2025, 12, 31)).first())
    }

    @Test
    fun overSixMonthsAndAYearTheEndsNameTheirYearWhenTheRangeCrossesOne() {
        val yearAgo = LocalDate.of(2025, 12, 14)

        assertEquals("14 Dec 2025", calorieAxisDateLabel(yearAgo, weekly = true, today = today))
        assertEquals("12 Dec", calorieAxisDateLabel(today, weekly = true, today = today))
        // Within one year, no year
        assertEquals("14 Jun", calorieAxisDateLabel(LocalDate.of(2026, 6, 14), weekly = true, today = today))
        assertEquals("14 Nov", calorieAxisDateLabel(LocalDate.of(2026, 11, 14), weekly = false, today = today))
    }

    // ----- Colours: each at least 3:1 against the panel, as a graphic must be

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun hue(c: Color): Double {
        val max = maxOf(c.red, c.green, c.blue)
        val min = minOf(c.red, c.green, c.blue)
        val d = (max - min).toDouble()
        val h = when (max) {
            c.red -> ((c.green - c.blue) / d) % 6.0
            c.green -> (c.blue - c.red) / d + 2.0
            else -> (c.red - c.green) / d + 4.0
        } * 60.0
        return if (h < 0) h + 360.0 else h
    }

    /** The panel the chart sits on: its fill over the black canvas, #050505. */
    private val panel = AppColors.PanelFill.compositeOver(AppColors.Background)

    private val categories = listOf(
        PerformanceCategory.UNDER_BUDGET, PerformanceCategory.OPTIMAL_TARGET,
        PerformanceCategory.MODERATE_OVER, PerformanceCategory.HIGH_OVER_TARGET
    )

    @Test
    fun eachBarColourIsItsHeatmapCategorysHueAtThreeToOneOrMore() {
        // Under 3.50, on 8.02, moderately over 4.10, high over 3.51 (the heatmap's own 1.62 and
        // 2.36 for under and high over were too faint for a thin bar)
        val expected = listOf(3.50, 8.02, 4.10, 3.51)
        categories.forEachIndexed { i, category ->
            val bar = calorieBarColor(category)
            val heatmap = CalendarPerformanceConfig.getColorForCategory(category)
            assertEquals("$category", expected[i], contrast(bar, panel), 0.03)
            assertTrue("$category", contrast(bar, panel) >= 3.0)
            assertEquals("$category hue", hue(heatmap), hue(bar), 1.5)
        }
        assertEquals(1.62, contrast(AppColors.CalendarGreenSubtle, panel), 0.03)
        assertEquals(2.36, contrast(AppColors.CalendarRedAlert, panel), 0.03)
        // Under budget stays clearly darker than on target, as on the heatmap
        assertTrue(AppColors.ChartBarUnder.luminance() < AppColors.ChartBarOn.luminance() / 2f)
    }

    @Test
    fun todaysOutlineStandsOutFromThePanelAndFromEveryBarsLightFill() {
        assertTrue(contrast(CalorieInProgressOutline, panel) >= 3.0)
        for (category in categories) {
            val fill = calorieBarColor(category).copy(alpha = CALORIE_IN_PROGRESS_FILL_ALPHA).compositeOver(panel)
            assertTrue("$category: ${contrast(CalorieInProgressOutline, fill)}", contrast(CalorieInProgressOutline, fill) >= 3.0)
        }
    }

    // About 260 dp of plot over 90 days: bars under 2 dp wide
    @Test
    fun todaysOutlineIsNeverThinnerThanOneDpAndLeavesItsFillShowing() {
        val ninetyDays = calorieBarWidth(90, 260f, minWidth = 1f, maxWidth = 14f)
        val shape = calorieInProgressBar(ninetyDays, minOutline = 1f, maxOutline = 1.5f, minFill = 1f)

        assertTrue(ninetyDays < 2f)
        assertEquals(1f, shape.outline, 0.001f)
        assertEquals(3f, shape.width, 0.001f)
        // Still inside its slot, clear of the bar beside it
        assertTrue(shape.width / 2f + ninetyDays / 2f < 260f / 90f)
        // Thirty days on a wider plot: the bar keeps its width, the outline a quarter of it up to 1.5 dp
        val thirty = calorieBarWidth(30, 300f, minWidth = 1f, maxWidth = 14f)
        assertEquals(InProgressBarShape(thirty, 1.5f), calorieInProgressBar(thirty, 1f, 1.5f, 1f))
    }

    @Test
    fun theLinesDarkEdgeSetsThemApartFromEveryBar() {
        // The target and average lines are drawn over a 1 dp edge of the canvas colour
        assertTrue(contrast(AppColors.TextSecondary, AppColors.Background) >= 3.0)
        assertTrue(contrast(AppColors.ChartLine, AppColors.Background) >= 3.0)
        for (category in categories) assertTrue("$category", contrast(AppColors.Background, calorieBarColor(category)) >= 3.0)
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

    // The one legend names the heatmap's colours; the line under it says the bars share their hues
    @Test
    fun theLegendSaysTheBarsUseItsColoursInBrighterShades() {
        val source = listOf(File("src/main/java/com/macrobase/app/feature/statistics/StatisticsScreen.kt"), File("app/src/main/java/com/macrobase/app/feature/statistics/StatisticsScreen.kt"))
            .first { it.isFile }.readText().replace("\r\n", "\n")
        val tab = source.substring(source.indexOf("private fun NutritionConsistencyTab("), source.indexOf("/** The heatmap's weekday rows. */"))

        assertEquals(1, Regex("CalendarLegend\\(").findAll(tab).count())
        assertTrue(tab.indexOf("CalendarLegend(") < tab.indexOf("text = CONSISTENCY_BARS_NOTE,"))
        assertEquals("The calorie bars use the same colours, in brighter shades.", com.macrobase.app.feature.statistics.CONSISTENCY_BARS_NOTE)
    }
}
