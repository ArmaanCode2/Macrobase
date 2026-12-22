package com.macrobase.app

import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.feature.statistics.mealCaloriesText
import com.macrobase.app.domain.model.waterGoalIsMet
import com.macrobase.app.domain.model.MealCaloriesBreakdown
import com.macrobase.app.domain.model.MealCalories
import com.macrobase.app.feature.statistics.waterCountedFromText
import com.macrobase.app.feature.statistics.mostLoggedFoodDescription
import com.macrobase.app.feature.statistics.mostLoggedFoodNote
import com.macrobase.app.core.util.AppDates
import kotlinx.coroutines.CoroutineScope
import com.macrobase.app.data.cache.FiguresCache
import com.macrobase.app.data.cache.CachedDiaryRepository
import androidx.room.Room
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.MealGroup
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.NutrientAverage
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.SecondaryNutrient
import com.macrobase.app.domain.model.SecondaryNutrientHistory
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.WaterEntry
import com.macrobase.app.domain.model.WaterHistory
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.model.wholePercents
import com.macrobase.app.domain.repository.DailyFoodLogs
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DailySecondaryNutrients
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.LoggedMealNutrients
import com.macrobase.app.domain.repository.WaterRepository
import com.macrobase.app.domain.repository.WeightRepository
import com.macrobase.app.domain.usecase.GetCaloriesByMealUseCase
import com.macrobase.app.domain.usecase.GetMostLoggedFoodsUseCase
import com.macrobase.app.domain.usecase.GetNutrientHistoryUseCase
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.domain.usecase.GetWaterHistoryUseCase
import com.macrobase.app.domain.usecase.mealCaloriesBreakdown
import com.macrobase.app.domain.usecase.mostLoggedFoods
import com.macrobase.app.domain.usecase.waterHistory
import com.macrobase.app.feature.statistics.AveragesSectionUseCases
import com.macrobase.app.feature.statistics.AveragesSections
import com.macrobase.app.feature.statistics.AveragesSectionsRequest
import com.macrobase.app.feature.statistics.MacroInterval
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.statistics.averagesSectionsState
import com.macrobase.app.feature.statistics.mealCaloriesNote
import com.macrobase.app.feature.statistics.mealGroupLabel
import com.macrobase.app.feature.statistics.nutrientAmountNumber
import com.macrobase.app.feature.statistics.nutrientAverageNote
import com.macrobase.app.feature.statistics.nutrientAverageNumber
import com.macrobase.app.feature.statistics.nutrientChart
import com.macrobase.app.feature.statistics.secondaryNutrientTarget
import com.macrobase.app.feature.statistics.statsAxisNumber
import com.macrobase.app.feature.statistics.statsBarAxis
import com.macrobase.app.feature.statistics.statsBars
import com.macrobase.app.feature.statistics.statsBarsChart
import com.macrobase.app.feature.statistics.timesLoggedText
import com.macrobase.app.feature.statistics.waterChart
import com.macrobase.app.feature.statistics.waterGoalMetText
import com.macrobase.app.feature.water.waterAmountText
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/*
 * The four sections under the Averages view's macro split (Phase 5 group G): calories by meal,
 * other nutrients over time, most logged foods and water. Each counts the averages' days: the days
 * of the range with calories, or with the switch on only the finished ones; water every day.
 */

private val DAY1: LocalDate = LocalDate.of(2026, 11, 2)
private val DAY2: LocalDate = DAY1.plusDays(1)
private val DAY3: LocalDate = DAY1.plusDays(2)

/** One logged food as the sections read it. */
private data class Logged(
    val date: LocalDate,
    val meal: MealType = MealType.LUNCH,
    val kcal: Double = 500.0,
    val foodId: Long = 1L,
    val name: String = "Oats",
    val fiber: Double? = null,
    val sugar: Double? = null,
    val sodium: Double? = null
)

/** A diary that answers every read the averages and their sections make, from [entries]. */
private class SectionsDiary(entries: List<Logged>) : DiaryRepository {
    val entries = MutableStateFlow(entries)
    private fun inRange(from: LocalDate, to: LocalDate) =
        entries.map { list -> list.filter { !it.date.isBefore(from) && !it.date.isAfter(to) } }

    override fun observeMealNutrients(startDate: LocalDate, endDate: LocalDate): Flow<List<LoggedMealNutrients>> =
        inRange(startDate, endDate).map { list -> list.map { LoggedMealNutrients(it.date, it.meal, it.kcal, 0.0, it.sugar, it.sodium) } }

    override fun observeDailySecondaryNutrients(startDate: LocalDate, endDate: LocalDate): Flow<List<DailySecondaryNutrients>> =
        inRange(startDate, endDate).map { list ->
            list.groupBy { it.date }.map { (day, logs) ->
                fun sum(of: (Logged) -> Double?): Double? = logs.mapNotNull(of).takeIf { it.isNotEmpty() }?.sum()
                DailySecondaryNutrients(day, logs.sumOf { it.kcal }, fiberGrams = sum { it.fiber }, sugarGrams = sum { it.sugar }, sodiumMg = sum { it.sodium })
            }
        }

    override fun observeDailyFoodLogs(startDate: LocalDate, endDate: LocalDate): Flow<List<DailyFoodLogs>> =
        inRange(startDate, endDate).map { list ->
            list.groupBy { Triple(it.date, it.foodId, it.name) }.map { (key, logs) ->
                DailyFoodLogs(key.first, key.second, key.third, logs.size, logs.sumOf { it.kcal })
            }
        }

    override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate): Flow<List<DailyMacroAggregation>> =
        inRange(startDate, endDate).map { list ->
            list.groupBy { it.date }.map { (day, logs) -> DailyMacroAggregation(day, logs.sumOf { it.kcal }, 10.0, 10.0, 10.0) }.sortedBy { it.date }
        }

    override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = observeNutritionAggregations(startDate, endDate).first()
    override fun observeFirstLogDate(): Flow<LocalDate?> = flowOf(null)
    override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
    override fun observeDiaryForDate(date: LocalDate): Flow<DailyNutritionSummary> = flowOf(DailyNutritionSummary(date = date))
    override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
    override suspend fun addEntry(entry: DiaryEntry): Long = 0L
    override suspend fun addEntries(entries: List<DiaryEntry>) {}
    override suspend fun updateEntry(entry: DiaryEntry) {}
    override suspend fun deleteEntry(entryId: Long) {}
    override suspend fun getMonthlyAdherence(year: Int, month: Int): List<CalendarDaySummary> = emptyList()
    override fun observeMonthlyAdherence(year: Int, month: Int): Flow<List<CalendarDaySummary>> = flowOf(emptyList())
}

/** Foods the detail page can open: [present] are there, a recipe id and others are not, [failing] throws. */
private class SectionsFoods(private val present: Set<Long>, private val failing: Set<Long> = emptySet()) : FoodRepository {
    override suspend fun getFoodById(id: Long): Food? {
        if (id in failing) throw IllegalStateException("catalog closed")
        return if (id in present) Food(id = id, uuid = "f$id", name = "Food $id", nutrition = Nutrition(100.0, 1.0, 1.0, 1.0)) else null
    }
    override suspend fun searchFoods(query: String, limit: Int): List<Food> = emptyList()
    override suspend fun getFoodByBarcode(barcode: String): Food? = null
    override suspend fun getFoodServings(foodId: Long): List<Serving> = emptyList()
    override suspend fun getRecentFoods(limit: Int): List<Food> = emptyList()
    override suspend fun getFavoriteFoods(): List<Food> = emptyList()
    override fun observeCustomFoods(): Flow<List<Food>> = flowOf(emptyList())
    override suspend fun getCustomFoods(): List<Food> = emptyList()
    override suspend fun saveCustomFood(food: CustomFood): Long = 0L
    override suspend fun deleteCustomFood(id: Long) {}
}

/** Water logs, read by range. */
private class SectionsWater(entries: List<WaterEntry>) : WaterRepository {
    val entries = MutableStateFlow(entries)
    override fun observeWaterHistory(startDate: LocalDate, endDate: LocalDate): Flow<List<WaterEntry>> =
        entries.map { list -> list.filter { !it.date.isBefore(startDate) && !it.date.isAfter(endDate) } }
    override suspend fun getWaterHistory(startDate: LocalDate, endDate: LocalDate) = observeWaterHistory(startDate, endDate).first()
    override fun observeFirstWaterDate(): Flow<LocalDate?> = entries.map { list -> list.filter { it.amountMl > 0.0 }.minOfOrNull { it.date } }
    override suspend fun addWaterEntry(entry: WaterEntry): Long = 0L
    override suspend fun updateWaterEntry(entry: WaterEntry) {}
    override suspend fun deleteWaterEntry(entryId: Long) {}
    override fun observeWaterTotalForDate(date: LocalDate): Flow<Double> = flowOf(0.0)
    override suspend fun getWaterTotalForDate(date: LocalDate): Double = 0.0
    override fun observeWaterEntriesForDate(date: LocalDate): Flow<List<WaterEntry>> = flowOf(emptyList())
    override suspend fun getWaterEntriesForDate(date: LocalDate): List<WaterEntry> = emptyList()
}

private fun meals(vararg logged: Logged) = logged.map { LoggedMealNutrients(it.date, it.meal, it.kcal, 0.0) }

/** Section 1: calories by meal. */
class CaloriesByMealTests {

    @Test
    fun anEmptyRangeListsEveryMealAtNothing() {
        val breakdown = mealCaloriesBreakdown(emptyList(), finishedDays = null)

        assertEquals(0, breakdown.countedDays)
        assertEquals(MealGroup.entries.toList(), breakdown.meals.map { it.group })
        assertTrue(breakdown.meals.all { it.averageCalories == 0.0 && it.percent == 0 })
    }

    @Test
    fun eachMealIsItsAverageACountedDayAndItsShare() {
        val breakdown = mealCaloriesBreakdown(
            meals(
                Logged(DAY1, MealType.BREAKFAST, 400.0), Logged(DAY1, MealType.DINNER, 800.0),
                Logged(DAY2, MealType.BREAKFAST, 200.0), Logged(DAY2, MealType.DINNER, 600.0)
            ),
            finishedDays = null
        )

        assertEquals(2, breakdown.countedDays)
        val byGroup = breakdown.meals.associateBy { it.group }
        assertEquals(300.0, byGroup.getValue(MealGroup.BREAKFAST).averageCalories, 1e-9)
        assertEquals(700.0, byGroup.getValue(MealGroup.DINNER).averageCalories, 1e-9)
        // A meal with no entries is listed at 0 kcal, 0%
        assertEquals(0.0, byGroup.getValue(MealGroup.LUNCH).averageCalories, 0.0)
        assertEquals(0, byGroup.getValue(MealGroup.LUNCH).percent)
        assertEquals(30, byGroup.getValue(MealGroup.BREAKFAST).percent)
        assertEquals(70, byGroup.getValue(MealGroup.DINNER).percent)
        assertEquals(1000.0, breakdown.averageTotal, 1e-9)
    }

    @Test
    fun theThreeSnacksAreOneGroup() {
        val breakdown = mealCaloriesBreakdown(
            meals(
                Logged(DAY1, MealType.AM_SNACK, 100.0), Logged(DAY1, MealType.PM_SNACK, 150.0),
                Logged(DAY1, MealType.SNACK, 250.0), Logged(DAY1, MealType.LUNCH, 500.0)
            ),
            finishedDays = null
        )

        val snacks = breakdown.meals.single { it.group == MealGroup.SNACKS }
        assertEquals(500.0, snacks.averageCalories, 1e-9)
        assertEquals(50, snacks.percent)
        assertEquals("Snacks", mealGroupLabel(MealGroup.SNACKS))
        assertEquals(listOf("Breakfast", "Lunch", "Dinner", "Snacks"), MealGroup.entries.map { mealGroupLabel(it) })
    }

    @Test
    fun aDayWithNoCaloriesDoesNotCountAndFinishedDaysCountOnlyThem() {
        val entries = meals(
            Logged(DAY1, MealType.LUNCH, 600.0),
            // Black coffee only: no calories, so not a counted day, as for the averages
            Logged(DAY2, MealType.BREAKFAST, 0.0),
            Logged(DAY3, MealType.DINNER, 900.0)
        )

        val logged = mealCaloriesBreakdown(entries, finishedDays = null)
        assertEquals(2, logged.countedDays)
        assertEquals(300.0, logged.meals.single { it.group == MealGroup.LUNCH }.averageCalories, 1e-9)

        val finished = mealCaloriesBreakdown(entries, finishedDays = setOf(DAY3, DAY2))
        assertEquals(1, finished.countedDays)
        assertEquals(0.0, finished.meals.single { it.group == MealGroup.LUNCH }.averageCalories, 0.0)
        assertEquals(900.0, finished.meals.single { it.group == MealGroup.DINNER }.averageCalories, 1e-9)
        assertEquals(100, finished.meals.single { it.group == MealGroup.DINNER }.percent)

        // Finished days marked but none with food: nothing counts
        assertEquals(0, mealCaloriesBreakdown(entries, finishedDays = emptySet()).countedDays)
    }

    @Test
    fun theSharesAlwaysAddUpToAHundred() {
        assertEquals(listOf(34, 33, 33), wholePercents(listOf(1.0, 1.0, 1.0)))
        assertEquals(listOf(0, 0, 0, 0), wholePercents(listOf(0.0, 0.0, 0.0, 0.0)))
        assertEquals(100, wholePercents(listOf(123.4, 456.7, 0.0, 78.9)).sum())
        // The meals' kcal add up to the day's number above them: 501 + 601 + 701 + 201 was 2,004 under 2,002
        val split = MealCaloriesBreakdown(1, MealGroup.entries.zip(listOf(500.5, 600.5, 700.5, 200.5)) { group, kcal -> MealCalories(group, kcal, 25) })
        assertEquals(2002, split.wholeCalories.sum())
        assertEquals("1,250 kcal", mealCaloriesText(1250))
        assertEquals(listOf(100, 0), wholePercents(listOf(5.0, 0.0)))
        assertEquals("Average a day over 1 finished day", mealCaloriesNote(1, finishedDaysOnly = true))
        assertEquals("Average a day over 12 logged days", mealCaloriesNote(12, finishedDaysOnly = false))
    }

    @Test
    fun theUseCaseReadsTheRangeFromTheDiary() = runBlocking {
        val diary = SectionsDiary(listOf(Logged(DAY1, kcal = 700.0), Logged(DAY3.plusDays(5), kcal = 900.0)))

        val breakdown = GetCaloriesByMealUseCase(diary)(DAY1, DAY3, finishedDays = null).first()

        assertEquals(1, breakdown.countedDays)
        assertEquals(700.0, breakdown.averageTotal, 1e-9)
    }
}

/** Section 2: other nutrients over time. */
class NutrientHistoryTests {

    @Test
    fun anUnstatedNutrientHasNoAverageAndAPartialOneSaysOfHowManyDays() = runBlocking {
        val diary = SectionsDiary(
            listOf(
                Logged(DAY1, fiber = 10.0, sodium = null),
                Logged(DAY1, fiber = null, sodium = null),
                Logged(DAY2, fiber = null, sodium = null),
                Logged(DAY3, fiber = 20.0, sodium = null)
            )
        )

        val history = GetNutrientHistoryUseCase(diary)(DAY1, DAY3, finishedDays = null).first()

        assertEquals(listOf(DAY1, DAY2, DAY3), history.days.map { it.date })
        val fiber = history.average(SecondaryNutrient.FIBER)
        assertEquals(NutrientAverage(15.0, statedDays = 2, countedDays = 3), fiber)
        assertTrue(fiber.isPartial)
        assertEquals("from 2 of 3 days", nutrientAverageNote(fiber, SecondaryNutrient.FIBER))

        val sodium = history.average(SecondaryNutrient.SODIUM)
        assertNull(sodium.average)
        assertFalse(sodium.isPartial)
        assertEquals("-", nutrientAverageNumber(sodium, SecondaryNutrient.SODIUM))
        assertEquals("No food on these days stated its sodium.", nutrientAverageNote(sodium, SecondaryNutrient.SODIUM))
    }

    @Test
    fun aStatedZeroIsARealZero() {
        val history = SecondaryNutrientHistory(
            listOf(DailySecondaryNutrients(DAY1, 500.0, transFatGrams = 0.0), DailySecondaryNutrients(DAY2, 500.0, transFatGrams = 0.0))
        )

        val trans = history.average(SecondaryNutrient.TRANS_FAT)
        assertEquals(0.0, trans.average!!, 0.0)
        assertFalse(trans.isPartial)
        assertNull(nutrientAverageNote(trans, SecondaryNutrient.TRANS_FAT))
        assertEquals("0.0", nutrientAverageNumber(trans, SecondaryNutrient.TRANS_FAT))
    }

    @Test
    fun onlyTheCountedDaysAreRead() = runBlocking {
        val diary = SectionsDiary(
            listOf(
                Logged(DAY1, kcal = 400.0, sugar = 30.0),
                Logged(DAY2, kcal = 0.0, sugar = 90.0),
                Logged(DAY3, kcal = 400.0, sugar = 10.0)
            )
        )
        val useCase = GetNutrientHistoryUseCase(diary)

        // A day with no calories does not count, as for the averages
        assertEquals(20.0, useCase(DAY1, DAY3, finishedDays = null).first().average(SecondaryNutrient.SUGAR).average!!, 1e-9)
        // Finished days only
        val finished = useCase(DAY1, DAY3, finishedDays = setOf(DAY3)).first()
        assertEquals(listOf(DAY3), finished.days.map { it.date })
        assertEquals(10.0, finished.average(SecondaryNutrient.SUGAR).average!!, 1e-9)
        // An empty range
        assertTrue(useCase(DAY3.plusDays(1), DAY3.plusDays(7), finishedDays = null).first().days.isEmpty())
    }

    @Test
    fun amountsAreRoundedNeverCut() {
        assertEquals("0.4", nutrientAmountNumber(0.44, SecondaryNutrient.FIBER))
        assertEquals("9.9", nutrientAmountNumber(9.94, SecondaryNutrient.SUGAR))
        // Rounds up to ten, and then reads as ten does
        assertEquals("10", nutrientAmountNumber(9.97, SecondaryNutrient.SUGAR))
        assertEquals("10", nutrientAmountNumber(10.0, SecondaryNutrient.SUGAR))
        assertEquals("18", nutrientAmountNumber(17.6, SecondaryNutrient.FIBER))
        assertEquals("2,300", nutrientAmountNumber(2299.6, SecondaryNutrient.SODIUM))
        assertEquals("1", nutrientAmountNumber(0.6, SecondaryNutrient.CHOLESTEROL))
    }

    @Test
    fun noTargetLineIsMadeUp() {
        // The app keeps no user target for these nutrients, so the chart draws no line
        SecondaryNutrient.entries.forEach { assertNull(secondaryNutrientTarget(it)) }
        val history = SecondaryNutrientHistory(listOf(DailySecondaryNutrients(DAY1, 500.0, sodiumMg = 2400.0)))
        val request = AveragesSectionsRequest(MacroInterval.DAYS_7, DAY1, DAY1.plusDays(6), finishedOnly = false, generation = 0L)
        assertNull(nutrientChart(history, SecondaryNutrient.SODIUM, request).target)
    }

    @Test
    fun sevenDaysDrawADayEachAndLongerRangesAWeekEach() {
        val history = SecondaryNutrientHistory(
            listOf(
                DailySecondaryNutrients(DAY1, 500.0, fiberGrams = 10.0),
                DailySecondaryNutrients(DAY2, 500.0, fiberGrams = null),
                DailySecondaryNutrients(DAY3, 500.0, fiberGrams = 20.0)
            )
        )
        val week = AveragesSectionsRequest(MacroInterval.DAYS_7, DAY1, DAY1.plusDays(6), finishedOnly = false, generation = 0L)
        val daily = nutrientChart(history, SecondaryNutrient.FIBER, week)
        assertFalse(daily.weekly)
        assertEquals(7, daily.slots)
        // A day that did not state it has no bar, and keeps its place
        assertEquals(listOf(0, 2), daily.bars.map { it.slot })

        // 2 Nov 2026 is a Monday: its week runs Sunday 1 Nov to Saturday 7 Nov
        val month = AveragesSectionsRequest(MacroInterval.DAYS_30, DAY1, DAY1.plusDays(29), finishedOnly = false, generation = 0L)
        val weekly = nutrientChart(history, SecondaryNutrient.FIBER, month)
        assertTrue(weekly.weekly)
        assertEquals(5, weekly.slots)
        assertEquals(1, weekly.bars.size)
        assertEquals(15.0, weekly.bars.single().value, 1e-9)
        assertEquals(2, weekly.bars.single().days)
        assertEquals(DAY1, weekly.bars.single().start)
    }
}

/** The bar chart the nutrient and water sections share. */
class StatsBarChartTests {

    @Test
    fun theAxisIsRoundAndReachesTheTallest() {
        assertEquals(listOf(10.0, 3), statsBarAxis(25.0).let { listOf(it.step, it.lines) })
        // As the calories axis does: 2,500 reaches 3,000 in 3 lines of 1,000
        assertEquals(3000.0, statsBarAxis(2500.0).max, 1e-9)
        assertEquals(0.2, statsBarAxis(0.6).step, 1e-9)
        assertEquals(0.25, statsBarAxis(0.7).step, 1e-9)
        assertEquals(2, statsBarAxis(0.0).lines)
        assertTrue(statsBarAxis(3100.0).max >= 3100.0)
        assertEquals("2,500", statsAxisNumber(2500.0))
        assertEquals("0.25", statsAxisNumber(0.25))
        assertEquals("0.5", statsAxisNumber(0.5))
        // Evenly spaced lines read evenly: not 0.03, 0.05, 0.08
        assertEquals(listOf("0.025", "0.05", "0.075"), listOf(0.025, 0.05, 0.075).map { statsAxisNumber(it, step = 0.025) })
        assertEquals(listOf("0.002", "0.004"), listOf(0.002, 0.004).map { statsAxisNumber(it, step = 0.002) })
    }

    // Three egg days in a week are no mistake: they were cut to one height and marked "off the chart"
    @Test
    fun daysThatReallyDifferAreDrawnInFull() {
        fun chartOf(vararg values: Double, target: Double? = null) =
            statsBarsChart(DAY1, DAY1.plusDays(6), values.withIndex().associate { (i, v) -> DAY1.plusDays(i.toLong()) to v }, weekly = false, target = target)

        assertTrue(chartOf(40.0, 55.0, 60.0, 70.0, 410.0, 425.0, 430.0).axis.max >= 430.0)
        assertTrue(chartOf(3.0, 4.0, 5.0, 6.0, 24.0, 28.0, 30.0).axis.max >= 30.0)
        // One rich day is still a day, even fifteen times the rest (two eggs); far more is a slip in logging
        assertTrue(chartOf(15.0, 20.0, 25.0, 18.0, 22.0, 16.0, 372.0).axis.max >= 372.0)
        assertTrue(chartOf(40.0, 55.0, 60.0, 70.0, 60.0, 50.0, 425.0).axis.max >= 425.0)
        assertTrue(chartOf(40.0, 55.0, 60.0, 70.0, 60.0, 50.0, 4250.0).axis.max < 4250.0)
        // Against a goal, one day of water typed with a zero too many does not flatten the week
        assertTrue(chartOf(2000.0, 2500.0, 2200.0, 1800.0, 2400.0, 2100.0, 20_000.0, target = 2500.0).axis.max < 20_000.0)
    }

    @Test
    fun oneDayFarOverTheRestDoesNotFlattenThem() {
        val values = (0 until 7).associate { DAY1.plusDays(it.toLong()) to if (it == 3) 40_000.0 else 2000.0 }
        val chart = statsBarsChart(DAY1, DAY1.plusDays(6), values, weekly = false, target = null)
        assertTrue(chart.axis.max < 40_000.0)
        assertTrue(chart.axis.max >= 2000.0)

        // Most days with no water do not shrink the axis under the one that has some
        val mostlyEmpty = (0 until 7).associate { DAY1.plusDays(it.toLong()) to if (it == 5) 1500.0 else 0.0 }
        assertTrue(statsBarsChart(DAY1, DAY1.plusDays(6), mostlyEmpty, weekly = false, target = null).axis.max >= 1500.0)
        assertTrue(statsBarsChart(DAY1, DAY1.plusDays(6), mostlyEmpty, weekly = false, target = 2500.0).axis.max >= 2500.0)
    }

    @Test
    fun aWeekWithNothingKeepsItsPlace() {
        val (bars, slots) = statsBars(DAY1, DAY1.plusDays(20), mapOf(DAY1.plusDays(20) to 5.0), weekly = true)
        assertEquals(4, slots)
        assertEquals(listOf(3), bars.map { it.slot })
    }
}

/** Section 3: most logged foods. */
class MostLoggedFoodsTests {

    private fun logs(date: LocalDate, id: Long, name: String, times: Int, kcal: Double) = DailyFoodLogs(date, id, name, times, kcal)

    @Test
    fun theFiveLoggedMostOftenTiesByTheirCalories() {
        val rows = listOf(
            logs(DAY1, 1, "Oats", 2, 600.0), logs(DAY2, 1, "Oats", 1, 300.0),
            logs(DAY1, 2, "Banana", 3, 300.0),
            logs(DAY1, 3, "Rice", 2, 800.0), logs(DAY2, 4, "Eggs", 2, 400.0),
            logs(DAY2, 5, "Milk", 1, 100.0), logs(DAY2, 6, "Tea", 1, 5.0)
        )

        val top = mostLoggedFoods(rows, finishedDays = null)

        assertEquals(listOf("Oats", "Banana", "Rice", "Eggs", "Milk"), top.map { it.foodName })
        assertEquals(3, top[0].timesLogged)
        assertEquals(900.0, top[0].totalCalories, 1e-9)
        // Rice and Eggs were both logged twice: Rice has more kcal
        assertEquals(listOf(2, 2), top.subList(2, 4).map { it.timesLogged })
    }

    @Test
    fun aFoodIsItsIdWithTheNameItWasLoggedUnder() {
        val rows = listOf(
            logs(DAY1, 7, "Chili (big pot)", 2, 1000.0),
            logs(DAY1, 7, "Chili", 1, 500.0),
            logs(DAY2, 200_000_003, "My granola", 4, 1200.0)
        )

        val top = mostLoggedFoods(rows, finishedDays = null)

        assertEquals(listOf("My granola", "Chili (big pot)", "Chili"), top.map { it.foodName })
        // A recipe is one food, however many times it was logged
        assertEquals(200_000_003L, top[0].foodId)
        assertEquals(4, top[0].timesLogged)
    }

    @Test
    fun onlyTheCountedDaysCountBeforeTheFiveAreTaken() {
        // Water logged 9 times on a day with no calories, and coffee often on a day not finished
        val rows = listOf(
            logs(DAY1, 9, "Water", 9, 0.0),
            logs(DAY2, 8, "Coffee", 6, 60.0), logs(DAY2, 1, "Toast", 1, 200.0),
            logs(DAY3, 1, "Toast", 2, 400.0), logs(DAY3, 2, "Jam", 1, 50.0)
        )

        val logged = mostLoggedFoods(rows, finishedDays = null)
        assertEquals(listOf("Coffee", "Toast", "Jam"), logged.map { it.foodName })

        val finished = mostLoggedFoods(rows, finishedDays = setOf(DAY1, DAY3))
        assertEquals(listOf("Toast", "Jam"), finished.map { it.foodName })
        assertEquals(2, finished[0].timesLogged)

        assertTrue(mostLoggedFoods(emptyList(), finishedDays = null).isEmpty())
    }

    @Test
    fun aFoodOpensOnlyWhenTheDetailPageCanShowIt() = runBlocking {
        val diary = SectionsDiary(
            listOf(
                Logged(DAY1, foodId = 1_896_880_878_330_341, name = "Catalog oats"),
                Logged(DAY1, foodId = 100_000_004, name = "Deleted shake"),
                Logged(DAY1, foodId = 200_000_002, name = "Soup recipe"),
                Logged(DAY1, foodId = 100_000_005, name = "Lookup fails")
            )
        )
        val foods = SectionsFoods(present = setOf(1_896_880_878_330_341), failing = setOf(100_000_005))

        val top = GetMostLoggedFoodsUseCase(diary, foods)(DAY1, DAY1, finishedDays = null).first().associateBy { it.foodName }

        assertTrue(top.getValue("Catalog oats").canOpen)
        assertFalse(top.getValue("Deleted shake").canOpen)
        assertFalse(top.getValue("Soup recipe").canOpen)
        assertFalse(top.getValue("Lookup fails").canOpen)
        // A recipe has no food page, but it is still there: only the deleted food is gone
        assertEquals("1 time \u2022 Recipe", mostLoggedFoodNote(top.getValue("Soup recipe")))
        assertTrue(mostLoggedFoodDescription(top.getValue("Soup recipe")).endsWith(", a recipe"))
        assertEquals("1 time \u2022 No longer in your foods", mostLoggedFoodNote(top.getValue("Deleted shake")))
        assertTrue(mostLoggedFoodDescription(top.getValue("Deleted shake")).endsWith(", no longer in your foods"))
        assertEquals("1 time", mostLoggedFoodNote(top.getValue("Catalog oats")))
        assertEquals("1 time", timesLoggedText(1))
        assertEquals("12 times", timesLoggedText(12))
    }
}

/** Section 4: water. */
class WaterHistorySectionTests {

    @Test
    fun everyCalendarDayCountsAndADayWithNoneIsZero() {
        val history = waterHistory(
            listOf(
                WaterEntry(date = DAY1, amountMl = 1000.0), WaterEntry(date = DAY1, amountMl = 1500.0),
                WaterEntry(date = DAY3, amountMl = 2000.0), WaterEntry(date = DAY3.plusDays(1), amountMl = 9000.0)
            ),
            DAY1, DAY3, firstDay = DAY1
        )

        assertNull(history.countedFrom)
        assertEquals(listOf(2500.0, 0.0, 2000.0), history.days.map { it.totalMl })
        assertEquals(1500.0, history.averageMl, 1e-9)
        assertEquals(1, history.daysGoalMet(2500.0))
        assertEquals(2, history.daysGoalMet(2000.0))
        assertEquals(0, history.daysGoalMet(0.0))
        assertEquals("Goal met on 1 of 3 days", waterGoalMetText(history, 2500.0))
        // Ten 8 oz glasses add up to a hair under 80 oz in millilitres, and meet it
        val glasses = (1..10).sumOf { UnitConversions.flOzToMl(8.0) }
        assertTrue(waterGoalIsMet(glasses, UnitConversions.flOzToMl(80.0)))
        assertFalse(waterGoalIsMet(2499.0, 2500.0))
        assertFalse(waterGoalIsMet(500.0, 0.0))
        assertNull(waterGoalMetText(history, 0.0))
        assertEquals(0.0, WaterHistory().averageMl, 0.0)
    }

    @Test
    fun theUseCaseListsTheWholeRangeWhateverTheFinishedDays() = runBlocking {
        // Water kept since before the range: every one of its days counts
        val water = SectionsWater(listOf(WaterEntry(date = DAY1.minusDays(9), amountMl = 250.0), WaterEntry(date = DAY2, amountMl = 700.0)))

        val history = GetWaterHistoryUseCase(water).observeDailyTotals(DAY1, DAY1.plusDays(6)).first()

        assertEquals(7, history.days.size)
        assertEquals(100.0, history.averageMl, 1e-9)
        assertNull(waterCountedFromText(history, DAY1.plusDays(7)))
    }

    // Ten days of keeping count read as a tenth of the truth over 90 days
    @Test
    fun theDaysBeforeWaterWasEverLoggedDoNotCount() = runBlocking {
        val end = DAY1.plusDays(89)
        val first = end.minusDays(9)
        val water = SectionsWater((0L..9L).map { WaterEntry(date = first.plusDays(it), amountMl = 2000.0) })

        val history = GetWaterHistoryUseCase(water).observeDailyTotals(DAY1, end).first()

        assertEquals(10, history.days.size)
        assertEquals(2000.0, history.averageMl, 1e-9)
        assertEquals("Goal met on 10 of 10 days", waterGoalMetText(history, 2000.0))
        assertEquals(first, history.countedFrom)
        assertEquals("Counted from ${AppDates.day(first, end)}, your first day with water.", waterCountedFromText(history, end))
    }

    @Test
    fun withoutAnyWaterBeforeTheRangesEndNoDayCounts() = runBlocking {
        val never = GetWaterHistoryUseCase(SectionsWater(emptyList())).observeDailyTotals(DAY1, DAY3).first()
        val onlyToday = GetWaterHistoryUseCase(SectionsWater(listOf(WaterEntry(date = DAY3.plusDays(1), amountMl = 500.0)))).observeDailyTotals(DAY1, DAY3).first()

        listOf(never, onlyToday).forEach {
            assertTrue(it.days.isEmpty())
            assertNull(waterGoalMetText(it, 2500.0))
            assertNull(waterCountedFromText(it, DAY3.plusDays(1)))
        }
    }

    @Test
    fun theChartAndTheAmountsUseTheWaterScreensUnit() {
        val history = waterHistory(listOf(WaterEntry(date = DAY1, amountMl = 2957.35)), DAY1, DAY1.plusDays(6), firstDay = DAY1)
        val request = AveragesSectionsRequest(MacroInterval.DAYS_7, DAY1, DAY1.plusDays(6), finishedOnly = false, generation = 0L)

        val imperial = waterChart(history, request, goalMl = 2957.35, isImperial = true)
        assertEquals(100.0, imperial.target!!, 0.01)
        assertEquals(100.0, imperial.bars.single { it.start == DAY1 }.value, 0.01)
        // A day with no water is a 0 bar, not a missing one
        assertEquals(7, imperial.bars.size)
        assertNull(waterChart(history, request, goalMl = 0.0, isImperial = false).target)

        assertEquals("2,500 mL", waterAmountText(2500.0, isImperial = false))
        assertEquals("85 fl oz", waterAmountText(2500.0, isImperial = true))
    }
}

/** The sections dim while another range's or switch's figures load, as the averages do. */
class AveragesSectionsStateTests {

    private val request = AveragesSectionsRequest(MacroInterval.DAYS_30, DAY1, DAY1.plusDays(29), finishedOnly = false, generation = 3L)
    private val sections = AveragesSections(request, null, null, null, null)

    @Test
    fun figuresOfAnotherRangeSwitchOrCountShowAsReloading() {
        assertFalse(averagesSectionsState(request, sections, 3L, false, 2500.0).isReloading)
        assertTrue(averagesSectionsState(request.copy(interval = MacroInterval.DAYS_7, from = DAY1.plusDays(23)), sections, 3L, false, 2500.0).isReloading)
        assertTrue(averagesSectionsState(request.copy(finishedOnly = true), sections, 3L, false, 2500.0).isReloading)
        // Data changed since: the figures stay, dimmed
        assertTrue(averagesSectionsState(request.copy(generation = 4L), sections, 4L, false, 2500.0).isReloading)
        // Nothing loaded yet: the first-load look, not dimmed figures
        assertFalse(averagesSectionsState(request, null, 3L, false, 2500.0).isReloading)
    }
}

private val SECTIONS_TODAY: LocalDate = LocalDate.of(2026, 11, 20)

private class SectionsGoals : GoalsRepository {
    private val goal = MutableStateFlow(Goal())
    override suspend fun getGoals() = goal.value
    override fun observeGoals(): Flow<Goal> = goal
    override suspend fun updateGoals(goals: Goal) { goal.value = goals }
}

private object SectionsNoWeights : WeightRepository {
    override suspend fun addWeightEntry(entry: WeightEntry) = 0L
    override suspend fun updateWeightEntry(entry: WeightEntry) {}
    override suspend fun deleteWeightEntry(entryId: Long) {}
    override suspend fun deleteWeightEntryForDate(date: LocalDate) {}
    override fun observeWeightForDate(date: LocalDate): Flow<WeightEntry?> = flowOf(null)
    override suspend fun getWeightForDate(date: LocalDate): WeightEntry? = null
    override fun observeWeightHistory(): Flow<List<WeightEntry>> = flowOf(emptyList())
    override suspend fun getWeightHistory(): List<WeightEntry> = emptyList()
    override fun observeWeightRange(startDate: LocalDate, endDate: LocalDate): Flow<List<WeightEntry>> = flowOf(emptyList())
    override suspend fun getWeightRange(startDate: LocalDate, endDate: LocalDate): List<WeightEntry> = emptyList()
}

/** The Stats ViewModel reads the sections over the Averages view's range, ending yesterday, and its switch. */
@OptIn(ExperimentalCoroutinesApi::class)
class AveragesSectionsViewModelTests {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(diary: SectionsDiary, water: SectionsWater, prefs: FinishedDaysPrefs) = StatisticsViewModel(
        GetStatisticsUseCase(StatisticsRepositoryImpl(diary, SectionsGoals(), SectionsNoWeights)),
        prefs,
        MutableTestClock(SECTIONS_TODAY),
        averagesSectionUseCases = AveragesSectionUseCases(
            GetCaloriesByMealUseCase(diary),
            GetNutrientHistoryUseCase(diary),
            GetMostLoggedFoodsUseCase(diary, SectionsFoods(present = setOf(1L))),
            GetWaterHistoryUseCase(water)
        )
    )

    @Test
    fun theSectionsCountTheAveragesDaysAndWaterCountsEveryDay() = runTest {
        val yesterday = SECTIONS_TODAY.minusDays(1)
        val diary = SectionsDiary(
            listOf(
                Logged(yesterday, MealType.BREAKFAST, 400.0, fiber = 8.0),
                Logged(yesterday.minusDays(1), MealType.DINNER, 800.0),
                Logged(yesterday.minusDays(2), MealType.DINNER, 600.0, foodId = 2L, name = "Rice"),
                // Today is not in the averages' range, which ends yesterday
                Logged(SECTIONS_TODAY, MealType.LUNCH, 5000.0)
            )
        )
        val water = SectionsWater(
            listOf(
                WaterEntry(date = yesterday.minusDays(200), amountMl = 100.0),
                WaterEntry(date = yesterday, amountMl = 3000.0),
                WaterEntry(date = SECTIONS_TODAY, amountMl = 9000.0)
            )
        )
        val prefs = FinishedDaysPrefs(days = setOf(yesterday), finishedOnly = false)
        prefs.profile.value = UserPreferences(unitSystem = UnitSystem.IMPERIAL, dailyWaterGoalMl = 2000.0)
        val vm = viewModel(diary, water, prefs)

        val logged = withTimeout(5_000) { vm.averagesSections.first { it.sections != null && !it.isReloading } }
        val sections = logged.sections!!
        assertEquals(MacroInterval.DAYS_30, sections.request.interval)
        assertEquals(yesterday, sections.request.to)
        assertEquals(3, sections.meals!!.countedDays)
        assertEquals(600.0, sections.meals!!.averageTotal, 1e-9)
        assertEquals(listOf("Oats", "Rice"), sections.foods!!.map { it.foodName })
        assertTrue(sections.foods!![0].canOpen)
        assertFalse(sections.foods!![1].canOpen)
        assertEquals(30, sections.water!!.days.size)
        assertEquals(100.0, sections.water!!.averageMl, 1e-9)
        assertTrue(logged.isImperial)
        assertEquals(2000.0, logged.waterGoalMl, 0.0)

        // Finished days only: the food sections count the one finished day; water still every day
        prefs.finishedOnly.value = true
        val finished = withTimeout(5_000) { vm.averagesSections.first { it.sections?.request?.finishedOnly == true && !it.isReloading } }
        assertEquals(1, finished.sections!!.meals!!.countedDays)
        assertEquals(400.0, finished.sections!!.meals!!.averageTotal, 1e-9)
        assertEquals(1, finished.sections!!.nutrients!!.days.size)
        assertEquals(8.0, finished.sections!!.nutrients!!.average(SecondaryNutrient.FIBER).average!!, 1e-9)
        assertEquals(30, finished.sections!!.water!!.days.size)

        // Another range, still counting the finished day only
        vm.onSelectMacroInterval(MacroInterval.DAYS_7)
        val week = withTimeout(5_000) { vm.averagesSections.first { it.sections?.request?.interval == MacroInterval.DAYS_7 && !it.isReloading } }
        assertEquals(1, week.sections!!.meals!!.countedDays)
        assertEquals(7, week.sections!!.water!!.days.size)
        assertEquals(yesterday.minusDays(6), week.sections!!.request.from)
    }

    @Test
    fun withoutTheUseCasesThereAreNoSections() = runTest {
        val vm = StatisticsViewModel(
            GetStatisticsUseCase(StatisticsRepositoryImpl(SectionsDiary(emptyList()), SectionsGoals(), SectionsNoWeights)),
            FinishedDaysPrefs(),
            MutableTestClock(SECTIONS_TODAY)
        )
        assertNull(vm.averagesSections.value.sections)
    }
}

/** The two new reads, on a real Room database: SUM keeps "not stated" apart from 0, and a food is its id and name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatsSectionsQueryTests {

    private lateinit var db: UserDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun entity(
        uuid: String,
        date: LocalDate,
        foodId: Long = 1L,
        name: String = "Oats",
        kcal: Double = 250.0,
        fiber: Double? = null,
        sodium: Double? = null,
        cholesterol: Double? = null
    ) = DiaryEntryEntity(
        uuid = uuid, dateEpochDay = date.toEpochDay(), mealType = MealType.LUNCH.name, foodId = foodId, foodName = name,
        userQuantity = 1.0, servingDescription = "100 g", gramWeight = 100.0,
        loggedCalories = kcal, loggedProtein = 1.0, loggedCarbs = 1.0, loggedFat = 1.0,
        loggedFiber = fiber, loggedSodium = sodium, loggedCholesterol = cholesterol
    )

    @Test
    fun aDaysNutrientIsNullOnlyWhenNoEntryStatedIt() = runBlocking {
        db.diaryDao().insertEntries(
            listOf(
                entity("a", DAY1, fiber = 4.0, sodium = null, cholesterol = 0.0),
                entity("b", DAY1, fiber = null, sodium = null, cholesterol = null),
                entity("c", DAY2, fiber = null, sodium = 120.0),
                entity("d", DAY3.plusDays(3), fiber = 99.0)
            )
        )
        // Read through the cached diary the app binds, which hands the read to the database
        val diary = CachedDiaryRepository(DiaryRepositoryImpl(db, SectionsGoals()), FiguresCache(CoroutineScope(Dispatchers.Unconfined), null))

        val days = diary.observeDailySecondaryNutrients(DAY1, DAY3).first().associateBy { it.date }

        assertEquals(setOf(DAY1, DAY2), days.keys)
        val first = days.getValue(DAY1)
        assertEquals(500.0, first.calories, 1e-9)
        assertEquals(4.0, first.fiberGrams!!, 1e-9)
        assertNull(first.sodiumMg)
        assertEquals(0.0, first.cholesterolMg!!, 0.0)
        assertNull(first.sugarGrams)
        assertNull(days.getValue(DAY2).fiberGrams)
        assertEquals(120.0, days.getValue(DAY2).sodiumMg!!, 1e-9)
    }

    @Test
    fun eachFoodIsCountedPerDayByItsIdAndName() = runBlocking {
        db.diaryDao().insertEntries(
            listOf(
                entity("a", DAY1, foodId = 1, name = "Oats", kcal = 300.0),
                entity("b", DAY1, foodId = 1, name = "Oats", kcal = 200.0),
                entity("c", DAY1, foodId = 1, name = "Oats, big bowl", kcal = 600.0),
                entity("d", DAY2, foodId = 200_000_001, name = "Soup", kcal = 400.0),
                entity("e", DAY3.plusDays(1), foodId = 1, name = "Oats")
            )
        )
        val diary = CachedDiaryRepository(DiaryRepositoryImpl(db, SectionsGoals()), FiguresCache(CoroutineScope(Dispatchers.Unconfined), null))

        val rows = diary.observeDailyFoodLogs(DAY1, DAY3).first().sortedWith(compareBy({ it.date }, { it.foodName }))

        assertEquals(
            listOf(
                DailyFoodLogs(DAY1, 1, "Oats", 2, 500.0),
                DailyFoodLogs(DAY1, 1, "Oats, big bowl", 1, 600.0),
                DailyFoodLogs(DAY2, 200_000_001, "Soup", 1, 400.0)
            ),
            rows
        )
    }
}

/** Where the sections sit and how they are wired. */
class AveragesSectionsSourceTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }
            .resolve(path)
            .readText()
            .replace("\r\n", "\n")

    @Test
    fun theSectionsSitBelowTheMacroSplitInTheAveragesView() {
        val stats = source("feature/statistics/StatisticsScreen.kt")
        val tab = stats.substring(stats.indexOf("private fun MacroAveragesTab("))
        val split = tab.indexOf("Macro distribution (actual vs target)")
        val sections = tab.indexOf("AveragesSectionsRoute(viewModel = viewModel, uiState = uiState)")

        assertTrue(split > 0)
        assertTrue(sections > split)
        // Each section is its own composable in its own file
        listOf(
            "MealCaloriesSection.kt" to "internal fun MealCaloriesSection(",
            "NutrientHistorySection.kt" to "internal fun NutrientHistorySection(",
            "MostLoggedFoodsSection.kt" to "internal fun MostLoggedFoodsSection(",
            "WaterHistorySection.kt" to "internal fun WaterHistorySection("
        ).forEach { (file, function) -> assertTrue(file, source("feature/statistics/$file").contains(function)) }
        assertTrue(source("core/di/DiModules.kt").contains("averagesSectionUseCases = AveragesSectionUseCases("))
    }

    @Test
    fun aMostLoggedFoodOpensItsDetailPageAsSearchDoes() {
        val nav = source("core/navigation/NavGraph.kt")
        assertTrue(nav.contains("onOpenFood = { foodId -> navController.navigate(Screen.FoodDetail.createRoute(foodId, homeViewModel.currentMeal().name, null)) }"))
        val foods = source("feature/statistics/MostLoggedFoodsSection.kt")
        assertTrue(foods.contains("if (food.canOpen) Modifier.mbClickable("))
    }
}
