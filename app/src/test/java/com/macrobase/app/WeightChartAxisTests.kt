package com.macrobase.app

import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.weight.WeightGraphHelper
import com.macrobase.app.feature.weight.weightAxis
import com.macrobase.app.feature.weight.weightAxisDates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The weight chart's axes: where a weigh-in sits by its date, and the labels down the side. */
class WeightChartAxisTests {

    private fun entry(date: LocalDate, kg: Double) = WeightEntry(date = date, weightKg = kg)

    private fun xs(entries: List<WeightEntry>): List<Float> = WeightGraphHelper.calculatePointOffsets(
        entries = entries,
        weights = entries.map { it.weightKg },
        minW = 70.0,
        rangeW = 20.0,
        width = 1100f,
        height = 500f,
        paddingLeft = 100f,
        paddingRight = 0f,
        paddingTop = 0f,
        paddingBottom = 0f
    ).map { it.x }

    // Two weigh-ins a day apart and two a month apart were drawn the same distance apart
    @Test
    fun weighInsSitByTheirDateNotTheirPlaceInTheList() {
        val start = LocalDate.of(2026, 11, 1)
        val x = xs(listOf(entry(start, 80.0), entry(start.plusDays(1), 79.8), entry(start.plusDays(10), 79.0)))

        assertEquals(100f, x[0], 0.01f)
        assertEquals(200f, x[1], 0.01f)   // a tenth of the way along, not half
        assertEquals(1100f, x[2], 0.01f)
    }

    @Test
    fun oneWeighInSitsInTheMiddle() {
        assertEquals(listOf(600f), xs(listOf(entry(LocalDate.of(2026, 11, 1), 80.0))))
    }

    // 80.1 to 80.9 printed 79, 80, 81, 81, 82: quarter steps rounded to whole numbers
    @Test
    fun aNarrowRangeGetsHalfStepsWithOneDecimal() {
        val axis = weightAxis(80.1, 80.9)

        assertEquals(0.5, axis.step, 0.0)
        assertEquals(listOf("80.0", "80.5", "81.0"), (0 until axis.lines).map(axis::label))
    }

    @Test
    fun aWiderRangeGetsWholeStepsAndNeverMoreThanFiveLines() {
        val axis = weightAxis(78.2, 84.6)

        assertEquals(2.0, axis.step, 0.0)
        assertEquals(listOf("78", "80", "82", "84", "86"), (0 until axis.lines).map(axis::label))
        // Every weight a screen accepts, in kg (20 to 500) and in lb (44 to 1102), end to end
        val ranges = listOf(
            60.0 to 61.0, 55.5 to 97.3, 150.0 to 320.0, 40.0 to 480.0, 95.0 to 405.0, 199.0 to 501.0,
            80.0 to 480.0, 180.0 to 810.0, 20.0 to 500.0, 44.0 to 1102.0
        )
        for ((low, high) in ranges) {
            val wide = weightAxis(low, high)
            assertTrue("$low to $high has ${wide.lines} lines", wide.lines in 2..5)
            assertTrue("$low to $high starts at ${wide.min}", wide.min <= low)
            assertTrue("$low to $high ends at ${wide.max}", wide.max >= high)
        }
    }

    @Test
    fun noLabelIsEverPrintedTwice() {
        for ((low, high) in listOf(80.1 to 80.9, 79.6 to 80.4, 80.0 to 80.0, 176.2 to 177.9, 60.0 to 95.0)) {
            val axis = weightAxis(low, high)
            val labels = (0 until axis.lines).map(axis::label)
            assertEquals("$low to $high: $labels", labels.size, labels.toSet().size)
        }
    }

    // A range wider than the round steps reach still covers its highest weight
    @Test
    fun theLineNeverLeavesTheChartHoweverWideTheRange() {
        for ((low, high) in listOf(100.0 to 9000.0, 3.0 to 50_000.0)) {
            val axis = weightAxis(low, high)
            assertTrue("$low to $high starts at ${axis.min}", axis.min <= low)
            assertTrue("$low to $high ends at ${axis.max}", axis.max >= high)
        }
    }

    // A flat line is drawn off the floor of the chart, with a gridline above and below it
    @Test
    fun anUnchangedWeightSitsBetweenTwoLines() {
        val axis = weightAxis(80.0, 80.0)

        assertTrue(axis.min < 80.0)
        assertTrue(axis.max > 80.0)
    }

    @Test
    fun dateLabelsAreSpreadEvenlyOverTheDaysNotTheEntries() {
        val first = LocalDate.of(2026, 11, 1)

        assertEquals(
            listOf(first, first.plusDays(10), first.plusDays(20), first.plusDays(30), first.plusDays(40)),
            weightAxisDates(first, first.plusDays(40))
        )
        // A short range has a label per day, never the same day twice
        assertEquals(listOf(first, first.plusDays(1), first.plusDays(2)), weightAxisDates(first, first.plusDays(2)))
        assertEquals(listOf(first), weightAxisDates(first, first))
    }
}
