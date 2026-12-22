package com.macrobase.app.core.navigation

import androidx.lifecycle.ViewModelStore
import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.navArgument
import com.macrobase.app.core.shortcuts.AppShortcut
import com.macrobase.app.core.shortcuts.publishAppShortcuts
import com.macrobase.app.core.shortcuts.shortcutToOpen
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.shouldOpenTodayFromWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Phase 6 step 4: the app icon's shortcuts, handled once like a widget tap (BUG-030). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppShortcutTests {

    private val app get() = RuntimeEnvironment.getApplication()

    @Test
    fun theLauncherGetsTheThreeShortcutsForThisInstallsOwnPackage() {
        publishAppShortcuts(app)

        val shortcuts = app.getSystemService(ShortcutManager::class.java).dynamicShortcuts.sortedBy { it.rank }
        assertEquals(listOf("Search foods", "Scan label", "Log water"), shortcuts.map { it.shortLabel.toString() })
        for ((shortcut, info) in AppShortcut.entries.zip(shortcuts)) {
            val intent = info.intent!!
            assertEquals(shortcut.action, intent.action)
            // The debug and fast builds have other package names, so it is never written down
            assertEquals(app.packageName, intent.component!!.packageName)
            assertEquals("com.macrobase.app.MainActivity", intent.component!!.className)
            // The running activity keeps its screens
            assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
        }
    }

    @Test
    fun aShortcutOpensOnAFreshStartOrANewIntentOnly() {
        for (shortcut in AppShortcut.entries) {
            assertEquals(shortcut, shortcutToOpen(shortcut.action, isRecreated = false, launchedFromHistory = false))
            // A rotation, and the task brought back from Recents, still carry the intent
            assertNull(shortcutToOpen(shortcut.action, isRecreated = true, launchedFromHistory = false))
            assertNull(shortcutToOpen(shortcut.action, isRecreated = false, launchedFromHistory = true))
            assertTrue(!shouldOpenTodayFromWidget(shortcut.action, isRecreated = false, launchedFromHistory = false))
        }
        assertNull(shortcutToOpen(Intent.ACTION_MAIN, isRecreated = false, launchedFromHistory = false))
        assertNull(shortcutToOpen(null, isRecreated = false, launchedFromHistory = false))
    }

    private fun navController(): NavHostController = NavHostController(app).apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        // What a screen keeps on its own entry lives here
        setViewModelStore(ViewModelStore())
        graph = createGraph(startDestination = Screen.Home.route) {
            for (screen in listOf(Screen.Home, Screen.Search, Screen.EditCustomFood, Screen.NutritionLabelScanner, Screen.Water, Screen.ImportExport, Screen.Basket, Screen.FoodDetail, Screen.Barcode)) {
                composable(
                    screen.route,
                    arguments = Regex("""\{(\w+)\}""").findAll(screen.route).map { match ->
                        navArgument(match.groupValues[1]) {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    }.toList()
                ) {}
            }
        }
    }

    /** The custom food form's own screen says this while something is in it. */
    private fun NavHostController.fillInTheForm() {
        getBackStackEntry(Screen.EditCustomFood.route).savedStateHandle[FORM_HOLDS_INPUT] = true
    }

    // What the two screens say of themselves, which the tests here set by hand
    @Test
    fun theFormAndTheEntrysPageSayWhenTheyAreHalfDone() {
        fun source(path: String) = listOf(java.io.File("src/main/java/com/macrobase/app/$path"), java.io.File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")
        val graph = source("core/navigation/NavGraph.kt")
        assertTrue(graph.contains("combine(viewModel.form, viewModel.existingFood) { _, _ -> viewModel.hasUnsavedChanges() }"))
        assertTrue(graph.contains(".collect { backStackEntry.savedStateHandle[FORM_HOLDS_INPUT] = it }"))
        assertTrue(graph.contains("onEditingEntry = { backStackEntry.savedStateHandle[FORM_HOLDS_INPUT] = it }"))
        assertTrue(source("feature/detail/FoodDetailScreen.kt").contains("LaunchedEffect(isDiaryEdit) { onEditingEntry(isDiaryEdit) }"))
    }

    private fun NavHostController.routes() = currentBackStack.value.mapNotNull { it.destination.route }

    @Test
    fun eachShortcutOpensItsScreenOverTheOneInUse() {
        val nav = navController()
        nav.navigate(Screen.ImportExport.route)

        nav.openShortcut(AppShortcut.SEARCH, MealType.DINNER)
        assertEquals(listOf(Screen.Home.route, Screen.ImportExport.route, Screen.Search.route), nav.routes())
        assertEquals("DINNER", nav.currentBackStackEntry!!.arguments!!.getString("mealType"))
        // No day, so it logs to the day it is logged on
        assertNull(nav.currentBackStackEntry!!.arguments!!.getString("dateEpochDay"))

        nav.openShortcut(AppShortcut.LOG_WATER, MealType.DINNER)
        assertEquals(Screen.Water.route, nav.currentDestination!!.route)
    }

    @Test
    fun aScreenOnTopIsNotStackedAgain() {
        val nav = navController()
        nav.openShortcut(AppShortcut.SEARCH, MealType.LUNCH)
        nav.openShortcut(AppShortcut.SEARCH, MealType.LUNCH)
        assertEquals(listOf(Screen.Home.route, Screen.Search.route), nav.routes())
    }

    // Water left on yesterday, then "Log water" on the icon: a new Water screen, which starts on today
    @Test
    fun waterIsOpenedAnewSoItIsOnToday() {
        val nav = navController()
        nav.openShortcut(AppShortcut.LOG_WATER, MealType.LUNCH)
        val left = nav.currentBackStackEntry!!.id
        nav.openShortcut(AppShortcut.LOG_WATER, MealType.LUNCH)

        assertEquals(listOf(Screen.Home.route, Screen.Water.route), nav.routes())
        assertTrue(nav.currentBackStackEntry!!.id != left)
        assertNull(nav.currentBackStackEntry!!.arguments!!.getString("dateEpochDay"))
    }

    // Search opened by a shortcut over a half-filled form: logging from it comes back to the form
    @Test
    fun loggingOverAnOpenFormComesBackToTheForm() {
        val nav = navController()
        nav.navigate(Screen.EditCustomFood.createRoute())
        nav.fillInTheForm()
        nav.openShortcut(AppShortcut.SEARCH, MealType.LUNCH)
        nav.navigate(Screen.Basket.route)

        assertTrue(nav.returnFromLogging())
        assertEquals(listOf(Screen.Home.route, Screen.EditCustomFood.route), nav.routes())
    }

    // The scanner puts a form under itself. The user never saw it, so logging must not end on it
    @Test
    fun loggingOverAScannersUntouchedFormGoesHome() {
        val nav = navController()
        nav.openShortcut(AppShortcut.SCAN_LABEL, MealType.LUNCH)
        nav.openShortcut(AppShortcut.SEARCH, MealType.LUNCH)
        nav.navigate(Screen.Basket.route)

        assertTrue(nav.returnFromLogging())
        assertEquals(listOf(Screen.Home.route), nav.routes())
    }

    // A changed amount on a diary entry's page is as much a half-filled form
    @Test
    fun loggingOverAnEntryBeingEditedComesBackToThatEntry() {
        val nav = navController()
        nav.navigate(Screen.FoodDetail.createRoute(foodId = 7L, entryId = 41L))
        nav.currentBackStackEntry!!.savedStateHandle[FORM_HOLDS_INPUT] = true
        nav.openShortcut(AppShortcut.SEARCH, MealType.LUNCH)
        nav.navigate(Screen.Basket.route)
        // The page of a food in the basket, opened and closed again or still open, is not that entry's
        nav.navigate(Screen.FoodDetail.createRoute(foodId = 9L, basketItemId = "b1"))
        nav.navigate(Screen.Basket.route)

        assertTrue(nav.returnFromLogging())
        assertEquals(listOf(Screen.Home.route, Screen.FoodDetail.route), nav.routes())
        assertEquals("41", nav.currentBackStackEntry!!.arguments!!.getString("entryId"))
    }

    // Back tapped while the basket is being logged: it closes the Basket, and the save that ends after it nothing more
    @Test
    fun aBasketClosedBeforeItsSaveEndsClosesNothingElse() {
        val nav = navController()
        nav.navigate(Screen.FoodDetail.createRoute(foodId = 7L, entryId = 41L))
        nav.currentBackStackEntry!!.savedStateHandle[FORM_HOLDS_INPUT] = true
        nav.openBasket()
        val basket = nav.currentBackStackEntry!!
        nav.popBackStack()
        nav.returnFromLoggedBasket(basket)
        assertEquals(listOf(Screen.Home.route, Screen.FoodDetail.route), nav.routes())

        // Still open, also under a food's page opened from it, it goes Home, or here to the entry
        nav.openBasket()
        val open = nav.currentBackStackEntry!!
        nav.navigate(Screen.FoodDetail.createRoute(foodId = 9L, basketItemId = "b1"))
        nav.returnFromLoggedBasket(open)
        assertEquals(listOf(Screen.Home.route, Screen.FoodDetail.route), nav.routes())
        assertEquals("41", nav.currentBackStackEntry!!.arguments!!.getString("entryId"))
    }

    @Test
    fun theBasketRowRefillsItsFieldForAnotherServingToo() {
        val row = listOf(java.io.File("src/main/java/com/macrobase/app/feature/basket/BasketScreen.kt"), java.io.File("app/src/main/java/com/macrobase/app/feature/basket/BasketScreen.kt"))
            .first { it.isFile }.readText()
        assertTrue(row.contains("LaunchedEffect(item.quantity, item.serving) {"))
    }

    // Copy > View > Log: the page is the copy's by then, and the copy is logged. Its route still names the entry
    @Test
    fun loggingAnEntrysCopyGoesHomeAndNotToItsOldPage() {
        val nav = navController()
        nav.navigate(Screen.FoodDetail.createRoute(foodId = 7L, entryId = 41L))
        nav.currentBackStackEntry!!.savedStateHandle[FORM_HOLDS_INPUT] = true
        nav.currentBackStackEntry!!.savedStateHandle[FORM_HOLDS_INPUT] = false
        nav.openBasket()

        assertTrue(nav.returnFromLogging())
        assertEquals(listOf(Screen.Home.route), nav.routes())
    }

    // The form was opened from the Basket's own "Add food": opening the Basket must not go back past it
    @Test
    fun openingTheBasketNeverClosesAFormOverIt() {
        val nav = navController()
        nav.openBasket()
        nav.navigate(LogContext(null, MealType.LUNCH).searchRoute)
        nav.navigate(Screen.EditCustomFood.createRoute())
        nav.fillInTheForm()
        nav.openShortcut(AppShortcut.SEARCH, MealType.LUNCH)
        nav.openBasket()

        val form = Screen.EditCustomFood.route
        assertEquals(listOf(Screen.Home.route, Screen.Basket.route, Screen.Search.route, form, Screen.Search.route, Screen.Basket.route), nav.routes())
        // From here on there is no form in between, so the Basket is not stacked again
        nav.navigate(LogContext(null, MealType.LUNCH).searchRoute)
        nav.openBasket()
        assertEquals(Screen.Basket.route, nav.routes().last())
        assertEquals(2, nav.routes().count { it == Screen.Basket.route })

        assertTrue(nav.returnFromLogging())
        assertEquals(form, nav.routes().last())
    }

    @Test
    fun loggingWithNoFormOpenGoesHome() {
        val nav = navController()
        nav.openShortcut(AppShortcut.SEARCH, MealType.LUNCH)
        nav.navigate(Screen.Basket.route)

        assertTrue(nav.returnFromLogging())
        assertEquals(listOf(Screen.Home.route), nav.routes())
        // The form in use itself is not one that was left
        nav.navigate(Screen.EditCustomFood.createRoute())
        nav.fillInTheForm()
        assertNull(nav.formLeftOpen())
    }

    // Phase 6 step 14: the food's page takes the barcode screen's place, so Back is where the scan was started
    @Test
    fun aFoundBarcodeOpensItsFoodInPlaceOfTheScan() {
        val nav = navController()
        val lunch = LogContext(java.time.LocalDate.of(2026, 12, 20), MealType.LUNCH)
        nav.navigate(lunch.searchRoute)
        nav.navigate(lunch.barcodeRoute)
        val scan = nav.currentBackStackEntry!!
        nav.openScannedFood(scan, 221_146_044_269_319L, lunch)

        assertEquals(listOf(Screen.Home.route, Screen.Search.route, Screen.FoodDetail.route), nav.routes())
        val page = nav.currentBackStackEntry!!.arguments!!
        assertEquals("221146044269319", page.getString("foodId"))
        assertEquals("LUNCH", page.getString("mealType"))
        assertEquals(lunch.date!!.toEpochDay().toString(), page.getString("dateEpochDay"))
        // Answered late, after Back or a second time: nothing more opens
        nav.openScannedFood(scan, 1L, lunch)
        assertEquals("221146044269319", nav.currentBackStackEntry!!.arguments!!.getString("foodId"))
    }

    @Test
    fun aBarcodeNoFoodHasGoesIntoTheNewFoodsForm() {
        for (scanLabel in listOf(false, true)) {
            val nav = navController()
            val today = LogContext(null, MealType.DINNER)
            nav.navigate(today.barcodeRoute)
            nav.openFormForBarcode(nav.currentBackStackEntry!!, "4006381333931", today, scanLabel)

            val expected = listOf(Screen.Home.route, Screen.EditCustomFood.route) + listOfNotNull(Screen.NutritionLabelScanner.route.takeIf { scanLabel })
            assertEquals(expected, nav.routes())
            val form = nav.getBackStackEntry(Screen.EditCustomFood.route).arguments!!
            assertEquals("4006381333931", form.getString("barcode"))
            // Saving it opens the food's page for this meal, today
            assertEquals("true", form.getString("thenLog"))
            assertEquals("DINNER", form.getString("mealType"))
            assertNull(form.getString("dateEpochDay"))
        }
    }

    // The scan fills the form under it, and a second scanner would fight the first for the camera
    @Test
    fun theScannerOpensOverItsFormOnce() {
        val nav = navController()
        nav.openShortcut(AppShortcut.SCAN_LABEL, MealType.LUNCH)
        nav.openShortcut(AppShortcut.SCAN_LABEL, MealType.LUNCH)

        assertEquals(listOf(Screen.Home.route, Screen.EditCustomFood.route, Screen.NutritionLabelScanner.route), nav.routes())
        assertEquals("true", nav.previousBackStackEntry!!.arguments!!.getString("thenLog"))
        assertEquals("LUNCH", nav.previousBackStackEntry!!.arguments!!.getString("mealType"))
    }
}
