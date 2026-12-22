package com.macrobase.app

import org.junit.Assert.assertTrue
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.feature.dashboard.HomeViewModel
import androidx.room.Room
import com.macrobase.app.data.cache.CachedDiaryRepository
import com.macrobase.app.data.cache.FiguresCache
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.FoodSource
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.model.withTypedGrams
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.usecase.CalculateNutritionForServingUseCase
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetFoodDetailsUseCase
import com.macrobase.app.domain.usecase.GetLastPortionUseCase
import com.macrobase.app.domain.usecase.UpdateDiaryEntryUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.GetBasketItemsUseCase
import com.macrobase.app.domain.usecase.basket.RemoveBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.UpdateBasketItemUseCase
import com.macrobase.app.feature.detail.FoodDetailViewModel
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/*
 * Phase 6 step 1: a food's page opens at the serving and amount it was last logged with. Only for a
 * new log: a diary entry and a basket item keep their own amount.
 */

private const val RICE_ID = 5_000_000_000_000_001L
private const val BISCUIT_ID = 300_000_000_000_001L
private const val WHEY_ID = 100_000_007L
private val PORTION_DAY: LocalDate = LocalDate.of(2026, 12, 20)

private val rice = Food(
    id = RICE_ID, uuid = "rice", name = "Rice, cooked",
    nutrition = Nutrition(calories = 130.0, proteinGrams = 2.7, carbsGrams = 28.0, fatGrams = 0.3),
    servings = listOf(
        Serving(id = 11, description = "100 g", unit = ServingUnit.GRAMS, gramWeight = 100.0, isDefault = true),
        Serving(id = 12, description = "1 cup", unit = ServingUnit.CUP, gramWeight = 158.0)
    )
)

/** A packaged product whose source states no pack size, as most of the bundled ones. */
private val biscuit = Food(
    id = BISCUIT_ID, uuid = "biscuit", name = "Glucose biscuits",
    nutrition = Nutrition(calories = 450.0, proteinGrams = 7.0, carbsGrams = 77.0, fatGrams = 13.0),
    servings = listOf(Serving(id = 21, description = "100 g", unit = ServingUnit.GRAMS, gramWeight = 100.0, isDefault = true))
)

private val whey = CustomFood(
    id = WHEY_ID, uuid = "whey", name = "Whey", servingSize = 30.0, servingUnit = ServingUnit.GRAMS,
    nutritionPerServing = Nutrition(calories = 120.0, proteinGrams = 24.0, carbsGrams = 3.0, fatGrams = 1.5)
).toFood()

/** What an entry holds that is edited: values of its own, not the food's. */
private val ownValues = Nutrition(calories = 111.0, proteinGrams = 1.0, carbsGrams = 2.0, fatGrams = 3.0)

/** An entry that holds about what its food states for that amount, unless it is given its [values]. */
private fun logged(food: Food, description: String, grams: Double, quantity: Double, id: Long = 1L, name: String = food.name, values: Nutrition? = null): DiaryEntry {
    val serving = Serving(description = description, unit = ServingUnit.fromString(description), gramWeight = grams)
    val holds = values ?: food.servingLike(serving)?.takeIf { quantity.isFinite() }?.let { food.nutritionFor(it, quantity).scale(0.9) } ?: ownValues
    return DiaryEntry(
        id = id, uuid = "entry-$id", date = PORTION_DAY, mealType = MealType.LUNCH,
        food = food.copy(name = name, servings = listOf(serving.copy(isDefault = true)), nutrition = holds, isSnapshot = true),
        serving = serving, quantity = quantity, calculatedNutrition = holds
    )
}

/** Which of a food's servings a logged one stands for. */
class LastPortionMatchTests {

    private fun last(food: Food, entry: DiaryEntry?) = runBlocking { GetLastPortionUseCase(PortionDiary(entry)).invoke(food) }

    @Test
    fun theLoggedServingIsFoundByItsDescription() {
        val portion = last(rice, logged(rice, "1 cup", 158.0, 1.5))!!

        assertEquals(rice.servings[1], portion.serving)
        assertEquals(1.5, portion.quantity, 0.0)
    }

    // A new entry uses the food as it is now, so a cup weighed again since is still a cup
    @Test
    fun aPortionWeighedAgainSinceStillMatchesByItsName() {
        assertEquals(rice.servings[1], last(rice, logged(rice, "1 cup", 140.0, 1.0))!!.serving)
    }

    @Test
    fun ofTwoServingsWithOneNameTheOneWithTheLoggedWeightIsTaken() {
        val small = Serving(id = 1, description = "1 bowl", gramWeight = 150.0, isDefault = true)
        val large = Serving(id = 2, description = "1 bowl", gramWeight = 300.0)
        val soup = rice.copy(servings = listOf(small, large))

        assertEquals(large, last(soup, logged(soup, "1 bowl", 300.0, 1.0))!!.serving)
    }

    @Test
    fun aRenamedServingIsFoundByItsWeight() {
        assertEquals(rice.servings[1], last(rice, logged(rice, "1 bowl", 158.0, 2.0))!!.serving)
    }

    @Test
    fun aServingTheFoodDoesNotHaveIsNotGuessed() {
        assertNull(last(rice, logged(rice, "1 plate", 250.0, 1.0)))
        // Without a weight only the name can match
        assertNull(last(rice, logged(rice, "1 plate", 0.0, 1.0)))
    }

    // "250.0 ml" in an entry of an older version is today's "250 ml"
    @Test
    fun anOlderSpellingOfTheAmountStillMatches() {
        val milk = rice.copy(servings = listOf(Serving(id = 1, description = "250 ml", unit = ServingUnit.MILLILITERS, gramWeight = 250.0, isDefault = true)))

        assertEquals(milk.servings.single(), last(milk, logged(milk, "250.0 ml", 250.0, 1.0))!!.serving)
    }

    // An id from an older catalog can name another food now, and a custom food can be renamed
    @Test
    fun anEntryLoggedUnderAnotherNameIsLeftAlone() {
        assertNull(last(rice, logged(rice, "1 cup", 158.0, 2.0, name = "Poha")))
        assertEquals(2.0, last(rice, logged(rice, "1 cup", 158.0, 2.0, name = " rice, COOKED "))!!.quantity, 0.0)
    }

    @Test
    fun anUnlinkedIdIsNeverLookedUp() {
        for (id in listOf(100_000_000L, 200_000_000L)) {
            val unlinked = rice.copy(id = id, source = FoodSource.CUSTOM_USER, isUserOwned = true)
            val diary = PortionDiary(logged(unlinked, "1 cup", 158.0, 2.0))

            assertNull(runBlocking { GetLastPortionUseCase(diary).invoke(unlinked) })
            assertEquals(0, diary.lastEntryReads)
        }
    }

    // Older versions could log 0, and nothing may be logged with it again
    @Test
    fun anAmountThatCannotBeLoggedIsNotRemembered() {
        for (quantity in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(last(rice, logged(rice, "1 cup", 158.0, quantity)))
        }
    }

    // Until version 1.2.2 the "100 g" serving was typed in grams: 150 was 150 g, and is 150 x 100 g now
    @Test
    fun anAmountFromWhenItWasTypedInGramsIsNotRemembered() {
        val old = logged(rice, "100 g", 100.0, 150.0).let { it.copy(calculatedNutrition = rice.nutritionFor(rice.servings.first { s -> s.gramWeight == 100.0 }, 1.5)) }
        assertNull(last(rice, old))

        // A custom food's portion was typed in its own grams: "30.0 g" as 30
        val portion = Serving(id = 1, description = "30 g", unit = ServingUnit.GRAMS, gramWeight = 30.0, isDefault = true)
        val bar = rice.copy(id = 100_000_007L, source = FoodSource.CUSTOM_USER, isUserOwned = true, servings = listOf(portion))
        assertNull(last(bar, logged(bar, "30.0 g", 30.0, 30.0).copy(calculatedNutrition = bar.nutritionFor(portion, 1.0))))
        assertEquals(2.0, last(bar, logged(bar, "30.0 g", 30.0, 2.0).copy(calculatedNutrition = bar.nutritionFor(portion, 2.0)))!!.quantity, 0.0)
    }

    // A label corrected since, or a food with no calories, changes nothing
    @Test
    fun aFoodWhoseValuesChangedALittleIsStillRemembered() {
        val cup = rice.servings[1]
        assertEquals(2.0, last(rice, logged(rice, cup.description, cup.gramWeight, 2.0).copy(calculatedNutrition = rice.nutritionFor(cup, 2.0).scale(0.7)))!!.quantity, 0.0)
        val water = rice.copy(nutrition = Nutrition.ZERO)
        assertEquals(3.0, last(water, logged(water, cup.description, cup.gramWeight, 3.0).copy(calculatedNutrition = Nutrition.ZERO))!!.quantity, 0.0)
    }

    @Test
    fun aFoodNeverLoggedHasNoPortion() {
        assertNull(last(rice, null))
    }

    // Packaged products with no pack size: the weight can be typed, and no size is made up
    @Test
    fun aFoodThatOnlyComesPer100GramsCanBeTypedInGrams() {
        val offered = biscuit.withTypedGrams()

        assertEquals(listOf("100 g", "1 g"), offered.servings.map { it.description })
        assertEquals(biscuit.defaultServing, offered.defaultServing)
        assertEquals(202.5, offered.nutritionFor(offered.servings[1], 45.0).calories, 1e-9)
        assertEquals(rice, rice.withTypedGrams())
        assertEquals(whey, whey.withTypedGrams())
        assertEquals(listOf("100 g", "1 ml"), biscuit.copy(servingBasis = "100ml").withTypedGrams().servings.map { it.description })
    }
}

/** Food Detail's three modes: a new log opens at the last portion, the two edits do not. */
@OptIn(ExperimentalCoroutinesApi::class)
class RememberPortionDetailTests {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Env(food: Food?, val diary: PortionDiary) {
        val basket = InMemoryBasketRepository()
        val viewModel = FoodDetailViewModel(
            GetFoodDetailsUseCase(PortionFoods(food)),
            CalculateNutritionForServingUseCase(),
            AddFoodToBasketUseCase(basket),
            GetBasketItemsUseCase(basket),
            UpdateBasketItemUseCase(basket),
            RemoveBasketItemUseCase(basket),
            CommitSingleBasketItemUseCase(basket, diary),
            UpdateDiaryEntryUseCase(diary),
            DeleteDiaryEntryUseCase(diary),
            GetDiaryEntryUseCase(diary),
            MutableTestClock(PORTION_DAY),
            getLastPortionUseCase = GetLastPortionUseCase(diary)
        )
        val state get() = viewModel.uiState.value
    }

    @Test
    fun aNewLogOpensAtTheLastPortionWithItsNumbers() = runTest(dispatcher) {
        val env = Env(rice, PortionDiary(logged(rice, "1 cup", 158.0, 1.5)))
        env.viewModel.openFood(RICE_ID)
        advanceUntilIdle()

        assertEquals("1 cup", env.state.selectedServing!!.description)
        assertEquals("1.5", env.state.quantityInputText)
        // The food's values now, never the logged ones
        assertEquals(130.0 * 1.58 * 1.5, env.state.calculatedNutrition.calories, 1e-9)
    }

    @Test
    fun typedGramsAreRemembered() = runTest(dispatcher) {
        val env = Env(biscuit, PortionDiary(null))
        env.viewModel.openFood(BISCUIT_ID)
        advanceUntilIdle()
        assertEquals("100 g", env.state.selectedServing!!.description)

        env.viewModel.onServingSelected(env.state.availableServings.single { it.description == "1 g" })
        env.viewModel.onQuantityChange("45")
        env.viewModel.logFood {}
        advanceUntilIdle()

        val again = Env(biscuit, env.diary)
        again.viewModel.openFood(BISCUIT_ID)
        advanceUntilIdle()
        assertEquals("1 g", again.state.selectedServing!!.description)
        assertEquals("45", again.state.quantityInputText)
        assertEquals(202.5, again.state.calculatedNutrition.calories, 1e-9)
    }

    @Test
    fun aCustomFoodOpensAtItsLastPortionToo() = runTest(dispatcher) {
        val env = Env(whey, PortionDiary(logged(whey, "1 g", 1.0, 45.0)))
        env.viewModel.openFood(WHEY_ID)
        advanceUntilIdle()

        assertEquals("45", env.state.quantityInputText)
        assertEquals(180.0, env.state.calculatedNutrition.calories, 1e-9)
    }

    // 45 remembered for "1 g" is not 45 scoops
    @Test
    fun anotherServingStartsAtOneUntilAnAmountIsTyped() = runTest(dispatcher) {
        val env = Env(whey, PortionDiary(logged(whey, "1 g", 1.0, 45.0)))
        env.viewModel.openFood(WHEY_ID)
        advanceUntilIdle()
        val scoop = env.state.availableServings.first { it.isDefault }
        val gram = env.state.selectedServing!!

        // A tap on the serving in use changes nothing
        env.viewModel.onServingSelected(gram)
        assertEquals("45", env.state.quantityInputText)
        env.viewModel.onServingSelected(scoop)
        assertEquals("1", env.state.quantityInputText)
        assertEquals(120.0, env.state.calculatedNutrition.calories, 1e-9)

        // A typed amount is the user's own and stays, as it always has
        env.viewModel.onQuantityChange("2")
        env.viewModel.onServingSelected(gram)
        assertEquals("2", env.state.quantityInputText)
    }

    // A weighed recipe opened from the basket: 225 g are not 225 servings, and the text that could not be read goes with its error
    @Test
    fun anotherServingOfARecipeStartsAtOneServing() = runTest(dispatcher) {
        val pot = Recipe(
            id = 3L, name = "Dal", servingsProduced = 4, cookedWeightGrams = 900.0,
            savedNutritionPerServing = Nutrition(calories = 325.0, proteinGrams = 10.0, carbsGrams = 40.0, fatGrams = 8.0)
        ).toFood()
        val env = Env(pot, PortionDiary(null))
        env.viewModel.openFood(pot.id)
        advanceUntilIdle()
        val (serving, gram) = env.state.availableServings

        env.viewModel.onServingSelected(gram)
        assertEquals("225", env.state.quantityInputText)
        assertEquals(325.0, env.state.calculatedNutrition.calories, 1e-9)
        env.viewModel.onQuantityChange("")
        assertTrue(env.state.quantityError != null)
        env.viewModel.onServingSelected(serving)
        assertEquals("1", env.state.quantityInputText)
        assertNull(env.state.quantityError)

        // The serving in use, as a copied entry keeps it: the same one, only not marked as the default
        env.viewModel.onQuantityChange("3")
        env.viewModel.onServingSelected(serving.copy(isDefault = false))
        assertEquals("3", env.state.quantityInputText)
        assertEquals(975.0, env.state.calculatedNutrition.calories, 1e-9)
    }

    // Home's Copy of an entry logged by the gram: the basket can change it to another serving and back
    @Test
    fun aCopiedEntryInTypedGramsKeepsTheGramsInTheBasket() = runTest(dispatcher) {
        val diary = PortionDiary(null)
        val basket = InMemoryBasketRepository()
        val home = HomeViewModel(
            getDailyDiaryUseCase = GetDailyDiaryUseCase(diary),
            deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(diary),
            addFoodToBasketUseCase = AddFoodToBasketUseCase(basket),
            clock = MutableTestClock(PORTION_DAY),
            getFoodDetailsUseCase = GetFoodDetailsUseCase(PortionFoods(biscuit))
        )

        home.copyEntry(logged(biscuit, "1 g", 1.0, 45.0, values = ownValues))
        advanceUntilIdle()

        val item = basket.items.value.single()
        assertEquals(listOf("100 g", "1 g"), item.food.servings.map { it.description })
        assertEquals(item.food.servings[1], item.serving)
        assertEquals(111.0, item.calculatedNutrition.calories, 0.0)
    }

    // Every entry logged before version 6 has no minerals; its copy is a new entry and gets the food's
    @Test
    fun aCopyOfAnOldEntryGetsTheMineralsItsFoodStates() = runTest(dispatcher) {
        val basket = InMemoryBasketRepository()
        val diary = PortionDiary(null)
        val food = biscuit.copy(nutrition = biscuit.nutrition.copy(potassiumMg = 200.0, ironMg = 4.0))
        val home = HomeViewModel(
            getDailyDiaryUseCase = GetDailyDiaryUseCase(diary),
            deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(diary),
            addFoodToBasketUseCase = AddFoodToBasketUseCase(basket),
            clock = MutableTestClock(PORTION_DAY),
            getFoodDetailsUseCase = GetFoodDetailsUseCase(PortionFoods(food))
        )

        home.copyEntry(logged(food, "1 g", 1.0, 45.0, values = ownValues))
        advanceUntilIdle()

        val copied = basket.items.value.single().calculatedNutrition
        assertEquals("what was logged stays", 111.0, copied.calories, 0.0)
        assertEquals(90.0, copied.potassiumMg!!, 1e-9)
        assertEquals(1.8, copied.ironMg!!, 1e-9)
    }

    @Test
    fun aFoodLoggedUnderAnotherNameOpensAtItsDefault() = runTest(dispatcher) {
        val env = Env(rice, PortionDiary(logged(rice, "1 cup", 158.0, 3.0, name = "Poha")))
        env.viewModel.openFood(RICE_ID)
        advanceUntilIdle()

        assertEquals("100 g", env.state.selectedServing!!.description)
        assertEquals("1", env.state.quantityInputText)
    }

    @Test
    fun aDiaryThatCannotBeReadStillOpensTheFood() = runTest(dispatcher) {
        val env = Env(rice, PortionDiary(null, failing = true))
        env.viewModel.openFood(RICE_ID)
        advanceUntilIdle()

        assertEquals("100 g", env.state.selectedServing!!.description)
        assertEquals("1", env.state.quantityInputText)
    }

    @Test
    fun aDiaryEntryKeepsItsOwnAmount() = runTest(dispatcher) {
        val diary = PortionDiary(logged(rice, "1 cup", 158.0, 3.0, id = 2L))
        diary.stored += logged(rice, "100 g", 100.0, 2.0, id = 1L, values = ownValues)
        val env = Env(rice, diary)
        env.viewModel.openFood(RICE_ID, entryId = 1L)
        advanceUntilIdle()

        assertEquals("100 g", env.state.selectedServing!!.description)
        assertEquals("2", env.state.quantityInputText)
        assertEquals(111.0, env.state.calculatedNutrition.calories, 0.0)
        assertEquals(0, diary.lastEntryReads)
    }

    @Test
    fun aBasketItemKeepsItsOwnAmount() = runTest(dispatcher) {
        val env = Env(rice, PortionDiary(logged(rice, "1 cup", 158.0, 3.0)))
        val itemId = AddFoodToBasketUseCase(env.basket)(rice, rice.servings[0], 2.0, rice.nutrition.scale(2.0), PORTION_DAY, MealType.DINNER)
        env.viewModel.openFood(RICE_ID, basketItemId = itemId)
        advanceUntilIdle()

        assertEquals("100 g", env.state.selectedServing!!.description)
        assertEquals("2", env.state.quantityInputText)
        assertEquals(0, env.diary.lastEntryReads)
    }

    // An entry logged in typed grams shows its chip as the one in use
    @Test
    fun anEntryInTypedGramsIsEditedInGrams() = runTest(dispatcher) {
        val diary = PortionDiary(null)
        diary.stored += logged(biscuit, "1 g", 1.0, 45.0, id = 1L, values = ownValues)
        val env = Env(biscuit, diary)
        env.viewModel.openFood(BISCUIT_ID, entryId = 1L)
        advanceUntilIdle()

        assertEquals(listOf("100 g", "1 g"), env.state.availableServings.map { it.description })
        assertEquals(env.state.availableServings[1], env.state.selectedServing)
        assertEquals("45", env.state.quantityInputText)
        assertEquals(111.0, env.state.calculatedNutrition.calories, 0.0)
    }
}

/** The newest entry of a food, read from the database through the store the app uses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LastEntryQueryTests {

    private lateinit var db: UserDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun row(uuid: String, foodId: Long, quantity: Double, createdAt: Long, day: LocalDate = PORTION_DAY) = DiaryEntryEntity(
        uuid = uuid, dateEpochDay = day.toEpochDay(), mealType = MealType.LUNCH.name, foodId = foodId, foodName = "Rice, cooked",
        userQuantity = quantity, servingDescription = "1 cup", gramWeight = 158.0,
        // What the cooked rice holds in that many cups
        loggedCalories = 205.4 * quantity, loggedProtein = 4.3 * quantity, loggedCarbs = 44.2 * quantity, loggedFat = 0.5 * quantity, createdAt = createdAt
    )

    @Test
    fun theNewestEntryOfTheFoodIsReadWhateverDayItWasLoggedFor() = runBlocking {
        db.diaryDao().insertEntries(
            listOf(
                row("old", RICE_ID, 1.0, createdAt = 1_000L, day = PORTION_DAY.plusDays(1)),
                row("newest", RICE_ID, 2.0, createdAt = 3_000L, day = PORTION_DAY.minusDays(5)),
                row("other", BISCUIT_ID, 9.0, createdAt = 9_000L),
                row("middle", RICE_ID, 3.0, createdAt = 2_000L)
            )
        )
        val diary = CachedDiaryRepository(DiaryRepositoryImpl(db, PortionGoals), FiguresCache(CoroutineScope(Dispatchers.Unconfined), null))

        assertEquals("newest", diary.getLastEntryForFood(RICE_ID)!!.uuid)
        assertNull(diary.getLastEntryForFood(WHEY_ID))
        assertEquals(2.0, GetLastPortionUseCase(diary).invoke(rice)!!.quantity, 0.0)
    }

    // A basket logged at once gives several rows one time
    @Test
    fun ofEntriesLoggedAtOnceTheLastRowIsRead() = runBlocking {
        db.diaryDao().insertEntries(listOf(row("a", RICE_ID, 1.0, 1_000L), row("b", RICE_ID, 2.0, 1_000L)))

        assertEquals("b", db.diaryDao().getLastEntryForFood(RICE_ID)!!.uuid)
    }
}

private object PortionGoals : GoalsRepository {
    override suspend fun getGoals() = Goal()
    override fun observeGoals() = flowOf(Goal())
    override suspend fun updateGoals(goals: Goal) {}
}

/** One food by its id. */
private class PortionFoods(private val food: Food?) : FoodRepository {
    override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
    override suspend fun getFoodById(id: Long) = food?.takeIf { it.id == id }
    override suspend fun getFoodByBarcode(barcode: String): Food? = null
    override suspend fun getFoodServings(foodId: Long) = food?.servings.orEmpty()
    override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
    override fun observeCustomFoods() = flowOf(emptyList<Food>())
    override suspend fun getCustomFoods() = emptyList<Food>()
    override suspend fun saveCustomFood(food: CustomFood) = 0L
    override suspend fun deleteCustomFood(id: Long) {}
}

/** A diary whose newest entry is [last], or the newest logged through it. */
private class PortionDiary(private val last: DiaryEntry?, private val failing: Boolean = false) : DiaryRepository {
    val stored = mutableListOf<DiaryEntry>()
    var lastEntryReads = 0

    override suspend fun getLastEntryForFood(foodId: Long): DiaryEntry? {
        lastEntryReads++
        if (failing) throw IllegalStateException("unreadable")
        return stored.lastOrNull { it.food.id == foodId } ?: last?.takeIf { it.food.id == foodId }
    }

    override suspend fun getEntryById(entryId: Long) = stored.firstOrNull { it.id == entryId }
    override suspend fun addEntry(entry: DiaryEntry): Long {
        stored += entry
        return stored.size.toLong()
    }
    override suspend fun addEntries(entries: List<DiaryEntry>) {
        stored += entries
    }
    override suspend fun updateEntry(entry: DiaryEntry) {}
    override suspend fun deleteEntry(entryId: Long) {}
    override fun observeFirstLogDate() = flowOf(null)
    override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
    override fun observeDiaryForDate(date: LocalDate) = flowOf(DailyNutritionSummary(date = date))
    override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<com.macrobase.app.domain.model.CalendarDaySummary>()
    override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<com.macrobase.app.domain.model.CalendarDaySummary>())
    override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
    override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
}
