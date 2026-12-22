package com.macrobase.app

import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import com.macrobase.app.feature.weight.weightPointXs
import com.macrobase.app.feature.weight.weightChartDate
import com.macrobase.app.feature.weight.weightChartNamesYears
import com.macrobase.app.feature.weight.WeightPointXsMemo
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.weight.WEIGHT_GOAL_AXIS_REACH
import com.macrobase.app.feature.weight.WeightChangeTone
import com.macrobase.app.feature.weight.WeightSummary
import com.macrobase.app.feature.weight.WeightTrendPoint
import com.macrobase.app.feature.weight.weightChangePercentText
import com.macrobase.app.feature.weight.weightChangeTone
import com.macrobase.app.feature.weight.weightChartDescription
import com.macrobase.app.feature.weight.weightChartScale
import com.macrobase.app.feature.weight.formatWeightDelta
import com.macrobase.app.feature.weight.weightLastWeighInNote
import com.macrobase.app.feature.weight.weightGoalLine
import com.macrobase.app.feature.weight.weightPaceNote
import com.macrobase.app.feature.weight.weightSummary
import com.macrobase.app.feature.weight.weightTooltipLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** The weight tiles and chart that Stats and the Weight screen share (Phase 5, step 5.3). */
class WeightChartTests {

    private val day0 = LocalDate.of(2026, 11, 28)
    private val today = LocalDate.of(2026, 12, 12)

    private fun entry(daysIn: Long, kg: Double) = WeightEntry(date = day0.plusDays(daysIn), weightKg = kg)

    /**
     * 80, 79 and 78 kg a week apart up to today, with a goal of 75 kg: each weigh-in a week after
     * the last moves the trend 1 - 0.9^7 of the way, a trend of 80, 79.478 and 78.707.
     */
    private val falling = weightSummary(listOf(entry(14, 78.0), entry(0, 80.0), entry(7, 79.0)), goalKg = 75.0, today = today)

    // ----- The figures behind the tiles

    @Test
    fun theTilesDescribeTheTrendFromTheRangesStartToItsEnd() {
        assertEquals(80.0, falling.startKg!!, 1e-9)
        assertEquals(78.707065, falling.currentKg!!, 1e-6)
        assertEquals(-1.292935, falling.changeKg!!, 1e-6)
        assertEquals(-1.616169, falling.changePercent!!, 1e-6)
        // The weigh-ins' own slope, not the trend's
        assertEquals(-1.0, falling.paceKgPerWeek!!, 1e-9)
        assertFalse(falling.pace!!.isSteady)
        // 3.71 kg from the trend at 1 kg a week: 26 days after today's weigh-in
        assertEquals(today.plusDays(26), falling.projection)
        assertEquals(WeightChangeTone.TOWARD_GOAL, weightChangeTone(falling.startKg, falling.currentKg, falling.goalKg))
    }

    @Test
    fun theTrendTileNotesTheLastWeighInInTheUsersUnit() {
        assertEquals(78.0, falling.lastWeighInKg!!, 0.0)
        assertEquals("Last 78.0 kg", weightLastWeighInNote(falling, isImperial = false))
        assertEquals("Last 172.0 lb", weightLastWeighInNote(falling, isImperial = true))
        assertEquals("", weightLastWeighInNote(WeightSummary(today = today), isImperial = false))
    }

    @Test
    fun aChangeUnderFiveHundredthsOfAKilogramHasNoArrow() {
        assertEquals("0.0 kg", formatWeightDelta(-0.04, isImperial = false))
        assertEquals("0.0 kg", formatWeightDelta(0.0, isImperial = false))
        // 0.04 kg is 0.09 lb, which shows as 0.1 lb: the arrow follows the number shown (it had none)
        assertEquals("${Char(0x2191)} 0.1 lb", formatWeightDelta(0.04, isImperial = true))
        assertEquals("${Char(0x2193)} 0.1 kg", formatWeightDelta(-0.05, isImperial = false))
        assertEquals("${Char(0x2191)} 1.5 kg", formatWeightDelta(1.5, isImperial = false))
    }

    // Judged on the pounds shown, not on the kilograms: 0.1 lb gets its arrow either way, 0.0 lb none
    @Test
    fun anImperialChangeTakesItsArrowFromThePoundsShown() {
        assertEquals("${Char(0x2193)} 0.1 lb", formatWeightDelta(-0.04, isImperial = true))
        assertEquals("0.0 lb", formatWeightDelta(0.02, isImperial = true))
        assertEquals("0.0 lb", formatWeightDelta(-0.02, isImperial = true))
        assertEquals("${Char(0x2193)} 2.2 lb", formatWeightDelta(-1.0, isImperial = true))
    }

    @Test
    fun noWeighInsGiveNoFigures() {
        val empty = weightSummary(emptyList(), goalKg = 75.0, today = today)

        assertNull(empty.currentKg)
        assertNull(empty.changeKg)
        assertNull(empty.changePercent)
        assertNull(empty.paceKgPerWeek)
        assertNull(empty.projection)
        assertEquals(75.0, empty.goalKg!!, 0.0)
    }

    @Test
    fun aGoalOfZeroIsNoGoal() {
        assertNull(weightSummary(listOf(entry(0, 80.0)), goalKg = 0.0, today = today).goalKg)
        assertNull(weightSummary(listOf(entry(0, 80.0)), goalKg = null, today = today).goalKg)
    }

    @Test
    fun theTileNotesReadAsAShareAndAPerWeek() {
        assertEquals("1.6%", weightChangePercentText(falling.changePercent))
        assertEquals("", weightChangePercentText(null))
        assertEquals("a week", weightPaceNote(-0.4))
        // "Steady" and no pace carry no note
        assertEquals("", weightPaceNote(0.04))
        assertEquals("", weightPaceNote(null))
        assertEquals("", weightPaceNote(-0.3, steady = true))
        // A pace within the weigh-ins' swing reads "Not clear" over "yet"
        assertEquals("yet", weightPaceNote(-0.3, unclear = true))
        assertEquals("", weightPaceNote(0.04, unclear = true))
    }

    @Test
    fun theLineUnderTheTilesNamesTheGoalThenTheProjectedDay() {
        val withDay = WeightSummary(goalKg = 75.0, projection = LocalDate.of(2026, 3, 14), today = LocalDate.of(2026, 3, 1))

        assertEquals("Goal 75.0 kg ${Typography.bullet} At this pace: around 14 Mar", weightGoalLine(withDay, isImperial = false))
        assertEquals("Goal 75.0 kg", weightGoalLine(WeightSummary(goalKg = 75.0), isImperial = false))
        assertEquals("Goal 165.3 lb", weightGoalLine(WeightSummary(goalKg = 75.0), isImperial = true))
        assertNull(weightGoalLine(WeightSummary(goalKg = null, projection = LocalDate.of(2026, 3, 14)), isImperial = false))
    }

    // ----- The chart's axis and the goal line

    @Test
    fun aGoalInsideTheWeighInsAxisIsDrawnOnIt() {
        val scale = weightChartScale(78.2, 84.6, goal = 80.0)

        assertTrue(scale.showsGoal)
        assertEquals(78.0, scale.axis.min, 0.0)
        assertEquals(86.0, scale.axis.max, 0.0)
    }

    @Test
    fun aGoalJustOutsideTheAxisWidensItToTakeTheGoalIn() {
        // The axis is 78 to 86: 15% of its span is 1.2
        assertEquals(0.15, WEIGHT_GOAL_AXIS_REACH, 0.0)
        val below = weightChartScale(78.2, 84.6, goal = 77.0)
        val above = weightChartScale(78.2, 84.6, goal = 87.0)

        assertTrue(below.showsGoal)
        assertTrue(77.0 >= below.axis.min && 84.6 <= below.axis.max)
        assertTrue(above.showsGoal)
        assertTrue(87.0 <= above.axis.max && 78.2 >= above.axis.min)
    }

    @Test
    fun aGoalFarFromTheWeighInsIsLeftOffTheChart() {
        val scale = weightChartScale(78.2, 84.6, goal = 70.0)

        assertFalse(scale.showsGoal)
        assertEquals(78.0, scale.axis.min, 0.0)
        assertEquals(86.0, scale.axis.max, 0.0)
    }

    @Test
    fun noGoalDrawsNoGoalLine() {
        assertFalse(weightChartScale(78.2, 84.6, goal = null).showsGoal)
        assertFalse(weightChartScale(78.2, 84.6, goal = 0.0).showsGoal)
    }

    // One weigh-in has no spread of its own: the axis around it still has a span to measure against
    @Test
    fun aSingleWeighInsAxisStillTakesInAGoalNextToIt() {
        val near = weightChartScale(80.0, 80.0, goal = 80.6)
        val far = weightChartScale(80.0, 80.0, goal = 75.0)

        assertTrue(near.showsGoal)
        assertTrue(80.6 <= near.axis.max && 80.0 >= near.axis.min)
        assertFalse(far.showsGoal)
        assertTrue(far.axis.range > 0.0)
    }

    // ----- The tooltip and what a screen reader says

    @Test
    fun theTooltipGivesTheDayTheWeightAndTheTrend() {
        val point = WeightTrendPoint(LocalDate.of(2026, 11, 3), 80.04, 79.86)

        assertEquals(listOf("3 Nov", "80.0 kg", "Trend 79.9 kg"), weightTooltipLines(point, isImperial = false))
        assertEquals("Trend 176.1 lb", weightTooltipLines(point, isImperial = true)[2])
    }

    // A year's range across New Year read "20 Dec" and "1 Mar" with no year to tell them apart
    @Test
    fun aLongRangeAcrossNewYearNamesTheYearOfItsDates() {
        val trend = listOf(WeightTrendPoint(LocalDate.of(2025, 12, 20), 80.0, 80.0), WeightTrendPoint(LocalDate.of(2026, 3, 1), 79.0, 79.5))

        assertTrue(weightChartNamesYears(WeightTimeInterval.ONE_YEAR, trend, today))
        assertTrue(weightChartNamesYears(WeightTimeInterval.ALL_TIME, trend, today))
        assertFalse(weightChartNamesYears(WeightTimeInterval.LAST_30_DAYS, trend, today))
        // Within this year, no year
        assertFalse(weightChartNamesYears(WeightTimeInterval.ONE_YEAR, trend.drop(1), today))
        // Every weigh-in in a past year read "20 Dec" and "1 Mar" with no year at all (review of 8d2c60b, item 12)
        val lastYear = listOf(WeightTrendPoint(LocalDate.of(2025, 3, 1), 80.0, 80.0), WeightTrendPoint(LocalDate.of(2025, 9, 1), 79.0, 79.5))
        assertTrue(weightChartNamesYears(WeightTimeInterval.ALL_TIME, lastYear, today))
        assertTrue(weightChartNamesYears(WeightTimeInterval.CUSTOM, lastYear, today))
        assertEquals("1 Mar 2025", weightChartDate(LocalDate.of(2025, 3, 1), namesYears = true, today = today))
        assertEquals("20 Dec 2025", weightChartDate(LocalDate.of(2025, 12, 20), namesYears = true, today = today))
        assertEquals("1 Mar", weightChartDate(LocalDate.of(2026, 3, 1), namesYears = true, today = today))
        assertEquals("20 Dec", weightChartDate(LocalDate.of(2025, 12, 20), namesYears = false, today = today))
        assertEquals("20 Dec 2025", weightTooltipLines(trend.first(), isImperial = false, yearsBy = today).first())
        assertEquals("20 Dec", weightTooltipLines(trend.first(), isImperial = false).first())
    }

    // A finger's every move worked the places of every weigh-in out again
    @Test
    fun theWeighInsPlacesAreWorkedOutOncePerDaysAndWidth() {
        val days = listOf(day0, day0.plusDays(7), day0.plusDays(14))
        val memo = WeightPointXsMemo(paddingLeft = 40f, paddingRight = 16f)
        val first = memo.at(days, 320f)

        assertEquals(weightPointXs(days, 320f, 40f, 16f), first)
        assertSame(first, memo.at(days, 320f))
        assertNotSame(first, memo.at(days, 400f))
        assertEquals(weightPointXs(days, 400f, 40f, 16f), memo.at(days, 400f))
    }

    // "Goal" had no backing and was drawn before the trend, which could run over it
    @Test
    fun theGoalIsNamedOverABackingOnceTheLinesAreDrawn() {
        val chart = listOf(File("src/main/java/com/macrobase/app/feature/weight/WeightChart.kt"), File("app/src/main/java/com/macrobase/app/feature/weight/WeightChart.kt"))
            .first { it.isFile }.readText().replace("\r\n", "\n")
        val label = chart.indexOf("drawLineLabel(textMeasurer.measure(\"Goal\", ChartLabelStyle), rightX = null, leftX = paddingLeft + 2.dp.toPx(), lineY = goalY)")

        assertTrue(label >= 0)
        assertTrue(chart.indexOf("drawGoalLabel()", chart.indexOf("drawChartEndDot(trendDots.last())")) > 0)
        assertFalse(chart.contains("drawText(label, topLeft = Offset(paddingLeft + 2.dp.toPx(), if (above >= 0f) above else y + 2.dp.toPx()))"))
    }

    @Test
    fun theChartIsDescribedInOneLine() {
        assertEquals(
            "Weight, 3 weigh-ins from 28 Nov to 12 Dec, trend 78.7 kg, -1.0 kg a week, goal 75.0 kg",
            weightChartDescription(falling, isImperial = false)
        )
        assertEquals(
            "Weight, 1 weigh-in on 28 Nov, 80.0 kg",
            weightChartDescription(weightSummary(listOf(entry(0, 80.0)), null, today), isImperial = false)
        )
        assertEquals("Weight, no weigh-ins", weightChartDescription(WeightSummary(today = today), isImperial = false))
    }

    // ----- One chart and one tile row on both screens

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun statsAndTheWeightScreenShowTheSameTilesAndChart() {
        for (path in listOf("feature/statistics/StatisticsScreen.kt", "feature/weight/WeightScreen.kt")) {
            val screen = source(path)

            assertTrue(path, screen.contains("WeightSummaryTiles("))
            assertTrue(path, screen.contains("WeightTrendChart("))
            assertFalse(path, screen.contains("WeightStatTile("))
            assertFalse(path, screen.contains("WeightLineGraph("))
        }
    }
}
