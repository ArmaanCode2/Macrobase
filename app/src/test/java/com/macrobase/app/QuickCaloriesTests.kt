package com.macrobase.app

import com.macrobase.app.feature.statistics.patternNumbers
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import com.macrobase.app.core.navigation.LogContext
import com.macrobase.app.core.navigation.Screen
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.FoodSource
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.MostLoggedFood
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.PatternFinding
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.findPatterns
import com.macrobase.app.domain.model.quickCaloriesFood
import com.macrobase.app.domain.model.statesOnlyCalories
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.LoggedMealNutrients
import com.macrobase.app.domain.usecase.CalculateNutritionForServingUseCase
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetFoodDetailsUseCase
import com.macrobase.app.domain.usecase.UpdateDiaryEntryUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.GetBasketItemsUseCase
import com.macrobase.app.domain.usecase.basket.RemoveBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.UpdateBasketItemUseCase
import com.macrobase.app.feature.detail.FoodDetailDone
import com.macrobase.app.feature.detail.FoodDetailViewModel
import com.macrobase.app.feature.quickcalories.QuickCaloriesForm
import com.macrobase.app.feature.quickcalories.QuickCaloriesViewModel
import com.macrobase.app.feature.statistics.mostLoggedFoodNote
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/*
 * Phase 6 step 3: quick calories, a name and kcal logged to a meal without a food.
 */

private val QUICK_DAY: LocalDate = LocalDate.of(2026, 12, 21)

/** The form, the food it makes and the places that must not read a blank macro as a finding. */
class QuickCaloriesRulesTests {

    @Test
    fun onlyTheCaloriesAreNeeded() {
        assertNull(QuickCaloriesForm().nutrition())
        assertNull(QuickCaloriesForm(name = "Pizza", protein = "20").nutrition())

        val nutrition = QuickCaloriesForm(calories = "650").nutrition()!!
        assertEquals(650.0, nutrition.calories, 0.0)
        assertEquals(0.0, nutrition.proteinGrams + nutrition.carbsGrams + nutrition.fatGrams, 0.0)
        // Nothing was said about these, so they stay unknown
        assertNull(nutrition.fiberGrams)
        assertNull(nutrition.sodiumMg)
    }

    @Test
    fun aNumberThatCannotBeLoggedIsRefusedWithItsReason() {
        assertEquals("Enter an amount above 0", QuickCaloriesForm(calories = "0").caloriesInput.error)
        assertEquals("Leave out the thousands separator", QuickCaloriesForm(calories = "1,200").caloriesInput.error)
        assertEquals("Cannot be negative", QuickCaloriesForm(calories = "-5").caloriesInput.error)
        assertNull(QuickCaloriesForm(calories = "0").nutrition())
        assertNull(QuickCaloriesForm(calories = "500", fat = "x").nutrition())
        assertEquals(12.5, QuickCaloriesForm(calories = "500", protein = "12,5").nutrition()!!.proteinGrams, 0.0)
    }

    @Test
    fun withoutANameItIsCalledQuickCaloriesAndNamesNoFood() {
        val food = quickCaloriesFood("  ", Nutrition(calories = 500.0, proteinGrams = 0.0, carbsGrams = 0.0, fatGrams = 0.0))

        assertEquals("Quick calories", food.name)
        assertEquals(100_000_000L, food.id)
        assertEquals("Pizza", quickCaloriesFood(" Pizza ", food.nutrition).name)
        // Twice the serving is twice the calories, as for any food
        assertEquals(1000.0, food.nutritionFor(food.servings.single(), 2.0).calories, 0.0)
    }

    // A restored entry whose food is gone has the same id, with macros that are known
    @Test
    fun onlyAnEntryWithNothingButCaloriesIsCaloriesOnly() {
        assertTrue(statesOnlyCalories(100_000_000L, 500.0, 0.0, 0.0, 0.0))
        assertFalse(statesOnlyCalories(100_000_000L, 500.0, 0.0, 30.0, 0.0))
        assertFalse(statesOnlyCalories(100_000_001L, 500.0, 0.0, 0.0, 0.0))
        assertFalse(statesOnlyCalories(100_000_000L, 0.0, 0.0, 0.0, 0.0))
    }

    @Test
    fun theyAreNeverCalledAFoodThatIsGone() {
        val quick = MostLoggedFood(100_000_000L, "Quick calories", timesLogged = 3, totalCalories = 900.0, canOpen = false)

        assertFalse(quick.isGone)
        assertEquals("3 times", mostLoggedFoodNote(quick))
        assertTrue(quick.copy(foodId = 100_000_001L).isGone)
    }

    // Lunch eaten out and typed as calories is not a lunch without protein
    @Test
    fun aMealOfCaloriesOnlyIsNoLowProteinMeal() {
        val days = (1L..28L).map { QUICK_DAY.minusDays(it) }
        fun entries(statesMacros: Boolean) = days.flatMap { day ->
            listOf(
                LoggedMealNutrients(day, MealType.BREAKFAST, 500.0, 30.0),
                LoggedMealNutrients(day, MealType.LUNCH, 700.0, 0.0, statesMacros = statesMacros),
                // An apple with it does not make the lunch's protein known
                LoggedMealNutrients(day, MealType.LUNCH, 80.0, 0.4)
            )
        }

        assertTrue(findPatterns(entries(statesMacros = true), null).findings.any { it is PatternFinding.LowProteinMeal })
        val report = findPatterns(entries(statesMacros = false), null)
        assertTrue(report.findings.none { it is PatternFinding.LowProteinMeal })
        // Its calories still count
        assertEquals(28, report.countedDays)
        assertEquals(28, report.mealDays[MealType.LUNCH])
    }

    // Lunch on 20 days, 12 of them typed as calories: the finding rests on the other 8, and says so
    @Test
    fun aLowProteinFindingNamesOnlyTheDaysItRestsOn() {
        val foods = (1L..28L).map { QUICK_DAY.minusDays(it) }.flatMapIndexed { index, day ->
            listOfNotNull(
                LoggedMealNutrients(day, MealType.BREAKFAST, 500.0, 30.0),
                when {
                    index < 12 -> LoggedMealNutrients(day, MealType.LUNCH, 700.0, 0.0, statesMacros = false)
                    index < 20 -> LoggedMealNutrients(day, MealType.LUNCH, 700.0, 6.0)
                    else -> null
                }
            )
        }
        val report = findPatterns(foods, null)
        val finding = report.findings.first { it is PatternFinding.LowProteinMeal }

        assertEquals(20, report.mealDays[MealType.LUNCH])
        assertEquals(8, report.proteinDays[MealType.LUNCH])
        assertTrue(patternNumbers(finding, report).endsWith("lunch on 8 of 28 days"))
    }

    @Test
    fun theRouteKeepsTheMealTheDayAndAnyName() {
        assertEquals("quick_calories", Screen.QuickCalories.createRoute())
        assertEquals(
            "quick_calories?mealType=LUNCH&dateEpochDay=5&name=50%25%20mac%20%26%20cheese%2F1",
            LogContext(LocalDate.ofEpochDay(5), MealType.LUNCH).quickCaloriesRoute(" 50% mac & cheese/1 ")
        )
        assertEquals("quick_calories?mealType=LUNCH", LogContext(null, MealType.LUNCH).quickCaloriesRoute())
    }
}

/** From the form through the basket into the diary, and back out to be edited. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuickCaloriesLogTests {

    private lateinit var db: UserDatabase
    private lateinit var diary: DiaryRepositoryImpl
    private val basket = InMemoryBasketRepository()
    private val clock = MutableTestClock(QUICK_DAY, LocalTime.of(13, 0))

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        diary = DiaryRepositoryImpl(db, QuickGoals)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun viewModel(savedState: SavedStateHandle = SavedStateHandle(), repository: DiaryRepository = diary) = QuickCaloriesViewModel(
        AddFoodToBasketUseCase(basket), CommitSingleBasketItemUseCase(basket, repository, QuickNoFoods), RemoveBasketItemUseCase(basket), savedState, clock
    )

    private fun entries(): List<DiaryEntry> = runBlocking { diary.getDiaryForDate(QUICK_DAY).meals.flatMap { it.entries } }

    @Test
    fun theCaloriesGoThroughTheBasketIntoTheDiaryOnce() {
        val vm = viewModel()
        val done = mutableListOf<FoodDetailDone.Logged>()
        vm.open(name = "Pizza slice", meal = MealType.DINNER, date = null)
        vm.updateForm { it.copy(calories = "650") }
        vm.log { done += it }
        // A second tap before the screen closes
        vm.log { done += it }

        val entry = entries().single()
        assertEquals("Pizza slice", entry.food.name)
        assertEquals(100_000_000L, entry.food.id)
        assertEquals(MealType.DINNER, entry.mealType)
        assertEquals(650.0, entry.calculatedNutrition.calories, 0.0)
        assertNull(entry.calculatedNutrition.sodiumMg)
        assertEquals(listOf(FoodDetailDone.Logged(MealType.DINNER, QUICK_DAY, QUICK_DAY)), done)
        assertTrue(basket.items.value.isEmpty())
    }

    @Test
    fun withoutAMealItIsTheOneForTheTime() {
        val vm = viewModel()
        vm.open(null, null, null)

        assertEquals(MealType.LUNCH, vm.uiState.value.meal)
    }

    // Left open past midnight it logs to the new day, unless a day was chosen (BUG-040)
    @Test
    fun aFormOpenedWithoutADayLogsToTheDayItIsLoggedOn() {
        val vm = viewModel()
        vm.open(null, MealType.SNACK, null)
        vm.updateForm { it.copy(calories = "100") }
        clock.advanceBy(Duration.ofMinutes(11 * 60 + 10))
        var logged: FoodDetailDone.Logged? = null
        vm.log { logged = it }

        assertEquals(QUICK_DAY.plusDays(1), logged!!.date)
    }

    @Test
    fun aRotationOrARestartKeepsWhatWasTyped() {
        val saved = SavedStateHandle()
        val first = viewModel(saved)
        first.open("Pizza", MealType.LUNCH, QUICK_DAY)
        first.updateForm { it.copy(name = "Pasta", calories = "700") }
        first.onMealSelected(MealType.DINNER)

        val again = viewModel(saved)
        again.open("Pizza", MealType.LUNCH, QUICK_DAY)
        assertEquals(QuickCaloriesForm(name = "Pasta", calories = "700"), again.uiState.value.form)
        assertEquals(MealType.DINNER, again.uiState.value.meal)
        assertEquals(QUICK_DAY, again.uiState.value.date)
    }

    @Test
    fun aFailedLogKeepsTheFormAndLeavesNothingInTheBasket() {
        val failing = object : DiaryRepository by diary {
            override suspend fun addEntries(entries: List<DiaryEntry>) = throw IllegalStateException("disk full")
        }
        val vm = viewModel(repository = failing)
        vm.updateForm { it.copy(calories = "300") }
        var logged = false
        vm.log { logged = true }

        assertFalse(logged)
        assertEquals("Couldn't log these calories. Please try again.", vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSaving)
        assertEquals("300", vm.uiState.value.form.calories)
        assertTrue(basket.items.value.isEmpty())
    }

    // Home opens an entry on Food Detail: this one has no food to look up, only its own snapshot
    @Test
    fun theEntryOpensAndIsEditedFromItsOwnValues() = runBlocking {
        val vm = viewModel()
        vm.updateForm { it.copy(name = "Pizza", calories = "650", protein = "20") }
        vm.log {}
        val entry = entries().single()

        val detail = FoodDetailViewModel(
            GetFoodDetailsUseCase(QuickNoFoods), CalculateNutritionForServingUseCase(), AddFoodToBasketUseCase(basket), GetBasketItemsUseCase(basket),
            UpdateBasketItemUseCase(basket), RemoveBasketItemUseCase(basket), CommitSingleBasketItemUseCase(basket, diary),
            UpdateDiaryEntryUseCase(diary), DeleteDiaryEntryUseCase(diary), GetDiaryEntryUseCase(diary), clock
        )
        detail.openFood(entry.food.id, entryId = entry.id)
        assertEquals("Pizza", detail.uiState.value.food!!.name)
        assertEquals("1 serving", detail.uiState.value.selectedServing!!.description)
        assertEquals(FoodSource.CUSTOM_USER, detail.uiState.value.food!!.source)

        detail.onQuantityChange("2")
        var saved: FoodDetailDone? = null
        detail.logFood { saved = it }

        assertNotNull(saved)
        val edited = entries().single()
        assertEquals(entry.id, edited.id)
        assertEquals(1300.0, edited.calculatedNutrition.calories, 1e-9)
        assertEquals(40.0, edited.calculatedNutrition.proteinGrams, 1e-9)
        assertEquals(100_000_000L, edited.food.id)
    }

    // The patterns learn from the database which entries state no macros
    @Test
    fun theDiarySaysWhichMealsStateTheirMacros() = runBlocking {
        val vm = viewModel()
        vm.updateForm { it.copy(calories = "650") }
        vm.log {}
        val withMacros = viewModel()
        withMacros.updateForm { it.copy(calories = "300", carbs = "50") }
        withMacros.log {}

        val rows = diary.observeMealNutrients(QUICK_DAY, QUICK_DAY).first().associateBy { it.calories }
        assertFalse(rows.getValue(650.0).statesMacros)
        assertTrue(rows.getValue(300.0).statesMacros)
    }
}

private object QuickGoals : GoalsRepository {
    override suspend fun getGoals() = Goal()
    override fun observeGoals() = flowOf(Goal())
    override suspend fun updateGoals(goals: Goal) {}
}

private object QuickNoFoods : FoodRepository {
    override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
    override suspend fun getFoodById(id: Long): Food? = null
    override suspend fun getFoodByBarcode(barcode: String): Food? = null
    override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
    override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
    override fun observeCustomFoods() = flowOf(emptyList<Food>())
    override suspend fun getCustomFoods() = emptyList<Food>()
    override suspend fun saveCustomFood(food: CustomFood) = 0L
    override suspend fun deleteCustomFood(id: Long) {}
}
