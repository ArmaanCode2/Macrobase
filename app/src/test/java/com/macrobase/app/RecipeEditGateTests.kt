package com.macrobase.app

import androidx.lifecycle.SavedStateHandle
import com.macrobase.app.data.repository.RecipeIngredientsJson
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.RecipeIngredient
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.RecipeRepository
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.RemoveBasketItemUseCase
import com.macrobase.app.feature.recipes.RECIPE_GONE_BLANK_TEXT
import com.macrobase.app.feature.recipes.RECIPE_GONE_TEXT
import com.macrobase.app.feature.recipes.RECIPE_LOADING_LINE
import com.macrobase.app.feature.recipes.RECIPE_LOAD_FAILED_LINE
import com.macrobase.app.feature.recipes.RecipeEditState
import com.macrobase.app.feature.recipes.RecipeForm
import com.macrobase.app.feature.recipes.RecipesViewModel
import com.macrobase.app.feature.recipes.recipeEditState
import com.macrobase.app.feature.recipes.recipeFormShowsFields
import com.macrobase.app.feature.recipes.recipeGoneLine
import com.macrobase.app.feature.recipes.recipeLeavePrompt
import com.macrobase.app.feature.recipes.recipeLoadingLine
import com.macrobase.app.feature.recipes.recipeWritesAllowed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/**
 * Audit of 13 Dec, BUG-005: the recipe editor, as the custom food form was fixed before it. An edit
 * form saves over the recipe that loaded and nothing before it has loaded, keeps its recipe's id in
 * the saved state so a form brought back after the app was closed waits for it, says when the recipe
 * was deleted, and lives through a database error, which offers "Try again".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeEditGateTests {

    private val dispatcher = UnconfinedTestDispatcher()

    /** Recipes whose stored recipe is read only once [answer] is completed; while [failing] a read throws. */
    private class Recipes(private val stored: Recipe?) : RecipeRepository {
        val answer = CompletableDeferred<Unit>()
        var failing = false
        var reads = 0
        val created = mutableListOf<Recipe>()
        val updated = mutableListOf<Recipe>()
        val deleted = mutableListOf<Long>()

        override suspend fun createRecipe(recipe: Recipe): Long {
            created += recipe
            return 99L
        }
        override suspend fun updateRecipe(recipe: Recipe) {
            updated += recipe
        }
        override suspend fun deleteRecipe(recipeId: Long) {
            deleted += recipeId
        }
        override fun observeRecipes() = flowOf(emptyList<Recipe>())
        override suspend fun getRecipes() = listOfNotNull(stored)
        override suspend fun getRecipeById(recipeId: Long): Recipe? {
            reads++
            answer.await()
            if (failing) throw IllegalStateException("database unreadable")
            return stored?.takeIf { it.id == recipeId }
        }
        override fun encodeIngredients(ingredients: List<RecipeIngredient>) = RecipeIngredientsJson.encode(ingredients)
        override fun decodeIngredients(text: String) = RecipeIngredientsJson.decode(text) ?: emptyList()
    }

    private class NoFoods : FoodRepository {
        override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
        override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
        override suspend fun getFavoriteFoods() = emptyList<Food>()
        override fun observeCustomFoods() = flowOf(emptyList<Food>())
        override suspend fun getCustomFoods() = emptyList<Food>()
        override suspend fun getCustomFood(id: Long): CustomFood? = null
        override suspend fun saveCustomFood(food: CustomFood) = 0L
        override suspend fun deleteCustomFood(id: Long) {}
    }

    private class NoDiary : DiaryRepository {
        override fun observeFirstLogDate(): kotlinx.coroutines.flow.Flow<java.time.LocalDate?> = kotlinx.coroutines.flow.flowOf(null)
        override suspend fun addEntries(entries: List<DiaryEntry>) {}
        override suspend fun addEntry(entry: DiaryEntry) = 0L
        override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
        override fun observeDiaryForDate(date: LocalDate) = flowOf(DailyNutritionSummary(date = date))
        override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
        override suspend fun updateEntry(entry: DiaryEntry) {}
        override suspend fun deleteEntry(entryId: Long) {}
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<com.macrobase.app.domain.model.CalendarDaySummary>()
        override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<com.macrobase.app.domain.model.CalendarDaySummary>())
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
    }

    private val rice = Food(
        id = 1_896_880_878_330_341L,
        uuid = "rice",
        name = "Rice",
        nutrition = Nutrition(calories = 130.0, proteinGrams = 2.7, carbsGrams = 28.0, fatGrams = 0.3),
        servings = listOf(Serving(description = "100 g", gramWeight = 100.0, isDefault = true))
    )
    private val ingredient = RecipeIngredient(food = rice, serving = rice.servings.single(), quantity = 2.0)
    private val storedRecipe = Recipe(id = 3L, uuid = "stored-dal", name = "Dal", servingsProduced = 2, ingredients = listOf(ingredient))

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(recipes: Recipes, saved: SavedStateHandle = SavedStateHandle()): RecipesViewModel {
        val basket = InMemoryBasketRepository()
        return RecipesViewModel(
            recipes, NoFoods(), AddFoodToBasketUseCase(basket), CommitSingleBasketItemUseCase(basket, NoDiary()), RemoveBasketItemUseCase(basket), saved
        )
    }

    /** What the app keeps of an edit form when it is closed: what was typed. */
    private fun typedState() = SavedStateHandle(
        mapOf(
            "recipe_form_name" to "Dal, edited",
            "recipe_form_servings" to "3",
            "recipe_form_ingredients" to RecipeIngredientsJson.encode(listOf(ingredient))
        )
    )

    /** What the form's Save sends; [id] and [uuid] stand for a caller that passes wrong ones. */
    private fun RecipesViewModel.saveTheForm(id: Long = 0L, uuid: String = "a-new-uuid") {
        val form = form.value
        saveRecipe(Recipe(id = id, uuid = uuid, name = form.name, servingsProduced = form.servingsCount ?: 1, ingredients = form.ingredients)) {}
    }

    private fun finishTheLoad(recipes: Recipes) {
        recipes.answer.complete(Unit)
        dispatcher.scheduler.advanceUntilIdle()
    }

    private fun RecipesViewModel.state(recipeId: Long = storedRecipe.id) =
        recipeEditState(recipeId, editLoadFinished.value, recipeFound = existingRecipe.value != null, loadFailed = editLoadFailed.value)

    private fun showsFields(vm: RecipesViewModel) =
        recipeFormShowsFields(storedRecipe.id, vm.editLoadFinished.value, formHasContent = vm.form.value != RecipeForm(), loadFailed = vm.editLoadFailed.value)

    /** How many failure vibrations [vm]'s writes send while [block] runs. */
    private fun failuresFelt(vm: RecipesViewModel, block: () -> Unit): Int {
        var felt = 0
        val collector = CoroutineScope(dispatcher).launch { vm.writes.failures.collect { felt++ } }
        block()
        dispatcher.scheduler.advanceUntilIdle()
        collector.cancel()
        return felt
    }

    // The report's case: the form came back after the app was closed, and Save made a second recipe
    @Test
    fun aSaveBeforeTheStoredRecipeHasLoadedStoresNothing() {
        val recipes = Recipes(storedRecipe)
        val vm = viewModel(recipes, typedState())
        vm.openForEdit(storedRecipe.id)

        assertEquals(RecipeEditState.Loading, vm.state())
        assertTrue(showsFields(vm))
        assertEquals(RECIPE_LOADING_LINE, recipeLoadingLine(vm.state(), showsFields(vm)))
        vm.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(emptyList<Recipe>(), recipes.created)
        assertEquals(emptyList<Recipe>(), recipes.updated)
    }

    @Test
    fun onceLoadedTheSaveUpdatesTheSameRecipeWhateverIdItIsGiven() {
        val recipes = Recipes(storedRecipe)
        val vm = viewModel(recipes, typedState())
        vm.openForEdit(storedRecipe.id)
        finishTheLoad(recipes)

        assertEquals(RecipeEditState.Found, vm.state())
        // What was typed stays: the recipe fills only a form that was never touched
        assertEquals("Dal, edited", vm.form.value.name)
        vm.saveTheForm(id = 0L, uuid = "a-new-uuid")
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(emptyList<Recipe>(), recipes.created)
        assertEquals(storedRecipe.id, recipes.updated.single().id)
        assertEquals(storedRecipe.uuid, recipes.updated.single().uuid)
        assertEquals("Dal, edited", recipes.updated.single().name)
    }

    @Test
    fun aFreshFormIsFilledWithTheRecipeOnceItLoads() {
        val recipes = Recipes(storedRecipe)
        val vm = viewModel(recipes)
        vm.openForEdit(storedRecipe.id)

        // No fields to type into while the recipe loads: they never show empty and then fill
        assertFalse(showsFields(vm))
        finishTheLoad(recipes)

        assertTrue(showsFields(vm))
        assertEquals("Dal", vm.form.value.name)
        assertEquals("2", vm.form.value.servingsProduced)
    }

    // A recipe deleted elsewhere: the form says so, and Save stores it anew, never over another row
    @Test
    fun aLoadThatFindsNothingLeavesAFormThatSavesANewRecipeAndSaysSo() {
        val recipes = Recipes(stored = null)
        val vm = viewModel(recipes, typedState())
        vm.openForEdit(storedRecipe.id)
        finishTheLoad(recipes)

        assertTrue(vm.editLoadFinished.value)
        assertEquals(RecipeEditState.Gone, vm.state())
        assertEquals(RECIPE_GONE_TEXT, recipeGoneLine(vm.state()))
        assertTrue(showsFields(vm))

        vm.saveTheForm(id = storedRecipe.id, uuid = storedRecipe.uuid)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(emptyList<Recipe>(), recipes.updated)
        assertEquals(0L, recipes.created.single().id)
        assertNotEquals(storedRecipe.uuid, recipes.created.single().uuid)
        assertNotEquals("a-new-uuid", recipes.created.single().uuid)
    }

    // The app was closed while the form loaded its recipe: the ViewModel brought back has the same saved state
    @Test
    fun aViewModelBroughtBackRefusesToWriteUntilItsRecipeLoadsAgain() {
        val saved = typedState()
        viewModel(Recipes(storedRecipe), saved).openForEdit(storedRecipe.id)

        val recipes = Recipes(storedRecipe)
        val restored = viewModel(recipes, saved)
        // Before the screen has called openForEdit again
        restored.saveTheForm()
        restored.deleteRecipe(storedRecipe.id) {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(emptyList<Recipe>(), recipes.created + recipes.updated)
        assertEquals(emptyList<Long>(), recipes.deleted)

        restored.openForEdit(storedRecipe.id)
        finishTheLoad(recipes)
        restored.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(storedRecipe.id), recipes.updated.map { it.id })
    }

    // A database error used to escape the ViewModel's coroutine and close the app
    @Test
    fun aLoadThatFailsSaysSoAndSavesNothingUntilTryAgainWorks() {
        val recipes = Recipes(storedRecipe).apply { failing = true }
        val vm = viewModel(recipes)

        val felt = failuresFelt(vm) {
            vm.openForEdit(storedRecipe.id)
            finishTheLoad(recipes)
        }

        assertTrue(vm.editLoadFinished.value)
        assertTrue(vm.editLoadFailed.value)
        // A read, so not the "Not saved" dialog and the failed-save vibration a write gets
        assertNull(vm.writes.error.value)
        assertEquals(0, felt)
        assertEquals(RecipeEditState.Failed, vm.state())
        assertNull(recipeGoneLine(vm.state()))
        assertFalse(showsFields(vm))
        assertEquals(RecipeForm(), vm.form.value)
        vm.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(emptyList<Recipe>(), recipes.created + recipes.updated)

        // "Try again"
        recipes.failing = false
        vm.openForEdit(storedRecipe.id)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(RecipeEditState.Found, vm.state())
        assertNull(vm.writes.error.value)
        assertEquals("Dal", vm.form.value.name)
        vm.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(storedRecipe.id), recipes.updated.map { it.id })
    }

    @Test
    fun aRotationWhileTheRecipeLoadsStartsNoSecondLoad() {
        val recipes = Recipes(storedRecipe)
        val vm = viewModel(recipes)

        vm.openForEdit(storedRecipe.id)
        vm.openForEdit(storedRecipe.id)
        finishTheLoad(recipes)
        vm.openForEdit(storedRecipe.id)

        assertEquals(1, recipes.reads)
    }

    // A new recipe and the list (whose deletes go through the same ViewModel type) are never held back
    @Test
    fun aNewRecipeAndTheListAreNeverHeldBack() {
        val recipes = Recipes(storedRecipe)
        val vm = viewModel(recipes)

        vm.updateForm { it.copy(name = "Rajma", ingredients = listOf(ingredient)) }
        vm.saveTheForm()
        vm.deleteRecipe(storedRecipe.id) {}
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals("Rajma", recipes.created.single().name)
        assertEquals(listOf(storedRecipe.id), recipes.deleted)
    }

    @Test
    fun eachStateAllowsTheWritesItCanMakeSafely() {
        assertTrue(recipeWritesAllowed(RecipeEditState.New))
        assertTrue(recipeWritesAllowed(RecipeEditState.Found))
        assertTrue(recipeWritesAllowed(RecipeEditState.Gone))
        assertFalse(recipeWritesAllowed(RecipeEditState.Loading))
        assertFalse(recipeWritesAllowed(RecipeEditState.Failed))
        assertEquals("Leave without saving?", recipeLeavePrompt(showsFields = false).title)
        assertEquals("Discard this recipe?", recipeLeavePrompt(showsFields = true).title)
    }

    // What the edit screen shows comes from the ViewModel's state (RecipeEditView): a recipe that
    // could not be read gets its line and Try again in place of the fields, and no Save
    @Test
    fun aFailedLoadShowsItsLineAndTryAgainInPlaceOfTheFieldsThenTheRecipe() {
        val recipes = Recipes(storedRecipe).apply { failing = true }
        val vm = viewModel(recipes)
        vm.openForEdit(storedRecipe.id)
        finishTheLoad(recipes)

        val failed = vm.editView()
        assertEquals(RecipeEditState.Failed, failed.state)
        assertEquals(RECIPE_LOAD_FAILED_LINE, failed.line)
        assertTrue(failed.lineIsError)
        assertTrue(failed.offersTryAgain)
        assertFalse(failed.offersGoBack)
        assertFalse(failed.showsFields)
        assertFalse(failed.canSave)

        recipes.failing = false
        vm.openForEdit(storedRecipe.id)
        dispatcher.scheduler.advanceUntilIdle()

        val found = vm.editView()
        assertEquals(RecipeEditState.Found, found.state)
        assertNull(found.line)
        assertFalse(found.offersTryAgain)
        assertTrue(found.showsFields)
        assertTrue(found.canSave)
    }

    // A recipe gone with nothing typed: no form to save as a new recipe, only the news and a way back
    @Test
    fun aGoneRecipeWithNothingTypedSaysItWasDeletedAndOffersToGoBack() {
        val recipes = Recipes(stored = null)
        val vm = viewModel(recipes)
        vm.openForEdit(storedRecipe.id)
        finishTheLoad(recipes)

        val gone = vm.editView()
        assertEquals(RecipeEditState.Gone, gone.state)
        assertEquals(RECIPE_GONE_BLANK_TEXT, gone.line)
        assertFalse(gone.lineIsError)
        assertTrue(gone.offersGoBack)
        assertFalse(gone.offersTryAgain)
        assertFalse(gone.showsFields)
        assertFalse(gone.canSave)
        assertFalse(vm.hasUnsavedChanges())
    }

    // Gone with what was typed (a form brought back after the app was closed): the fields, and Save
    // stores it anew
    @Test
    fun aGoneRecipeWithWhatWasTypedKeepsItsFieldsAndSaysSavingCreatesItAgain() {
        val recipes = Recipes(stored = null)
        val vm = viewModel(recipes, typedState())
        vm.openForEdit(storedRecipe.id)
        finishTheLoad(recipes)

        val gone = vm.editView()
        assertEquals(RECIPE_GONE_TEXT, gone.line)
        assertFalse(gone.offersGoBack)
        assertTrue(gone.showsFields)
        assertTrue(gone.canSave)
    }

    // While it loads, a form brought back shows its fields and the loading line, and Save waits
    @Test
    fun aLoadingFormSaysSoAndCannotSave() {
        val recipes = Recipes(storedRecipe)
        val vm = viewModel(recipes, typedState())
        vm.openForEdit(storedRecipe.id)

        val loading = vm.editView()
        assertEquals(RECIPE_LOADING_LINE, loading.line)
        assertTrue(loading.showsFields)
        assertFalse(loading.canSave)
    }
}
