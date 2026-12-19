package com.macrobase.app

import com.macrobase.app.feature.customfoods.CUSTOM_FOOD_GONE_BLANK_TEXT
import com.macrobase.app.feature.customfoods.customFoodGoneBlank
import com.macrobase.app.feature.customfoods.customFoodLoadingLine
import com.macrobase.app.feature.customfoods.customFoodLeavePrompt
import com.macrobase.app.feature.customfoods.CustomFoodLeavePrompt
import com.macrobase.app.feature.customfoods.CUSTOM_FOOD_LOADING_LINE
import androidx.lifecycle.SavedStateHandle
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.feature.customfoods.CUSTOM_FOOD_GONE_TEXT
import com.macrobase.app.feature.customfoods.CustomFoodEditState
import com.macrobase.app.feature.customfoods.CustomFoodForm
import com.macrobase.app.feature.customfoods.CustomFoodSaveTarget
import com.macrobase.app.feature.customfoods.CustomFoodsViewModel
import com.macrobase.app.feature.customfoods.customFoodEditState
import com.macrobase.app.feature.customfoods.customFoodFormShowsFields
import com.macrobase.app.feature.customfoods.customFoodFormTitle
import com.macrobase.app.feature.customfoods.customFoodGoneLine
import com.macrobase.app.feature.customfoods.customFoodSaveTarget
import com.macrobase.app.feature.customfoods.customFoodWritesAllowed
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
import java.io.File

/**
 * Review D2 and its follow-up. An edit form brought back after the app was closed shows its fields
 * at once, from the saved state, while its stored food is still loading. A Save in that time stored
 * the edit as a second food (the id was not known yet), and a Delete did nothing. Both wait for the
 * load. The ViewModel, not the screen, decides which stored food an edit writes over; it keeps the
 * edit's id in the saved state, lives through a load that fails, and says when the food is gone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CustomFoodEditGateTests {

    private val dispatcher = UnconfinedTestDispatcher()

    /** Custom foods whose stored food is read only once [answer] is completed; while [failing] a read throws. */
    private class Foods(private val stored: CustomFood?) : FoodRepository {
        val answer = CompletableDeferred<Unit>()
        var failing = false
        var reads = 0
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
            reads++
            answer.await()
            if (failing) throw IllegalStateException("database unreadable")
            return stored?.takeIf { it.id == id }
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

    /** What the app keeps of an edit form when it is closed: what was typed. */
    private fun typedState() =
        SavedStateHandle(mapOf("custom_food_form" to CustomFoodForm(name = "Protein bar, edited", calories = "210")))

    /** The edit form as the app brings it back after it was closed: what was typed is in the saved state. */
    private fun restoredEditForm(foods: Foods, saved: SavedStateHandle = typedState()) = CustomFoodsViewModel(foods, saved)

    /**
     * What the form's Save sends: the form, and no id or uuid, since the ViewModel knows which stored
     * food an edit writes over. [id] and [uuid] stand for a caller that passes wrong ones.
     */
    private fun CustomFoodsViewModel.saveTheForm(id: Long = 0L, uuid: String = "a-new-uuid") {
        saveCustomFood(
            id = id,
            uuid = uuid,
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

    private fun CustomFoodsViewModel.state(foodId: Long = storedFood.id) =
        customFoodEditState(foodId, editLoadFinished.value, foodFound = existingFood.value != null, loadFailed = editLoadFailed.value)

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
    fun aSaveGivenAnotherIdStillUpdatesTheFoodThatLoaded() {
        val foods = Foods(storedFood)
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)

        vm.saveTheForm(id = 12345L, uuid = "wrong")
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(storedFood.id, foods.saved.single().id)
        assertEquals("stored", foods.saved.single().uuid)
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

    @Test
    fun aDeleteGivenAnotherIdDeletesTheFoodThatLoaded() {
        val foods = Foods(storedFood)
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)

        vm.deleteCustomFood(12345L) {}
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
        assertEquals("a-new-uuid", foods.saved.single().uuid)
        assertEquals(listOf(3L), foods.deleted)
    }

    // Only a form with something in it can be typed in while its food loads (an empty one shows no fields yet)
    @Test
    fun whatIsTypedWhileTheFoodLoadsIsKeptAndSavedOverThatFood() {
        val foods = Foods(storedFood)
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)

        vm.updateForm { it.copy(name = "Typed while it loaded") }
        finishTheLoad(foods)

        assertEquals("Typed while it loaded", vm.form.value.name)
        assertEquals("210", vm.form.value.calories)
        assertEquals(storedFood.id, vm.existingFood.value?.id)
        vm.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(storedFood.id, foods.saved.single().id)
        assertEquals("Typed while it loaded", foods.saved.single().name)
    }

    // Deleted elsewhere while the form was away: the form stays usable, says so, and Save stores a new food
    @Test
    fun aLoadThatFindsNothingLeavesAFormThatSavesANewFoodAndSaysSo() {
        val foods = Foods(stored = null)
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)

        assertTrue(vm.editLoadFinished.value)
        assertNull(vm.existingFood.value)
        assertEquals(CustomFoodEditState.Gone, vm.state())
        assertEquals(CUSTOM_FOOD_GONE_TEXT, customFoodGoneLine(vm.state()))
        assertEquals("Protein bar, edited", vm.form.value.name)

        vm.saveTheForm(id = storedFood.id, uuid = storedFood.uuid)
        vm.deleteCustomFood(storedFood.id) {}
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(0L, foods.saved.single().id)
        assertNotEquals(storedFood.uuid, foods.saved.single().uuid)
        assertNotEquals("a-new-uuid", foods.saved.single().uuid)
        assertEquals(emptyList<Long>(), foods.deleted)
    }

    // A food deleted elsewhere, opened with nothing typed, showed empty fields under "Saving creates it
    // again": it now says only that it was deleted, with Go back, as the recipe editor does (review of
    // 8d2c60b, item 18)
    @Test
    fun aDeletedFoodWithNothingTypedSaysSoInPlaceOfEmptyFields() {
        val foods = Foods(stored = null)
        val vm = CustomFoodsViewModel(foods, SavedStateHandle())
        vm.openForEdit(storedFood.id)
        assertFalse(vm.isGoneWithNothingTyped())
        finishTheLoad(foods)

        assertEquals(CustomFoodEditState.Gone, vm.state())
        assertTrue(vm.isGoneWithNothingTyped())
        assertTrue(customFoodGoneBlank(vm.state(), vm.form.value))
        assertEquals("This food was deleted.", CUSTOM_FOOD_GONE_BLANK_TEXT)
        // Nothing to lose on the way back
        assertFalse(vm.hasUnsavedChanges())

        // With something typed, the fields stay, under the line that says Save creates it again
        val typed = restoredEditForm(Foods(stored = null).also { it.answer.complete(Unit) })
        typed.openForEdit(storedFood.id)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(CustomFoodEditState.Gone, typed.state())
        assertFalse(typed.isGoneWithNothingTyped())
        assertEquals(CUSTOM_FOOD_GONE_TEXT, customFoodGoneLine(typed.state()))
        // A food that is there, and a new form, are never "deleted"
        assertFalse(customFoodGoneBlank(CustomFoodEditState.Found, CustomFoodForm()))
        assertFalse(customFoodGoneBlank(CustomFoodEditState.New, CustomFoodForm()))
    }

    @Test
    fun theDeletedFoodsGoBackStandsInPlaceOfTheFields() {
        val screen = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }
            .resolve("feature/customfoods/CustomFoodsScreen.kt")
            .readText()
            .replace("\r\n", "\n")
        val gone = screen.substring(screen.indexOf("} else if (goneBlank) {"), screen.indexOf("} else if (!showsFields) {"))

        assertTrue(gone.contains("text = CUSTOM_FOOD_GONE_BLANK_TEXT,"))
        assertTrue(gone.contains("text = \"Go back\","))
        assertTrue(gone.contains("onClick = onSaveSuccess,"))
        assertFalse(gone.contains("MbTextField("))
        assertTrue(screen.contains("if (!goneBlank) customFoodGoneLine(editState)?.let { line ->"))
    }

    // The app was closed while the form loaded its food: the ViewModel brought back has the same saved state
    @Test
    fun aViewModelBroughtBackRefusesToWriteUntilItsFoodLoadsAgain() {
        val saved = typedState()
        restoredEditForm(Foods(storedFood), saved).openForEdit(storedFood.id)

        val foods = Foods(storedFood)
        val restored = restoredEditForm(foods, saved)
        // Before the screen has called openForEdit again
        restored.saveTheForm()
        restored.deleteCustomFood(storedFood.id) {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(emptyList<CustomFood>(), foods.saved)
        assertEquals(emptyList<Long>(), foods.deleted)

        restored.openForEdit(storedFood.id)
        finishTheLoad(foods)
        restored.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(storedFood.id), foods.saved.map { it.id })
    }

    @Test
    fun aLoadThatFailsSaysSoAndNeitherSavesNorDeletesUntilAnotherLoadWorks() {
        val foods = Foods(storedFood).apply { failing = true }
        val vm = restoredEditForm(foods)

        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)

        // No crash, and the form left as it was. A read, so not the "Not saved" dialog a write gets:
        // the form's own line says what happened
        assertTrue(vm.editLoadFinished.value)
        assertTrue(vm.editLoadFailed.value)
        assertNull(vm.writes.error.value)
        assertEquals(CustomFoodEditState.Failed, vm.state())
        assertNull(customFoodGoneLine(vm.state()))
        vm.saveTheForm()
        vm.deleteCustomFood(storedFood.id) {}
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(emptyList<CustomFood>(), foods.saved)
        assertEquals(emptyList<Long>(), foods.deleted)

        // Opened again (a rotation, or the form opened anew), the load is tried again
        foods.failing = false
        vm.openForEdit(storedFood.id)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(CustomFoodEditState.Found, vm.state())
        vm.saveTheForm()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(storedFood.id), foods.saved.map { it.id })
    }

    /** Whether the screen draws the form's fields for [vm], as EditCustomFoodScreen works it out. */
    private fun showsFields(vm: CustomFoodsViewModel) = customFoodFormShowsFields(
        storedFood.id,
        vm.editLoadFinished.value,
        formHasContent = vm.form.value != CustomFoodForm(),
        loadFailed = vm.editLoadFailed.value
    )

    // The bug this guards: with empty fields shown after a failed load, what was typed stayed in the form
    // when a retry found the food (the food fills only an empty form), and Save wrote it over the food
    @Test
    fun aFreshFormWhoseLoadFailedShowsNoFieldsAndTryAgainFillsItWithTheFood() {
        val foods = Foods(storedFood).apply { failing = true }
        val vm = CustomFoodsViewModel(foods, SavedStateHandle())
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)

        assertEquals(CustomFoodEditState.Failed, vm.state())
        assertFalse(showsFields(vm))
        assertEquals(CustomFoodForm(), vm.form.value)

        // "Try again"
        foods.failing = false
        vm.openForEdit(storedFood.id)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(CustomFoodEditState.Found, vm.state())
        assertEquals(CustomFoodForm.from(storedFood), vm.form.value)
        assertTrue(showsFields(vm))
        vm.saveCustomFood(
            name = vm.form.value.name, servingSize = 1.0, servingUnit = ServingUnit.SERVING,
            calories = 200.0, protein = 20.0, carbs = 20.0, fat = 8.0, onComplete = {}
        )
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals("Protein bar", foods.saved.single().name)
        assertEquals(storedFood.id, foods.saved.single().id)
    }

    // A form brought back with what was typed keeps it through the failure, hidden, and shows it again once the food opens
    @Test
    fun aFormThatHadContentBeforeTheFailureKeepsIt() {
        val foods = Foods(storedFood).apply { failing = true }
        val vm = restoredEditForm(foods)
        assertTrue(showsFields(vm))
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)

        assertEquals(CustomFoodEditState.Failed, vm.state())
        assertFalse(showsFields(vm))
        assertEquals("Protein bar, edited", vm.form.value.name)

        foods.failing = false
        vm.openForEdit(storedFood.id)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(CustomFoodEditState.Found, vm.state())
        assertTrue(showsFields(vm))
        assertEquals("Protein bar, edited", vm.form.value.name)
        assertEquals("210", vm.form.value.calories)
    }

    @Test
    fun theFieldsNeverShowOnceTheLoadFailed() {
        assertFalse(customFoodFormShowsFields(foodId = 7L, loadFinished = true, formHasContent = false, loadFailed = true))
        assertFalse(customFoodFormShowsFields(foodId = 7L, loadFinished = true, formHasContent = true, loadFailed = true))
        // A new food has no load to fail
        assertTrue(customFoodFormShowsFields(foodId = 0L, loadFinished = false, formHasContent = false, loadFailed = true))
    }

    @Test
    fun aFailedEditShowsWhatHappenedAndTryAgainInPlaceOfItsFields() {
        val screen = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }
            .resolve("feature/customfoods/CustomFoodsScreen.kt")
            .readText()
            .replace("\r\n", "\n")
        val failed = screen.substring(screen.indexOf("if (editState == CustomFoodEditState.Failed) {"), screen.indexOf("} else if (!showsFields) {"))

        assertTrue(failed.contains("text = CUSTOM_FOOD_LOAD_FAILED_LINE,"))
        assertTrue(failed.contains("text = \"Try again\","))
        assertTrue(failed.contains("onClick = { viewModel.openForEdit(foodId) },"))
        assertFalse(failed.contains("MbTextField("))
        assertTrue(screen.contains("loadFailed = editLoadFailed)"))
    }

    // Review: a form brought back with what was typed shows its fields while its food loads, and
    // Update and Delete were greyed out with no reason given
    @Test
    fun whileItsFoodLoadsAFormWithFieldsSaysSo() {
        val foods = Foods(storedFood)
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)

        assertEquals(CustomFoodEditState.Loading, vm.state())
        assertTrue(showsFields(vm))
        assertFalse(customFoodWritesAllowed(vm.state()))
        assertEquals(CUSTOM_FOOD_LOADING_LINE, customFoodLoadingLine(vm.state(), showsFields(vm)))

        finishTheLoad(foods)
        assertEquals(CustomFoodEditState.Found, vm.state())
        assertNull(customFoodLoadingLine(vm.state(), showsFields(vm)))
    }

    @Test
    fun theLoadingLineIsOnlyForFieldsThatWaitForTheirFood() {
        for (state in CustomFoodEditState.entries) {
            assertEquals(state.name, state == CustomFoodEditState.Loading, customFoodLoadingLine(state, showsFields = true) != null)
            // Fields still hidden: the spinner says it
            assertNull(state.name, customFoodLoadingLine(state, showsFields = false))
        }
        val screen = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }
            .resolve("feature/customfoods/CustomFoodsScreen.kt")
            .readText()
            .replace("\r\n", "\n")
        // Written with the escape, never the raw character
        assertTrue(screen.contains("internal const val CUSTOM_FOOD_LOADING_LINE = \"Loading this food\\u2026\""))
        // Above the fields, before the failed form and the spinner, read out when it appears
        val line = screen.indexOf("customFoodLoadingLine(editState, showsFields)?.let { line ->")
        assertTrue(line in 0 until screen.indexOf("if (editState == CustomFoodEditState.Failed) {"))
        assertTrue(screen.substring(line, screen.indexOf("if (editState == CustomFoodEditState.Failed) {")).contains("liveRegion = LiveRegionMode.Polite"))
    }

    @Test
    fun backAsksAboutTheFieldsOnlyWhenTheyAreOnScreen() {
        assertEquals(
            CustomFoodLeavePrompt("Discard this food?", "What you entered here has not been saved."),
            customFoodLeavePrompt(showsFields = true)
        )
        val hidden = customFoodLeavePrompt(showsFields = false)
        assertEquals("Leave without saving?", hidden.title)
        assertFalse(hidden.text.contains("here"))

        // A form brought back with what was typed, whose food could not be opened: something to lose, no fields shown
        val foods = Foods(storedFood).apply { failing = true }
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)
        assertTrue(vm.hasUnsavedChanges())
        assertFalse(showsFields(vm))
        assertEquals(hidden, customFoodLeavePrompt(showsFields(vm)))
    }

    // A failed load is a read: no "Not saved" dialog and no failed-save vibration, then or after a load that works
    @Test
    fun aLoadThatFailsShowsNoSaveFailure() {
        val foods = Foods(storedFood).apply { failing = true }
        val vm = restoredEditForm(foods)
        var felt = 0
        val collector = CoroutineScope(dispatcher).launch { vm.writes.failures.collect { felt++ } }
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)
        assertNull(vm.writes.error.value)
        assertEquals(0, felt)
        collector.cancel()

        foods.failing = false
        vm.openForEdit(storedFood.id)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(CustomFoodEditState.Found, vm.state())
        assertNull(vm.writes.error.value)
    }

    @Test
    fun aLoadThatWorksLeavesAnotherFailuresMessage() {
        val foods = Foods(storedFood).apply { failing = true }
        val vm = restoredEditForm(foods)
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)
        vm.writes.launch(failedMessage = "Another write failed") { throw IllegalStateException("disk full") }
        dispatcher.scheduler.advanceUntilIdle()

        foods.failing = false
        vm.openForEdit(storedFood.id)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(CustomFoodEditState.Found, vm.state())
        assertEquals("Another write failed", vm.writes.error.value)
    }

    @Test
    fun aRotationWhileTheFoodLoadsStartsNoSecondLoad() {
        val foods = Foods(storedFood)
        val vm = restoredEditForm(foods)

        vm.openForEdit(storedFood.id)
        vm.openForEdit(storedFood.id)
        finishTheLoad(foods)
        vm.openForEdit(storedFood.id)

        assertEquals(1, foods.reads)
    }

    @Test
    fun eachStateAllowsTheWritesItCanMakeSafely() {
        assertEquals(CustomFoodEditState.New, customFoodEditState(0L, loadFinished = false, foodFound = false, loadFailed = false))
        assertEquals(CustomFoodEditState.Loading, customFoodEditState(7L, loadFinished = false, foodFound = false, loadFailed = false))
        assertEquals(CustomFoodEditState.Found, customFoodEditState(7L, loadFinished = true, foodFound = true, loadFailed = false))
        assertEquals(CustomFoodEditState.Gone, customFoodEditState(7L, loadFinished = true, foodFound = false, loadFailed = false))
        assertEquals(CustomFoodEditState.Failed, customFoodEditState(7L, loadFinished = true, foodFound = false, loadFailed = true))

        assertTrue(customFoodWritesAllowed(CustomFoodEditState.New))
        assertFalse(customFoodWritesAllowed(CustomFoodEditState.Loading))
        assertTrue(customFoodWritesAllowed(CustomFoodEditState.Found))
        assertTrue(customFoodWritesAllowed(CustomFoodEditState.Gone))
        assertFalse(customFoodWritesAllowed(CustomFoodEditState.Failed))
    }

    @Test
    fun aSaveWritesOverTheFoundFoodANewRowForAGoneOneAndWhatWasGivenForANewOne() {
        assertEquals(CustomFoodSaveTarget(7L, "stored"), customFoodSaveTarget(CustomFoodEditState.Found, storedFood, 12345L, "wrong"))
        assertEquals(CustomFoodSaveTarget(0L, "given"), customFoodSaveTarget(CustomFoodEditState.New, null, 0L, "given"))
        val gone = customFoodSaveTarget(CustomFoodEditState.Gone, null, 7L, "stored")
        assertEquals(0L, gone.id)
        assertNotEquals("stored", gone.uuid)
    }

    // The title is the route's: a food found gone keeps "Edit" (the line above the form says what changed)
    @Test
    fun theTitleNeverChangesWhileTheFormIsOpen() {
        assertEquals("Edit custom food", customFoodFormTitle(7L))
        assertEquals("Create custom food", customFoodFormTitle(0L))
        for (state in CustomFoodEditState.entries) {
            assertEquals(state == CustomFoodEditState.Gone, customFoodGoneLine(state) != null)
        }
    }

    @Test
    fun theFormsSaveAndDeleteButtonsFollowTheViewModelsRule() {
        val screen = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }
            .resolve("feature/customfoods/CustomFoodsScreen.kt")
            .readText()

        assertTrue(screen.contains("val writesAllowed = customFoodWritesAllowed(editState)"))
        assertTrue(screen.contains("enabled = isFormValid && writesAllowed,"))
        assertTrue(screen.contains("enabled = writesAllowed,"))
        // The screen no longer works out which food an edit saves over
        assertFalse(screen.contains("existingFood?.id ?: 0L"))
        assertFalse(screen.contains("existingFood?.uuid"))
        assertTrue(screen.contains("Text(text = customFoodFormTitle(foodId), style = AppTypography.Header1)"))
        assertTrue(screen.contains("customFoodGoneLine(editState)?.let { line ->"))
        // The scan button is only ever a new food's, so it never appears above an edit's fields
        assertTrue(screen.contains("if (foodId <= 0L) {"))
        // The ViewModel refuses a stray call too, before the one-save guard
        val save = screen.substring(screen.indexOf("fun saveCustomFood("))
        assertTrue(save.indexOf("if (!customFoodWritesAllowed(state)) return") in 0 until save.indexOf("if (saveInFlight) return"))
    }
}
