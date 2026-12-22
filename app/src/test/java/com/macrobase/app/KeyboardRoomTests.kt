package com.macrobase.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets as PlatformInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.macrobase.app.core.navigation.barFitsOverKeyboard
import com.macrobase.app.core.navigation.keyboardBarInset
import com.macrobase.app.core.navigation.rememberBarIsShown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/*
 * Phase 6 step 15: with the window resized for the keyboard, each screen makes room for it once, and
 * the field in use and the screen's button stay above it.
 */

/** The way Food Detail and the Basket put a bar over their end, laid out for real with a keyboard's inset. */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class KeyboardRoomLayoutTests {

    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + clock)
    private lateinit var activity: ComponentActivity
    private val focus = FocusRequester()
    private var field: LayoutCoordinates? = null
    private var bar: LayoutCoordinates? = null
    private var time = 0L

    @Before
    fun setUp() {
        CoroutineScope(dispatcher + clock + job).launch { recomposer.runRecomposeAndApplyChanges() }
        scheduler.runCurrent()
    }

    @After
    fun tearDown() {
        recomposer.cancel()
        job.cancel()
        scheduler.runCurrent()
    }

    /** A form whose only field is the last thing above the bar's room. */
    private fun openForm() {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        activity.setContent(parent = recomposer) {
            var areaHeightPx by remember { mutableIntStateOf(0) }
            var barHeightPx by remember { mutableIntStateOf(0) }
            val barIsShown = rememberBarIsShown(areaHeightPx, barHeightPx)
            val barHeight = with(LocalDensity.current) { barHeightPx.toDp() }
            Box(Modifier.fillMaxSize().imePadding().onSizeChanged { areaHeightPx = it.height }) {
                Column(Modifier.fillMaxSize().padding(bottom = if (barIsShown) keyboardBarInset(barHeight) else 0.dp).verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(500.dp))
                    BasicTextField(
                        value = "150",
                        onValueChange = {},
                        modifier = Modifier.fillMaxWidth().height(56.dp).focusRequester(focus).onGloballyPositioned { field = it }
                    )
                    Spacer(Modifier.height(112.dp))
                }
                if (barIsShown) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(76.dp)
                            .onSizeChanged { barHeightPx = it.height }
                            .onGloballyPositioned { bar = it }
                    )
                }
            }
        }
        frames(4)
        focus.requestFocus()
        frames(4)
    }

    private fun root(view: View): ViewRootForTest? {
        if (view is ViewRootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun frames(count: Int) = repeat(count) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
        time += 16_000_000L
        clock.sendFrame(time)
        Snapshot.sendApplyNotifications()
        root(activity.window.decorView)!!.measureAndLayoutForTest()
        scheduler.runCurrent()
    }

    private fun px(dp: Int) = (dp * activity.resources.displayMetrics.density).toInt()

    private fun keyboard(heightDp: Int) {
        val insets = PlatformInsets.Builder()
            .setInsets(PlatformInsets.Type.ime(), android.graphics.Insets.of(0, 0, 0, px(heightDp)))
            .setVisible(PlatformInsets.Type.ime(), heightDp > 0)
            .build()
        activity.window.decorView.dispatchApplyWindowInsets(insets)
        // Long enough for the field to be scrolled into view
        frames(60)
    }

    private fun bounds(coordinates: LayoutCoordinates?): Rect = coordinates!!.boundsInRoot()

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun theFieldInUseAndTheBarStayAboveTheKeyboard() {
        openForm()
        val screen = root(activity.window.decorView)!!.semanticsOwner.rootSemanticsNode.boundsInRoot.bottom
        assertEquals("without the keyboard the bar is at the bottom", screen, bounds(bar).bottom, 1f)

        keyboard(260)

        assertEquals("the bar sits right on the keyboard, not twice its height up", screen - px(260), bounds(bar).bottom, 1f)
        assertTrue("field ${bounds(field)} over bar ${bounds(bar)}", bounds(field).bottom <= bounds(bar).top + 1f)
        assertEquals("the whole field shows", px(56).toFloat(), bounds(field).height, 1f)

        keyboard(0)
        assertEquals(screen, bounds(bar).bottom, 1f)
    }

    // Sideways the keyboard leaves about 100 dp: the field keeps them, and the bar waits for the keyboard to close
    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun heldSidewaysTheFieldKeepsTheRoomThatIsLeft() {
        openForm()
        keyboard(230)

        assertFalse("the bar is not drawn", bar?.isAttached == true)
        assertEquals("the whole field shows", px(56).toFloat(), bounds(field).height, 1f)

        keyboard(0)
        assertTrue(bar!!.isAttached)
    }

    @Test
    fun aBarStaysOverTheKeyboardOnlyWithRoomForAField() {
        assertTrue(barFitsOverKeyboard(areaHeight = 300.dp, barHeight = 76.dp))
        assertTrue(barFitsOverKeyboard(areaHeight = 172.dp, barHeight = 76.dp))
        assertFalse(barFitsOverKeyboard(areaHeight = 171.dp, barHeight = 76.dp))
        assertFalse("large text makes the bar taller", barFitsOverKeyboard(areaHeight = 220.dp, barHeight = 150.dp))
    }
}

/** Every screen with a text field, and that none of them makes room twice. */
class KeyboardWiringTests {

    private fun file(path: String): File = listOf(File(path), File("app/$path")).first { it.exists() }
    private fun source(path: String): String = file("src/main/java/com/macrobase/app/$path").readText().replace("\r\n", "\n")

    @Test
    fun theMainWindowIsResizedForTheKeyboard() {
        val activity = file("src/main/AndroidManifest.xml").readText().substringAfter("<activity").substringBefore(">")
        assertTrue(activity.contains("android:name=\".MainActivity\""))
        assertTrue(activity.contains("android:windowSoftInputMode=\"adjustResize\""))
    }

    @Test
    fun everyScreenWithAFieldMakesRoomOnce() {
        val screens = listOf(
            "feature/detail/FoodDetailScreen.kt", "feature/basket/BasketScreen.kt", "feature/search/SearchScreen.kt",
            "feature/customfoods/CustomFoodsScreen.kt", "feature/recipes/RecipesScreen.kt", "feature/preferences/PreferencesScreen.kt",
            "feature/quickcalories/QuickCaloriesScreen.kt", "feature/barcode/BarcodeScreen.kt"
        )
        // The Foods file has two screens: the list under its search field, and the food form
        for (path in screens) assertEquals(path, if (path.endsWith("CustomFoodsScreen.kt")) 2 else 1, Regex("""\.imePadding\(\)""").findAll(source(path)).count())
        // Their fields in a dialog or a sheet are in a window of its own, which the system keeps above the keyboard
        for (path in listOf("feature/water/WaterScreen.kt", "feature/weight/WeightScreen.kt", "core/designsystem/components/MbDialog.kt", "core/designsystem/components/MbSheet.kt", "core/designsystem/components/MbControls.kt")) {
            assertFalse(path, source(path).contains("imePadding"))
        }
        // The scaffold hands its screens the area above the system bar, and says so, so the bar is not added again
        assertTrue(source("core/navigation/MacroBaseScaffold.kt").contains("content(Modifier.padding(paddingValues).consumeWindowInsets(paddingValues))"))
    }

    // A scrolling form's room goes outside its scroll, or the field in use is not brought above the keyboard
    @Test
    fun theFormsScrollInsideTheRoomThatIsLeft() {
        for (path in listOf("feature/customfoods/CustomFoodsScreen.kt", "feature/recipes/RecipesScreen.kt")) {
            assertTrue(path, Regex("""\.imePadding\(\)\s*\.verticalScroll\(scrollState\)""").containsMatchIn(source(path)))
        }
        for (path in listOf("feature/detail/FoodDetailScreen.kt", "feature/basket/BasketScreen.kt")) {
            assertTrue(path, Regex("""\.padding\(bottom = if \(barIsShown\) keyboardBarInset\([^\n]+\) else 0\.dp\)\s*\.verticalScroll\(scrollState\)""").containsMatchIn(source(path)))
            assertTrue(path, source(path).contains("if (barIsShown) Column("))
        }
    }
}
