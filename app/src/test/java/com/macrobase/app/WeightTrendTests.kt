package com.macrobase.app

import com.macrobase.app.feature.weight.WEIGHT_PACE_MAX_WINDOW_DAYS
import com.macrobase.app.feature.weight.WEIGHT_PACE_WINDOW_DAYS
import com.macrobase.app.feature.weight.weightPaceNote
import com.macrobase.app.feature.weight.weightPaceWindowDays
import java.time.LocalTime
import org.junit.Before
import org.junit.After
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import com.macrobase.app.testutil.MutableTestClock
import com.macrobase.app.domain.usecase.DeleteWeightEntryUseCase
import com.macrobase.app.domain.usecase.AddWeightEntryUseCase
import com.macrobase.app.domain.usecase.GetWeightForDateUseCase
import com.macrobase.app.domain.usecase.GetWeightHistoryUseCase
import com.macrobase.app.feature.weight.WeightViewModel
import com.macrobase.app.feature.weight.WeightSummary
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_START
import com.macrobase.app.feature.weight.WeightPace
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.feature.weight.WeightTrendPoint
import com.macrobase.app.feature.weight.dateRange
import com.macrobase.app.feature.weight.studentT95
import com.macrobase.app.feature.weight.weeklyPaceKg
import com.macrobase.app.feature.weight.weightPaceText
import com.macrobase.app.feature.weight.weightPaceValue
import com.macrobase.app.feature.weight.weightProjectionDate
import com.macrobase.app.feature.weight.weightProjectionText
import com.macrobase.app.feature.weight.weightSummary
import com.macrobase.app.feature.weight.weightTrend
import com.macrobase.app.feature.weight.weightTrendStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/**
 * The trend weight, its weekly pace, the projected day and the pace's words (Phase 5, step 5.2,
 * corrected for people who weigh in once a week or less: the trend steps by the days between
 * weigh-ins, the pace is the weigh-ins' own slope over the last 28 days, and the projection is made
 * only for a range that ends today with recent weigh-ins).
 */
class WeightTrendTests {

    private val today = LocalDate.of(2026, 12, 12)

    /** A weigh-in [daysAgo] days before [today]. */
    private fun entry(daysAgo: Long, kg: Double) = WeightEntry(date = today.minusDays(daysAgo), weightKg = kg)

    /**
     * Weigh-ins every [every] days from [fromDaysAgo] up to [toDaysAgo] days before [today], on a
     * straight line from [startKg] moving [kgPerWeek] a week.
     */
    private fun line(fromDaysAgo: Long, toDaysAgo: Long, every: Long, startKg: Double, kgPerWeek: Double): List<WeightEntry> =
        (fromDaysAgo downTo toDaysAgo step every).map { daysAgo ->
            entry(daysAgo, startKg + kgPerWeek / 7.0 * (fromDaysAgo - daysAgo))
        }

    /** A weekly weigher losing 0.5 kg a week from 90 kg for 4 weeks, the last weigh-in yesterday (the reviewer's case). */
    private val weeklyLoser = line(fromDaysAgo = 29, toDaysAgo = 1, every = 7, startKg = 90.0, kgPerWeek = -0.5)

    // ----- The trend

    @Test
    fun theTrendStartsAtTheFirstWeighInAndMovesATenthOfTheGapEachDay() {
        val points = weightTrend(listOf(entry(2, 80.0), entry(1, 81.0), entry(0, 79.0)))

        assertEquals(listOf(80.0, 80.1, 79.99), points.map { Math.round(it.trendKg * 1000) / 1000.0 })
        assertEquals(listOf(80.0, 81.0, 79.0), points.map { it.weightKg })
    }

    @Test
    fun aWeighInAfterAGapMovesTheTrendAsFarAsThatManyDailyWeighIns() {
        assertEquals(0.1, weightTrendStep(1), 1e-12)
        assertEquals(1.0 - Math.pow(0.9, 7.0), weightTrendStep(7), 1e-12)

        val weekLater = weightTrend(listOf(entry(7, 80.0), entry(0, 90.0)))
        val everyDay = weightTrend(listOf(entry(7, 80.0)) + (6L downTo 0L).map { entry(it, 90.0) })

        assertEquals(85.217031, weekLater.last().trendKg, 1e-6)
        assertEquals(everyDay.last().trendKg, weekLater.last().trendKg, 1e-9)
    }

    // Weighing once a week, the trend used to sit 4.5 kg behind the scale after a year of loss
    @Test
    fun aWeeklyWeighersTrendStaysCloseToTheScale() {
        val year = line(fromDaysAgo = 364, toDaysAgo = 0, every = 7, startKg = 90.0, kgPerWeek = -0.5)
        val last = weightTrend(year).last()

        assertTrue("lags by ${last.trendKg - last.weightKg}", last.trendKg - last.weightKg in 0.0..0.5)
    }

    @Test
    fun oneValuePerWeighInDayOldestFirstWithSeveralOnADayAveraged() {
        val points = weightTrend(listOf(entry(0, 81.0), entry(1, 80.0), entry(0, 83.0)))

        assertEquals(listOf(today.minusDays(1), today), points.map { it.date })
        assertEquals(82.0, points[1].weightKg, 1e-9)
        assertEquals(80.2, points[1].trendKg, 1e-9)
    }

    @Test
    fun oneWeighInIsItsOwnTrendAndNoneGivesNone() {
        assertEquals(listOf(WeightTrendPoint(today, 72.5, 72.5)), weightTrend(listOf(entry(0, 72.5))))
        assertTrue(weightTrend(emptyList()).isEmpty())
    }

    // ----- The weekly pace

    @Test
    fun thePaceIsTheWeighInsSlopeNotTheTrendsWhichLagsBehind() {
        val pace = weeklyPaceKg(weightTrend(weeklyLoser), today)!!

        assertEquals(-0.5, pace.kgPerWeek, 1e-9)
        assertFalse(pace.isSteady)
    }

    // On "All time", a year of loss and then 13 weeks of regain must read as the regain
    @Test
    fun thePaceCoversOnlyTheLast28DaysToTheRangesEnd() {
        val loss = line(fromDaysAgo = 454, toDaysAgo = 91, every = 1, startKg = 90.0, kgPerWeek = -0.5)
        val regain = line(fromDaysAgo = 90, toDaysAgo = 0, every = 1, startKg = loss.last().weightKg + 0.25 / 7.0, kgPerWeek = 0.25)
        val points = weightTrend(loss + regain)
        val pace = weeklyPaceKg(points, today)!!

        assertEquals(0.25, pace.kgPerWeek, 1e-6)
        assertFalse(pace.isSteady)
        // Ending a year ago, the same weigh-ins give that time's loss
        assertEquals(-0.5, weeklyPaceKg(points, today.minusDays(200))!!.kgPerWeek, 1e-6)
    }

    @Test
    fun noPaceWithOneWeighInOrAllOnOneDay() {
        assertNull(weeklyPaceKg(weightTrend(listOf(entry(0, 80.0))), today))
        assertNull(weeklyPaceKg(weightTrend(listOf(entry(0, 80.0), entry(0, 79.0), entry(0, 78.5))), today))
        assertNull(weeklyPaceKg(emptyList(), today))
    }

    @Test
    fun noPaceUnderSevenDaysFromTheFirstWeighInToTheLastInTheWindow() {
        assertNull(weeklyPaceKg(weightTrend(listOf(entry(6, 80.0), entry(0, 79.0))), today))
        assertEquals(-1.0, weeklyPaceKg(weightTrend(listOf(entry(7, 80.0), entry(0, 79.0))), today)!!.kgPerWeek, 1e-9)
        // A weigh-in 28 days back was outside the window; with only one weigh-in in the 28 days the
        // window now reaches back to it (5 weeks), and two weigh-ins are "Not clear yet" (review of 8d2c60b, items 7, 8)
        val monthly = weeklyPaceKg(weightTrend(listOf(entry(28, 80.0), entry(0, 79.0))), today)!!
        assertEquals(35L, monthly.windowDays)
        assertTrue(monthly.isUnclear)
        // No weigh-in at all in the 28 days: no pace, however many there were before
        assertNull(weeklyPaceKg(weightTrend(listOf(entry(60, 80.0), entry(45, 79.5), entry(30, 79.0))), today))
    }

    @Test
    fun underFiveHundredthsOfAKilogramAWeekIsSteady() {
        val pace = weeklyPaceKg(weightTrend(listOf(entry(7, 80.0), entry(0, 79.96))), today)!!

        assertEquals(-0.04, pace.kgPerWeek, 1e-9)
        assertTrue(pace.isSteady)
    }

    // A flat 80 kg with one heavy first morning: a slope of 0.05 kg a week, but no more than the swing.
    // It read "Steady"; only a pace under 0.05 kg a week does now, and this one is not clear yet
    @Test
    fun aSlopeWithinItsSwingIsNotClearYet() {
        val flat = listOf(entry(27, 81.0)) + (26L downTo 0L).map { entry(it, 80.0) }
        val pace = weeklyPaceKg(weightTrend(flat), today)!!

        assertTrue(abs(pace.kgPerWeek) > 0.05)
        assertFalse(pace.isSteady)
        assertTrue(pace.isUnclear)
        assertNull(weightProjectionDate(weightTrend(flat), pace, goalKg = 75.0, end = today, today = today))
        val summary = weightSummary(flat, 75.0, today)
        assertEquals("Not clear yet", weightPaceText(summary.paceKgPerWeek!!, false, summary.pace!!.isSteady, summary.pace!!.isUnclear))
        assertEquals("Not clear", weightPaceValue(summary.paceKgPerWeek!!, false, summary.pace!!.isSteady, summary.pace!!.isUnclear))
    }

    @Test
    fun theSwingIsJudgedByStudentsTForTheWeighInsCount() {
        assertEquals(12.706, studentT95(1), 0.0)
        assertEquals(4.303, studentT95(2), 0.0)
        assertEquals(3.182, studentT95(3), 0.0)
        assertEquals(2.776, studentT95(4), 0.0)
        assertEquals(2.571, studentT95(5), 0.0)
        assertEquals(2.056, studentT95(26), 0.0)
        assertEquals(1.96, studentT95(31), 0.0)
        assertEquals(Double.POSITIVE_INFINITY, studentT95(0), 0.0)
        // Fewer weigh-ins need a larger slope, never a smaller one
        assertTrue((1..40).zipWithNext().all { (a, b) -> studentT95(a) >= studentT95(b) })
    }

    // Four weekly weigh-ins 0.4 kg a week down with a bump: 2.6 standard errors from flat, which the
    // old fixed 2 counted as a pace and projected a day from; with 2 degrees of freedom it takes 4.3
    @Test
    fun fourWeeklyWeighInsNeedStudentsTNotTwoStandardErrors() {
        val weekly = listOf(entry(21, 80.0), entry(14, 79.4), entry(7, 79.6), entry(0, 78.6))
        val summary = weightSummary(weekly, goalKg = 75.0, today = today)

        assertEquals(-0.4, summary.paceKgPerWeek!!, 1e-9)
        assertTrue(summary.pace!!.isUnclear)
        assertNull(summary.projection)
    }

    // A noisy flat line with a slope under 0.05 kg a week is steady, not unclear
    @Test
    fun onlyAPaceUnderFiveHundredthsOfAKilogramReadsSteady() {
        val flat = listOf(entry(21, 80.0), entry(14, 79.97), entry(7, 80.02), entry(0, 79.99))
        val pace = weeklyPaceKg(weightTrend(flat), today)!!

        assertTrue(pace.isSteady)
        assertFalse(pace.isUnclear)
        assertEquals("Steady", weightPaceText(pace.kgPerWeek, false, pace.isSteady, pace.isUnclear))
    }

    // Two weigh-ins read a confident pace while three read "Not clear yet": a fortnightly weigher
    // always had two in the window and saw the scale's swing as a trend (review of 8d2c60b, item 7)
    @Test
    fun withTwoWeighInsAPaceIsNotClearUnlessItIsSteady() {
        val pace = weeklyPaceKg(weightTrend(listOf(entry(7, 80.0), entry(0, 79.0))), today)!!

        assertEquals(-1.0, pace.kgPerWeek, 1e-9)
        assertFalse(pace.isSteady)
        assertTrue(pace.isUnclear)
        // Too small to count is still "Steady", not "Not clear"
        val flat = weeklyPaceKg(weightTrend(listOf(entry(7, 80.0), entry(0, 79.98))), today)!!
        assertTrue(flat.isSteady)
        assertFalse(flat.isUnclear)
    }

    // Two weigh-ins always lie on a line: their slope is not clear, and no day is projected from it
    @Test
    fun twoWeighInsGiveAnUnclearPaceAndNoProjection() {
        val two = listOf(entry(14, 80.0), entry(0, 79.0))
        val summary = weightSummary(two, goalKg = 75.0, today = today)

        assertEquals(-0.5, summary.paceKgPerWeek!!, 1e-9)
        assertTrue(summary.pace!!.isUnclear)
        assertNull(summary.projection)
        // A third on the same line is clear and projects
        assertNotNull(weightSummary(two + entry(7, 79.5), goalKg = 75.0, today = today).projection)
    }

    // ----- The pace's window reaches back for weekly weighers (review of 8d2c60b, item 8)

    // A weekly weigher has 4 or 5 weigh-ins in 28 days; a real 0.5 kg a week loss read "Not clear"
    // most of the time. Fewer than 6 in 28 days: the window reaches back whole weeks until it has 6
    @Test
    fun aWeeklyWeighersWindowReachesBackToSixWeighIns() {
        // About 0.5 kg a week with the scale's swing: the last four alone cannot tell
        val weekly = listOf(entry(42, 85.6), entry(35, 85.0), entry(28, 84.7), entry(21, 84.5), entry(14, 83.2), entry(7, 83.3), entry(0, 82.4))
        val points = weightTrend(weekly)

        // The 6th weigh-in back is 35 days ago: 36 days, so 6 whole weeks
        assertEquals(42L, weightPaceWindowDays(points, today))
        val pace = weeklyPaceKg(points, today)!!
        assertEquals(42L, pace.windowDays)
        assertTrue(pace.isWidened)
        assertTrue(pace.isClear)
        assertEquals(-0.53, pace.kgPerWeek, 0.01)
        assertEquals("a week, over 6 weeks", weightPaceNote(pace.kgPerWeek, pace.isSteady, pace.isUnclear, pace.windowDays))
    }

    @Test
    fun aWindowWithSixWeighInsStaysAtTwentyEightDaysAndSaysNothingMore() {
        val everyFourDays = line(fromDaysAgo = 80, toDaysAgo = 0, every = 4, startKg = 90.0, kgPerWeek = -0.5)
        val pace = weeklyPaceKg(weightTrend(everyFourDays), today)!!

        assertEquals(WEIGHT_PACE_WINDOW_DAYS, pace.windowDays)
        assertFalse(pace.isWidened)
        assertEquals("a week", weightPaceNote(pace.kgPerWeek, pace.isSteady, pace.isUnclear, pace.windowDays))
    }

    @Test
    fun theWindowNeverReachesPastTwelveWeeks() {
        // Every 20 days: 5 weigh-ins in 12 weeks, the oldest 80 days back: all 12 weeks, and no further
        val everyTwentyDays = line(fromDaysAgo = 300, toDaysAgo = 0, every = 20, startKg = 90.0, kgPerWeek = -0.5)
        assertEquals(WEIGHT_PACE_MAX_WINDOW_DAYS, weightPaceWindowDays(weightTrend(everyTwentyDays), today))
        // Monthly: back to the oldest weigh-in within 12 weeks, 60 days back, so 9 weeks
        val monthly = line(fromDaysAgo = 300, toDaysAgo = 0, every = 30, startKg = 90.0, kgPerWeek = -0.5)
        assertEquals(63L, weightPaceWindowDays(weightTrend(monthly), today))
        // Fortnightly: 6 weigh-ins span 70 days, so 11 weeks
        val fortnightly = line(fromDaysAgo = 140, toDaysAgo = 0, every = 14, startKg = 90.0, kgPerWeek = -0.5)
        assertEquals(77L, weightPaceWindowDays(weightTrend(fortnightly), today))
        // Fewer than 6 weigh-ins in all: back to the oldest
        val three = listOf(entry(40, 80.0), entry(20, 79.5), entry(0, 79.0))
        assertEquals(42L, weightPaceWindowDays(weightTrend(three), today))
        // "Not clear" over a widened window says which weeks it judged
        assertEquals("over 12 weeks", weightPaceNote(-0.4, steady = false, unclear = true, windowDays = 84L))
        assertEquals("", weightPaceNote(null, windowDays = 84L))
    }

    // The weeks before the last 28 days only help to read them. They used to overrule them: someone
    // gaining for three weeks read "-0.5 kg a week" with a goal date, from the loss before
    @Test
    fun aGainAfterALossReadsAsTheGainWithNoGoalDate() {
        val regained = listOf(entry(77, 86.0), entry(63, 84.0), entry(49, 82.0), entry(20, 80.0), entry(10, 80.5), entry(0, 81.0))
        val summary = weightSummary(regained, goalKg = 78.0, today = today)

        assertTrue(summary.paceKgPerWeek!! > 0.3)
        assertTrue(summary.pace!!.isClear)
        assertFalse(summary.pace!!.isWidened)
        assertNull(summary.projection)
    }

    @Test
    fun aWeightThatHasStoppedMovingReadsSteadyWithNoGoalDate() {
        val stopped = listOf(entry(56, 83.0), entry(49, 82.0), entry(42, 81.0), entry(20, 80.0), entry(10, 80.0), entry(0, 80.0))
        val summary = weightSummary(stopped, goalKg = 78.0, today = today)

        assertTrue(summary.pace!!.isSteady)
        assertNull(summary.projection)
        // Every week, and flat for the last four
        val weekly = listOf(entry(35, 80.8), entry(28, 80.2), entry(21, 80.0), entry(14, 80.0), entry(7, 80.0), entry(0, 80.0))
        assertTrue(weeklyPaceKg(weightTrend(weekly), today)!!.isSteady)
    }

    // The last 28 days lean the other way, too little to be clear: the loss before is not the pace now
    @Test
    fun aPaceFromFurtherBackThatTheLastWeeksContradictIsNotClear() {
        val turning = listOf(entry(70, 90.0), entry(56, 88.0), entry(42, 86.0), entry(21, 84.0), entry(10, 85.2), entry(0, 84.4))
        val summary = weightSummary(turning, goalKg = 80.0, today = today)

        assertTrue(summary.pace!!.isUnclear)
        assertTrue(summary.pace!!.isWidened)
        assertNull(summary.projection)
    }

    // Slowed to a fifth: still down, but the pace of the weeks before it is gone
    @Test
    fun aLossThatHasNearlyStoppedIsNotGivenItsOldPace() {
        val slowed = listOf(entry(35, 82.0), entry(28, 81.0), entry(21, 80.0), entry(14, 80.1), entry(7, 79.7), entry(0, 79.8))
        val summary = weightSummary(slowed, goalKg = 78.0, today = today)

        assertTrue(summary.pace!!.isUnclear)
        assertNull(summary.projection)
    }

    // Two weigh-ins in four weeks say too little to take ten weeks of steady loss back
    @Test
    fun twoRecentWeighInsDoNotContradictAFortnightlyWeighersPace() {
        val fortnightly = listOf(entry(70, 85.0), entry(56, 84.0), entry(42, 83.0), entry(28, 82.0), entry(14, 81.0), entry(0, 81.1))
        val pace = weeklyPaceKg(weightTrend(fortnightly), today)!!

        assertTrue(pace.isClear)
        assertTrue(pace.kgPerWeek < -0.3)
    }

    // ----- The projected day, on real trend output

    @Test
    fun aWeeklyLoserGetsADayCountedFromTodayAtTheRealPace() {
        val summary = weightSummary(weeklyLoser, goalKg = 80.0, today = today, from = today.minusDays(29), to = today)

        // 8.43 kg from the trend at 0.5 kg a week is 118.08 days from yesterday's weigh-in: 117.08
        // from today, rounded up to 118
        assertEquals(88.434409, summary.currentKg!!, 1e-6)
        assertEquals(today.plusDays(118), summary.projection)
        assertEquals(LocalDate.of(2027, 4, 9), summary.projection)
    }

    // The reviewer's case: 0.3 kg to go at 0.5 kg a week, last weighed 6 days ago, said "around 10 Dec"
    // on 12 Dec. At that pace the trend got there 1.8 days ago: never a day gone by, tomorrow at the soonest
    @Test
    fun aDayIsCountedFromTodaySoItIsNeverOneThatHasPassed() {
        val points = listOf(
            WeightTrendPoint(today.minusDays(20), 81.0, 80.6),
            WeightTrendPoint(today.minusDays(13), 80.6, 80.45),
            WeightTrendPoint(today.minusDays(6), 80.3, 80.3)
        )

        val day = weightProjectionDate(points, WeightPace(-0.5, isSteady = false), goalKg = 80.0, end = today, today = today)

        // 0.3 / 0.5 weeks is 4.2 days after the weigh-in 6 days ago
        assertEquals(LocalDate.of(2026, 12, 13), day)
    }

    // It was hidden; a fresh weigh-in a fraction of a day from the goal now reads tomorrow, never today
    @Test
    fun aDayThatWouldRoundToTodayIsTomorrow() {
        val points = listOf(
            WeightTrendPoint(today.minusDays(20), 81.0, 80.5),
            WeightTrendPoint(today.minusDays(10), 80.5, 80.3),
            WeightTrendPoint(today, 80.06, 80.06)
        )

        // 0.06 kg at 2 kg a week is a fifth of a day
        assertEquals(LocalDate.of(2026, 12, 13), weightProjectionDate(points, WeightPace(-2.0, isSteady = false), goalKg = 80.0, end = today, today = today))
    }

    @Test
    fun theProjectionIsNeverTodayOrADayBefore() {
        for (daysAgo in 0L..13L) {
            for (distance in listOf(0.06, 0.1, 0.3, 0.6, 1.0, 2.5)) {
                val last = 80.0 + distance
                val points = listOf(
                    WeightTrendPoint(today.minusDays(daysAgo + 14), last + 1.0, last + 0.5),
                    WeightTrendPoint(today.minusDays(daysAgo + 7), last + 0.5, last + 0.2),
                    WeightTrendPoint(today.minusDays(daysAgo), last + 0.1, last)
                )
                val day = weightProjectionDate(points, WeightPace(-0.5, isSteady = false), goalKg = 80.0, end = today, today = today)

                assertNotNull("$daysAgo days ago, $distance kg", day)
                assertTrue("$daysAgo days ago, $distance kg: $day", day!!.isAfter(today))
            }
        }
    }

    @Test
    fun aRisingTrendTowardAHigherGoalProjectsTheDayItArrives() {
        val bulking = line(fromDaysAgo = 28, toDaysAgo = 0, every = 7, startKg = 70.0, kgPerWeek = 0.25)
        val summary = weightSummary(bulking, goalKg = 75.0, today = today)

        assertEquals(0.25, summary.paceKgPerWeek!!, 1e-9)
        // 4.22 kg from the trend at 0.25 kg a week: 118.08 days from today's weigh-in, rounded up
        assertEquals(LocalDate.of(2027, 4, 10), summary.projection)
    }

    // The trend lags the scale: a weigh-in already at the goal would still get a day some way off
    @Test
    fun noProjectionOnceTheLastWeighInIsAtOrPastTheGoal() {
        fun points(lastKg: Double) = listOf(
            WeightTrendPoint(today.minusDays(20), 81.0, 81.0),
            WeightTrendPoint(today.minusDays(10), 80.5, 80.7),
            WeightTrendPoint(today, lastKg, 80.3)
        )
        val pace = WeightPace(-0.5, isSteady = false)

        assertNull(weightProjectionDate(points(79.9), pace, goalKg = 80.0, end = today, today = today))
        assertNull(weightProjectionDate(points(80.0), pace, goalKg = 80.0, end = today, today = today))
        // Still above it: a day
        assertNotNull(weightProjectionDate(points(80.2), pace, goalKg = 80.0, end = today, today = today))
    }

    @Test
    fun noProjectionWithoutAGoalWeight() {
        assertNull(weightSummary(weeklyLoser, goalKg = null, today = today).projection)
        assertNull(weightSummary(weeklyLoser, goalKg = 0.0, today = today).projection)
    }

    @Test
    fun noProjectionWhileThePaceMovesAwayFromTheGoal() {
        val loss = line(fromDaysAgo = 454, toDaysAgo = 91, every = 1, startKg = 90.0, kgPerWeek = -0.5)
        val regain = line(fromDaysAgo = 90, toDaysAgo = 0, every = 1, startKg = loss.last().weightKg + 0.25 / 7.0, kgPerWeek = 0.25)
        val (from, to) = WeightTimeInterval.ALL_TIME.dateRange(today, today, today)
        val allTime = weightSummary(loss + regain, goalKg = 60.0, today = today, from = from, to = to)

        assertTrue(allTime.paceKgPerWeek!! > 0.0)
        assertNull(allTime.projection)
    }

    @Test
    fun noProjectionOnceTheTrendHasReachedTheGoal() {
        val points = weightTrend(weeklyLoser)
        val pace = weeklyPaceKg(points, today)

        assertNull(weightProjectionDate(points, pace, goalKg = points.last().trendKg + 0.02, end = today, today = today))
        // Past it and still falling: further from it each week
        assertNull(weightProjectionDate(points, pace, goalKg = 89.0, end = today, today = today))
    }

    @Test
    fun noProjectionUnderFourteenDaysOfWeighInsInThePacesWindow() {
        val short = line(fromDaysAgo = 13, toDaysAgo = 0, every = 1, startKg = 90.0, kgPerWeek = -0.5)
        val enough = line(fromDaysAgo = 14, toDaysAgo = 0, every = 1, startKg = 90.0, kgPerWeek = -0.5)

        assertNotNull(weightSummary(short, 80.0, today).paceKgPerWeek)
        assertNull(weightSummary(short, 80.0, today).projection)
        assertNotNull(weightSummary(enough, 80.0, today).projection)
    }

    // The date picker takes any day: a range ending in 10 days held its pace to 18 of its 28 days
    // (the days to come hold no weigh-ins) and still projected a day
    @Test
    fun aRangeEndingAfterTodayProjectsNothingAndKeepsTheFullPaceWindow() {
        val daily = line(fromDaysAgo = 60, toDaysAgo = 0, every = 1, startKg = 90.0, kgPerWeek = -0.5)
        val endsToday = weightSummary(daily, goalKg = 80.0, today = today, from = today.minusDays(29), to = today)
        val endsLater = weightSummary(daily, goalKg = 80.0, today = today, from = today.minusDays(29), to = today.plusDays(10))

        assertNotNull(endsToday.projection)
        assertNull(endsLater.projection)
        assertEquals(endsToday.pace, endsLater.pace)
        assertEquals(weeklyPaceKg(weightTrend(daily), today), endsLater.pace)
    }

    // A custom range that ended in the past: its pace says nothing about the days to come
    @Test
    fun noProjectionForARangeThatEndedBeforeToday() {
        val tomorrow = today.plusDays(1)
        val endedYesterday = weightSummary(weeklyLoser, goalKg = 80.0, today = tomorrow, from = today.minusDays(29), to = today)

        assertNotNull(endedYesterday.paceKgPerWeek)
        assertNull(endedYesterday.projection)
    }

    @Test
    fun noProjectionWhenTheLastWeighInIsOlderThanTwoWeeks() {
        val daily = line(fromDaysAgo = 60, toDaysAgo = 15, every = 1, startKg = 90.0, kgPerWeek = -0.5)

        assertNull(weightSummary(daily, goalKg = 80.0, today = today).projection)
        // The same weigh-ins seen on the day of the last one do project
        assertNotNull(weightSummary(daily, goalKg = 80.0, today = today.minusDays(15)).projection)
    }

    @Test
    fun noProjectionMoreThanTwoYearsAway() {
        val slow = line(fromDaysAgo = 28, toDaysAgo = 0, every = 1, startKg = 90.0, kgPerWeek = -0.06)

        assertNotNull(weeklyPaceKg(weightTrend(slow), today))
        assertNull(weightSummary(slow, goalKg = 70.0, today = today).projection)
    }

    @Test
    fun noProjectionWithoutWeighIns() {
        assertNull(weightProjectionDate(emptyList(), WeightPace(-0.5, false), 75.0, today, today))
    }

    @Test
    fun theProjectionReadsAsAnEstimate() {
        val march = LocalDate.of(2027, 3, 1)

        assertEquals("At this pace: around 14 Mar", weightProjectionText(LocalDate.of(2027, 3, 14), march))
        // A day in another year names its year
        assertEquals("At this pace: around 20 Feb 2027", weightProjectionText(LocalDate.of(2027, 2, 20), today))
    }

    // ----- The trend is one number, whatever the range

    @Test
    fun theTrendIsTheSameOnEveryRangeChipOnTheSameDay() {
        val history = line(fromDaysAgo = 400, toDaysAgo = 1, every = 7, startKg = 95.0, kgPerWeek = -0.4)
        val chips = listOf(
            WeightTimeInterval.LAST_30_DAYS, WeightTimeInterval.LAST_3_MONTHS, WeightTimeInterval.LAST_6_MONTHS,
            WeightTimeInterval.ONE_YEAR, WeightTimeInterval.ALL_TIME
        )
        val trends = chips.map { chip ->
            val (from, to) = chip.dateRange(today, today, today)
            weightSummary(history, goalKg = 80.0, today = today, from = from, to = to).currentKg!!
        }

        assertEquals(weightTrend(history).last().trendKg, trends.first(), 1e-9)
        assertTrue(trends.toString(), trends.all { it == trends.first() })
    }

    @Test
    fun theChangeRunsFromTheTrendOnTheRangesFirstDayToItsLast() {
        val history = line(fromDaysAgo = 400, toDaysAgo = 1, every = 7, startKg = 95.0, kgPerWeek = -0.5)
        // Weigh-ins 29 and 22 days back: the range's first day, 27 days back, has none
        val from = today.minusDays(27)
        val summary = weightSummary(history, goalKg = 80.0, today = today, from = from, to = today)
        val trend = weightTrend(history)

        // The range's first day has no weigh-in: the trend on it is carried from the one before
        assertEquals(trend.last { !it.date.isAfter(from) }.trendKg, summary.startKg!!, 1e-9)
        assertEquals(trend.last().trendKg, summary.currentKg!!, 1e-9)
        // About 4 weeks at 0.5 kg a week, as the scale says; the old trend read -0.45 here
        assertEquals(-2.0, summary.changeKg!!, 1e-6)
    }

    // One weigh-in two years back carried 90 kg into a range whose weigh-ins all read 80.0: Change -10 kg
    @Test
    fun aWeighInLongBeforeTheRangeDoesNotSetItsStart() {
        val history = listOf(entry(730, 90.0), entry(20, 80.0), entry(10, 80.0), entry(0, 80.0))
        val (from, to) = WeightTimeInterval.LAST_30_DAYS.dateRange(today, today, today)
        val summary = weightSummary(history, goalKg = 75.0, today = today, from = from, to = to)

        assertEquals(80.0, summary.startKg!!, 1e-6)
        assertEquals(0.0, summary.changeKg!!, 1e-6)
    }

    @Test
    fun aWeighInUpTo28DaysBeforeTheRangeStillCarriesItsStart() {
        val from = today.minusDays(29)

        // 28 days before the range's first day: carried
        val carried = weightSummary(listOf(entry(57, 82.0), entry(20, 80.0), entry(0, 80.0)), 75.0, today, from = from, to = today)
        assertEquals(82.0, carried.startKg!!, 1e-9)
        // 29 days before it: the range starts from its own first weigh-in
        val tooOld = listOf(entry(58, 82.0), entry(20, 80.0), entry(0, 80.0))
        assertEquals(weightTrend(tooOld)[1].trendKg, weightSummary(tooOld, 75.0, today, from = from, to = today).startKg!!, 1e-9)
    }

    @Test
    fun whenTheFirstWeighInIsInsideTheRangeTheChangeStartsThere() {
        val summary = weightSummary(weeklyLoser, goalKg = 80.0, today = today, from = today.minusDays(89), to = today)

        assertEquals(90.0, summary.startKg!!, 1e-9)
        assertEquals(88.434409 - 90.0, summary.changeKg!!, 1e-6)
        assertEquals(88.0, summary.lastWeighInKg!!, 1e-9)
    }

    @Test
    fun aRangeWithoutWeighInsHasNoChangeButKeepsTheTrend() {
        val older = line(fromDaysAgo = 120, toDaysAgo = 60, every = 7, startKg = 90.0, kgPerWeek = -0.5)
        val (from, to) = WeightTimeInterval.LAST_30_DAYS.dateRange(today, today, today)
        val summary = weightSummary(older, goalKg = 80.0, today = today, from = from, to = to)

        assertTrue(summary.trend.isEmpty())
        assertNull(summary.changeKg)
        assertEquals(weightTrend(older).last().trendKg, summary.currentKg!!, 1e-9)
        assertNull(summary.paceKgPerWeek)
        assertNull(summary.projection)
    }

    @Test
    fun weighInsAfterTheRangesEndAreLeftOut() {
        val history = line(fromDaysAgo = 60, toDaysAgo = 0, every = 1, startKg = 90.0, kgPerWeek = -0.5)
        val to = today.minusDays(30)
        val summary = weightSummary(history, goalKg = 80.0, today = today, from = today.minusDays(60), to = to)

        assertEquals(to, summary.trend.last().date)
        assertEquals(weightTrend(history.filter { !it.date.isAfter(to) }).last().trendKg, summary.currentKg!!, 1e-9)
        assertEquals(WEIGHT_HISTORY_START, WeightTimeInterval.ALL_TIME.dateRange(today, today, today).first)
    }

    // ----- The pace in words

    @Test
    fun thePaceReadsInTheUsersUnitWithOneDecimalAndItsSign() {
        assertEquals("-0.4 kg a week", weightPaceText(-0.4, isImperial = false))
        assertEquals("+0.3 lb a week", weightPaceText(UnitConversions.lbsToKg(0.3), isImperial = true))
        assertEquals("-0.4 kg", weightPaceValue(-0.4, isImperial = false))
        assertEquals("+1.1 lb", weightPaceValue(0.5, isImperial = true))
    }

    @Test
    fun underFiveHundredthsOfAKilogramAWeekIsSteadyInEitherUnit() {
        assertEquals("Steady", weightPaceText(0.049, isImperial = false))
        assertEquals("Steady", weightPaceText(-0.049, isImperial = false))
        // 0.04 kg is 0.09 lb, which would print as 0.1: still steady
        assertEquals("Steady", weightPaceText(0.04, isImperial = true))
        assertEquals("Steady", weightPaceValue(0.0, isImperial = true))
        assertEquals("+0.1 kg a week", weightPaceText(0.05, isImperial = false))
    }

    @Test
    fun aSteadyPaceReadsSteadyWhateverItsSize() {
        assertEquals("Steady", weightPaceText(-0.3, isImperial = false, steady = true))
        assertEquals("Steady", weightPaceValue(-0.3, isImperial = true, steady = true))
    }

    // It read "Steady" before; the tile reads "Not clear" over the note "yet"
    @Test
    fun aPaceWithinTheSwingReadsNotClearYet() {
        assertEquals("Not clear yet", weightPaceText(-0.3, isImperial = false, unclear = true))
        assertEquals("Not clear", weightPaceValue(-0.3, isImperial = true, unclear = true))
        // Under 0.05 kg a week it is steady, swing or not
        assertEquals("Steady", weightPaceText(0.04, isImperial = false, unclear = true))
    }

    @Test
    fun thePaceKeepsItsDecimalPointInEveryLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("-0.4 kg a week", weightPaceText(-0.4, isImperial = false))
        } finally {
            Locale.setDefault(before)
        }
    }
}

/** The Weight screen dates its first state, and the summary in it, by its own clock, not the phone's. */
@OptIn(ExperimentalCoroutinesApi::class)
class WeightSummaryClockTests {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theFirstStateIsDatedByTheViewModelsClock() {
        val day = LocalDate.of(2031, 3, 4)
        val weights = P2PhaseFourRankReplayTests.Weights(emptyList())
        val vm = WeightViewModel(
            GetWeightHistoryUseCase(weights),
            GetWeightForDateUseCase(weights),
            AddWeightEntryUseCase(weights),
            DeleteWeightEntryUseCase(weights),
            P2PhaseFourRankReplayTests.Prefs(),
            MutableTestClock(day, LocalTime.of(9, 0))
        )
        val first = vm.uiState.value

        assertEquals(day, first.summary.today)
        assertEquals(day, first.today)
        assertEquals(day, first.selectedDate)
        assertEquals(day, first.toDate)
    }

    @Test
    fun aSummaryNoFiguresReachedNamesNoDayOfThePhonesClock() {
        assertEquals(WEIGHT_HISTORY_START, WeightSummary().today)
    }
}
