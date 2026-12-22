package com.macrobase.app

import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.core.designsystem.components.SCRUB_TICK_INTERVAL_MS
import com.macrobase.app.core.designsystem.components.ScrubTickTravel
import com.macrobase.app.core.designsystem.components.ScrubTicks
import com.macrobase.app.core.designsystem.components.nearestIndexByX
import com.macrobase.app.core.designsystem.components.scrubReachedNewPoint
import com.macrobase.app.core.designsystem.components.scrubTickDue
import com.macrobase.app.domain.model.HeatmapCellData
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.statistics.calorieBarXs
import com.macrobase.app.feature.statistics.calorieSlotCenter
import com.macrobase.app.feature.statistics.caloriesChart
import com.macrobase.app.feature.weight.WeightGraphHelper
import com.macrobase.app.feature.weight.weightPointXs
import com.macrobase.app.feature.weight.weightTapPick
import com.macrobase.app.feature.weight.weightTapReach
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

    /** The day the bars below are read on: the same year as theirs. */
    private val barToday = LocalDate.of(2026, 12, 12)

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
        assertEquals(listOf("6 Dec", "1,850 kcal", "of 2,000"), calorieTooltipLines(bar(1849.6), weekly = false, today = barToday))
        // Today is still being logged
        assertEquals("500 kcal so far", calorieTooltipLines(bar(500.0, inProgress = true), weekly = false, today = barToday)[1])
        // No goal: no "of" line
        assertEquals(listOf("6 Dec", "1,850 kcal"), calorieTooltipLines(bar(1850.0, goal = 0.0), weekly = false, today = barToday))
    }

    @Test
    fun aWeeksTooltipGivesTheWeekAndItsDailyAverage() {
        assertEquals(listOf("Week of 6 Dec", "1,850 kcal a day", "of 2,000"), calorieTooltipLines(bar(1850.0, inProgress = true), weekly = true, today = barToday))
    }

    // ----- The ticks of a drag

    @Test
    fun aDragTicksOnlyAfterEightDpOfTravelAndFortyMillisecondsSinceTheLastTick() {
        assertTrue(scrubTickDue(travelPx = 8f, elapsedMs = 40L, minTravelPx = 8f))
        assertFalse(scrubTickDue(travelPx = 7.9f, elapsedMs = 400L, minTravelPx = 8f))
        assertFalse(scrubTickDue(travelPx = 80f, elapsedMs = 39L, minTravelPx = 8f))
        assertEquals(40L, SCRUB_TICK_INTERVAL_MS)
        assertEquals(8f, ScrubTickTravel.value, 0f)

        val ticks = ScrubTicks(minTravelPx = 8f)
        // The first new point of a drag always ticks
        assertTrue(ticks.tickAt(100f, nowMs = 1_000L))
        assertFalse(ticks.tickAt(105f, nowMs = 1_100L))
        assertFalse(ticks.tickAt(130f, nowMs = 1_020L))
        assertTrue(ticks.tickAt(130f, nowMs = 1_040L))
        // Back the other way counts as travel too
        assertTrue(ticks.tickAt(120f, nowMs = 1_100L))
        // A new drag starts afresh
        ticks.reset()
        assertTrue(ticks.tickAt(121f, nowMs = 1_101L))
    }

    // A year of daily weigh-ins: about 60 move events a second, each reaching a new weigh-in
    @Test
    fun aFingerAcrossAYearOfDailyPointsTicksAFewTimesASecondNotOnEveryMove() {
        val pointXs = List(365) { it * 300f / 364f }
        val ticks = ScrubTicks(minTravelPx = 8f)
        var picked: Int? = null
        var count = 0
        // One second, a move event every 16 ms, the finger crossing the 300 px chart
        for (event in 0..62) {
            val index = nearestIndexByX(event * 300f / 62f, pointXs)!!
            if (scrubReachedNewPoint(picked, index) && ticks.tickAt(pointXs[index], nowMs = event * 16L)) count++
            picked = index
        }

        // 40 ms apart at most 25 a second; before, all 63 events ticked
        assertTrue("$count ticks", count in 15..25)
    }

    // ----- A tap on the weight chart

    @Test
    fun aTapOnTheWeightChartPicksTheNearestWeighInByXWithinReach() {
        val xs = listOf(50f, 150f, 250f)
        // 300 px over 3 weigh-ins: half a share is 50 px
        val reach = weightTapReach(points = 3, plotWidth = 300f, minReach = 16f)

        assertEquals(50f, reach, 0.001f)
        assertEquals(1, weightTapPick(140f, xs, reach))
        assertEquals(2, weightTapPick(205f, xs, reach))
        // Past the last weigh-in by more than the reach: cleared
        assertNull(weightTapPick(301f, xs, reach))
        assertNull(weightTapPick(10f, emptyList(), reach))
        // A dense chart still gives a fingertip
        assertEquals(16f, weightTapReach(points = 365, plotWidth = 300f, minReach = 16f), 0.001f)
    }

    @Test
    fun theWeighInsPlacesComeFromTheLayoutAsTheChartDrawsThem() {
        val days = listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 11))
        val drawn = WeightGraphHelper.calculatePointOffsets(
            entries = days.map { WeightEntry(date = it, weightKg = 80.0) },
            weights = listOf(80.0, 80.0, 80.0),
            minW = 70.0,
            rangeW = 20.0,
            width = 320f,
            height = 200f,
            paddingLeft = 40f,
            paddingRight = 16f,
            paddingTop = 22f,
            paddingBottom = 24f
        )

        assertEquals(drawn.map { it.x }, weightPointXs(days, width = 320f, paddingLeft = 40f, paddingRight = 16f))
        // Before the chart has a width there is nothing to find
        assertTrue(weightPointXs(days, width = 0f, paddingLeft = 40f, paddingRight = 16f).isEmpty())
    }

    @Test
    fun theBarsPlacesComeFromTheLayoutAsTheChartDrawsThem() {
        val cell = { day: Int, kcal: Double ->
            val date = LocalDate.of(2026, 12, day)
            HeatmapCellData(
                date = date, dayOfWeek = date.dayOfWeek.value, caloriesLogged = kcal, dailyGoalCalories = 2000.0,
                percentageOfGoal = 0, category = PerformanceCategory.OPTIMAL_TARGET, isEligible = kcal > 0.0, isFuture = false
            )
        }
        val chart = caloriesChart(listOf(cell(9, 1900.0), cell(10, 0.0), cell(11, 2100.0)), weekly = false, today = LocalDate.of(2026, 12, 12))

        assertEquals(
            listOf(calorieSlotCenter(0, 3, 34f, 264f), calorieSlotCenter(2, 3, 34f, 264f)),
            calorieBarXs(chart, width = 300f, paddingLeft = 34f, paddingRight = 2f)
        )
        assertTrue(calorieBarXs(chart, width = 0f, paddingLeft = 34f, paddingRight = 2f).isEmpty())
    }

    // ----- Where the picks are kept

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    // That a pick kept above a list outlives the chart scrolling out of it and back is proven frame
    // by frame in ChartPickFrameTests; the screens themselves cannot be hosted there (their text
    // needs the app's font), so where each screen keeps its pick is read from its source.
    @Test
    fun eachScreenKeepsItsPickAboveItsListByRange() {
        val weight = source("feature/weight/WeightScreen.kt")
        val stats = source("feature/statistics/StatisticsScreen.kt")

        val kept = weight.indexOf("var pickedWeighIn by rememberSaveable(page.fromDate, page.toDate) { mutableStateOf<Long?>(null) }")
        assertTrue(kept in 0 until weight.indexOf("LazyColumn("))
        assertTrue(stats.contains("var pickedWeighIn by rememberSaveable(uiState.weightFromDate, uiState.weightToDate) { mutableStateOf<Long?>(null) }"))
        assertTrue(stats.contains("var pickedCalorieBar by rememberSaveable(uiState.consistencyInterval) { mutableStateOf<Long?>(null) }"))
    }
}
