package com.macrobase.app

import com.macrobase.app.domain.usecase.CalculateNutritionForServingUseCase
import com.macrobase.app.domain.usecase.basket.CommitBasketUseCase
import com.macrobase.app.domain.usecase.basket.ClearBasketUseCase
import com.macrobase.app.domain.usecase.basket.UpdateAllBasketItemsUseCase
import com.macrobase.app.domain.usecase.basket.UpdateBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.GetBasketItemsUseCase
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import com.macrobase.app.feature.basket.BasketViewModel
import java.io.File
import com.macrobase.app.feature.recipes.recipeAmountInput
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.provider.FoodDataProvider
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.FoodRepositoryImpl
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.RecipeRepositoryImpl
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.RecipeIngredient
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.RemoveBasketItemUseCase
import com.macrobase.app.feature.recipes.RecipeForm
import com.macrobase.app.feature.recipes.RecipesViewModel
import com.macrobase.app.feature.recipes.recipeAmountText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import java.time.LocalDate

private val stewRice = Food(
    id = 1_896_880_878_330_341L, uuid = "rice", name = "Rice",
    nutrition = Nutrition(calories = 130.0, proteinGrams = 2.7, carbsGrams = 28.0, fatGrams = 0.3, potassiumMg = 35.0),
    servings = listOf(Serving(description = "100 g", gramWeight = 100.0, isDefault = true))
)

/** 1,300 kcal in the pot, 325 a serving. */
private val potOfRice = Recipe(
    id = 7, uuid = "r-7", name = "Rice pot", servingsProduced = 4,
    ingredients = listOf(RecipeIngredient(food = stewRice, serving = stewRice.servings.single(), quantity = 10.0))
)

/** Phase 6 step 11: a recipe weighed once cooked can be logged by grams as well as by servings. */
class RecipeCookedWeightTests {

    private val weighed = potOfRice.copy(cookedWeightGrams = 900.0)

    @Test
    fun aFifthOfThePotByWeightIsAFifthOfItsTotal() {
        val food = weighed.toFood()
        val gram = food.servings.last()

        assertEquals("1 g", gram.description)
        val eaten = food.nutritionFor(gram, 180.0)
        assertEquals(weighed.totalNutrition.calories / 5, eaten.calories, 1e-9)
        assertEquals(weighed.totalNutrition.proteinGrams / 5, eaten.proteinGrams, 1e-9)
        assertEquals(weighed.totalNutrition.potassiumMg!! / 5, eaten.potassiumMg!!, 1e-9)
        assertNull("not stated stays not stated", eaten.ironMg)
    }

    @Test
    fun servingsStillWorkAndNowWeighTheirShare() {
        val food = weighed.toFood()
        val serving = food.defaultServing!!

        assertEquals("Serving", serving.description)
        assertEquals(225.0, serving.gramWeight, 0.0)
        assertEquals(650.0, food.nutritionFor(serving, 2.0).calories, 1e-9)
        assertEquals(listOf(serving, food.servings.last()), weighed.servingsToLog)
    }

    @Test
    fun aRecipeWithoutAWeightIsUnchanged() {
        val food = potOfRice.toFood()
        val serving = food.servings.single()

        assertEquals("Serving", serving.description)
        assertEquals(100.0, serving.gramWeight, 0.0)
        // Logged with no weight, as before: a made-up 100 g never reaches the diary
        assertEquals(0.0, potOfRice.servingsToLog.single().gramWeight, 0.0)
        assertEquals(487.5, food.nutritionFor(potOfRice.servingsToLog.single(), 1.5).calories, 1e-9)
        assertEquals(food, potOfRice.copy(cookedWeightGrams = 0.0).toFood())
    }

    @Test
    fun theFormTakesNoWeightOrOneAboveZero() {
        val form = RecipeForm(name = "Rice pot", servingsProduced = "4", ingredients = potOfRice.ingredients)
        assertTrue(form.canSave)
        assertNull(form.cookedWeightInput.value)

        val good = form.copy(cookedWeight = "912,5")
        assertEquals(912.5, good.cookedWeightInput.value!!, 0.0)
        assertTrue(good.canSave)
        for (typed in listOf("0", "-5", "heavy", "1,200", "NaN")) {
            val bad = form.copy(cookedWeight = typed)
            assertTrue(typed, bad.cookedWeightInput.error != null)
            assertNull(typed, bad.cookedWeightInput.value)
            assertFalse(typed, bad.canSave)
        }
    }

    // Changing between the two starts from one serving, so 1 never becomes 1 g
    @Test
    fun theAmountStartsAtOneServingInWhatWasChosen() {
        assertEquals("1", recipeAmountText(weighed.servingsToLog.first(), weighed))
        assertEquals("225", recipeAmountText(weighed.servingsToLog.last(), weighed))
        assertEquals("133", recipeAmountText(weighed.servingsToLog.last(), weighed.copy(cookedWeightGrams = 400.0, servingsProduced = 3)))
        // Never 0, which could not be logged
        assertEquals("1", recipeAmountText(weighed.servingsToLog.last(), weighed.copy(cookedWeightGrams = 1.0, servingsProduced = 4)))
    }
}

/** What the recipe screens hand on, which nothing else would miss: the weight on a save, the chosen serving on a log. */
class RecipeCookedWeightWiringTests {

    private val screen = listOf(File("src/main/java/com/macrobase/app/feature/recipes/RecipesScreen.kt"), File("app/src/main/java/com/macrobase/app/feature/recipes/RecipesScreen.kt"))
        .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun aSaveCarriesTheFormsWeight() {
        assertTrue(screen.contains("cookedWeightGrams = form.cookedWeightInput.value\n    )"))
        assertTrue(screen.contains("viewModel.saveRecipe(tempRecipe"))
    }

    @Test
    fun aLogGoesByTheServingChosenInTheSheet() {
        assertTrue(screen.contains("viewModel.addRecipeToBasket(recipe, selectedMeal, logDate ?: LocalDate.now(), qty, serving) {"))
        assertTrue(screen.contains("amount = qty,\n                        serving = serving,\n"))
    }

    // "1,200" g read as 1.2 g would be logged unseen
    @Test
    fun gramsWithAThousandsSeparatorAreRefused() {
        assertEquals("Leave out the thousands separator", recipeAmountInput("1,200", byGrams = true).error)
        assertNull(recipeAmountInput("1,200", byGrams = true).value)
        assertEquals(1200.0, recipeAmountInput("1200", byGrams = true).value!!, 0.0)
        assertEquals(180.5, recipeAmountInput("180,5", byGrams = true).value!!, 0.0)
        assertEquals(1.5, recipeAmountInput("1,5", byGrams = false).value!!, 0.0)
        assertTrue(recipeAmountInput("0", byGrams = false).error != null)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecipeCookedWeightStorageTests {

    private object NoFoods : FoodDataProvider {
        override val providerId = "none"
        override val displayName = "none"
        override val isLocal = true
        override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
    }

    private val day = LocalDate.of(2026, 12, 20)
    private lateinit var db: UserDatabase
    private lateinit var recipes: RecipeRepositoryImpl
    private lateinit var diary: DiaryRepositoryImpl
    private val basket = InMemoryBasketRepository()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        recipes = RecipeRepositoryImpl(db)
        diary = DiaryRepositoryImpl(db, GoalsRepositoryImpl(context))
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun viewModel(state: SavedStateHandle = SavedStateHandle()) = RecipesViewModel(
        recipes, FoodRepositoryImpl(NoFoods, db.customFoodDao()),
        AddFoodToBasketUseCase(basket), CommitSingleBasketItemUseCase(basket, diary), RemoveBasketItemUseCase(basket), state
    )

    private suspend fun storedPot(weight: Double?): Recipe {
        recipes.createRecipe(potOfRice.copy(id = 0, cookedWeightGrams = weight))
        return recipes.getRecipes().single()
    }

    @Test
    fun gramsReachTheDiaryAndCanBeEditedThere() = runBlocking {
        val pot = storedPot(900.0)
        assertEquals(900.0, pot.cookedWeightGrams!!, 0.0)
        var done = false
        viewModel().logRecipeToDiary(pot, MealType.DINNER, day, 180.0, pot.servingsToLog.last(), onComplete = { done = true })

        assertTrue(done)
        val entry = diary.getDiaryForDate(day).meals.flatMap { it.entries }.single()
        assertEquals("1 g", entry.serving.description)
        assertEquals(1.0, entry.serving.gramWeight, 0.0)
        assertEquals(180.0, entry.quantity, 0.0)
        assertEquals(260.0, entry.calculatedNutrition.calories, 1e-6)
        // The entry scales from its own values, whatever becomes of the recipe
        assertEquals(130.0, entry.food.nutritionFor(entry.serving, 90.0).calories, 1e-6)
    }

    @Test
    fun aBasketItemByGramsKeepsBothServings() = runBlocking {
        val pot = storedPot(900.0)
        viewModel().addRecipeToBasket(pot, MealType.LUNCH, day, 90.0, pot.servingsToLog.last()) {}

        val item = basket.items.value.single()
        assertEquals(130.0, item.calculatedNutrition.calories, 1e-9)
        assertEquals(325.0, item.food.nutritionFor(item.food.defaultServing!!, 1.0).calories, 1e-9)
    }

    // 225 g must not become 225 servings, nor 1 serving 1 g
    @Test
    fun anotherServingInTheBasketStartsAtOneServing() = runBlocking {
        val pot = storedPot(900.0)
        val (serving, gram) = pot.servingsToLog
        viewModel().addRecipeToBasket(pot, MealType.LUNCH, day, 90.0, gram) {}
        val vm = BasketViewModel(
            GetBasketItemsUseCase(basket), RemoveBasketItemUseCase(basket), UpdateBasketItemUseCase(basket), UpdateAllBasketItemsUseCase(basket),
            ClearBasketUseCase(basket), CommitBasketUseCase(basket, diary), CalculateNutritionForServingUseCase()
        )
        // The screen is open
        val watching = CoroutineScope(Dispatchers.Unconfined).launch {
            launch { vm.items.collect {} }
            launch { vm.invalidQuantityIds.collect {} }
        }
        val id = basket.items.value.single().id
        fun state() = basket.items.value.single().let { Triple(it.serving, it.quantity, it.calculatedNutrition.calories) }

        vm.onServingChange(id, serving)
        assertEquals(Triple(serving, 1.0, 325.0), state())
        vm.onServingChange(id, gram)
        assertEquals(gram, state().first)
        assertEquals(225.0, state().second, 0.0)
        assertEquals(325.0, state().third, 1e-9)
        // The serving already chosen changes nothing
        vm.onQuantityChange(id, "90")
        vm.onServingChange(id, gram)
        assertEquals(90.0, state().second, 0.0)
        // Nor when the item's own differs in being the default, as a copied entry's does
        vm.onServingChange(id, gram.copy(isDefault = true))
        assertEquals(90.0, state().second, 0.0)
        // An amount that could not be read is replaced, so nothing keeps the basket from being logged
        vm.onQuantityChange(id, "")
        assertEquals(setOf(id), vm.invalidQuantityIds.value)
        vm.onServingChange(id, serving)
        assertEquals(1.0, state().second, 0.0)
        assertTrue(vm.invalidQuantityIds.value.isEmpty())
        watching.cancel()
    }

    // The basket's serving menu offers what is logged, not the made-up 100 g
    @Test
    fun aRecipeThatWasNotWeighedHasNoWeightInTheBasketEither() = runBlocking {
        val pot = storedPot(null)
        viewModel().addRecipeToBasket(pot, MealType.LUNCH, day, 1.5, pot.servingsToLog.single()) {}

        val item = basket.items.value.single()
        assertEquals(item.serving, item.food.servings.single())
        assertEquals(0.0, item.serving.gramWeight, 0.0)
        assertEquals(487.5, item.food.nutritionFor(item.food.servings.single(), 1.5).calories, 1e-9)
    }

    @Test
    fun theFormStoresShowsAndClearsTheWeight() = runBlocking {
        val pot = storedPot(912.5)
        val state = SavedStateHandle()
        val vm = viewModel(state)
        vm.openForEdit(pot.id)

        assertEquals("912.5", vm.form.value.cookedWeight)
        assertFalse(vm.hasUnsavedChanges())
        vm.updateForm { it.copy(cookedWeight = "800") }
        assertTrue(vm.hasUnsavedChanges())
        // The app was closed and brought back: what was typed is still there
        assertEquals("800", viewModel(state).form.value.cookedWeight)

        vm.saveRecipe(pot.copy(cookedWeightGrams = vm.form.value.cookedWeightInput.value)) {}
        assertEquals(800.0, recipes.getRecipes().single().cookedWeightGrams!!, 0.0)

        val again = viewModel()
        again.openForEdit(pot.id)
        again.updateForm { it.copy(cookedWeight = "") }
        assertTrue(again.form.value.canSave)
        again.saveRecipe(pot.copy(cookedWeightGrams = again.form.value.cookedWeightInput.value)) {}
        assertNull(recipes.getRecipes().single().cookedWeightGrams)
    }
}
