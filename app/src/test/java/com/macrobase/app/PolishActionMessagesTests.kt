package com.macrobase.app

import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Meal
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.domain.usecase.GetFoodDetailsUseCase
import com.macrobase.app.domain.usecase.MoveDiaryEntriesUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.feature.dashboard.HomeDone
import com.macrobase.app.feature.dashboard.HomeViewModel
import com.macrobase.app.feature.dashboard.homeDoneActionLabel
import com.macrobase.app.feature.dashboard.homeDoneMessage
import com.macrobase.app.feature.dashboard.mealMovedMessage
import com.macrobase.app.feature.detail.FoodDetailDone
import com.macrobase.app.feature.detail.foodDetailDoneActionLabel
import com.macrobase.app.feature.detail.foodDetailDoneMessage
import com.macrobase.app.feature.detail.loggedToMessage
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Polish, audit fixes: the same kind of action ends the same way. Home's swipe Copy, the meal
 * card's Copy, Move and Delete and a recipe's log say what they did, once it is saved, in Food
 * Detail's words, with a "View" after a copy into the basket and the confirm tick.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PolishActionMessagesTests {

    private val testDispatcher = StandardTestDispatcher()
    private val today = LocalDate.of(2026, 12, 11)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ---------------------------------------------------------------------------------------
    // The words
    // ---------------------------------------------------------------------------------------

    // A food copied from its row does what Food Detail's "Add to basket" does, so it says the same
    @Test
    fun aFoodCopiedFromItsRowSaysAddedToBasketWithView() {
        assertEquals("Added to basket", homeDoneMessage(HomeDone.EntryCopied))
        assertEquals("View", homeDoneActionLabel(HomeDone.EntryCopied))
        assertEquals(foodDetailDoneMessage(FoodDetailDone.AddedToBasket), homeDoneMessage(HomeDone.EntryCopied))
        assertEquals(foodDetailDoneActionLabel(FoodDetailDone.AddedToBasket), homeDoneActionLabel(HomeDone.EntryCopied))
    }

    @Test
    fun aMealCopiedOrDeletedIsNamed() {
        assertEquals("Breakfast copied to basket", homeDoneMessage(HomeDone.MealCopied(MealType.BREAKFAST)))
        assertEquals("View", homeDoneActionLabel(HomeDone.MealCopied(MealType.BREAKFAST)))
        assertEquals("AM snack copied to basket", homeDoneMessage(HomeDone.MealCopied(MealType.AM_SNACK)))
        assertEquals("Lunch deleted", homeDoneMessage(HomeDone.MealDeleted(MealType.LUNCH)))
        assertEquals("Late snack deleted", homeDoneMessage(HomeDone.MealDeleted(MealType.SNACK)))
        // Nothing to view after a delete
        assertNull(homeDoneActionLabel(HomeDone.MealDeleted(MealType.LUNCH)))
    }

    @Test
    fun aMealMovedToAnotherMealOnTheSameDayNamesTheMeal() {
        assertEquals("Breakfast moved to Lunch", mealMovedMessage(MealType.BREAKFAST, today, MealType.LUNCH, today, today))
        assertEquals("Dinner moved to PM snack", mealMovedMessage(MealType.DINNER, today.minusDays(3), MealType.PM_SNACK, today.minusDays(3), today))
    }

    @Test
    fun aMealMovedToAnotherDayNamesTheDayAsTheBasketDoes() {
        // Inside the sentence the day words are lower case; a date stays as it is
        assertEquals("Breakfast moved to yesterday", mealMovedMessage(MealType.BREAKFAST, today, MealType.BREAKFAST, today.minusDays(1), today))
        assertEquals("Lunch moved to today", mealMovedMessage(MealType.LUNCH, today.minusDays(1), MealType.LUNCH, today, today))
        assertEquals("Dinner moved to Tue, 8 Dec", mealMovedMessage(MealType.DINNER, today, MealType.DINNER, LocalDate.of(2026, 12, 8), today))
        assertEquals("Dinner moved to Wed, 31 Dec 2025", mealMovedMessage(MealType.DINNER, today, MealType.DINNER, LocalDate.of(2025, 12, 31), today))
    }

    @Test
    fun aMealMovedToAnotherMealAndDayNamesBoth() {
        assertEquals("Breakfast moved to Lunch, yesterday", mealMovedMessage(MealType.BREAKFAST, today, MealType.LUNCH, today.minusDays(1), today))
        // The same meal and day as Food Detail's "Logged to Lunch, yesterday" names, the day in lower case
        assertTrue(
            loggedToMessage(MealType.LUNCH, today.minusDays(1), today).removePrefix("Logged to ").equals(
                mealMovedMessage(MealType.BREAKFAST, today, MealType.LUNCH, today.minusDays(1), today).removePrefix("Breakfast moved to "),
                ignoreCase = true
            )
        )
        val moved = HomeDone.MealMoved(MealType.BREAKFAST, today, MealType.DINNER, today.minusDays(1), today)
        assertEquals("Breakfast moved to Dinner, yesterday", homeDoneMessage(moved))
        assertEquals("Dinner moved to Lunch, Tue, 8 Dec", mealMovedMessage(MealType.DINNER, today, MealType.LUNCH, LocalDate.of(2026, 12, 8), today))
        assertNull(homeDoneActionLabel(moved))
    }

    // ---------------------------------------------------------------------------------------
    // Said once, and only once it is saved
    // ---------------------------------------------------------------------------------------

    @Test
    fun aCopiedFoodIsConfirmedOnceItIsInTheBasket() = runTest(testDispatcher) {
        val env = HomeEnv()
        var copied = 0

        env.vm.copyEntry(env.rice(id = 5L)) { copied++ }
        // Not before it is in
        assertEquals(0, copied)
        advanceUntilIdle()

        assertEquals(1, copied)
        assertEquals(1, env.basket.items.value.size)
    }

    @Test
    fun aCopyThatFailedIsNotConfirmed() = runTest(testDispatcher) {
        val env = HomeEnv(foodsFail = true)
        var copied = 0

        env.vm.copyEntry(env.rice(id = 5L)) { copied++ }
        env.vm.copyMeal(env.lunch()) { copied++ }
        advanceUntilIdle()

        assertEquals(0, copied)
        assertTrue(env.vm.writes.error.value != null)
        assertTrue(env.basket.items.value.isEmpty())
    }

    @Test
    fun aCopiedMealIsConfirmedOnceWhenEveryFoodIsIn() = runTest(testDispatcher) {
        val env = HomeEnv()
        var copied = 0

        env.vm.copyMeal(env.lunch()) { copied++ }
        advanceUntilIdle()

        assertEquals(1, copied)
        assertEquals(2, env.basket.items.value.size)
    }

    @Test
    fun aMovedMealIsConfirmedOnceItHasMovedAndAFailedMoveIsNot() = runTest(testDispatcher) {
        val env = HomeEnv()
        var moved = 0

        env.vm.moveMeal(env.lunch(), today.minusDays(1), MealType.DINNER) { moved++ }
        assertEquals(0, moved)
        advanceUntilIdle()
        assertEquals(1, moved)
        assertEquals(listOf(today.minusDays(1), today.minusDays(1)), env.diary.entries.map { it.date })

        env.diary.failWrites = true
        env.vm.moveMeal(env.lunch(), today, MealType.LUNCH) { moved++ }
        advanceUntilIdle()
        assertEquals(1, moved)
        assertTrue(env.vm.writes.error.value != null)
    }

    @Test
    fun aDeletedMealWaitsForItsUndoAndAFailedDeleteBringsItBack() = runTest(testDispatcher) {
        val env = HomeEnv()
        val lunch = env.lunch()

        env.diary.failWrites = true
        env.vm.deleteMealWithUndo(lunch, env.vm.selectedDate.value)
        advanceUntilIdle()
        assertEquals(2, env.diary.entries.size)
        env.vm.commitPendingDelete()
        advanceUntilIdle()
        assertTrue(env.vm.writes.error.value != null)
        assertEquals(2, env.diary.entries.size)

        env.diary.failWrites = false
        env.vm.deleteMealWithUndo(lunch, env.vm.selectedDate.value)
        env.vm.commitPendingDelete()
        advanceUntilIdle()
        assertTrue(env.diary.entries.isEmpty())
    }

    // An empty meal has nothing to copy, move or delete, so nothing is said
    @Test
    fun anEmptyMealConfirmsNothing() = runTest(testDispatcher) {
        val env = HomeEnv()
        val empty = Meal(type = MealType.AM_SNACK, entries = emptyList())
        var said = 0

        env.vm.copyMeal(empty) { said++ }
        env.vm.moveMeal(empty, today, MealType.LUNCH) { said++ }
        env.vm.deleteMealWithUndo(empty, today)
        if (env.vm.pendingDeleteId.value != null) said++
        advanceUntilIdle()

        assertEquals(0, said)
    }

    // ---------------------------------------------------------------------------------------
    // The wiring
    // ---------------------------------------------------------------------------------------

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun homeSaysEachActionThroughTheSharedMessageWithTheTickAndViewOpensTheBasket() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val announce = home.substring(home.indexOf("val announce: (HomeDone) -> Unit = { done ->")).substringBefore("\n    }\n")

        assertTrue(announce.contains("messages.show(homeDoneMessage(done), actionLabel, if (actionLabel != null) onOpenBasket else null)"))
        assertTrue(announce.contains("haptics.confirm()"))
        // Called from each action's own "saved", never from the composition. A meal's delete says so in its Undo's
        // message instead (PolishHomeDeleteUndoTests)
        assertEquals(3, Regex("""\{ announce\(HomeDone\.""").findAll(home).count())
        assertTrue(home.contains("onCopy = { viewModel.copyEntry(entry) { announce(HomeDone.EntryCopied) } },"))
        // Home's "View" is the basket button's own way there, which NavGraph gives through the one helper
        assertTrue(source("core/navigation/NavGraph.kt").contains("onOpenBasket = { navController.openBasket() },\n                onOpenProfile"))
        assertTrue(!home.contains("Screen.Basket"))
    }

    @Test
    fun aRecipeLoggedSaysWhereItWentAsFoodDetailDoesAndAddedToBasketOffersView() {
        val recipes = source("feature/recipes/RecipesScreen.kt")
        val graph = source("core/navigation/NavGraph.kt")
        val foods = graph.substring(graph.indexOf("RecipesScreen("))

        // Food Detail's own wording function, not a second one
        assertTrue(recipes.contains("onLogged(loggedToMessage(meal, day, LocalDate.now()), day)"))
        assertTrue(recipes.contains("messages.show(\"\$recipeName added to basket\", \"View\", onOpenBasket)"))
        assertTrue(foods.contains("onOpenBasket = { navController.openBasket() }"))
    }

    // ---------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------

    private val riceFood = Food(
        id = 2_345_678_901_234_567L,
        uuid = "rice",
        name = "Rice",
        nutrition = Nutrition(calories = 130.0, proteinGrams = 2.7, carbsGrams = 28.0, fatGrams = 0.3),
        servings = listOf(Serving(id = 1, description = "100 g", quantity = 1.0, gramWeight = 100.0, isDefault = true))
    )

    private inner class HomeEnv(foodsFail: Boolean = false) {
        val basket = InMemoryBasketRepository()
        val diary = RecordingDiary()
        val vm = HomeViewModel(
            getDailyDiaryUseCase = GetDailyDiaryUseCase(diary),
            deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(diary),
            addFoodToBasketUseCase = AddFoodToBasketUseCase(basket),
            getFoodDetailsUseCase = GetFoodDetailsUseCase(Foods(riceFood, fail = foodsFail)),
            clock = MutableTestClock(today),
            moveDiaryEntriesUseCase = MoveDiaryEntriesUseCase(diary)
        )

        init {
            diary.entries += rice(id = 1L)
            diary.entries += rice(id = 2L)
        }

        fun rice(id: Long) = DiaryEntry(
            id = id,
            uuid = "logged-rice-$id",
            date = today,
            mealType = MealType.LUNCH,
            food = riceFood,
            serving = riceFood.servings[0],
            quantity = 1.0,
            calculatedNutrition = riceFood.nutrition
        )

        fun lunch() = Meal(type = MealType.LUNCH, entries = listOf(rice(id = 1L), rice(id = 2L)))
    }

    private class RecordingDiary : DiaryRepository {
        override fun observeFirstLogDate(): kotlinx.coroutines.flow.Flow<java.time.LocalDate?> = kotlinx.coroutines.flow.flowOf(null)
        val entries = mutableListOf<DiaryEntry>()
        var failWrites = false

        override suspend fun addEntries(entries: List<DiaryEntry>) {
            entries.forEach { this.entries.add(it.copy(id = this.entries.size + 1L)) }
        }

        override suspend fun addEntry(entry: DiaryEntry): Long {
            addEntries(listOf(entry))
            return entries.last().id
        }

        override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
        override fun observeDiaryForDate(date: LocalDate) = flowOf(DailyNutritionSummary(date = date))
        override suspend fun getEntryById(entryId: Long) = entries.firstOrNull { it.id == entryId }
        override suspend fun updateEntry(entry: DiaryEntry) {
            if (failWrites) throw IllegalStateException("database is full")
            entries.replaceAll { if (it.id == entry.id) entry else it }
        }
        override suspend fun deleteEntry(entryId: Long) {
            if (failWrites) throw IllegalStateException("database is full")
            entries.removeAll { it.id == entryId }
        }
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<CalendarDaySummary>()
        override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<CalendarDaySummary>())
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
    }

    /** The one food, or a read that fails, as a copy that cannot read the catalog. */
    private class Foods(private val food: Food, private val fail: Boolean) : FoodRepository {
        override suspend fun searchFoods(query: String, limit: Int) = listOf(food)
        override suspend fun getFoodById(id: Long): Food? {
            if (fail) throw IllegalStateException("the catalog could not be read")
            return food.takeIf { it.id == id }
        }
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = food.servings
        override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
        override fun observeCustomFoods() = flowOf(emptyList<Food>())
        override suspend fun getCustomFoods() = emptyList<Food>()
        override suspend fun saveCustomFood(food: CustomFood) = 0L
        override suspend fun deleteCustomFood(id: Long) {}
    }
}
