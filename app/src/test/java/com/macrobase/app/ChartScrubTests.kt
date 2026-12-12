package com.macrobase.app

import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.core.designsystem.components.scrubReachedNewPoint
import com.macrobase.app.core.designsystem.components.tapPickByX
import com.macrobase.app.feature.statistics.CalorieBar
import com.macrobase.app.feature.statistics.calorieTapReach
import com.macrobase.app.feature.statistics.calorieTooltipLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** A finger along the calories and weight charts (Phase 5, step 5.4). */
class ChartScrubTests {

    // ----- What a tap and a drag pick

    @Test
    fun aTapPicksThePointWithinReachAndATapAwayFromEveryPointClears() {
        val xs = listOf(100f, 200f, 400f)

        assertEquals(1, tapPickByX(210f, xs, reach = 16f))
        assertEquals(2, tapPickByX(384f, xs, reach = 16f))
        // Between two points, out of reach of both: cleared
        assertNull(tapPickByX(300f, xs, reach = 16f))
        assertNull(tapPickByX(10f, emptyList(), reach = 16f))
    }

    @Test
    fun aDragTicksOnEachNewPointAndNotOnThePointAlreadyPicked() {
        val day = LocalDate.of(2026, 12, 8)

        assertTrue(scrubReachedNewPoint(null, day))
        assertTrue(scrubReachedNewPoint(day, day.plusDays(1)))
        // A drag that starts on the picked point: no tick until it moves on
        assertFalse(scrubReachedNewPoint(day, day))
        assertFalse(scrubReachedNewPoint(day, null))
    }

    @Test
    fun aTapReachesHalfABarsSlotAndNeverLessThanAFingertip() {
        // 30 bars on 300 px: half a 10 px slot is under the 16 px minimum
        assertEquals(16f, calorieTapReach(30, 300f, minReach = 16f), 0.001f)
        // 4 bars on 300 px: half of 75
        assertEquals(37.5f, calorieTapReach(4, 300f, minReach = 16f), 0.001f)
    }

    // ----- The tooltip

    private fun bar(kcal: Double, goal: Double = 2000.0, inProgress: Boolean = false) = CalorieBar(
        slot = 0,
        start = LocalDate.of(2026, 12, 6),
        end = LocalDate.of(2026, 12, 12),
        calories = kcal,
        goal = goal,
        category = PerformanceCategory.OPTIMAL_TARGET,
        inProgress = inProgress,
        loggedDays = 1
    )

    @Test
    fun aDaysTooltipGivesTheDayItsKcalAndItsGoal() {
        assertEquals(listOf("6 Dec", "1,850 kcal", "of 2,000"), calorieTooltipLines(bar(1849.6), weekly = false))
        // Today is still being logged
        assertEquals("500 kcal so far", calorieTooltipLines(bar(500.0, inProgress = true), weekly = false)[1])
        // No goal: no "of" line
        assertEquals(listOf("6 Dec", "1,850 kcal"), calorieTooltipLines(bar(1850.0, goal = 0.0), weekly = false))
    }

    @Test
    fun aWeeksTooltipGivesTheWeekAndItsDailyAverage() {
        assertEquals(listOf("Week of 6 Dec", "1,850 kcal a day", "of 2,000"), calorieTooltipLines(bar(1850.0, inProgress = true), weekly = true))
    }

    // ----- Both charts, wired

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun bothChartsTakeAFingerTickAndReadTheirTooltip() {
        for (path in listOf("feature/statistics/CaloriesChart.kt", "feature/weight/WeightChart.kt")) {
            val chart = source(path)

            assertTrue(path, chart.contains(".chartScrub("))
            assertTrue(path, chart.contains("onTap = { tap ->"))
            assertTrue(path, chart.contains("if (scrubReachedNewPoint(pickedNow, "))
            assertTrue(path, chart.contains("haptics.tick()"))
            assertTrue(path, chart.contains("stateDescription = "))
            // Only the scrub reads the finger, so an up or down drag is left to the page
            assertFalse(path, chart.contains("detectTapGestures"))
            assertFalse(path, chart.contains("pointerInput("))
        }
        // A tap on the weight chart still finds its weigh-in within reach
        assertTrue(source("feature/weight/WeightChart.kt").contains("WeightGraphHelper.findNearestPointIndex(tap, pointOffsets, tapReach)"))
    }

    // The Weight graph's tapped point was lost when the graph scrolled out of the list and back
    @Test
    fun thePickIsKeptAboveTheListByTheRangeAndOutlivesScrolling() {
        val weight = source("feature/weight/WeightScreen.kt")
        val stats = source("feature/statistics/StatisticsScreen.kt")

        val kept = weight.indexOf("var pickedWeighIn by rememberSaveable(page.fromDate, page.toDate) { mutableStateOf<Long?>(null) }")
        assertTrue(kept in 0 until weight.indexOf("LazyColumn("))
        assertTrue(stats.contains("var pickedWeighIn by rememberSaveable(uiState.weightFromDate, uiState.weightToDate) { mutableStateOf<Long?>(null) }"))
        assertTrue(stats.contains("var pickedCalorieBar by rememberSaveable(uiState.consistencyInterval) { mutableStateOf<Long?>(null) }"))
    }
}
