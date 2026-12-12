package com.macrobase.app

import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.weight.WEIGHT_TREND_SMOOTHING
import com.macrobase.app.feature.weight.WeightTrendPoint
import com.macrobase.app.feature.weight.weeklyPaceKg
import com.macrobase.app.feature.weight.weightPaceText
import com.macrobase.app.feature.weight.weightPaceValue
import com.macrobase.app.feature.weight.weightProjectionDate
import com.macrobase.app.feature.weight.weightProjectionText
import com.macrobase.app.feature.weight.weightTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** The trend weight, its weekly pace, the projected day and the pace's words (Phase 5, step 5.2). */
class WeightTrendTests {

    private val day0 = LocalDate.of(2026, 11, 1)
    private val today = LocalDate.of(2026, 12, 12)

    private fun entry(daysIn: Long, kg: Double) = WeightEntry(date = day0.plusDays(daysIn), weightKg = kg)

    /** A trend whose weigh-ins span [spanDays] and end at [lastTrendKg]. */
    private fun trend(spanDays: Long, lastTrendKg: Double) = listOf(
        WeightTrendPoint(day0, 80.0, 80.0),
        WeightTrendPoint(day0.plusDays(spanDays), lastTrendKg, lastTrendKg)
    )

    // ----- The trend

    @Test
    fun theSmoothingFactorIsATenth() {
        assertEquals(0.1, WEIGHT_TREND_SMOOTHING, 0.0)
    }

    @Test
    fun theTrendStartsAtTheFirstWeighInAndMovesATenthOfTheGapEachWeighIn() {
        val points = weightTrend(listOf(entry(0, 80.0), entry(1, 81.0), entry(2, 79.0)))

        assertEquals(listOf(80.0, 80.1, 79.99), points.map { it.trendKg }.map { Math.round(it * 1000) / 1000.0 })
        assertEquals(listOf(80.0, 81.0, 79.0), points.map { it.weightKg })
    }

    @Test
    fun daysWithoutAWeighInCarryTheTrend() {
        val daily = weightTrend(listOf(entry(0, 80.0), entry(1, 81.0), entry(2, 79.0)))
        val spread = weightTrend(listOf(entry(0, 80.0), entry(10, 81.0), entry(30, 79.0)))

        assertEquals(daily.map { it.trendKg }, spread.map { it.trendKg })
    }

    @Test
    fun oneValuePerWeighInDayOldestFirstWithSeveralOnADayAveraged() {
        val points = weightTrend(listOf(entry(1, 81.0), entry(0, 80.0), entry(1, 83.0)))

        assertEquals(listOf(day0, day0.plusDays(1)), points.map { it.date })
        assertEquals(82.0, points[1].weightKg, 1e-9)
        assertEquals(80.2, points[1].trendKg, 1e-9)
    }

    @Test
    fun oneWeighInIsItsOwnTrendAndNoneGivesNone() {
        assertEquals(listOf(WeightTrendPoint(day0, 72.5, 72.5)), weightTrend(listOf(entry(0, 72.5))))
        assertTrue(weightTrend(emptyList()).isEmpty())
    }

    // ----- The weekly pace

    @Test
    fun thePaceIsTheTrendsSlopeInKilogramsPerSevenDays() {
        val steady = listOf(
            WeightTrendPoint(day0, 80.0, 80.0),
            WeightTrendPoint(day0.plusDays(7), 79.6, 79.6),
            WeightTrendPoint(day0.plusDays(14), 79.2, 79.2)
        )
        // A least-squares line through a trend that does not fall evenly
        val uneven = listOf(
            WeightTrendPoint(day0, 80.0, 80.0),
            WeightTrendPoint(day0.plusDays(7), 79.8, 79.8),
            WeightTrendPoint(day0.plusDays(14), 79.2, 79.2)
        )

        assertEquals(-0.4, weeklyPaceKg(steady)!!, 1e-9)
        assertEquals(-0.4, weeklyPaceKg(uneven)!!, 1e-9)
    }

    @Test
    fun thePaceUsesTheTrendNotTheWeighIns() {
        // The weigh-ins swing a kilogram either way; the trend barely moves
        val points = listOf(
            WeightTrendPoint(day0, 80.0, 80.0),
            WeightTrendPoint(day0.plusDays(7), 81.0, 80.1),
            WeightTrendPoint(day0.plusDays(14), 79.0, 79.99)
        )

        assertEquals(-0.005, weeklyPaceKg(points)!!, 1e-9)
    }

    @Test
    fun noPaceWithOneWeighInOrAllOnOneDay() {
        assertNull(weeklyPaceKg(weightTrend(listOf(entry(0, 80.0)))))
        assertNull(weeklyPaceKg(weightTrend(listOf(entry(0, 80.0), entry(0, 79.0), entry(0, 78.5)))))
        assertNull(weeklyPaceKg(emptyList()))
    }

    @Test
    fun noPaceUnderSevenDaysFromTheFirstWeighInToTheLast() {
        assertNull(weeklyPaceKg(trend(spanDays = 6, lastTrendKg = 79.0)))
        assertEquals(-1.0, weeklyPaceKg(trend(spanDays = 7, lastTrendKg = 79.0))!!, 1e-9)
    }

    // ----- The projected day

    @Test
    fun aTrendFallingTowardALowerGoalProjectsTheDayItArrives() {
        // 5 kg at 0.5 kg a week: 10 weeks, 70 days
        val date = weightProjectionDate(trend(28, 80.0), paceKgPerWeek = -0.5, goalKg = 75.0, today = today)

        assertEquals(today.plusDays(70), date)
    }

    @Test
    fun aTrendRisingTowardAHigherGoalProjectsTheDayItArrives() {
        // Bulking: 5 kg at 0.25 kg a week, 20 weeks
        val date = weightProjectionDate(trend(28, 80.0), paceKgPerWeek = 0.25, goalKg = 85.0, today = today)

        assertEquals(today.plusDays(140), date)
    }

    @Test
    fun theProjectedDayIsRoundedToTheNearestDay() {
        // 1 kg at 0.3 kg a week: 23.3 days
        assertEquals(today.plusDays(23), weightProjectionDate(trend(28, 80.0), -0.3, 79.0, today))
        // 1 kg at 0.4 kg a week: 17.5 days
        assertEquals(today.plusDays(18), weightProjectionDate(trend(28, 80.0), -0.4, 79.0, today))
    }

    @Test
    fun noProjectionWithoutAGoalWeight() {
        assertNull(weightProjectionDate(trend(28, 80.0), -0.5, null, today))
        assertNull(weightProjectionDate(trend(28, 80.0), -0.5, 0.0, today))
    }

    @Test
    fun noProjectionWhileTheTrendMovesAwayFromTheGoal() {
        assertNull(weightProjectionDate(trend(28, 80.0), paceKgPerWeek = 0.3, goalKg = 75.0, today = today))
        assertNull(weightProjectionDate(trend(28, 80.0), paceKgPerWeek = -0.3, goalKg = 85.0, today = today))
    }

    @Test
    fun noProjectionOnceTheGoalIsReachedOrPassed() {
        assertNull(weightProjectionDate(trend(28, 75.02), paceKgPerWeek = -0.3, goalKg = 75.0, today = today))
        assertNull(weightProjectionDate(trend(28, 75.0), paceKgPerWeek = -0.3, goalKg = 75.0, today = today))
        // Past it and still falling: further from it each week
        assertNull(weightProjectionDate(trend(28, 74.0), paceKgPerWeek = -0.3, goalKg = 75.0, today = today))
    }

    @Test
    fun noProjectionUnderFourteenDaysOfWeighIns() {
        assertNull(weightProjectionDate(trend(13, 80.0), -0.5, 75.0, today))
        assertNotNull(weightProjectionDate(trend(14, 80.0), -0.5, 75.0, today))
    }

    @Test
    fun noProjectionUnderAPaceOfFiveHundredthsOfAKilogramAWeek() {
        assertNull(weightProjectionDate(trend(28, 80.0), -0.049, 79.0, today))
        assertEquals(today.plusDays(140), weightProjectionDate(trend(28, 80.0), -0.05, 79.0, today))
        assertNull(weightProjectionDate(trend(28, 80.0), null, 79.0, today))
    }

    @Test
    fun noProjectionMoreThanTwoYearsAway() {
        // 104 weeks is 728 days, inside the 731 days to 12 Dec 2028; 105 weeks is past it
        assertEquals(today.plusDays(728), weightProjectionDate(trend(28, 80.0), -0.5, 28.0, today))
        assertNull(weightProjectionDate(trend(28, 80.0), -0.5, 27.5, today))
        // A pace that would take centuries
        assertNull(weightProjectionDate(trend(28, 80.0), -0.05, 30.0, today))
    }

    @Test
    fun noProjectionWithoutWeighIns() {
        assertNull(weightProjectionDate(emptyList(), -0.5, 75.0, today))
    }

    @Test
    fun theProjectionReadsAsAnEstimate() {
        val march = LocalDate.of(2027, 3, 1)

        assertEquals("At this pace: around 14 Mar", weightProjectionText(LocalDate.of(2027, 3, 14), march))
        // A day in another year names its year
        assertEquals("At this pace: around 20 Feb 2027", weightProjectionText(LocalDate.of(2027, 2, 20), today))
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
