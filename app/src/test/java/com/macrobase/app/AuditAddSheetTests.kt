package com.macrobase.app

import com.macrobase.app.core.navigation.FirstTapOnly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * BUG-023: the "+" sheet's rows stay tappable while it slides away, and every tap ran its action:
 * a copied meal went into the basket twice, and two Basket screens stacked.
 */
class AddSheetTapTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText()

    @Test
    fun onlyTheFirstTapActs() {
        val taps = FirstTapOnly()

        assertTrue(taps.claim())
        assertFalse(taps.claim())
        assertFalse(taps.claim())
    }

    // Home's basket button too: a double tap stacked two Baskets
    @Test
    fun everyBasketButtonOpensOneBasket() {
        for (path in listOf("core/navigation/NavGraph.kt", "core/navigation/MacroBaseScaffold.kt")) {
            assertFalse(path, Regex("""navigate\(Screen\.Basket\.route\)(?! \{ launchSingleTop = true \})""").containsMatchIn(source(path)))
        }
        // Every one of them opens it through the one helper, which also reuses a Basket further down the stack
        assertFalse(source("core/navigation/NavGraph.kt").contains("navigate(Screen.Basket.route)"))
        assertEquals(1, Regex("""navigate\(Screen\.Basket\.route\)""").findAll(source("core/navigation/MacroBaseScaffold.kt")).count())
        // Home's and Search's buttons, and "View" from Food Detail and from the Recipes view
        assertEquals(4, Regex("""onOpenBasket = \{ navController\.openBasket\(\) \}""").findAll(source("core/navigation/NavGraph.kt")).count())
    }

    @Test
    fun theSheetActsOnceAndTheBasketOpensOnce() {
        assertTrue(source("core/navigation/AddFoodSheet.kt").contains("if (!firstTap.claim()) return"))
        // The dock's basket button goes through the helper that opens one Basket and no second one
        val scaffold = source("core/navigation/MacroBaseScaffold.kt")
        assertTrue(scaffold.contains("val openBasket: () -> Unit = { navController.openBasket() }"))
        assertTrue(scaffold.contains("BasketOpening.OPEN -> navigate(Screen.Basket.route) { launchSingleTop = true }"))
        assertTrue(scaffold.contains("BasketOpening.STAY -> Unit"))
    }
}
