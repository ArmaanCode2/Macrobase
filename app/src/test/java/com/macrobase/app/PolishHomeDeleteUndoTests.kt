package com.macrobase.app

import com.macrobase.app.feature.dashboard.homeDoneMessage
import com.macrobase.app.feature.dashboard.homeDoneActionLabel
import com.macrobase.app.feature.dashboard.HomeDone
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.CompletableDeferred
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import com.macrobase.app.core.designsystem.components.MbMessages
import com.macrobase.app.core.util.WRITE_FAILED_MESSAGE
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.FoodSource
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.Meal
import com.macrobase.app.domain.model.MealConfiguration
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.feature.dashboard.HomeDeleteUndo
import com.macrobase.app.feature.dashboard.HomeViewModel
import com.macrobase.app.feature.dashboard.hasEntry
import com.macrobase.app.feature.dashboard.summaryWithoutEntries
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate

private val UNDO_TODAY: LocalDate = LocalDate.of(2026, 12, 11)

/** A logged food with its id, as the diary hands it to Home. */
private fun loggedFood(
    id: Long,
    name: String,
    meal: MealType,
    calories: Double,
    date: LocalDate = UNDO_TODAY,
    fiber: Double? = null,
    sugar: Double? = null,
    sodium: Double? = null
): DiaryEntry {
    val serving = Serving(description = "1 bowl", gramWeight = 150.0, isDefault = true)
    val nutrition = Nutrition(
        calories = calories,
        proteinGrams = calories / 20.0,
        carbsGrams = calories / 10.0,
        fatGrams = calories / 40.0,
        fiberGrams = fiber,
        sugarGrams = sugar,
        sodiumMg = sodium
    )
    return DiaryEntry(
        id = id,
        uuid = "e-$id",
        date = date,
        mealType = meal,
        food = Food(id = 1_896_880_878_330_341L + id, uuid = "f-$id", source = FoodSource.BUILT_IN, name = name, nutrition = nutrition, servings = listOf(serving)),
        serving = serving,
        quantity = 1.5,
        calculatedNutrition = nutrition,
        loggedAt = Instant.ofEpochMilli(1_790_000_000_000L + id)
    )
}

/** A day's summary of [entries], built as the diary builds it: every meal listed, totals in id order. */
private fun daySummary(date: LocalDate, entries: List<DiaryEntry>, calorieGoal: Double = 2000.0): DailyNutritionSummary {
    val ordered = entries.filter { it.date == date }.sortedBy { it.id }
    val secondary = ordered.fold(Nutrition.ZERO) { total, entry -> total + entry.calculatedNutrition }
    return DailyNutritionSummary(
        date = date,
        totalCaloriesIntake = ordered.sumOf { it.calculatedNutrition.calories },
        calorieGoal = calorieGoal,
        totalProteinGrams = ordered.sumOf { it.calculatedNutrition.proteinGrams },
        totalCarbsGrams = ordered.sumOf { it.calculatedNutrition.carbsGrams },
        totalFatGrams = ordered.sumOf { it.calculatedNutrition.fatGrams },
        totalFiberGrams = secondary.fiberGrams,
        totalSugarGrams = secondary.sugarGrams,
        totalSodiumMg = secondary.sodiumMg,
        totalWaterMl = 750.0,
        meals = MealType.entries.map { type -> Meal(type, ordered.filter { it.mealType == type }) }
    )
}

/**
 * Polish phase 4: the day Home shows while a deleted food can still be brought back. The food
 * leaves its meal and every total, by the diary's own rules, and nothing else changes.
 */
class HiddenEntrySummaryTests {

    private val rice = loggedFood(1, "Rice", MealType.LUNCH, 300.0, fiber = 1.5, sugar = 0.0, sodium = 5.0)
    private val dal = loggedFood(2, "Dal", MealType.LUNCH, 220.0, fiber = 6.0, sodium = 310.0)
    private val oats = loggedFood(3, "Oats", MealType.BREAKFAST, 250.0)
    private val nuts = loggedFood(4, "Nuts", MealType.PM_SNACK, 180.0, fiber = 0.0)
    private val day = daySummary(UNDO_TODAY, listOf(rice, dal, oats, nuts), calorieGoal = 1800.0)

    @Test
    fun theFoodLeavesItsMealAndEveryTotal() {
        val shown = summaryWithoutEntries(day, setOf(dal.id))

        assertEquals(listOf("Rice"), shown.meals.single { it.type == MealType.LUNCH }.entries.map { it.food.name })
        assertEquals(300.0, shown.meals.single { it.type == MealType.LUNCH }.totalCalories, 0.0)
        assertEquals(730.0, shown.totalCaloriesIntake, 0.0)
        assertEquals(730.0 / 20.0, shown.totalProteinGrams, 1e-9)
        assertEquals(730.0 / 10.0, shown.totalCarbsGrams, 1e-9)
        assertEquals(730.0 / 40.0, shown.totalFatGrams, 1e-9)
        assertEquals(1.5, shown.totalFiberGrams!!, 0.0)
        assertEquals(5.0, shown.totalSodiumMg!!, 0.0)
        assertFalse(shown.hasEntry(dal.id))
        assertTrue(shown.hasEntry(rice.id))
    }

    @Test
    fun theTotalsAreTheOnesTheDayHasOnceTheFoodIsReallyDeleted() {
        for (gone in listOf(rice, dal, oats, nuts)) {
            val real = daySummary(UNDO_TODAY, listOf(rice, dal, oats, nuts) - gone, calorieGoal = 1800.0)

            assertEquals(gone.food.name, real, summaryWithoutEntries(day, setOf(gone.id)))
        }
    }

    @Test
    fun theGoalTheSplitAndTheWaterStayAsTheyAre() {
        val shown = summaryWithoutEntries(day.copy(proteinPercentage = 30.0, carbPercentage = 40.0, fatPercentage = 30.0), setOf(rice.id))

        assertEquals(1800.0, shown.calorieGoal, 0.0)
        assertEquals(750.0, shown.totalWaterMl, 0.0)
        assertEquals(30.0, shown.proteinPercentage, 0.0)
        assertEquals(40.0, shown.carbPercentage, 0.0)
        assertEquals(30.0, shown.fatPercentage, 0.0)
        assertEquals(UNDO_TODAY, shown.date)
    }

    @Test
    fun aMealLeftWithNoFoodIsEmptyAndACoreMealStillShows() {
        val shown = summaryWithoutEntries(day, setOf(oats.id))

        val breakfast = shown.meals.single { it.type == MealType.BREAKFAST }
        assertTrue(breakfast.entries.isEmpty())
        assertEquals(0.0, breakfast.totalCalories, 0.0)
        // Breakfast keeps its header and shows the empty tile
        assertTrue(MealConfiguration.getVisibleMeals(shown.meals).any { it.type == MealType.BREAKFAST })
    }

    @Test
    fun aSnackLeftWithNoFoodLeavesHome() {
        assertTrue(MealConfiguration.getVisibleMeals(day.meals).any { it.type == MealType.PM_SNACK })

        val shown = summaryWithoutEntries(day, setOf(nuts.id))

        assertFalse(MealConfiguration.getVisibleMeals(shown.meals).any { it.type == MealType.PM_SNACK })
    }

    // AGENTS.md section 2.4: a nutrient no remaining food states is unknown, never 0
    @Test
    fun aNutrientOnlyTheHiddenFoodStatedBecomesUnknownNotZero() {
        val onlySugar = summaryWithoutEntries(day, setOf(rice.id))

        // Rice was the one food with sugar: Dal, Oats and Nuts do not state it
        assertNull(onlySugar.totalSugarGrams)
        assertEquals(6.0, onlySugar.totalFiberGrams!!, 0.0)
        assertEquals(310.0, onlySugar.totalSodiumMg!!, 0.0)
    }

    @Test
    fun aStatedZeroStaysAZero() {
        // Only Nuts, which states 0 g of fibre, is left with a fibre value
        val shown = summaryWithoutEntries(day, setOf(rice.id, dal.id))

        assertEquals(0.0, shown.totalFiberGrams!!, 0.0)
        assertNull(shown.totalSugarGrams)
        assertNull(shown.totalSodiumMg)
    }

    @Test
    fun withEveryFoodHiddenTheDayIsEmptyAndItsSecondaryTotalsUnknown() {
        val shown = summaryWithoutEntries(day, setOf(rice.id, dal.id, oats.id, nuts.id))

        assertEquals(0.0, shown.totalCaloriesIntake, 0.0)
        assertEquals(0.0, shown.totalProteinGrams, 0.0)
        assertNull(shown.totalFiberGrams)
        assertNull(shown.totalSugarGrams)
        assertNull(shown.totalSodiumMg)
        assertTrue(shown.meals.all { it.entries.isEmpty() })
        assertEquals(MealType.entries.toList(), shown.meals.map { it.type })
    }

    @Test
    fun anEntryThatIsNotInTheDayChangesNothing() {
        assertSame(day, summaryWithoutEntries(day, setOf(99L)))
        assertSame(day, summaryWithoutEntries(day, emptySet()))
    }

    @Test
    fun theOtherMealsAndFoodsAreTheSameObjects() {
        val shown = summaryWithoutEntries(day, setOf(dal.id))

        assertSame(day.meals.single { it.type == MealType.BREAKFAST }, shown.meals.single { it.type == MealType.BREAKFAST })
        assertSame(rice, shown.meals.single { it.type == MealType.LUNCH }.entries.single())
        // The day it was made from is untouched
        assertEquals(2, day.meals.single { it.type == MealType.LUNCH }.entries.size)
        assertEquals(950.0, day.totalCaloriesIntake, 0.0)
    }
}

/** The same rule against the real diary table: hiding a food shows the day a real delete leaves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HiddenEntryAgainstTheDiaryTests {

    private lateinit var db: UserDatabase
    private lateinit var diary: DiaryRepositoryImpl

    private val goals = object : GoalsRepository {
        private val state = MutableStateFlow(Goal(dailyCalorieGoal = 1900.0))
        override suspend fun getGoals() = state.value
        override fun observeGoals() = state
        override suspend fun updateGoals(goals: Goal) { state.value = goals }
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        diary = DiaryRepositoryImpl(db, goals)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun hidingAFoodShowsExactlyTheDayItsRealDeleteLeaves() = runBlocking {
        // Logged out of meal order, with awkward decimals, so a different order of adding would show
        diary.addEntries(
            listOf(
                loggedFood(0, "Roti", MealType.DINNER, 181.3, fiber = 2.7, sodium = 120.1).copy(uuid = "a"),
                loggedFood(0, "Oats", MealType.BREAKFAST, 249.9, sugar = 0.7).copy(uuid = "b"),
                loggedFood(0, "Dal", MealType.LUNCH, 220.1, fiber = 6.3).copy(uuid = "c"),
                loggedFood(0, "Curd", MealType.BREAKFAST, 119.7, sugar = 4.1, sodium = 40.3).copy(uuid = "d"),
                loggedFood(0, "Rice", MealType.LUNCH, 300.7).copy(uuid = "e")
            )
        )
        val before = diary.getDiaryForDate(UNDO_TODAY)
        val ids = before.meals.flatMap { it.entries }.map { it.id }
        assertEquals(5, ids.size)

        for (id in ids) {
            val hidden = summaryWithoutEntries(diary.getDiaryForDate(UNDO_TODAY), setOf(id))
            diary.deleteEntry(id)

            assertEquals("entry $id", diary.getDiaryForDate(UNDO_TODAY), hidden)
        }
        assertTrue(diary.getDiaryForDate(UNDO_TODAY).meals.all { it.entries.isEmpty() })
    }
}

/**
 * Polish phase 4: Home's swipe Delete is a delayed delete with an Undo. Nothing is written until
 * the delete is made real, and it is never a delete followed by a re-insert.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeDeleteUndoTests {

    private val testDispatcher = StandardTestDispatcher()
    private val today = UNDO_TODAY
    private val yesterday = today.minusDays(1)

    private val rice = loggedFood(1, "Rice", MealType.LUNCH, 300.0, fiber = 1.5, sugar = 0.0)
    private val dal = loggedFood(2, "Dal", MealType.LUNCH, 220.0, fiber = 6.0)
    private val oats = loggedFood(3, "Oats", MealType.BREAKFAST, 250.0)
    private val roti = loggedFood(4, "Roti", MealType.DINNER, 180.0, date = yesterday)

    /** A diary whose day follows its entries, as the real one does, and that records every write. */
    private class LiveDiary(initial: List<DiaryEntry>) : DiaryRepository {
        override fun observeFirstLogDate(): kotlinx.coroutines.flow.Flow<java.time.LocalDate?> = kotlinx.coroutines.flow.flowOf(null)
        val entries = MutableStateFlow(initial)
        val deleted = mutableListOf<Long>()
        var inserts = 0
        var updates = 0
        var failDeletes = false

        /** While set, a delete waits here half-way, as a slow disk would hold it. */
        var deleteGate: CompletableDeferred<Unit>? = null

        /** While true a delete is stored but the day's flow has not answered yet, until [publish]. */
        var holdFlow = false
        private var stored: List<DiaryEntry>? = null

        fun publish() {
            stored?.let { entries.value = it }
            stored = null
            holdFlow = false
        }

        override fun observeDiaryForDate(date: LocalDate): Flow<DailyNutritionSummary> = entries.map { daySummary(date, it) }
        override suspend fun getDiaryForDate(date: LocalDate) = daySummary(date, entries.value)
        override suspend fun addEntries(entries: List<DiaryEntry>) { inserts += entries.size }
        override suspend fun addEntry(entry: DiaryEntry): Long { inserts++; return 0L }
        override suspend fun getEntryById(entryId: Long) = entries.value.firstOrNull { it.id == entryId }
        override suspend fun updateEntry(entry: DiaryEntry) { updates++ }
        override suspend fun deleteEntry(entryId: Long) {
            if (failDeletes) throw IllegalStateException("SQLITE_FULL: database or disk is full")
            deleteGate?.await()
            deleted += entryId
            val left = (stored ?: entries.value).filterNot { it.id == entryId }
            if (holdFlow) stored = left else entries.value = left
        }
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<CalendarDaySummary>()
        override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<CalendarDaySummary>())
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()

        fun has(entry: DiaryEntry) = (stored ?: entries.value).any { it.id == entry.id }
    }

    private val diary = LiveDiary(listOf(rice, dal, oats, roti))
    private val basket = InMemoryBasketRepository()
    private val clock = MutableTestClock(today)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun home() = HomeViewModel(
        getDailyDiaryUseCase = GetDailyDiaryUseCase(diary),
        deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(diary),
        addFoodToBasketUseCase = AddFoodToBasketUseCase(basket),
        clock = clock
    )

    /** Home on screen: its day is collected, as the screen collects it. */
    private fun TestScope.homeOnScreen(): HomeViewModel {
        val vm = home()
        backgroundScope.launch { vm.day.collect { } }
        advanceUntilIdle()
        return vm
    }

    private fun HomeViewModel.foods(): List<String> = day.value.summary.meals.flatMap { it.entries }.map { it.food.name }

    // ---------------------------------------------------------------------------------------
    // Delete hides, and writes nothing
    // ---------------------------------------------------------------------------------------

    @Test
    fun deleteTakesTheFoodOffHomeAndWritesNothing() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        assertEquals(listOf("Oats", "Rice", "Dal"), vm.foods())
        assertEquals(770.0, vm.day.value.summary.totalCaloriesIntake, 0.0)

        vm.deleteEntryWithUndo(dal.id)
        advanceUntilIdle()

        assertEquals(dal.id, vm.pendingDeleteId.value)
        assertEquals(listOf("Oats", "Rice"), vm.foods())
        // The hero number, the bar and the rings read these totals; the meal reads its own
        assertEquals(550.0, vm.day.value.summary.totalCaloriesIntake, 0.0)
        assertEquals(550.0 / 20.0, vm.day.value.summary.totalProteinGrams, 1e-9)
        assertEquals(1.5, vm.day.value.summary.totalFiberGrams!!, 0.0)
        assertEquals(300.0, vm.day.value.summary.meals.single { it.type == MealType.LUNCH }.totalCalories, 0.0)
        // Nothing is written while the delete waits: killed now, the app would still have the food
        assertTrue(diary.has(dal))
        assertTrue(diary.deleted.isEmpty())
        assertEquals(0, diary.inserts)
        assertEquals(0, diary.updates)
        assertNull(vm.writes.error.value)
    }

    @Test
    fun theHiddenDayIsTheDayARealDeleteLeaves() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(rice.id)
        advanceUntilIdle()

        assertEquals(daySummary(today, listOf(dal, oats, roti)), vm.day.value.summary)
        assertTrue(vm.day.value.loaded)
    }

    @Test
    fun deletingTheOnlyFoodOfAMealLeavesTheMealEmpty() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(oats.id)
        advanceUntilIdle()

        assertTrue(vm.day.value.summary.meals.single { it.type == MealType.BREAKFAST }.entries.isEmpty())
        assertEquals(520.0, vm.day.value.summary.totalCaloriesIntake, 0.0)
    }

    @Test
    fun deleteClosesTheOpenRow() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        vm.setRevealedEntry(dal.id)

        vm.deleteEntryWithUndo(dal.id)

        assertNull(vm.revealedEntryId.value)
    }

    // ---------------------------------------------------------------------------------------
    // Undo
    // ---------------------------------------------------------------------------------------

    @Test
    fun undoBringsBackTheVeryDayThatWasThere() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val before = vm.day.value.summary

        vm.deleteEntryWithUndo(dal.id)
        advanceUntilIdle()
        vm.undoDelete(dal.id)
        advanceUntilIdle()

        assertSame(before, vm.day.value.summary)
        assertSame(dal, vm.day.value.summary.meals.single { it.type == MealType.LUNCH }.entries.last())
        assertNull(vm.pendingDeleteId.value)
        // Undo wrote nothing either: no delete, and never a re-insert
        assertTrue(diary.deleted.isEmpty())
        assertEquals(0, diary.inserts)
        assertEquals(0, diary.updates)
    }

    @Test
    fun undoneTheDeleteIsNeverMadeLater() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        vm.undoDelete(dal.id)
        // What would have made it real: its message leaving, the day changing, Home being left
        vm.commitPendingDelete(dal.id)
        vm.commitPendingDelete()
        vm.onNextDay()
        advanceUntilIdle()

        assertTrue(diary.has(dal))
        assertTrue(diary.deleted.isEmpty())
    }

    @Test
    fun undoForAnotherEntryOrAfterTheDeleteIsRealDoesNothing() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        vm.undoDelete(rice.id)
        assertEquals(dal.id, vm.pendingDeleteId.value)

        vm.commitPendingDelete()
        advanceUntilIdle()
        vm.undoDelete(dal.id)
        advanceUntilIdle()

        assertFalse(diary.has(dal))
        assertEquals(0, diary.inserts)
        assertEquals(listOf("Oats", "Rice"), vm.foods())
    }

    // ---------------------------------------------------------------------------------------
    // What makes the delete real
    // ---------------------------------------------------------------------------------------

    @Test
    fun theMessageLeavingMakesTheDeleteReal() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        vm.commitPendingDelete(dal.id)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.pendingDeleteId.value)
        assertEquals(listOf("Oats", "Rice"), vm.foods())
        // Home now shows the diary's own day again, with nothing hidden
        assertEquals(daySummary(today, diary.entries.value), vm.day.value.summary)
    }

    // Room answers a moment after the delete returns; shown in between, the row would flash back
    @Test
    fun theRowStaysHiddenUntilTheDiarysFlowHasDroppedIt() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        diary.holdFlow = true

        vm.deleteEntryWithUndo(dal.id)
        vm.commitPendingDelete(dal.id)
        runCurrent()

        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.pendingDeleteId.value)
        assertEquals(listOf("Oats", "Rice"), vm.foods())

        diary.publish()
        advanceUntilIdle()

        assertEquals(listOf("Oats", "Rice"), vm.foods())
        assertEquals(daySummary(today, diary.entries.value), vm.day.value.summary)
    }

    // An older message leaving late (it was replaced by the newer delete's) must not touch the newer delete
    @Test
    fun aMessageLeavingForAnEntryThatIsNotWaitingDoesNothing() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        vm.commitPendingDelete(rice.id)
        advanceUntilIdle()

        assertTrue(diary.deleted.isEmpty())
        assertEquals(dal.id, vm.pendingDeleteId.value)
    }

    @Test
    fun aSecondDeleteMakesTheFirstRealAndWaitsItself() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        vm.deleteEntryWithUndo(rice.id)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertEquals(rice.id, vm.pendingDeleteId.value)
        assertTrue(diary.has(rice))
        assertEquals(listOf("Oats"), vm.foods())

        // The first can no longer be undone; the second still can
        vm.undoDelete(dal.id)
        vm.undoDelete(rice.id)
        advanceUntilIdle()
        assertEquals(listOf("Oats", "Rice"), vm.foods())
        assertEquals(listOf(dal.id), diary.deleted)
    }

    @Test
    fun deletingTheSameEntryTwiceKeepsItWaitingOnce() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        vm.deleteEntryWithUndo(dal.id)
        advanceUntilIdle()

        assertTrue(diary.deleted.isEmpty())
        assertEquals(dal.id, vm.pendingDeleteId.value)
    }

    @Test
    fun changingTheDayMakesTheDeleteReal() = runTest(testDispatcher) {
        for (change in listOf<(HomeViewModel) -> Unit>({ it.onPreviousDay() }, { it.onNextDay() }, { it.onSelectDate(today.minusDays(5)) })) {
            diary.entries.value = listOf(rice, dal, oats, roti)
            diary.deleted.clear()
            val vm = homeOnScreen()

            vm.deleteEntryWithUndo(dal.id)
            change(vm)
            advanceUntilIdle()

            assertEquals(listOf(dal.id), diary.deleted)
            assertNull(vm.pendingDeleteId.value)
        }
    }

    @Test
    fun pickingTheDayAlreadyOnScreenKeepsTheDeleteWaiting() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        vm.onSelectDate(today)
        vm.resetToToday()
        advanceUntilIdle()

        assertTrue(diary.deleted.isEmpty())
        assertEquals(dal.id, vm.pendingDeleteId.value)
    }

    @Test
    fun goingBackToTodayFromAnotherDayMakesTheDeleteReal() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        vm.onPreviousDay()
        advanceUntilIdle()

        vm.deleteEntryWithUndo(roti.id)
        vm.resetToToday()
        advanceUntilIdle()

        assertEquals(listOf(roti.id), diary.deleted)
    }

    // BUG-040's move to the new day after midnight is a day change too
    @Test
    fun theMoveToANewDayAfterMidnightMakesTheDeleteReal() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        clock.advanceBy(java.time.Duration.ofDays(1))
        vm.onAppResumed()
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertEquals(today.plusDays(1), vm.selectedDate.value)
    }

    @Test
    fun comingBackToTheAppOnTheSameDayKeepsNothingWaiting() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        // Leaving Home or the app: the screen's lifecycle effect calls this
        vm.commitPendingDelete()
        vm.onAppResumed()
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.pendingDeleteId.value)
    }

    @Test
    fun aClearedViewModelMakesItsWaitingDeleteReal() = runTest(testDispatcher) {
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = home() as T
        }
        val vm = ViewModelProvider(store, factory)[HomeViewModel::class.java]

        vm.deleteEntryWithUndo(dal.id)
        store.clear()
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.pendingDeleteId.value)
    }

    @Test
    fun aClearedViewModelWithNothingWaitingDeletesNothing() = runTest(testDispatcher) {
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = home() as T
        }
        val vm = ViewModelProvider(store, factory)[HomeViewModel::class.java]

        vm.deleteEntryWithUndo(dal.id)
        vm.undoDelete(dal.id)
        store.clear()
        advanceUntilIdle()

        assertTrue(diary.deleted.isEmpty())
    }

    // The app is left (the delete starts) and closed at once (the ViewModel is cleared) while the disk is still busy
    @Test
    fun aDeleteAlreadyStartedIsFinishedEvenIfTheViewModelIsCleared() = runTest(testDispatcher) {
        // As on the phone's main thread, where a write starts in the call that asks for it
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = home() as T
        }
        val vm = ViewModelProvider(store, factory)[HomeViewModel::class.java]
        val gate = CompletableDeferred<Unit>()
        diary.deleteGate = gate

        vm.deleteEntryWithUndo(dal.id)
        vm.commitPendingDelete()
        store.clear()
        assertTrue(diary.deleted.isEmpty())
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
    }

    // ---------------------------------------------------------------------------------------
    // A delete that fails
    // ---------------------------------------------------------------------------------------

    @Test
    fun aDeleteThatFailsBringsTheRowBackAndShowsTheMessage() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val before = vm.day.value.summary
        diary.failDeletes = true

        vm.deleteEntryWithUndo(dal.id)
        advanceUntilIdle()
        assertEquals(listOf("Oats", "Rice"), vm.foods())
        vm.commitPendingDelete(dal.id)
        advanceUntilIdle()

        assertEquals(WRITE_FAILED_MESSAGE, vm.writes.error.value)
        assertSame(before, vm.day.value.summary)
        assertNull(vm.pendingDeleteId.value)
        assertTrue(diary.has(dal))
    }

    // A copy made while "Entry deleted" is up is not shown, as the Undo must stay; a screen reader still hears it, once
    @Test
    fun aMessageAnUndoKeepsOffTheScreenIsStillReadOut() = runTest(testDispatcher) {
        val messages = MbMessages()
        val heard = mutableListOf<String>()
        backgroundScope.launch { messages.notShown.collect { heard += it } }

        messages.show("Lunch copied to basket", "View") {}
        messages.showUndo("Entry deleted", "Undo") {}
        assertNull(messages.show("Added to basket", "View") {})
        runCurrent()

        assertEquals("Entry deleted", messages.current!!.text)
        assertEquals(listOf("Added to basket"), heard)
    }

    // ---------------------------------------------------------------------------------------
    // A whole meal waits for one Undo (Phase 6 step 6)
    // ---------------------------------------------------------------------------------------

    private fun HomeViewModel.lunch() = day.value.summary.meals.single { it.type == MealType.LUNCH }

    @Test
    fun aDeletedMealIsEmptyAtOnceAndOneUndoBringsAllOfItBack() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val before = vm.day.value.summary

        vm.deleteMealWithUndo(vm.lunch(), today)
        advanceUntilIdle()
        assertEquals(listOf("Oats"), vm.foods())
        assertEquals(250.0, vm.day.value.summary.totalCaloriesIntake, 0.0)
        assertTrue(diary.deleted.isEmpty())

        val messages = MbMessages()
        val shown = HomeDeleteUndo(vm, messages).show(vm.pendingDeleteId.value!!)
        assertEquals("Lunch deleted", messages.current!!.text)
        messages.act(shown)
        advanceUntilIdle()

        assertSame(before, vm.day.value.summary)
        vm.commitPendingDelete()
        advanceUntilIdle()
        assertTrue(diary.deleted.isEmpty())
    }

    @Test
    fun aMealsMessageLeavingDeletesEveryFoodOfItAndNoOther() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        vm.deleteMealWithUndo(vm.lunch(), today)
        advanceUntilIdle()

        vm.commitPendingDelete(vm.pendingDeleteId.value)
        advanceUntilIdle()

        assertEquals(setOf(rice.id, dal.id), diary.deleted.toSet())
        assertEquals(listOf("Oats"), vm.foods())
        assertNull(vm.pendingDeleteId.value)
        assertNull(vm.pendingMealDelete)
    }

    // A food of the meal was deleted a moment before: it becomes real, and the meal's Undo is for the rest
    @Test
    fun aFoodAlreadyWaitingIsNotPartOfTheMealsUndo() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        vm.deleteEntryWithUndo(dal.id)
        advanceUntilIdle()

        vm.deleteMealWithUndo(vm.lunch(), today)
        advanceUntilIdle()
        assertEquals(listOf(dal.id), diary.deleted)
        vm.undoDelete(rice.id)
        advanceUntilIdle()
        assertEquals(listOf("Oats", "Rice"), vm.foods())

        // The next single delete says "Entry deleted" again
        vm.deleteEntryWithUndo(oats.id)
        assertNull(vm.pendingMealDelete)
    }

    @Test
    fun aMealOfTheDayJustLeftIsDeletedAtOnceWithNoUndo() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val lunch = vm.lunch()
        vm.onSelectDate(yesterday)

        vm.deleteMealWithUndo(lunch, today)
        advanceUntilIdle()

        assertEquals(setOf(rice.id, dal.id), diary.deleted.toSet())
        assertNull(vm.pendingDeleteId.value)
    }

    // ---------------------------------------------------------------------------------------
    // The older "delete now", and reads of the diary while a delete waits
    // ---------------------------------------------------------------------------------------

    @Test
    fun deleteNowStillDeletesAtOnceAndConfirmsOnceItIsGone() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        var confirmed = 0

        vm.deleteEntry(dal.id) { confirmed++ }
        assertEquals(0, confirmed)
        advanceUntilIdle()

        assertEquals(1, confirmed)
        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.pendingDeleteId.value)
    }

    @Test
    fun deleteNowOfTheEntryThatIsWaitingDeletesItOnce() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id)
        vm.deleteEntry(dal.id)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.pendingDeleteId.value)
        assertEquals(listOf("Oats", "Rice"), vm.foods())
    }

    @Test
    fun aFoodWhoseDeleteIsWaitingIsNotCopiedFromYesterday() = runTest(testDispatcher) {
        val curd = loggedFood(5, "Curd", MealType.DINNER, 120.0, date = yesterday)
        diary.entries.value = diary.entries.value + curd
        val vm = homeOnScreen()
        vm.onPreviousDay()
        advanceUntilIdle()

        vm.deleteEntryWithUndo(roti.id)
        assertEquals(listOf("Curd"), vm.summaryFor(yesterday).first().meals.single { it.type == MealType.DINNER }.entries.map { it.food.name })
        vm.copyMealFrom(yesterday, MealType.DINNER)
        advanceUntilIdle()

        assertEquals(listOf("Curd"), basket.items.value.map { it.foodNameSnapshot })
    }

    // ---------------------------------------------------------------------------------------
    // The message
    // ---------------------------------------------------------------------------------------

    @Test
    fun theMessageSaysEntryDeletedAndItsUndoTakesTheDeleteBack() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val messages = MbMessages()
        val undo = HomeDeleteUndo(vm, messages)

        vm.deleteEntryWithUndo(dal.id)
        val message = undo.show(dal.id)

        assertEquals("Entry deleted", messages.current?.text)
        assertEquals("Undo", messages.current?.actionLabel)
        assertFalse(undo.hasLeft(message))

        // Undo is tapped: the message is gone, which reads as "left", and for an undone delete that deletes nothing
        messages.act(message)
        assertTrue(undo.hasLeft(message))
        undo.onMessageLeft(dal.id)
        advanceUntilIdle()

        assertNull(vm.pendingDeleteId.value)
        assertTrue(diary.has(dal))
        assertTrue(diary.deleted.isEmpty())
        assertEquals(listOf("Oats", "Rice", "Dal"), vm.foods())
    }

    @Test
    fun aMessageWhoseTimeIsUpOrThatIsTappedAwayMakesTheDeleteReal() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val messages = MbMessages()
        val undo = HomeDeleteUndo(vm, messages)

        vm.deleteEntryWithUndo(dal.id)
        val message = undo.show(dal.id)
        messages.dismiss(message)
        assertTrue(undo.hasLeft(message))
        undo.onMessageLeft(dal.id)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        // Its Undo is gone with it
        messages.act(message)
        advanceUntilIdle()
        assertFalse(diary.has(dal))
        assertEquals(0, diary.inserts)
    }

    // Only another Undo takes its place (the next delete's): the one replaced is final, and its Undo is gone
    @Test
    fun aMessageReplacedByTheNextUndoMakesTheDeleteRealAndItsUndoIsGone() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val messages = MbMessages()
        val undo = HomeDeleteUndo(vm, messages)

        vm.deleteEntryWithUndo(dal.id)
        val message = undo.show(dal.id)
        val next = messages.showUndo("Entry deleted", "Undo") {}
        assertTrue(undo.hasLeft(message))
        undo.onMessageLeft(dal.id)
        messages.act(message)
        advanceUntilIdle()

        assertFalse(diary.has(dal))
        assertEquals(next, messages.current?.id)
        // Withdrawing the old message leaves the newer one alone
        undo.withdraw(message)
        assertEquals(next, messages.current?.id)
    }

    // Review: a swipe Copy of another row, or a meal card's Copy, Move or Delete, said what it did
    // over "Entry deleted", whose leaving made the delete final. Each is said here exactly as Home's
    // announce says it, with the real View label where it has one
    @Test
    fun aCopyConfirmedWhileTheUndoIsUpLeavesTheDeleteWaitingAndUndoStillBringsItBack() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val messages = MbMessages()
        val undo = HomeDeleteUndo(vm, messages)
        val announce: (HomeDone) -> Unit = { done ->
            val actionLabel = homeDoneActionLabel(done)
            messages.show(homeDoneMessage(done), actionLabel, if (actionLabel != null) ({}) else null)
        }

        vm.deleteEntryWithUndo(dal.id)
        val message = undo.show(dal.id)
        // Row B's swipe Copy: "Added to basket", with View
        vm.copyEntry(rice) { announce(HomeDone.EntryCopied) }
        advanceUntilIdle()
        assertEquals(listOf("Rice"), basket.items.value.map { it.foodNameSnapshot })
        // A meal card's Copy (View), and a Delete's words (no action)
        vm.copyMeal(vm.day.value.summary.meals.single { it.type == MealType.BREAKFAST }) { announce(HomeDone.MealCopied(MealType.BREAKFAST)) }
        advanceUntilIdle()
        announce(HomeDone.MealDeleted(MealType.DINNER))

        // Undo is still on screen, and the delete still waits
        assertFalse(undo.hasLeft(message))
        assertEquals("Entry deleted", messages.current?.text)
        assertEquals(dal.id, vm.pendingDeleteId.value)
        assertTrue(diary.deleted.isEmpty())

        messages.act(message)
        assertTrue(undo.hasLeft(message))
        undo.onMessageLeft(dal.id)
        advanceUntilIdle()

        assertTrue(diary.has(dal))
        assertTrue(diary.deleted.isEmpty())
        assertNull(vm.pendingDeleteId.value)
        assertEquals(listOf("Oats", "Rice", "Dal"), vm.foods())
    }

    // A second delete's message replaces the first: the first message leaving must not make the second delete real
    @Test
    fun theFirstMessageLeavingDoesNotTouchTheSecondDelete() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val messages = MbMessages()
        val undo = HomeDeleteUndo(vm, messages)

        vm.deleteEntryWithUndo(dal.id)
        val first = undo.show(dal.id)
        vm.deleteEntryWithUndo(rice.id)
        val second = undo.show(rice.id)
        assertTrue(undo.hasLeft(first))
        undo.onMessageLeft(dal.id)
        undo.withdraw(first)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertEquals(rice.id, vm.pendingDeleteId.value)
        assertFalse(undo.hasLeft(second))
        // And the second can still be undone
        messages.act(second)
        advanceUntilIdle()
        assertTrue(diary.has(rice))
        assertEquals(listOf("Oats", "Rice"), vm.foods())
    }

    // The delete ended another way (the day changed): its message is taken away, so no Undo sits over another day
    @Test
    fun aDeleteThatEndedAnotherWayHasItsMessageWithdrawn() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        val messages = MbMessages()
        val undo = HomeDeleteUndo(vm, messages)

        vm.deleteEntryWithUndo(dal.id)
        val message = undo.show(dal.id)
        vm.onPreviousDay()
        advanceUntilIdle()
        assertNull(vm.pendingDeleteId.value)
        undo.withdraw(message)

        assertNull(messages.current)
        assertEquals(listOf(dal.id), diary.deleted)
    }

    // ---------------------------------------------------------------------------------------
    // A row of the day just left
    // ---------------------------------------------------------------------------------------

    // The list can be a frame or two behind the day picked. Delete tapped on such a row follows the
    // "day changed" rule: it is real at once, and no Undo is offered over the new day
    @Test
    fun deleteOnARowOfTheDayJustLeftIsRealAtOnceWithNoUndo() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        vm.onPreviousDay()

        vm.deleteEntryWithUndo(dal.id, date = today)
        assertNull(vm.pendingDeleteId.value)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.pendingDeleteId.value)
    }

    // A screen reader's action and a tap can both land before the row has left: the real delete must run once
    @Test
    fun deleteTwiceOnARowOfTheDayJustLeftRunsTheRealDeleteOnce() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        vm.onPreviousDay()

        vm.deleteEntryWithUndo(dal.id, date = today)
        vm.deleteEntryWithUndo(dal.id, date = today)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.writes.error.value)
    }

    // The same guard on the day on screen: once its delete is running, a second Delete neither waits nor deletes again
    @Test
    fun deleteOnAnEntryAlreadyBeingDeletedDoesNothing() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        diary.holdFlow = true

        vm.deleteEntryWithUndo(dal.id, date = today)
        vm.commitPendingDelete(dal.id)
        runCurrent()
        vm.deleteEntryWithUndo(dal.id, date = today)
        advanceUntilIdle()

        assertEquals(listOf(dal.id), diary.deleted)
        assertNull(vm.pendingDeleteId.value)
    }

    @Test
    fun deleteOnARowOfTheDayOnScreenWaitsForItsUndo() = runTest(testDispatcher) {
        val vm = homeOnScreen()

        vm.deleteEntryWithUndo(dal.id, date = today)
        advanceUntilIdle()

        assertEquals(dal.id, vm.pendingDeleteId.value)
        assertTrue(diary.deleted.isEmpty())
    }

    @Test
    fun aDeleteOnTheDayJustLeftStillMakesTheOneWaitingReal() = runTest(testDispatcher) {
        val vm = homeOnScreen()
        vm.onPreviousDay()
        advanceUntilIdle()
        vm.deleteEntryWithUndo(roti.id, date = yesterday)

        vm.deleteEntryWithUndo(dal.id, date = today)
        advanceUntilIdle()

        assertEquals(setOf(roti.id, dal.id), diary.deleted.toSet())
        assertNull(vm.pendingDeleteId.value)
    }

    // ---------------------------------------------------------------------------------------
    // The screen
    // ---------------------------------------------------------------------------------------

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun homesSwipeDeleteWaitsForItsUndoAndIsFeltWhenTapped() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val row = home.substring(home.indexOf("DashboardFoodItemRow(\n"), home.indexOf("item(key = \"finished\""))

        // With the entry's own day, so a row of a day just left is never left waiting under another day
        assertTrue(row.contains("viewModel.deleteEntryWithUndo(entry.id, entry.date)"))
        assertTrue(row.indexOf("haptics.confirm()") in 0 until row.indexOf("viewModel.deleteEntryWithUndo(entry.id, entry.date)"))
        // Never the delete with no way back
        assertFalse(row.contains("viewModel.deleteEntry("))
        // Copy says "Added to basket" once the food is in (PolishActionMessagesTests)
        assertTrue(row.contains("onCopy = { viewModel.copyEntry(entry) { announce(HomeDone.EntryCopied) } },"))
        assertTrue(home.contains("HomeDeleteUndoMessage(viewModel)"))
    }

    @Test
    fun theMessageCommitsByEntryAndLeavingHomeOrTheAppCommitsToo() {
        val undo = source("feature/dashboard/HomeDeleteUndo.kt")
        val message = undo.substring(undo.indexOf("internal fun HomeDeleteUndoMessage("))

        // The composable only waits; what it shows and what a leaving message means is HomeDeleteUndo's
        assertTrue(message.contains("val messageId = undo.show(entryId)"))
        assertTrue(message.contains("snapshotFlow { undo.hasLeft(messageId) }.first { it }"))
        assertTrue(message.contains("undo.onMessageLeft(entryId)"))
        assertTrue(message.contains("undo.withdraw(messageId)"))
        assertTrue(message.contains("onPauseOrDispose { viewModel.commitPendingDelete() }"))
        // Home left before it ever resumed is not paused, so leaving the composition commits too
        assertTrue(message.contains("DisposableEffect(viewModel) {\n        onDispose { viewModel.commitPendingDelete() }"))
    }

    // Rule 5.1: the diary only takes new entries from the basket, so Undo can never be an insert
    @Test
    fun homeNeverInsertsIntoTheDiary() {
        for (path in listOf("feature/dashboard/HomeScreen.kt", "feature/dashboard/HomeDeleteUndo.kt")) {
            val text = source(path)
            assertFalse(path, text.contains("addEntry("))
            assertFalse(path, text.contains("addEntries("))
            assertFalse(path, text.contains("AddDiaryEntry"))
        }
    }
}
