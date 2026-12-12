package com.macrobase.app

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.components.chartScrub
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

/**
 * A finger on a chart inside a scrolling page, through real touch events: a tap goes to the
 * chart's tap callback, a sideways drag moves the pick from point to point and keeps the page
 * still, and an up or down drag picks nothing and scrolls the page (Phase 5, step 5.4). The page
 * and its frames run on a recomposer and clock the test owns, as in RowMotionFrameTests.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChartScrubGestureTests {

    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + clock)
    private var timeNanos = 0L

    private lateinit var activity: ComponentActivity
    private lateinit var scroll: ScrollState

    /** The chart's points, along its width in pixels. */
    private val xs = listOf(40f, 120f, 200f, 280f)
    private val taps = mutableListOf<Offset>()
    private val picks = mutableListOf<Int>()
    private var dragEnds = 0

    @Before
    fun setUp() {
        CoroutineScope(dispatcher + clock + job).launch { recomposer.runRecomposeAndApplyChanges() }
        scheduler.runCurrent()
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent(parent = recomposer) {
            val state = rememberScrollState()
            scroll = state
            Column(Modifier.fillMaxSize().verticalScroll(state)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .chartScrub(pointXs = { xs }, onScrubEnd = { dragEnds++ }, onTap = { taps += it }) { picks += it }
                )
                Box(Modifier.fillMaxWidth().height(4000.dp))
            }
        }
        repeat(3) { frame() }
    }

    @After
    fun tearDown() {
        recomposer.cancel()
        job.cancel()
        scheduler.runCurrent()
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
        timeNanos += 16_000_000L
        clock.sendFrame(timeNanos)
        Snapshot.sendApplyNotifications()
        root(activity.window.decorView)!!.measureAndLayoutForTest()
        scheduler.runCurrent()
    }

    private val downTime = SystemClock.uptimeMillis()
    private var eventTime = downTime

    /** One touch event on the page, at [x], [y] in its own pixels, then a frame. */
    private fun touch(action: Int, x: Float, y: Float) {
        eventTime += 16
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        (root(activity.window.decorView) as View).dispatchTouchEvent(event)
        event.recycle()
        frame()
    }

    /** A finger from [from] through each of [path], then lifted at the last point. */
    private fun drag(from: Offset, path: List<Offset>) {
        touch(MotionEvent.ACTION_DOWN, from.x, from.y)
        for (to in path) touch(MotionEvent.ACTION_MOVE, to.x, to.y)
        touch(MotionEvent.ACTION_UP, path.last().x, path.last().y)
    }

    @Test
    fun aTapGoesToTheChartsTapWithWhereItLanded() {
        touch(MotionEvent.ACTION_DOWN, 130f, 60f)
        touch(MotionEvent.ACTION_UP, 130f, 60f)

        assertEquals(listOf(Offset(130f, 60f)), taps)
        assertEquals(emptyList<Int>(), picks)
        assertEquals(0, scroll.value)
    }

    @Test
    fun aSidewaysDragMovesThePickFromPointToPointAndKeepsThePageStill() {
        drag(Offset(30f, 100f), listOf(Offset(60f, 102f), Offset(125f, 104f), Offset(210f, 104f), Offset(290f, 100f)))

        assertEquals(listOf(0, 1, 2, 3), picks)
        assertEquals(emptyList<Offset>(), taps)
        assertEquals(1, dragEnds)
        assertEquals(0, scroll.value)
    }

    @Test
    fun anUpOrDownDragPicksNothingAndScrollsThePage() {
        drag(Offset(120f, 180f), listOf(Offset(121f, 150f), Offset(122f, 100f), Offset(122f, 40f)))

        assertEquals(emptyList<Int>(), picks)
        assertEquals(emptyList<Offset>(), taps)
        assertEquals(0, dragEnds)
        assertTrue("the page scrolled by ${scroll.value}", scroll.value > 0)
    }
}
