package com.macrobase.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.components.MbListShown
import com.macrobase.app.core.designsystem.components.MbRowMotion
import com.macrobase.app.core.designsystem.components.mbRowMotionShown
import com.macrobase.app.core.designsystem.components.rememberMbListShown
import com.macrobase.app.feature.dashboard.homeRowMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
 * The rows of Home, Weight and Water seen frame by frame: a real lazy list whose rows step through
 * `rememberMbListShown` and carry `homeRowMotion`, as Weight's and Water's do (Home's rows follow
 * the same rule, `homeShownNext`). Each frame records where every row is placed and, through the
 * list's animator, whether it is fading in (its layer's alpha).
 *
 * Frames come from a clock the test owns. Compose's own frame dispatcher is a static tied to the
 * Choreographer of the first Robolectric test that drew anything, so it stops ticking in later
 * tests; with a recomposer and frame clock of its own the test runs the same in any order. A frame
 * here is what a phone's frame is: animations and recomposition, then layout, then whatever was
 * resumed or launched in it (the list steps, a placement animation's first step).
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RowMotionFrameTests {

    /** The list a screen holds: its [day] (another day is another list), its row keys, and whether it has loaded. */
    private data class Page(val day: Int, val rows: List<String>, val loaded: Boolean = true)

    private fun sameList(a: Page, b: Page) = a.loaded && b.loaded && a.day == b.day

    /** One row as one frame drew it: its place, whether it has the animation node, its alpha and whether it is fading in. */
    private data class Seen(val y: Int?, val node: Boolean, val alpha: Float, val appearing: Boolean)

    private data class Frame(val shown: MbListShown<Page>, val rows: Map<String, Seen>)

    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + clock)
    private var timeNanos = 0L

    /** An item above the rows, taller than the window: none, one without the rows' motion, or one with it. */
    private enum class Header { None, Plain, WithMotion }

    private lateinit var activity: ComponentActivity
    private var current by mutableStateOf(Page(day = 0, rows = emptyList(), loaded = false))
    private var reducedMotion = false
    private var shown: MbListShown<Page>? = null
    private var listState: LazyListState? = null
    private val coords = HashMap<String, LayoutCoordinates>()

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

    private fun open(header: Header = Header.None) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent(parent = recomposer) {
            val page = rememberMbListShown(current, settled = Page::loaded, sameList = ::sameList)
            shown = page
            val rowMotion = mbRowMotionShown(page.rows, reducedMotion)
            val state = rememberLazyListState()
            listState = state
            LazyColumn(Modifier.fillMaxSize(), state = state) {
                if (header != Header.None) {
                    item(key = "header") {
                        val motion = if (header == Header.WithMotion) homeRowMotion(rowMotion) else Modifier
                        Box(motion.fillMaxWidth().height(HeaderHeight))
                    }
                }
                items(page.content.rows, key = { it }) { key ->
                    Box(
                        homeRowMotion(rowMotion)
                            .fillMaxWidth()
                            .height(RowHeight)
                            .onPlaced { coords[key] = it }
                    )
                }
            }
        }
    }

    private fun root(view: View): ViewRootForTest? {
        if (view is ViewRootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }

    /** One frame, and what it drew. */
    private fun frame(): Frame {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        // What changed since the last frame asks for this one
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
        // Animations, then recomposition and the changes applied
        timeNanos += 16_000_000L
        clock.sendFrame(timeNanos)
        Snapshot.sendApplyNotifications()
        // Layout
        root(activity.window.decorView)!!.measureAndLayoutForTest()
        // What the frame resumed or launched: the list's next step, a placement animation's first step
        scheduler.runCurrent()
        return record()
    }

    private fun frames(count: Int): List<Frame> = List(count) { frame() }

    private fun record(): Frame {
        val page = shown!!
        return Frame(page, page.content.rows.associateWith { seen(it) })
    }

    /** The list animator's animation for [key]: null when the row has no node, or has left and is not fading out. */
    private fun animationOf(key: String): Any? {
        // The list's animator is internal to Compose; read through reflection, as the test can name no internal member
        val animator = LazyListState::class.java.getMethod("getItemAnimator\$foundation_release").invoke(listState!!)!!
        return animator.javaClass.getMethod("getAnimation", Any::class.java, Int::class.javaPrimitiveType).invoke(animator, key, 0)
    }

    private fun seen(key: String): Seen {
        val c = coords[key]
        val y = if (c != null && c.isAttached) c.positionInRoot().y.roundToInt() else null
        val animation = animationOf(key) ?: return Seen(y, node = false, alpha = 1f, appearing = false)
        val layer = animation.javaClass.getMethod("getLayer").invoke(animation) as GraphicsLayer?
        val appearing = animation.javaClass.getMethod("isAppearanceAnimationInProgress").invoke(animation) as Boolean
        return Seen(y, node = true, alpha = layer?.alpha ?: 1f, appearing = appearing)
    }

    private val rowPx: Int get() = (RowHeight.value * activity.resources.displayMetrics.density).roundToInt()

    /** Where [key] rests in [page]: rows are all one height. */
    private fun restingY(page: Page, key: String) = page.rows.indexOf(key) * rowPx

    /** Opens on [page], loaded, and steps until its rows move. */
    private fun openSettledOn(page: Page) {
        current = page
        open()
        val opening = frames(6)
        assertEquals(MbRowMotion.Moving, opening.last().shown.rows)
    }

    /** What the frames showed, each state once: the list's day and what its rows carried. */
    private fun steps(frames: List<Frame>) = frames.map { it.shown.content.day to it.shown.rows }.distinct()

    /** From [frames], no row that left is still drawn (fading out over the new list). */
    private fun assertNoRowThatLeftIsDrawn(frames: List<Frame>, left: List<String>) {
        for (f in frames) for (key in left - f.shown.content.rows.toSet()) {
            assertNull("$key still drawn after it left (${f.shown.rows})", animationOf(key))
        }
    }

    private fun assertEveryRowAtRestAndNoneFading(frames: List<Frame>, what: String) {
        for ((i, f) in frames.withIndex()) {
            for ((key, seen) in f.rows) {
                assertEquals("$what, frame $i ${f.shown.rows}: $key out of place", restingY(f.shown.content, key), seen.y)
                assertFalse("$what, frame $i ${f.shown.rows}: $key fades in", seen.appearing)
                assertEquals("$what, frame $i ${f.shown.rows}: $key alpha", 1f, seen.alpha, 0f)
            }
        }
    }

    private val day1 = Page(day = 1, rows = listOf("h1", "e1", "e2", "h2", "e3"))
    private val day2 = Page(day = 2, rows = listOf("h1", "e9", "h2", "e10", "e11"))

    // A meal header keeps its key on another day but not its place: it is drawn at its new place from the
    // swap on, never a frame at its old place, and no row fades in
    @Test
    fun aDayChangeDrawsEveryRowAtItsNewPlaceFromTheSwapOnAndFadesNoneIn() {
        openSettledOn(day1)
        assertEquals(150, coords["h2"]!!.positionInRoot().y.roundToInt())

        current = day2
        val change = frames(8)

        assertEquals(
            listOf(1 to MbRowMotion.Moving, 1 to MbRowMotion.None, 2 to MbRowMotion.None, 2 to MbRowMotion.Still, 2 to MbRowMotion.Moving),
            steps(change)
        )
        // The swap frame: the header that moved up is at its new place at once
        val swap = change.indexOfFirst { it.shown.content.day == 2 }
        assertEquals(100, change[swap].rows.getValue("h2").y)
        assertEveryRowAtRestAndNoneFading(change, "day change")
        assertNoRowThatLeftIsDrawn(change.drop(swap), day1.rows)
        assertTrue(change.last().rows.values.all { it.node })
    }

    @Test
    fun theFirstListToLoadComesInWithoutAFade() {
        open()
        frames(2)

        current = day1
        val load = frames(7)

        assertEquals(MbRowMotion.Moving, load.last().shown.rows)
        assertEveryRowAtRestAndNoneFading(load, "first load")
    }

    // The rows' node is back after the swap without a fade: the still frame lets the list's animator learn
    // the rows before they may fade (without it every row on screen faded in, design 1)
    @Test
    fun rowsThatCameWithNoNodeDoNotFadeInWhenTheyStartMoving() {
        openSettledOn(day1)

        val after = frames(20)

        assertEveryRowAtRestAndNoneFading(after, "settled")
        assertTrue(after.all { f -> f.rows.values.all { it.node } })
    }

    // A food, a glass or a weigh-in added to the list on screen: the new row fades in and the rows under it slide
    @Test
    fun aRowAddedToTheListOnScreenFadesInAndTheRowsBelowItSlide() {
        openSettledOn(day1)

        current = day1.copy(rows = listOf("h1", "n", "e1", "e2", "h2", "e3"))
        val add = frames(30)

        val first = add.indexOfFirst { "n" in it.shown.content.rows }
        assertEquals(MbRowMotion.Moving, add[first].shown.rows)
        // The new row starts invisible and fades in
        assertTrue(add[first].rows.getValue("n").appearing)
        assertEquals(0f, add[first].rows.getValue("n").alpha, 0f)
        assertEquals(1f, add.last().rows.getValue("n").alpha, 0f)
        // The row under it starts at its old place and slides down to its new one, through the places between
        val e1 = add.map { it.rows.getValue("e1").y!! }
        assertEquals(50, e1[first])
        assertTrue(e1.toString(), e1.any { it in 51..99 })
        assertEquals(100, e1.last())
        assertEquals(e1.sorted(), e1)
    }

    // A day changed while the rows still slide: from the swap on every row is at its place and none fades in
    @Test
    fun aDayChangedWhileRowsSlideLeavesNoRowOutOfPlace() {
        openSettledOn(day1)
        current = day1.copy(rows = listOf("h1", "n", "e1", "e2", "h2", "e3"))
        val sliding = frames(3)
        assertTrue(sliding.last().rows.getValue("e1").y!! < 100)

        current = day2
        val change = frames(8)

        val swap = change.indexOfFirst { it.shown.content.day == 2 }
        assertEquals(MbRowMotion.None, change[swap].shown.rows)
        assertEveryRowAtRestAndNoneFading(change.drop(swap), "day change during a slide")
        assertNoRowThatLeftIsDrawn(change.drop(swap), listOf("h1", "n", "e1", "e2", "h2", "e3"))
        assertEquals(MbRowMotion.Moving, change.last().shown.rows)
    }

    // With animations removed in the system no row ever has the node: nothing fades, nothing slides
    @Test
    fun withAnimationsRemovedNoRowEverHasTheNode() {
        reducedMotion = true
        openSettledOn(day1)

        current = day1.copy(rows = listOf("h1", "n", "e1", "e2", "h2", "e3"))
        val add = frames(4)
        current = day2
        val change = frames(6)

        for (f in add + change) for ((key, seen) in f.rows) {
            assertFalse("$key has a node", seen.node)
            assertEquals(key, restingY(f.shown.content, key), seen.y)
        }
        assertNull(change.firstOrNull { f -> f.rows.values.any { it.node } })
    }

    /** A day long enough to fill the window under the header. */
    private val longDay = Page(day = 1, rows = (1..12).map { "r$it" })

    /** Opens with a [header] taller than the window above [longDay]'s rows, scrolled to the rows, and steps until they move. */
    private fun openScrolledToTheRowsUnder(header: Header) {
        current = longDay
        open(header)
        frame()
        listState!!.dispatchRawDelta(headerPx.toFloat())
        val opening = frames(6)
        assertEquals(MbRowMotion.Moving, opening.last().shown.rows)
        assertEquals(1, listState!!.firstVisibleItemIndex)
    }

    private val headerPx: Int get() = (HeaderHeight.value * activity.resources.displayMetrics.density).roundToInt()

    /** Scrolls up until only the header is on screen, a few frames there, then back down to the rows. */
    private fun scrollAwayAndBack(): List<Frame> {
        for (step in listOf(headerPx / 2, headerPx / 2 - 10, 10)) {
            listState!!.dispatchRawDelta(-step.toFloat())
            frame()
        }
        assertEquals(0, listState!!.firstVisibleItemIndex)
        assertEquals(1, listState!!.layoutInfo.visibleItemsInfo.size)
        listState!!.dispatchRawDelta(headerPx.toFloat())
        return frames(4)
    }

    // Why every item of the lists has the node: a frame with only an item without it on screen resets the list's
    // animator, and the rows scrolled back into view fade in as if new
    @Test
    fun rowsScrolledBackIntoViewFadeInWhenNothingOnScreenHadTheNode() {
        openScrolledToTheRowsUnder(Header.Plain)

        val back = scrollAwayAndBack()

        assertTrue(back.first().rows.getValue("r1").appearing)
    }

    @Test
    fun rowsScrolledBackIntoViewDoNotFadeInWhenEveryItemHasTheNode() {
        openScrolledToTheRowsUnder(Header.WithMotion)

        val back = scrollAwayAndBack()

        for (f in back) for ((key, seen) in f.rows) {
            assertFalse("$key fades in", seen.appearing)
            assertEquals(key, 1f, seen.alpha, 0f)
        }
    }

    private companion object {
        val RowHeight = 50.dp
        // Taller than Robolectric's window, so it can fill the screen alone
        val HeaderHeight = 600.dp
    }
}
