package com.macrobase.app

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.SavedStateHandle
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.usecase.GetCalendarAdherenceUseCase
import com.macrobase.app.feature.calendar.CalendarUiState
import com.macrobase.app.feature.calendar.CalendarViewModel
import com.macrobase.app.feature.calendar.calendarCellColors
import com.macrobase.app.feature.calendar.calendarCellsToShow
import com.macrobase.app.feature.calendar.calendarGridDates
import com.macrobase.app.feature.calendar.calendarMissedText
import com.macrobase.app.feature.calendar.calendarOnTargetText
import com.macrobase.app.feature.calendar.calendarPlaceholderCells
import com.macrobase.app.feature.calendar.calendarWeekRows
import com.macrobase.app.feature.customfoods.CustomFoodsViewModel
import com.macrobase.app.feature.customfoods.customFoodFormIsEditing
import com.macrobase.app.feature.customfoods.customFoodFormShowsFields
import com.macrobase.app.feature.water.WaterUiState
import com.macrobase.app.feature.water.waterHeroText
import com.macrobase.app.feature.water.waterLogsEmptyText
import com.macrobase.app.feature.water.waterLogsTitle
import com.macrobase.app.feature.water.waterQuickAddActs
import com.macrobase.app.feature.weight.weightLogButtonActs
import com.macrobase.app.feature.weight.WeightGraphPanel
import com.macrobase.app.feature.weight.WeightUiState
import com.macrobase.app.feature.weight.weightGraphPanel
import com.macrobase.app.feature.weight.weightLogsEmptyText
import com.macrobase.app.feature.weight.weightLogsTitle
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/**
 * Polish step 4.14: a screen's first frame is drawn before its data arrives. It must already have
 * the final layout, with dashes where numbers will be, and never an empty-state line or a zero
 * that reads as a real figure.
 */
class FirstFrameTrackerTests {

    @Test
    fun theFirstWaterStateIsNotLoaded() {
        assertFalse(WaterUiState().isLoaded)
        assertFalse(WeightUiState().isLoaded)
    }

    @Test
    fun theWaterHeroShowsDashesUntilTheDayHasLoaded() {
        val hero = waterHeroText(WaterUiState())

        assertEquals("-", hero.total)
        assertEquals("-", hero.goal)
        assertEquals("-% of your daily goal", hero.share)
    }

    @Test
    fun theWaterHeroShowsTheDayOnceItHasLoaded() {
        val metric = waterHeroText(WaterUiState(totalIntakeMl = 750.0, dailyGoalMl = 3000.0, isLoaded = true))
        assertEquals("750", metric.total)
        assertEquals("3,000 mL", metric.goal)
        assertEquals("25% of your daily goal", metric.share)

        val imperial = waterHeroText(
            WaterUiState(totalIntakeMl = 236.588, dailyGoalMl = 2365.88, unitSystem = UnitSystem.IMPERIAL, isLoaded = true)
        )
        assertEquals("8", imperial.total)
        assertEquals("80 fl oz", imperial.goal)
    }

    // A loaded day with nothing logged is a real zero, and says so
    @Test
    fun aLoadedDayWithNoWaterShowsItsZero() {
        val hero = waterHeroText(WaterUiState(isLoaded = true))

        assertEquals("0", hero.total)
        assertEquals("0% of your daily goal", hero.share)
    }

    @Test
    fun theLogHeadingsHaveNoCountBeforeTheirListHasLoaded() {
        assertEquals("Water logs", waterLogsTitle(count = 0, loaded = false))
        assertEquals("Water logs (0)", waterLogsTitle(count = 0, loaded = true))
        assertEquals("Water logs (3)", waterLogsTitle(count = 3, loaded = true))
        assertEquals("Weight logs", weightLogsTitle(count = 0, loaded = false))
        assertEquals("Weight logs (0)", weightLogsTitle(count = 0, loaded = true))
        assertEquals("Weight logs (12)", weightLogsTitle(count = 12, loaded = true))
    }

    @Test
    fun theNothingLoggedLinesShowOnlyForALoadedEmptyList() {
        assertNull(waterLogsEmptyText(count = 0, loaded = false))
        assertEquals("No water logged for this date. Use quick add above to log water.", waterLogsEmptyText(count = 0, loaded = true))
        assertNull(waterLogsEmptyText(count = 2, loaded = true))
        assertNull(weightLogsEmptyText(count = 0, loaded = false))
        assertEquals("No weight logs for this interval.", weightLogsEmptyText(count = 0, loaded = true))
        assertNull(weightLogsEmptyText(count = 2, loaded = true))
    }

    // Review D6: before the first answer Weight's button says "Log weight" for a day that may have a weigh-in, and
    // Water's chips show metric amounts to an imperial user. Neither acts until the answer is in
    @Test
    fun theWeightButtonAndTheWaterChipsActOnlyOnceTheFirstAnswerIsIn() {
        assertFalse(weightLogButtonActs(WeightUiState()))
        assertTrue(weightLogButtonActs(WeightUiState(isLoaded = true)))
        assertFalse(waterQuickAddActs(WaterUiState()))
        // Water's first answer carries the units with it
        assertTrue(waterQuickAddActs(WaterUiState(unitSystem = UnitSystem.IMPERIAL, isLoaded = true)))
    }

    @Test
    fun theWeightButtonAndTheWaterChipsCheckTheDayTheyWereDrawnFor() {
        fun source(path: String) = listOf(java.io.File("src/main/java/com/macrobase/app/$path"), java.io.File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")
        val weight = source("feature/weight/WeightScreen.kt")
        val water = source("feature/water/WaterScreen.kt")

        assertTrue(weight.contains("if (weightLogButtonActs(page)) {"))
        assertTrue(water.contains("onClick = { if (waterQuickAddActs(page)) viewModel.addWater(ml, onSaved = { addHaptics.confirm() }) }"))
        assertTrue(water.contains("onClick = { if (waterQuickAddActs(page)) showCustomAmountDialog = true }"))
        // No dimmed look that would light up a frame later
        assertFalse(weight.contains("enabled = page.isLoaded"))
        assertFalse(water.contains("enabled = page.isLoaded"))
    }

    @Test
    fun theWeightGraphsPanelWaitsQuietlyForTheFirstAnswer() {
        assertEquals(WeightGraphPanel.LOADING, weightGraphPanel(loaded = false, entryCount = 0))
        // Never the "no weigh-ins" line before the range is known to hold none
        assertEquals(WeightGraphPanel.NEEDS_MORE, weightGraphPanel(loaded = true, entryCount = 0))
        // One weigh-in is a chart of a single dot with its weight (Phase 5, step 5.3)
        assertEquals(WeightGraphPanel.GRAPH, weightGraphPanel(loaded = true, entryCount = 1))
        assertEquals(WeightGraphPanel.GRAPH, weightGraphPanel(loaded = true, entryCount = 2))
    }
}

/** The calendar's grid has its month's rows before the month's days arrive. */
@OptIn(ExperimentalCoroutinesApi::class)
class FirstFrameCalendarTests {

    /** A diary whose months answer with [days]. */
    private class Diary(private val days: List<CalendarDaySummary> = emptyList()) : DiaryRepository {
        override fun observeFirstLogDate(): kotlinx.coroutines.flow.Flow<java.time.LocalDate?> = kotlinx.coroutines.flow.flowOf(null)
        override suspend fun addEntries(entries: List<DiaryEntry>) {}
        override suspend fun addEntry(entry: DiaryEntry) = 0L
        override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
        override fun observeDiaryForDate(date: LocalDate) = flowOf(DailyNutritionSummary(date = date))
        override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
        override suspend fun updateEntry(entry: DiaryEntry) {}
        override suspend fun deleteEntry(entryId: Long) {}
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = days
        override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(days)
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
    }

    private val today = LocalDate.of(2026, 10, 20)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun loadedMonth(yearMonth: YearMonth): CalendarUiState = runBlocking {
        val vm = CalendarViewModel(GetCalendarAdherenceUseCase(Diary()), MutableTestClock(today))
        vm.onSelectMonth(yearMonth)
        withTimeout(5_000) { vm.uiState.first { it.isLoaded && it.displayedYearMonth == yearMonth } }
    }

    @Test
    fun aMonthHasFourFiveOrSixWeekRows() {
        // February 2026 starts on a Sunday and has 28 days
        assertEquals(4, calendarWeekRows(YearMonth.of(2026, 2)))
        assertEquals(5, calendarWeekRows(YearMonth.of(2026, 10)))
        // August 2026 starts on a Saturday and has 31 days
        assertEquals(6, calendarWeekRows(YearMonth.of(2026, 8)))
    }

    @Test
    fun theGridIsWholeWeeksFromSundayAroundTheMonth() {
        val october = calendarGridDates(YearMonth.of(2026, 10))

        assertEquals(LocalDate.of(2026, 9, 27), october.first())
        assertEquals(LocalDate.of(2026, 10, 31), october.last())
        assertEquals(35, october.size)
        assertEquals(october.sorted(), october)
    }

    // The same days in the same places, so the grid does not change size when the month arrives
    @Test
    fun theGridBeforeTheMonthLoadsHasTheLoadedMonthsDays() {
        for (month in listOf(YearMonth.of(2026, 2), YearMonth.of(2026, 10), YearMonth.of(2026, 8))) {
            val loaded = loadedMonth(month)
            val before = calendarCellsToShow(CalendarUiState(displayedYearMonth = month, today = today))

            assertEquals(month.toString(), loaded.dayCells.map { it.date }, before.map { it.date })
            assertEquals(month.toString(), loaded.dayCells.map { it.dayNumber }, before.map { it.dayNumber })
            assertEquals(month.toString(), loaded.dayCells.map { it.isCurrentMonth }, before.map { it.isCurrentMonth })
            assertEquals(month.toString(), loaded.dayCells.map { it.isToday }, before.map { it.isToday })
            assertEquals(month.toString(), calendarWeekRows(month) * 7, loaded.dayCells.size)
        }
    }

    @Test
    fun onceLoadedTheGridShowsTheMonthsOwnCells() {
        val loaded = loadedMonth(YearMonth.of(2026, 10))

        assertEquals(loaded.dayCells, calendarCellsToShow(loaded))
        assertTrue(loaded.dayCells.none { it.isPlaceholder })
    }

    // A past day of an unloaded month is not known to be missed, so it has no fill yet
    @Test
    fun aDayNotLoadedYetHasNoFill() {
        val cells = calendarPlaceholderCells(YearMonth.of(2026, 10), today)
        val past = cells.single { it.isCurrentMonth && it.dayNumber == 5 }
        val padding = cells.first()

        assertTrue(past.isPlaceholder)
        assertEquals(Color.Transparent to AppColors.TextMuted, calendarCellColors(past))
        assertEquals(Color.Transparent, calendarCellColors(padding).first)
        assertEquals(today, cells.single { it.isToday }.date)
    }

    @Test
    fun theSummaryShowsDashesUntilTheMonthHasLoaded() {
        assertEquals("-", calendarMissedText(daysMissed = 0, loaded = false))
        assertEquals("-", calendarOnTargetText(greenPercentage = 0, loaded = false))
        assertEquals("0 days", calendarMissedText(daysMissed = 0, loaded = true))
        assertEquals("1 day", calendarMissedText(daysMissed = 1, loaded = true))
        assertEquals("80%", calendarOnTargetText(greenPercentage = 80, loaded = true))
    }

    @Test
    fun theFirstStateIsTheClocksMonthNotYetLoaded() {
        val vm = CalendarViewModel(GetCalendarAdherenceUseCase(Diary()), MutableTestClock(today))
        val first = vm.uiState.value

        assertFalse(first.isLoaded)
        assertEquals(YearMonth.of(2026, 10), first.displayedYearMonth)
        assertEquals(today, first.today)
        // Its days are not in the state yet: the grid draws their placeholders
        assertTrue(first.dayCells.isEmpty())
        assertEquals(35, calendarCellsToShow(first).size)
    }
}

/** The custom food form opened for a stored food is an edit form from its first frame. */
@OptIn(ExperimentalCoroutinesApi::class)
class FirstFrameCustomFoodFormTests {

    private class Foods(private val stored: CustomFood? = null) : FoodRepository {
        override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
        override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
        override suspend fun getFavoriteFoods() = emptyList<Food>()
        override fun observeCustomFoods() = flowOf(emptyList<Food>())
        override suspend fun getCustomFoods() = emptyList<Food>()
        override suspend fun saveCustomFood(food: CustomFood) = 0L
        override suspend fun deleteCustomFood(id: Long) {}
        override suspend fun getCustomFood(id: Long): CustomFood? = stored?.takeIf { it.id == id }
    }

    private val storedFood = CustomFood(
        id = 7L,
        uuid = "stored",
        name = "Protein bar",
        servingSize = 1.0,
        servingUnit = ServingUnit.SERVING,
        nutritionPerServing = Nutrition(calories = 200.0, proteinGrams = 20.0, carbsGrams = 20.0, fatGrams = 8.0)
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aFormOpenedWithAFoodsIdIsAnEditFormBeforeThatFoodHasLoaded() {
        assertTrue(customFoodFormIsEditing(foodId = 7L, loadFinished = false, foodFound = false))
        assertTrue(customFoodFormIsEditing(foodId = 7L, loadFinished = true, foodFound = true))
        assertFalse(customFoodFormIsEditing(foodId = 0L, loadFinished = false, foodFound = false))
    }

    // As before this step: a food deleted elsewhere leaves a form for a new one
    @Test
    fun aFoodThatIsGoneLeavesAFormForANewFood() {
        assertFalse(customFoodFormIsEditing(foodId = 7L, loadFinished = true, foodFound = false))
    }

    @Test
    fun anEditFormsFieldsWaitForTheFoodAndANewFormsDoNot() {
        assertTrue(customFoodFormShowsFields(foodId = 0L, loadFinished = false, formHasContent = false))
        assertFalse(customFoodFormShowsFields(foodId = 7L, loadFinished = false, formHasContent = false))
        assertTrue(customFoodFormShowsFields(foodId = 7L, loadFinished = true, formHasContent = true))
        // A form brought back after the app was closed already holds what was typed
        assertTrue(customFoodFormShowsFields(foodId = 7L, loadFinished = false, formHasContent = true))
    }

    @Test
    fun theLoadIsFinishedOnceTheFoodFillsTheForm() {
        val vm = CustomFoodsViewModel(Foods(storedFood), SavedStateHandle())
        assertFalse(vm.editLoadFinished.value)

        vm.openForEdit(storedFood.id)

        assertTrue(vm.editLoadFinished.value)
        assertEquals("Protein bar", vm.form.value.name)
        assertEquals(storedFood.id, vm.existingFood.value?.id)
    }

    // Without this the fields would wait for ever for a food that was deleted
    @Test
    fun theLoadIsFinishedWhenTheFoodIsGoneToo() {
        val vm = CustomFoodsViewModel(Foods(), SavedStateHandle())

        vm.openForEdit(storedFood.id)

        assertTrue(vm.editLoadFinished.value)
        assertNull(vm.existingFood.value)
    }
}
