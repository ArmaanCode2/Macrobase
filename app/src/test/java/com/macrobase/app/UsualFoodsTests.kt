package com.macrobase.app

import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.state.SearchContentState
import com.macrobase.app.domain.repository.DailyFoodLogs
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.RecipeRepository
import com.macrobase.app.domain.usecase.GetUsualFoodsUseCase
import com.macrobase.app.domain.usecase.SearchFoodsUseCase
import com.macrobase.app.feature.search.SearchViewModel
import com.macrobase.app.feature.search.searchHeadingKey
import com.macrobase.app.feature.search.searchStartSections
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/*
 * Phase 6 step 2: "Your usuals" at the top of Search, the foods logged most in the last 60 days.
 */

private val TODAY: LocalDate = LocalDate.of(2026, 12, 22)
private const val CATALOG = 4_000_000_000_000_000L
private const val CUSTOM = 100_000_000L
private const val RECIPE = 200_000_000L

private fun food(id: Long, name: String) = Food(
    id = id, uuid = "u$id", name = name,
    nutrition = Nutrition(calories = 100.0, proteinGrams = 1.0, carbsGrams = 1.0, fatGrams = 1.0),
    servings = listOf(Serving(description = "100 g", gramWeight = 100.0, isDefault = true))
)

private fun logs(foodId: Long, name: String, times: Int, daysAgo: Long = 1, kcal: Double = 100.0) =
    DailyFoodLogs(TODAY.minusDays(daysAgo), foodId, name, times, kcal * times)

class UsualFoodsTests {

    private fun usuals(logs: List<DailyFoodLogs>, foods: List<Food> = emptyList(), recipes: List<Recipe> = emptyList()): List<String> =
        runBlocking { GetUsualFoodsUseCase(UsualsDiary(logs), UsualsFoods(foods), UsualsRecipes(recipes), MutableTestClock(TODAY)).invoke() }.map { it.name }

    @Test
    fun theFoodsLoggedMostComeFirstAndOnceIsNoUsual() {
        val foods = listOf(food(CATALOG + 1, "Dal"), food(CATALOG + 2, "Rice"), food(CUSTOM + 1, "Whey"))

        assertEquals(
            listOf("Whey", "Dal"),
            usuals(
                listOf(
                    logs(CATALOG + 1, "Dal", 1, daysAgo = 3), logs(CATALOG + 1, "Dal", 1, daysAgo = 9),
                    logs(CATALOG + 2, "Rice", 1),
                    logs(CUSTOM + 1, "Whey", 1, daysAgo = 1), logs(CUSTOM + 1, "Whey", 1, daysAgo = 2), logs(CUSTOM + 1, "Whey", 1, daysAgo = 3)
                ),
                foods
            )
        )
    }

    @Test
    fun atMostSixAreListedAndAFoodThatIsGoneGivesItsPlaceToTheNext() {
        val names = (1..8).map { "Food $it" }
        val logged = names.mapIndexed { i, name -> logs(CATALOG + i, name, times = 20 - i) }
        val foods = names.mapIndexed { i, name -> food(CATALOG + i, name) }

        assertEquals(names.take(6), usuals(logged, foods))
        assertEquals(listOf("Food 1") + names.subList(2, 7), usuals(logged, foods.filterNot { it.name == "Food 2" }))
    }

    @Test
    fun theLast60DaysCountWithTodayAndNoOthers() {
        val foods = listOf(food(CATALOG + 1, "Dal"))
        val diary = UsualsDiary(listOf(logs(CATALOG + 1, "Dal", 2)))
        runBlocking { GetUsualFoodsUseCase(diary, UsualsFoods(foods), UsualsRecipes(emptyList()), MutableTestClock(TODAY)).invoke() }

        assertEquals(LocalDate.of(2026, 10, 24) to TODAY, diary.askedFor)
    }

    // An id from an older catalog can name another food now
    @Test
    fun aFoodUnderAnotherNameIsLeftOut() {
        assertEquals(emptyList<String>(), usuals(listOf(logs(CATALOG + 1, "Poha", 5)), listOf(food(CATALOG + 1, "Dal"))))
    }

    // Two spellings of one name are one food: two rows of it would crash the list
    @Test
    fun aFoodThatOnlyChangedItsCapitalsIsListedOnceWithAllItsLogs() {
        assertEquals(
            listOf("Whey", "Dal"),
            usuals(
                listOf(logs(CUSTOM + 1, "whey", 2), logs(CUSTOM + 1, "Whey ", 2), logs(CATALOG + 1, "Dal", 3)),
                listOf(food(CUSTOM + 1, "Whey"), food(CATALOG + 1, "Dal"))
            )
        )
    }

    @Test
    fun idsThatNameNoFoodAreNeverLookedUp() {
        val foods = UsualsFoods(listOf(food(CUSTOM, "Quick calories")))
        val recipes = UsualsRecipes(listOf(Recipe(id = 0, name = "Old soup")))
        val found = runBlocking {
            GetUsualFoodsUseCase(
                UsualsDiary(listOf(logs(CUSTOM, "Quick calories", 9), logs(RECIPE, "Old soup", 9))), foods, recipes, MutableTestClock(TODAY)
            ).invoke()
        }

        assertEquals(emptyList<Food>(), found)
        assertEquals(0, foods.lookups + recipes.lookups)
    }

    @Test
    fun aRecipeIsAUsualToo() {
        assertEquals(listOf("Soup"), usuals(listOf(logs(RECIPE + 4, "Soup", 2)), recipes = listOf(Recipe(id = 4, name = "Soup"))))
        assertEquals(emptyList<String>(), usuals(listOf(logs(RECIPE + 4, "Soup", 2)), recipes = listOf(Recipe(id = 4, name = "Stew"))))
    }
}

/** Search's page before anything is typed. */
class SearchStartPageTests {

    @Test
    fun aFoodIsOnThePageOnceInTheFirstListThatHasIt() {
        val whey = food(CUSTOM + 1, "Whey")
        val bar = food(CUSTOM + 2, "Bar")
        val dal = food(CATALOG + 1, "Dal")
        val rice = food(CATALOG + 2, "Rice")

        val sections = searchStartSections(usuals = listOf(dal, whey), customFoods = listOf(bar, whey), recentFoods = listOf(dal, rice, bar))

        assertEquals(listOf("Your usuals", "Custom foods", "Recently logged"), sections.map { it.title })
        assertEquals(listOf(listOf(dal, whey), listOf(bar), listOf(rice)), sections.map { it.foods })
        val ids = sections.flatMap { section -> section.foods.map { it.id } }
        assertEquals(ids.distinct(), ids)
    }

    @Test
    fun aListWithNothingLeftHasNoHeading() {
        val whey = food(CUSTOM + 1, "Whey")

        assertEquals(listOf("Your usuals"), searchStartSections(listOf(whey), listOf(whey), listOf(whey)).map { it.title })
        assertEquals(listOf("Custom foods"), searchStartSections(emptyList(), listOf(whey), emptyList()).map { it.title })
        assertEquals(emptyList<String>(), searchStartSections(emptyList(), emptyList(), emptyList()).map { it.title })
    }

    // A list keeps its place by key: usuals that appear later must not be scrolled out of sight
    @Test
    fun theFirstHeadingKeepsItsKeyWhicheverListIsFirst() {
        val whey = food(CUSTOM + 1, "Whey")
        val dal = food(CATALOG + 1, "Dal")
        val before = searchStartSections(emptyList(), listOf(whey), emptyList())
        val after = searchStartSections(listOf(dal), listOf(whey), emptyList())

        assertEquals(searchHeadingKey(0, before[0]), searchHeadingKey(0, after[0]))
        assertEquals(2, after.mapIndexed { i, s -> searchHeadingKey(i, s) }.toSet().size)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SearchUsualsViewModelTests {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(diary: DiaryRepository, foods: UsualsFoods) = SearchViewModel(
        SearchFoodsUseCase(foods), foods, MutableTestClock(TODAY), GetUsualFoodsUseCase(diary, foods, UsualsRecipes(emptyList()), MutableTestClock(TODAY))
    )

    @Test
    fun thePageOpensOnceItsUsualsAreRead() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val vm = viewModel(UsualsDiary(listOf(logs(CATALOG + 1, "Dal", 3)), gate), UsualsFoods(listOf(food(CATALOG + 1, "Dal"))))
        advanceUntilIdle()
        assertEquals(SearchContentState.INITIAL_LOADING, vm.uiState.value.contentState)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(SearchContentState.EMPTY_QUERY_WITH_CONTENT, vm.uiState.value.contentState)
        assertEquals(listOf("Dal"), vm.uiState.value.usualFoods.map { it.name })
    }

    @Test
    fun aFoodLoggedFromSearchIsCountedWhenSearchIsShownAgain() = runTest(dispatcher) {
        val diary = UsualsDiary(listOf(logs(CATALOG + 1, "Dal", 1)))
        val vm = viewModel(diary, UsualsFoods(listOf(food(CATALOG + 1, "Dal"))))
        vm.onShown()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.usualFoods.isEmpty())

        diary.logs = listOf(logs(CATALOG + 1, "Dal", 2))
        vm.onShown()
        advanceUntilIdle()
        assertEquals(listOf("Dal"), vm.uiState.value.usualFoods.map { it.name })
    }

    @Test
    fun aDiaryThatCannotBeReadStillOpensThePage() = runTest(dispatcher) {
        val broken = CompletableDeferred<Unit>().also { it.completeExceptionally(IllegalStateException("unreadable")) }
        val vm = viewModel(UsualsDiary(emptyList(), broken), UsualsFoods(emptyList()))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isInitialLoading)
        assertTrue(vm.uiState.value.usualFoods.isEmpty())
    }
}

private class UsualsFoods(private val foods: List<Food>) : FoodRepository {
    var lookups = 0
    override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
    override suspend fun getFoodById(id: Long): Food? {
        lookups++
        return foods.firstOrNull { it.id == id }
    }
    override suspend fun getFoodByBarcode(barcode: String): Food? = null
    override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
    override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
    override fun observeCustomFoods() = flowOf(emptyList<Food>())
    override suspend fun getCustomFoods() = emptyList<Food>()
    override suspend fun saveCustomFood(food: CustomFood) = 0L
    override suspend fun deleteCustomFood(id: Long) {}
}

private class UsualsRecipes(private val recipes: List<Recipe>) : RecipeRepository {
    var lookups = 0
    override suspend fun createRecipe(recipe: Recipe) = 0L
    override suspend fun updateRecipe(recipe: Recipe) {}
    override suspend fun deleteRecipe(recipeId: Long) {}
    override fun observeRecipes() = flowOf(recipes)
    override suspend fun getRecipes() = recipes
    override suspend fun getRecipeById(recipeId: Long): Recipe? {
        lookups++
        return recipes.firstOrNull { it.id == recipeId }
    }
}

/** The logs of each day; a read waits for [gate] when there is one. */
private class UsualsDiary(var logs: List<DailyFoodLogs>, private val gate: CompletableDeferred<Unit>? = null) : DiaryRepository {
    var askedFor: Pair<LocalDate, LocalDate>? = null

    override fun observeDailyFoodLogs(startDate: LocalDate, endDate: LocalDate): Flow<List<DailyFoodLogs>> = flow {
        askedFor = startDate to endDate
        gate?.await()
        emit(logs.filter { it.date in startDate..endDate })
    }

    override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
    override suspend fun addEntry(entry: DiaryEntry) = 0L
    override suspend fun addEntries(entries: List<DiaryEntry>) {}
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
