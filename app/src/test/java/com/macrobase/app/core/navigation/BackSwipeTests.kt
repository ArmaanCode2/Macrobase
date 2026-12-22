package com.macrobase.app.core.navigation

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Phase 6 step 16: a back swipe can show the screen under this one before it is let go. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackSwipeTests {

    private fun navController() = Robolectric.buildActivity(ComponentActivity::class.java).setup().get().let { activity ->
        NavHostController(activity).apply {
            navigatorProvider.addNavigator(ComposeNavigator())
            setViewModelStore(ViewModelStore())
            graph = createGraph(startDestination = "home") {
                composable("home") {}
                composable("page") {}
            }
        }
    }

    // While the finger is down the page is still the current one; a tap on Back has popped it before its motion starts
    @Test
    fun aSwipeIsToldFromATapByWhetherTheScreenIsStillThere() {
        val nav = navController()
        nav.navigate("page")
        val page = nav.currentBackStackEntry!!
        assertTrue(nav.isBackSwipe(page))

        nav.popBackStack()
        assertFalse(nav.isBackSwipe(page))
        assertEquals("home", nav.currentDestination!!.route)
    }

    // The app's handlers sit on this dispatcher: the one enabled last gets the swipe, and a
    // handler that is off, as Food Detail's is while nothing is saved, lets the NavHost's preview through
    @Test
    fun aHandlerThatIsOffLeavesTheSwipeToTheOneUnderIt() {
        val dispatcher = Robolectric.buildActivity(ComponentActivity::class.java).setup().get().onBackPressedDispatcher
        val got = mutableListOf<String>()
        fun handler(name: String, enabled: Boolean) = object : OnBackPressedCallback(enabled) {
            override fun handleOnBackProgressed(backEvent: BackEventCompat) { got += "$name preview" }
            override fun handleOnBackPressed() { got += "$name back" }
        }.also { dispatcher.addCallback(it) }
        handler("host", enabled = true)
        val saving = handler("detail", enabled = false)
        fun swipe() {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(50f, 0f, 0.4f, BackEventCompat.EDGE_LEFT))
            dispatcher.onBackPressed()
        }

        swipe()
        assertEquals(listOf("host preview", "host back"), got)
        got.clear()
        saving.isEnabled = true
        swipe()
        assertEquals(listOf("detail preview", "detail back"), got)
    }
}

/** What turns the preview on, and that no screen keeps Back to itself without a reason. */
class BackSwipeWiringTests {

    private fun file(path: String): File = listOf(File(path), File("app/$path")).first { it.exists() }

    @Test
    fun theAppTakesPartInTheBackPreview() {
        val application = file("src/main/AndroidManifest.xml").readText().substringAfter("<application").substringBefore(">")
        assertTrue(application.contains("android:enableOnBackInvokedCallback=\"true\""))
    }

    @Test
    fun theSwipeHasAMotionOfItsOwnThatNeverEmptiesTheScreen() {
        val graph = file("src/main/java/com/macrobase/app/core/navigation/NavGraph.kt").readText().replace("\r\n", "\n")
        assertTrue(graph.contains("navController.isBackSwipe(initialState) -> swipeEnter"))
        assertTrue(graph.contains("popExitTransition = { if (navController.isBackSwipe(initialState)) swipeLeave else leave }"))
        // The one being left fades over the whole way, and the other is on its way in long before it is gone
        assertTrue(graph.contains("fadeOut(tween(240, easing = LinearEasing))"))
        assertTrue(graph.contains("fadeIn(tween(180, delayMillis = 60, easing = LinearEasing))"))
    }

    @Test
    fun everyHandlerButTheScannersCardIsOnOnlyWhenNeeded() {
        val handlers = file("src/main/java/com/macrobase/app").walkTopDown().filter { it.extension == "kt" }.flatMap { source ->
            Regex("""(?m)^\s*BackHandler\([^\n]*""").findAll(source.readText()).map { source.name to it.value.trim() }
        }.toList()

        assertEquals(8, handlers.size)
        // The card over the scanner is only there while it asks something, and then Back answers it
        assertEquals(listOf("NutritionLabelScannerScreen.kt" to "BackHandler(onBack = onBack)"), handlers.filterNot { it.second.contains("enabled = ") })
        // A save that closes its screen, with a back swipe under the finger, would leave the NavHost between the two
        assertTrue(handlers.contains("FoodDetailScreen.kt" to "BackHandler(enabled = uiState.isSaving, onBack = onNavigateBack)"))
        assertTrue(handlers.contains("BasketScreen.kt" to "BackHandler(enabled = isSubmitting, onBack = onNavigateBack)"))
        assertTrue(handlers.contains("QuickCaloriesScreen.kt" to "BackHandler(enabled = uiState.isSaving, onBack = onDone)"))
        // Nothing takes the old key or method, which the system no longer calls
        for (source in file("src/main/java/com/macrobase/app").walkTopDown().filter { it.extension == "kt" }) {
            assertFalse(source.name, source.readText().contains("override fun onBackPressed"))
            assertFalse(source.name, source.readText().contains("KEYCODE_BACK"))
        }
    }
}
