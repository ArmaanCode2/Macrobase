package com.macrobase.app

import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.weight.WEIGHT_GOAL_AXIS_REACH
import com.macrobase.app.feature.weight.WeightChangeTone
import com.macrobase.app.feature.weight.WeightSummary
import com.macrobase.app.feature.weight.WeightTrendPoint
import com.macrobase.app.feature.weight.weightChangePercentText
import com.macrobase.app.feature.weight.weightChangeTone
import com.macrobase.app.feature.weight.weightChartDescription
import com.macrobase.app.feature.weight.weightChartScale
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

    private val day0 = LocalDate.of(2026, 11, 1)
    private val today = LocalDate.of(2026, 12, 12)

    private fun entry(daysIn: Long, kg: Double) = WeightEntry(date = day0.plusDays(daysIn), weightKg = kg)

    /** 80, 79 and 78 kg a week apart, with a goal of 75 kg: a trend of 80, 79.9 and 79.71. */
    private val falling = weightSummary(listOf(entry(14, 78.0), entry(0, 80.0), entry(7, 79.0)), goalKg = 75.0, today = today)

    // ----- The figures behind the tiles

    @Test
    fun theTilesDescribeTheTrendFromTheFirstWeighInToNow() {
        assertEquals(80.0, falling.startKg!!, 1e-9)
        assertEquals(79.71, falling.currentKg!!, 1e-9)
        assertEquals(-0.29, falling.changeKg!!, 1e-9)
        assertEquals(-0.3625, falling.changePercent!!, 1e-9)
        assertEquals(-0.145, falling.paceKgPerWeek!!, 1e-9)
        // 4.71 kg at 0.145 kg a week: 227.4 days
        assertEquals(today.plusDays(227), falling.projection)
        assertEquals(WeightChangeTone.TOWARD_GOAL, weightChangeTone(falling.startKg, falling.currentKg, falling.goalKg))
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
        assertEquals("0.4%", weightChangePercentText(falling.changePercent))
        assertEquals("", weightChangePercentText(null))
        assertEquals("a week", weightPaceNote(-0.4))
        // "Steady" and no pace carry no note
        assertEquals("", weightPaceNote(0.04))
        assertEquals("", weightPaceNote(null))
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

    @Test
    fun theChartIsDescribedInOneLine() {
        assertEquals(
            "Weight, 3 weigh-ins from 1 Nov to 15 Nov, trend 79.7 kg, -0.1 kg a week, goal 75.0 kg",
            weightChartDescription(falling, isImperial = false)
        )
        assertEquals(
            "Weight, 1 weigh-in on 1 Nov, 80.0 kg",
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
