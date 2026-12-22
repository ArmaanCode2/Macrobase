package com.macrobase.app.core.navigation

import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.navArgument
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.feature.customfoods.CustomFoodsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import java.io.File
import java.time.LocalDate

/**
 * Polish step 4.13: a label scanned from Home was saved and the app went back to Home, so the food
 * just made had to be searched for before it could be logged. Saving it now opens its own page for
 * the meal and day the scan was started for. Decided later: the "+" sheet's scan does the same on
 * every tab, and Back from the food's page is that tab. Every other way into the form still goes
 * back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScanToLogTests {

    private val newFoodId = 100_000_042L
    private val day = LocalDate.of(2026, 10, 20)

    // ----- Where saving leads

    @Test
    fun aFoodScannedToBeLoggedOpensItsOwnPageForThatMealAndDay() {
        assertEquals(
            AfterCustomFoodSave.OpenFood("food_detail/100000042?mealType=LUNCH&dateEpochDay=${day.toEpochDay()}&afterScan=true"),
            afterCustomFoodSave(CustomFoodFormStart.SCAN_TO_LOG, newFoodId, MealType.LUNCH.name, day.toEpochDay())
        )
    }

    // No day means today when it is logged, so a screen left open overnight logs to the new day (BUG-040)
    @Test
    fun aScanStartedOnTodayCarriesNoDay() {
        assertEquals(
            AfterCustomFoodSave.OpenFood("food_detail/100000042?mealType=DINNER&afterScan=true"),
            afterCustomFoodSave(CustomFoodFormStart.SCAN_TO_LOG, newFoodId, MealType.DINNER.name, dateEpochDay = null)
        )
    }

    @Test
    fun everyOtherSaveGoesBack() {
        assertEquals(AfterCustomFoodSave.GoBack, afterCustomFoodSave(CustomFoodFormStart.FORM, newFoodId, MealType.LUNCH.name, day.toEpochDay()))
        assertEquals(AfterCustomFoodSave.GoBack, afterCustomFoodSave(CustomFoodFormStart.FORM, newFoodId, null, null))
    }

    // A save that reports no id has no page to open
    @Test
    fun aSaveWithoutAnIdGoesBack() {
        assertEquals(AfterCustomFoodSave.GoBack, afterCustomFoodSave(CustomFoodFormStart.SCAN_TO_LOG, 0L, MealType.LUNCH.name, null))
    }

    @Test
    fun onlyANewFoodsFormOpenedByAScanToLogCounts() {
        assertEquals(CustomFoodFormStart.SCAN_TO_LOG, customFoodFormStart(thenLog = true, foodId = 0L))
        assertEquals(CustomFoodFormStart.FORM, customFoodFormStart(thenLog = false, foodId = 0L))
        assertEquals(CustomFoodFormStart.FORM, customFoodFormStart(thenLog = false, foodId = 7L))
        // An edit form is never a scan to log, whatever its route says
        assertEquals(CustomFoodFormStart.FORM, customFoodFormStart(thenLog = true, foodId = 7L))
    }

    // ----- The form's route

    @Test
    fun theFormsRouteCarriesTheMealAndDayOnlyForAScanToLog() {
        assertEquals("edit_custom_food", Screen.EditCustomFood.createRoute())
        assertEquals("edit_custom_food?foodId=7", Screen.EditCustomFood.createRoute(7L))
        assertEquals(
            "edit_custom_food?thenLog=true&mealType=BREAKFAST&dateEpochDay=${day.toEpochDay()}",
            Screen.EditCustomFood.createRoute(logAfterSave = LogContext(day, MealType.BREAKFAST))
        )
        assertEquals(
            "edit_custom_food?thenLog=true&mealType=BREAKFAST",
            Screen.EditCustomFood.createRoute(logAfterSave = LogContext(date = null, meal = MealType.BREAKFAST))
        )
    }

    // ----- On the back stack

    private fun navController(): NavHostController {
        val navController = NavHostController(RuntimeEnvironment.getApplication())
        navController.navigatorProvider.addNavigator(ComposeNavigator())
        val optionalText = listOf("mealType", "dateEpochDay", "entryId", "basketItemId", "afterScan")
        navController.graph = navController.createGraph(startDestination = Screen.Home.route) {
            composable(
                Screen.Home.route,
                arguments = listOf(navArgument("dateEpochDay") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) {}
            composable(
                Screen.Search.route,
                arguments = listOf("mealType", "dateEpochDay").map { navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null } }
            ) {}
            composable(Screen.Statistics.route) {}
            composable(Screen.Rank.route) {}
            composable(Screen.CustomFoods.route) {}
            composable(Screen.Preferences.route) {}
            composable(Screen.NutritionLabelScanner.route) {}
            composable(
                Screen.EditCustomFood.route,
                arguments = listOf(
                    navArgument("foodId") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("thenLog") { type = NavType.BoolType; defaultValue = false },
                    navArgument("mealType") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("dateEpochDay") { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) {}
            composable(
                Screen.FoodDetail.route,
                arguments = listOf(navArgument("foodId") { type = NavType.LongType }) +
                    optionalText.map { navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null } }
            ) {}
        }
        return navController
    }

    /** The form opened for a scan ([context] when it is one to log), the scanner; then the scanner hands its result back to the form. */
    private fun scannedFromHome(navController: NavHostController, context: LogContext?) {
        navController.navigate(Screen.EditCustomFood.createRoute(logAfterSave = context))
        navController.navigate(Screen.NutritionLabelScanner.route)
        navController.popBackStack()
    }

    private fun NavHostController.saved(foodId: Long) {
        val form = currentBackStackEntry!!
        val args = form.arguments
        val start = customFoodFormStart(thenLog = args?.getBoolean("thenLog") ?: false, foodId = args?.getLong("foodId") ?: 0L)
        leaveCustomFoodForm(form, afterCustomFoodSave(start, foodId, args?.getString("mealType"), args?.getString("dateEpochDay")?.toLongOrNull()))
    }

    @Test
    fun savingAFoodScannedFromHomeEndsOnItsPageWithHomeUnderneath() {
        val navController = navController()
        scannedFromHome(navController, LogContext(day, MealType.LUNCH))

        navController.saved(newFoodId)

        val detail = navController.currentBackStackEntry!!
        assertEquals(Screen.FoodDetail.route, detail.destination.route)
        assertEquals(newFoodId, detail.arguments?.getLong("foodId"))
        assertEquals("LUNCH", detail.arguments?.getString("mealType"))
        assertEquals(day.toEpochDay().toString(), detail.arguments?.getString("dateEpochDay"))
        // Not an edit of a logged entry or of a basket item: a new food, ready for "Add to basket"
        assertNull(detail.arguments?.getString("entryId"))
        assertNull(detail.arguments?.getString("basketItemId"))
        // Back is Home: neither the form nor the scanner is left under the food's page
        assertEquals(Screen.Home.route, navController.previousBackStackEntry?.destination?.route)
        navController.popBackStack()
        assertEquals(Screen.Home.route, navController.currentDestination?.route)
        assertNull(navController.previousBackStackEntry)
    }

    @Test
    fun aScanOnTodayOpensTheFoodWithoutADay() {
        val navController = navController()
        scannedFromHome(navController, LogContext(date = null, meal = MealType.DINNER))

        navController.saved(newFoodId)

        assertEquals("DINNER", navController.currentBackStackEntry?.arguments?.getString("mealType"))
        assertNull(navController.currentBackStackEntry?.arguments?.getString("dateEpochDay"))
    }

    // From the "+" sheet on any other tab the scan is one to log too: the sheet's meal, and today
    // (no day, as the sheet gives off Home), and Back from the food's page is that tab, not Home
    @Test
    fun aScanFromTheSheetOnAnyOtherTabEndsOnTheFoodsPageWithThatTabUnderneath() {
        for (tab in listOf(Screen.Statistics, Screen.Rank, Screen.CustomFoods, Screen.Preferences)) {
            val navController = navController()
            navController.navigate(tab.route)
            scannedFromHome(navController, LogContext(date = null, meal = MealType.LUNCH))

            navController.saved(newFoodId)

            val detail = navController.currentBackStackEntry!!
            assertEquals(tab.route, Screen.FoodDetail.route, detail.destination.route)
            assertEquals(tab.route, newFoodId, detail.arguments?.getLong("foodId"))
            assertEquals(tab.route, "LUNCH", detail.arguments?.getString("mealType"))
            assertNull(tab.route, detail.arguments?.getString("dateEpochDay"))
            assertEquals(tab.route, tab.route, navController.previousBackStackEntry?.destination?.route)
            navController.popBackStack()
            assertEquals(tab.route, tab.route, navController.currentDestination?.route)
        }
    }

    // Review: the food's page the "+" sheet's scan ends on was kept with the tab, so Profile came back as that page
    @Test
    fun aTabLeftOnTheFoodsPageItsScanOpenedReopensAtItsOwnScreen() {
        for (tab in listOf(Screen.Statistics, Screen.Rank, Screen.Preferences)) {
            val navController = navController()
            navController.navigateToTopLevel(tab, homeViewModel = null)
            scannedFromHome(navController, LogContext(date = null, meal = MealType.LUNCH))
            navController.saved(newFoodId)
            assertEquals(tab.route, Screen.FoodDetail.route, navController.currentDestination?.route)

            navController.navigateToTopLevel(Screen.Home, homeViewModel = null)
            navController.navigateToTopLevel(tab, homeViewModel = null)

            assertEquals(tab.route, tab.route, navController.currentDestination?.route)
            assertEquals(tab.route, Screen.Home.route, navController.previousBackStackEntry?.destination?.route)
        }
    }

    // A diary entry being edited over a tab is not lost with a tap on another tab
    @Test
    fun aTabLeftOnADiaryEntrysPageComesBackToThatPage() {
        val navController = navController()
        navController.navigateToTopLevel(Screen.Statistics, homeViewModel = null)
        navController.navigate(Screen.FoodDetail.createRoute(newFoodId, "LUNCH", day.toEpochDay(), entryId = 9L))
        val page = navController.currentBackStackEntry!!.id

        navController.navigateToTopLevel(Screen.Rank, homeViewModel = null)
        navController.navigateToTopLevel(Screen.Statistics, homeViewModel = null)

        assertEquals(page, navController.currentBackStackEntry!!.id)
        assertEquals("9", navController.currentBackStackEntry!!.arguments?.getString("entryId"))
    }

    // A half-filled form pushed onto a tab, with or without the scanner over it, never comes back with the tab
    @Test
    fun aTabLeftOnAFoodFormReopensAtItsOwnScreen() {
        for (scanning in listOf(false, true)) {
            val navController = navController()
            navController.navigateToTopLevel(Screen.Preferences, homeViewModel = null)
            navController.navigate(Screen.EditCustomFood.createRoute())
            if (scanning) navController.navigate(Screen.NutritionLabelScanner.route)

            navController.navigateToTopLevel(Screen.Statistics, homeViewModel = null)
            navController.navigateToTopLevel(Screen.Preferences, homeViewModel = null)

            assertEquals(Screen.Preferences.route, navController.currentDestination?.route)
            assertEquals(Screen.Home.route, navController.previousBackStackEntry?.destination?.route)
        }
    }

    // A tab left on its own screen still comes back as it was
    @Test
    fun aTabLeftOnItsOwnScreenStillComesBackAsItWas() {
        val navController = navController()
        navController.navigateToTopLevel(Screen.Preferences, homeViewModel = null)
        val profile = navController.currentBackStackEntry!!.id

        navController.navigateToTopLevel(Screen.Home, homeViewModel = null)
        navController.navigateToTopLevel(Screen.Preferences, homeViewModel = null)

        assertEquals(profile, navController.currentBackStackEntry!!.id)
    }

    // BUG-025's path: Search, "Create custom food", save. It goes back to Search, as before
    @Test
    fun aFoodCreatedFromSearchStillGoesBackToSearch() {
        val navController = navController()
        navController.navigate(Screen.Search.createRoute(MealType.LUNCH.name, day.toEpochDay()))
        navController.navigate(Screen.EditCustomFood.createRoute())
        // Its own "Scan nutrition label" button changes nothing about where saving leads
        navController.navigate(Screen.NutritionLabelScanner.route)
        navController.popBackStack()

        navController.saved(newFoodId)

        assertEquals(Screen.Search.route, navController.currentDestination?.route)
        assertEquals(Screen.Home.route, navController.previousBackStackEntry?.destination?.route)
    }

    @Test
    fun anEditedFoodStillGoesBack() {
        val navController = navController()
        navController.navigate(Screen.EditCustomFood.createRoute(7L))

        navController.saved(100_000_007L)

        assertEquals(Screen.Home.route, navController.currentDestination?.route)
    }

    // Back tapped while the save runs: the save's end must not open the food over Home, nor pop Home (BUG-011)
    @Test
    fun aSaveThatEndsAfterBackWasTappedDoesNothing() {
        val navController = navController()
        scannedFromHome(navController, LogContext(day, MealType.LUNCH))
        val form = navController.currentBackStackEntry!!
        navController.popBackStack()

        navController.leaveCustomFoodForm(form, afterCustomFoodSave(CustomFoodFormStart.SCAN_TO_LOG, newFoodId, "LUNCH", day.toEpochDay()))
        navController.leaveCustomFoodForm(form, AfterCustomFoodSave.GoBack)

        assertEquals(Screen.Home.route, navController.currentDestination?.route)
        assertNull(navController.previousBackStackEntry)
    }

    // ----- The save hands over the new food's id

    private class Foods(private val savedId: Long) : FoodRepository {
        override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
        override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
        override fun observeCustomFoods() = flowOf(emptyList<Food>())
        override suspend fun getCustomFoods() = emptyList<Food>()
        override suspend fun saveCustomFood(food: CustomFood) = savedId
        override suspend fun deleteCustomFood(id: Long) {}
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theSavedFoodsIdIsKnownWhenTheSaveCompletes() {
        val vm = CustomFoodsViewModel(Foods(newFoodId), SavedStateHandle())
        var idAtCompletion = -1L
        assertEquals(0L, vm.lastSavedFoodId)

        vm.saveCustomFood(
            name = "Bar", servingSize = 1.0, servingUnit = ServingUnit.SERVING,
            calories = 200.0, protein = 10.0, carbs = 20.0, fat = 8.0,
            onComplete = { idAtCompletion = vm.lastSavedFoodId }
        )

        assertEquals(newFoodId, idAtCompletion)
    }

    // ----- The wiring

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun homesScanAndTheSheetsScanOnEveryTabOpenTheFormToLog() {
        val graph = source("core/navigation/NavGraph.kt")
        val scaffold = source("core/navigation/MacroBaseScaffold.kt")

        // Home's scan button, with the day on Home
        assertTrue(graph.contains("navController.navigate(Screen.EditCustomFood.createRoute(logAfterSave = homeViewModel.logContext()))"))
        assertEquals(1, Regex("""logAfterSave = """).findAll(graph).count())
        // The "+" sheet's scan row on every tab, with the meal its chips are on and the sheet's day:
        // the day on Home, today elsewhere
        assertTrue(scaffold.contains("onScanLabelFor = { meal -> openScanner(logContext(meal)) },"))
        assertTrue(scaffold.contains("if (onHome) homeViewModel.logContext(meal) else LogContext(date = null, meal = meal)"))
        assertFalse(scaffold.contains("sheetScanLogContext"))
        assertTrue(scaffold.contains("navController.navigate(Screen.EditCustomFood.createRoute(logAfterSave = context))"))
        assertEquals(1, Regex("""logAfterSave = """).findAll(scaffold).count())
        // Search's "Create custom food", the Foods tab's "+" and scan, and the sheet's "Create custom food" open a plain form
        assertTrue(
            Regex("""onCreateCustomFood = \{\s*navController\.navigate\(Screen\.EditCustomFood\.createRoute\(\)\)\s*\}""").containsMatchIn(graph)
        )
        assertTrue(graph.contains("onCreateClick = { navController.navigate(Screen.EditCustomFood.createRoute()) }"))
        assertTrue(scaffold.contains("onCreateCustomFood = { navController.navigate(Screen.EditCustomFood.createRoute()) },"))
    }

    @Test
    fun aSaveGoesThroughTheDecisionAndLeavingWithoutOneStillOnlyGoesBack() {
        val graph = source("core/navigation/NavGraph.kt")
        val form = source("feature/customfoods/CustomFoodsScreen.kt")

        assertTrue(graph.contains("navController.leaveCustomFoodForm(backStackEntry, afterCustomFoodSave(formStart, savedFoodId, logMealArg, logDayArg))"))
        // Discard and Delete: back, never the food's page
        assertEquals(2, Regex("""onSaveSuccess = \{ navController\.popIfCurrent\(backStackEntry\) \}""").findAll(graph).count())
        assertTrue(form.contains("ConfirmDeleteCustomFood(viewModel, onDeleted = onSaveSuccess)"))
        assertEquals(1, Regex("""onSaved\(viewModel\.lastSavedFoodId\)""").findAll(form).count())
        // The scanner still only hands its result to the form under it: it logs nothing itself
        assertTrue(graph.contains("navController.previousBackStackEntry?.savedStateHandle?.set(\"scanned_nutrition_draft\", draft)"))
        assertFalse(source("core/navigation/CustomFoodFormStart.kt").contains("Diary"))
    }

    // The sheet's row is unchanged (it opens at once, after the one-tap guard); the meal is read when it is tapped
    @Test
    fun theSheetsScanRowCarriesTheChosenMeal() {
        val sheet = source("core/navigation/AddFoodSheet.kt")

        assertTrue(sheet.contains("onClick = { go { onScanLabel() } }"))
        assertTrue(sheet.contains("val onScanLabel: () -> Unit = { onScanLabelFor(meal) }"))
    }
}
