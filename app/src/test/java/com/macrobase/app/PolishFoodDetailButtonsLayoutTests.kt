package com.macrobase.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.macrobase.app.feature.detail.FoodDetailBasketButtons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.roundToInt

/**
 * Food Detail's basket buttons laid out for real: boxes as wide as the buttons' labels make them,
 * in the 328 dp a 360 dp phone leaves between the margins. The recomposer and frame clock are the
 * test's own, as in RowMotionFrameTests, so it runs the same in any order.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
// Wide enough for the 328 dp bar: the default Robolectric screen is 320 dp wide
@Config(sdk = [34], qualifiers = "w400dp-h800dp")
class FoodDetailButtonsLayoutTests {

    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + clock)
    private lateinit var activity: ComponentActivity
    private val placed = HashMap<String, LayoutCoordinates>()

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

    private fun open(leading: Dp?, second: Dp, primary: Dp) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val leadingContent: (@Composable () -> Unit)? = if (leading != null) {
            { Box(Modifier.size(leading, ButtonHeight).onPlaced { placed["leading"] = it }) }
        } else {
            null
        }
        activity.setContent(parent = recomposer) {
            Box(Modifier.width(BarWidth)) {
                FoodDetailBasketButtons(
                    leading = leadingContent,
                    second = { Box(Modifier.width(second).height(ButtonHeight).onPlaced { placed["second"] = it }) },
                    primary = { Box(Modifier.width(primary).height(ButtonHeight).onPlaced { placed["primary"] = it }) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        repeat(2) { frame() }
    }

    private fun root(view: View): ViewRootForTest? {
        if (view is ViewRootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun frame() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
        clock.sendFrame(System.nanoTime())
        Snapshot.sendApplyNotifications()
        root(activity.window.decorView)!!.measureAndLayoutForTest()
        scheduler.runCurrent()
    }

    private fun px(dp: Dp): Int = (dp.value * activity.resources.displayMetrics.density).roundToInt()
    private fun x(key: String) = placed.getValue(key).positionInRoot().x.roundToInt()
    private fun y(key: String) = placed.getValue(key).positionInRoot().y.roundToInt()
    private fun width(key: String) = placed.getValue(key).size.width

    @Test
    fun buttonsThatFitShareOneRowAndTheMainOneTakesTheRest() {
        open(leading = 48.dp, second = 100.dp, primary = 100.dp)

        assertEquals(y("second"), y("primary"))
        assertEquals(y("leading"), y("primary"))
        assertEquals(px(48.dp + 10.dp), x("second"))
        assertEquals(px(100.dp), width("second"))
        assertEquals(px(48.dp + 10.dp + 100.dp + 10.dp), x("primary"))
        assertEquals(px(BarWidth) - x("primary"), width("primary"))
    }

    // "Keep in basket" and "Log 1 food" beside the remove button need more than 328 dp
    @Test
    fun buttonsThatDoNotFitStackWithTheMainOneFullWidthBelow() {
        open(leading = 48.dp, second = 152.dp, primary = 116.dp)

        assertEquals(y("leading"), y("second"))
        assertTrue(y("primary") >= y("second") + px(ButtonHeight))
        assertEquals(0, x("primary"))
        assertEquals(px(BarWidth), width("primary"))
        // The quieter button fills the rest of the first row, its label uncut
        assertEquals(px(48.dp + 10.dp), x("second"))
        assertEquals(px(BarWidth) - px(48.dp + 10.dp), width("second"))
    }

    @Test
    fun withoutARemoveButtonTheRowStartsWithTheQuieterButton() {
        open(leading = null, second = 145.dp, primary = 116.dp)

        assertEquals(0, x("second"))
        assertEquals(y("second"), y("primary"))
        assertEquals(px(145.dp + 10.dp), x("primary"))
    }

    private companion object {
        val BarWidth = 328.dp
        val ButtonHeight = 48.dp
    }
}
