package com.macrobase.app

import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_START
import com.macrobase.app.feature.weight.WeightPace
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.feature.weight.WeightTrendPoint
import com.macrobase.app.feature.weight.dateRange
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
        // A weigh-in 28 days back is outside the window: only the last one is left
        assertNull(weeklyPaceKg(weightTrend(listOf(entry(28, 80.0), entry(0, 79.0))), today))
    }

    @Test
    fun underFiveHundredthsOfAKilogramAWeekIsSteady() {
        val pace = weeklyPaceKg(weightTrend(listOf(entry(7, 80.0), entry(0, 79.96))), today)!!

        assertEquals(-0.04, pace.kgPerWeek, 1e-9)
        assertTrue(pace.isSteady)
    }

    // A flat 80 kg with one heavy first morning: a slope of 0.05 kg a week, but no more than the swing
    @Test
    fun aSlopeWithinTwiceItsStandardErrorIsSteady() {
        val flat = listOf(entry(27, 81.0)) + (26L downTo 0L).map { entry(it, 80.0) }
        val pace = weeklyPaceKg(weightTrend(flat), today)!!

        assertTrue(abs(pace.kgPerWeek) > 0.05)
        assertTrue(pace.isSteady)
        assertNull(weightProjectionDate(weightTrend(flat), pace, goalKg = 75.0, end = today, today = today))
        assertEquals("Steady", weightSummary(flat, 75.0, today).let { weightPaceValue(it.paceKgPerWeek!!, false, it.pace!!.isSteady) })
    }

    @Test
    fun withTwoWeighInsOnlyTheSizeOfThePaceDecidesSteady() {
        val pace = weeklyPaceKg(weightTrend(listOf(entry(7, 80.0), entry(0, 79.0))), today)!!

        assertEquals(-1.0, pace.kgPerWeek, 1e-9)
        assertFalse(pace.isSteady)
    }

    // ----- The projected day, on real trend output

    @Test
    fun aWeeklyLoserGetsADayCountedFromTodayAtTheRealPace() {
        val summary = weightSummary(weeklyLoser, goalKg = 80.0, today = today, from = today.minusDays(29), to = today)

        // 8.43 kg from the trend, carried from yesterday's weigh-in, at 0.5 kg a week: 118 days from today
        assertEquals(88.434409, summary.currentKg!!, 1e-6)
        assertEquals(today.plusDays(118), summary.projection)
        assertEquals(LocalDate.of(2027, 4, 9), summary.projection)
    }

    // The reviewer's case: 0.3 kg to go at 0.5 kg a week, last weighed 6 days ago, said "around 10 Dec" on 12 Dec
    @Test
    fun aDayIsCountedFromTodaySoItIsNeverOneThatHasPassed() {
        val points = listOf(
            WeightTrendPoint(today.minusDays(20), 81.0, 80.6),
            WeightTrendPoint(today.minusDays(6), 80.3, 80.3)
        )

        val day = weightProjectionDate(points, WeightPace(-0.5, isSteady = false), goalKg = 80.0, end = today, today = today)

        // 0.3 / 0.5 weeks is 4.2 days from today, not from the weigh-in 6 days ago
        assertEquals(LocalDate.of(2026, 12, 16), day)
    }

    @Test
    fun aDayThatRoundsToTodayIsNotShown() {
        val points = listOf(
            WeightTrendPoint(today.minusDays(20), 81.0, 80.5),
            WeightTrendPoint(today, 80.06, 80.06)
        )

        // 0.06 kg at 2 kg a week is a fifth of a day: today, which is no estimate of a day to come
        assertNull(weightProjectionDate(points, WeightPace(-2.0, isSteady = false), goalKg = 80.0, end = today, today = today))
    }

    @Test
    fun aRisingTrendTowardAHigherGoalProjectsTheDayItArrives() {
        val bulking = line(fromDaysAgo = 28, toDaysAgo = 0, every = 7, startKg = 70.0, kgPerWeek = 0.25)
        val summary = weightSummary(bulking, goalKg = 75.0, today = today)

        assertEquals(0.25, summary.paceKgPerWeek!!, 1e-9)
        val days = (75.0 - summary.currentKg!!) / 0.25 * 7.0
        assertEquals(today.plusDays(Math.round(days)), summary.projection)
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
    fun aPaceWithinTheSwingReadsSteadyWhateverItsSize() {
        assertEquals("Steady", weightPaceText(-0.3, isImperial = false, steady = true))
        assertEquals("Steady", weightPaceValue(-0.3, isImperial = true, steady = true))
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
