package com.macrobase.app

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.components.MbMessageBand
import com.macrobase.app.core.designsystem.components.messagePillDismissesOnTap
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
import java.io.File
import java.time.Duration

/**
 * Review: a tap just beside "Undo" reached Home's list underneath, since the pill was only as wide
 * as its words; opening Food Detail from there paused Home, which made the delete final. A pill with
 * an action now takes every tap across the band it sits in. Real taps on a real layout, with the
 * test's own recomposer and frame clock as in FoodDetailButtonsLayoutTests. The pill is a plain box
 * here, since the app's font cannot be loaded in a unit test; the band is the real one.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp")
class MessageBandTapTests {

    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + clock)
    private lateinit var activity: ComponentActivity
    private var band: LayoutCoordinates? = null
    private var underneath = 0
    private var onPill = 0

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

    /**
     * A message's band at the bottom of the window, as the pill of a message with an action or
     * without one ([actionLabel]) has it, over a screen that counts every tap that reaches it. The
     * pill is 160 dp wide and counts the taps on itself.
     */
    private fun open(actionLabel: String?) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent(parent = recomposer) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { underneath += 1 } })
                MbMessageBand(
                    takesEveryTap = !messagePillDismissesOnTap(actionLabel),
                    modifier = Modifier.align(Alignment.BottomCenter).onPlaced { band = it }
                ) {
                    Box(Modifier.size(160.dp, 48.dp).pointerInput(Unit) { detectTapGestures { onPill += 1 } })
                }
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

    /** A tap at [x], [y] in the window's pixels. */
    private fun tap(x: Float, y: Float) {
        val view = activity.window.decorView
        val down = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        scheduler.runCurrent()
        view.dispatchTouchEvent(MotionEvent.obtain(down, down + 40, MotionEvent.ACTION_UP, x, y, 0))
        scheduler.runCurrent()
        frame()
    }

    private val windowWidth get() = activity.window.decorView.width
    private val bandLeft get() = band!!.positionInWindow().x
    private val bandTop get() = band!!.positionInWindow().y
    private val bandMiddle get() = bandTop + band!!.size.height / 2f

    @Test
    fun aTapBesideAPillWithAnActionNeverReachesTheScreenUnderneath() {
        open(actionLabel = "Undo")

        // The band is the window's whole width
        assertEquals(0f, bandLeft, 0.5f)
        assertEquals(windowWidth, band!!.size.width)
        // Near either edge, in the margins, and just past the pill's end, where "Undo" sits
        tap(4f, bandMiddle)
        tap(windowWidth - 4f, bandMiddle)
        tap(windowWidth / 2f + px(84f), bandMiddle)
        assertEquals(0, underneath)
        // The pill itself still takes its own taps
        tap(windowWidth / 2f, bandMiddle)
        assertEquals(1, onPill)
        assertEquals(0, underneath)

        // A tap above the band still reaches the screen, so the taps above were really delivered
        tap(windowWidth / 2f, bandTop - px(30f))
        assertEquals(1, underneath)
    }

    @Test
    fun aPillWithoutAnActionLeavesTheRestOfItsRowToTheScreen() {
        open(actionLabel = null)

        // Only as wide as the pill and its 16 dp margins
        assertEquals(px(160f + 32f), band!!.size.width.toFloat(), 1f)
        assertTrue(band!!.size.width < windowWidth)
        tap(4f, bandMiddle)
        assertEquals(1, underneath)

        // On the pill a tap is the pill's (it dismisses it), never the screen's
        tap(windowWidth / 2f, bandMiddle)
        assertEquals(1, onPill)
        assertEquals(1, underneath)
    }

    // The pill's own code puts a message with an action, and only one, in a band that takes every tap
    @Test
    fun thePillSitsInTheBandThatTakesEveryTapWhenItHasAnAction() {
        val code = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }
            .resolve("core/designsystem/components/MbMessage.kt")
            .readText()
            .replace("\r\n", "\n")
        val pill = code.substring(code.indexOf("internal fun MbMessagePill("), code.indexOf("internal fun MbMessageBand("))

        assertTrue(pill.contains("MbMessageBand(takesEveryTap = !messagePillDismissesOnTap(message.actionLabel), modifier = modifier) {"))
        assertTrue(messagePillDismissesOnTap(null))
        assertTrue(!messagePillDismissesOnTap("Undo"))
    }

    private fun px(dp: Float): Float = dp * activity.resources.displayMetrics.density
}
