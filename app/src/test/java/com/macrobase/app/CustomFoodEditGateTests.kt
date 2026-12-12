package com.macrobase.app

import androidx.lifecycle.SavedStateHandle
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.feature.customfoods.CustomFoodForm
import com.macrobase.app.feature.customfoods.CustomFoodsViewModel
import com.macrobase.app.feature.customfoods.customFoodWritesAllowed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Review D2: an edit form brought back after the app was closed shows its fields at once, from the
 * saved state, while its stored food is still loading. A Save in that time stored the edit as a
 * second food (the id was not known yet), and a Delete did nothing. Both now wait for the load.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CustomFoodEditGateTests {

    private val dispatcher = UnconfinedTestDispatcher()

    /** Custom foods whose stored food is read only once [answer] is completed. */
    private class Foods(private val stored: CustomFood) : FoodRepository {
        val answer = CompletableDeferred<Unit>()
        val saved = mutableListOf<CustomFood>()
        val deleted = mutableListOf<Long>()

        override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
        override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
        override suspend fun getFavoriteFoods() = emptyList<Food>()
        override fun observeCustomFoods() = flowOf(emptyList<Food>())
        override suspend fun getCustomFoods() = emptyList<Food>()
        override suspend fun saveCustomFood(food: CustomFood): Long {
            saved += food
            return if (food.id > 0L) food.id else 99L
        }
        override suspend fun deleteCustomFood(id: Long) {
            deleted += id
        }
        override suspend fun getCustomFood(id: Long): CustomFood? {
            answer.await()
            return stored.takeIf { it.id == id }
        }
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
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** The edit form as the app brings it back after it was closed: what was typed is in the saved state. */
    private fun restoredEditForm(foods: Foods) = CustomFoodsViewModel(
        foods,
        SavedStateHandle(mapOf("custom_food_form" to CustomFoodForm(name = "Protein bar, edited", calories = "210")))
    )

    /** What the form's Save sends: the stored food's id and uuid once it has loaded, a new food's before. */
    private fun CustomFoodsViewModel.saveTheForm() {
        val existing = existingFood.value
        saveCustomFood(
            id = existing?.id ?: 0L,
            uuid = existing?.uuid ?: "a-new-uuid",
            name = form.value.name,
            servingSize = 1.0,
            servingUnit = ServingUnit.SERVING,
            calories = 210.0,
            protein = 20.0,
            carbs = 20.0,
            fat = 8.0,
            onComplete = {}
        )
    }

    private fun finishTheLoad(foods: Foods) {
        foods.answer.complete(Unit)
        dispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun aSaveBeforeTheStoredFoodHasLoadedStoresNothing() {
        val foods = Foods(storedFood)
        val vm = restoredEditForm(foods)

        vm.openForEdit(storedFood.id)
        vm.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()

        assertFalse(vm.editLoadFinished.value)
        assertEquals(emptyList<CustomFood>(), foods.saved)
    }

    @Test
    fun onceLoadedTheSaveUpdatesTheSameFood() {
        val foods = Foods(storedFood)
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)
        // A tap in the window does nothing, and does not hold back the next one
        vm.saveTheForm()

        finishTheLoad(foods)
        vm.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.editLoadFinished.value)
        assertEquals(listOf(storedFood.id), foods.saved.map { it.id })
        assertEquals("stored", foods.saved.single().uuid)
        // What was typed before the app was closed is what is saved
        assertEquals("Protein bar, edited", foods.saved.single().name)
    }

    @Test
    fun aDeleteBeforeTheLoadDoesNothingAndOneAfterItDeletes() {
        val foods = Foods(storedFood)
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)

        vm.deleteCustomFood(storedFood.id) {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(emptyList<Long>(), foods.deleted)

        finishTheLoad(foods)
        vm.deleteCustomFood(storedFood.id) {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(storedFood.id), foods.deleted)
    }

    // A new food has nothing to wait for, and the list's delete never opened a food for edit
    @Test
    fun aNewFoodAndTheListAreNeverHeldBack() {
        val foods = Foods(storedFood)
        val vm = CustomFoodsViewModel(foods, SavedStateHandle())

        vm.openForEdit(0L)
        vm.saveTheForm()
        vm.deleteCustomFood(3L) {}
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(0L), foods.saved.map { it.id })
        assertEquals(listOf(3L), foods.deleted)
    }

    @Test
    fun saveAndDeleteActForANewFoodAndForAnEditOnlyOnceLoaded() {
        assertTrue(customFoodWritesAllowed(foodId = 0L, loadFinished = false))
        assertFalse(customFoodWritesAllowed(foodId = 7L, loadFinished = false))
        assertTrue(customFoodWritesAllowed(foodId = 7L, loadFinished = true))
    }

    @Test
    fun theFormsSaveAndDeleteButtonsFollowTheSameRule() {
        val screen = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }
            .resolve("feature/customfoods/CustomFoodsScreen.kt")
            .readText()

        assertTrue(screen.contains("val writesAllowed = customFoodWritesAllowed(foodId, editLoadFinished)"))
        assertTrue(screen.contains("enabled = isFormValid && writesAllowed,"))
        assertTrue(screen.contains("enabled = writesAllowed,"))
        // The ViewModel refuses a stray call too, before the one-save guard
        val save = screen.substring(screen.indexOf("fun saveCustomFood("))
        assertTrue(save.indexOf("if (!customFoodWritesAllowed(editFoodId, _editLoadFinished.value)) return") in 0 until save.indexOf("if (saveInFlight) return"))
    }
}
