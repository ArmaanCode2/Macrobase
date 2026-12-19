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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.domain.model.HeatmapCellData
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.statistics.CaloriesPerDayChart
import com.macrobase.app.feature.statistics.ConsistencyInterval
import com.macrobase.app.feature.statistics.calorieTooltipLines
import com.macrobase.app.feature.statistics.caloriesChart
import com.macrobase.app.feature.weight.WeightTrendChart
import com.macrobase.app.feature.weight.weightSummary
import com.macrobase.app.feature.weight.weightTooltipLines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * A finger on the real charts, through real touch events, frame by frame on a recomposer and clock
 * the test owns (as in RowMotionFrameTests and ChartScrubGestureTests). Robolectric lays out but
 * never draws, so these also prove the charts find their points from the layout alone:
 * - the weight chart, an item of a list with its pick kept above the list as on the Weight screen,
 *   picks a weigh-in by a tap anywhere over it, keeps the pick after scrolling out of the list and
 *   back, and leaves an up or down drag to the list;
 * - the calories chart picks a bar by a tap, moves the pick with a sideways drag, and leaves an up
 *   or down drag to the page.
 * The charts are hosted bare: the screens' text needs the app's font, which these tests cannot load.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChartPickFrameTests {

    private val frameClock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + frameClock)
    private var timeNanos = 0L

    private lateinit var activity: ComponentActivity

    private val today = LocalDate.of(2026, 12, 12)

    @Before
    fun setUp() {
        CoroutineScope(dispatcher + frameClock + job).launch { recomposer.runRecomposeAndApplyChanges() }
        scheduler.runCurrent()
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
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
        frameClock.sendFrame(timeNanos)
        Snapshot.sendApplyNotifications()
        root(activity.window.decorView)!!.measureAndLayoutForTest()
        scheduler.runCurrent()
    }

    private fun frames(count: Int) = repeat(count) { frame() }

    /** Every semantics node on screen, unmerged. */
    private fun nodes(): List<SemanticsNode> {
        val all = mutableListOf<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            all += node
            node.children.forEach(::walk)
        }
        walk(root(activity.window.decorView)!!.semanticsOwner.unmergedRootSemanticsNode)
        return all
    }

    private fun described(prefix: String): SemanticsNode? =
        nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith(prefix) } == true }

    private fun stateOf(node: SemanticsNode?): String? = node?.config?.getOrNull(SemanticsProperties.StateDescription)

    private val downTime = SystemClock.uptimeMillis()
    private var eventTime = downTime

    /** One touch event at [x], [y] in the window's pixels, then a frame. */
    private fun touch(action: Int, x: Float, y: Float) {
        eventTime += 16
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        (root(activity.window.decorView) as View).dispatchTouchEvent(event)
        event.recycle()
        frame()
    }

    private fun tap(at: Offset) {
        touch(MotionEvent.ACTION_DOWN, at.x, at.y)
        touch(MotionEvent.ACTION_UP, at.x, at.y)
    }

    private fun drag(from: Offset, path: List<Offset>) {
        touch(MotionEvent.ACTION_DOWN, from.x, from.y)
        for (to in path) touch(MotionEvent.ACTION_MOVE, to.x, to.y)
        touch(MotionEvent.ACTION_UP, path.last().x, path.last().y)
    }

    private val density: Float get() = activity.resources.displayMetrics.density

    // ----- The weight chart in a list, as on the Weight screen

    /** A weigh-in each day for the last 30 days. */
    private val weighIns = (29L downTo 0L).map { daysAgo ->
        WeightEntry(id = 30L - daysAgo, date = today.minusDays(daysAgo), weightKg = 82.0 - (29L - daysAgo) * 0.07)
    }
    private val summary = weightSummary(weighIns, goalKg = 78.0, today = today, from = today.minusDays(29), to = today)

    private lateinit var list: LazyListState
    private var pickedWeighIn: Long? = null

    /**
     * The Weight screen's arrangement, rebuilt here rather than the screen itself (its text needs the
     * app's font, which these tests cannot load): the pick kept by day above the list, keyed by the
     * range, and the chart one item of a list of rows much taller than the window. That the Weight
     * and Stats screens keep their picks this way is read from their source in ChartScrubTests
     * (eachScreenKeepsItsPickAboveItsListByRange); what is proven here is the chart and the pattern.
     */
    private fun openWeightList() {
        activity.setContent(parent = recomposer) {
            var picked by rememberSaveable(summary.trend.first().date, summary.trend.last().date) { mutableStateOf<Long?>(null) }
            pickedWeighIn = picked
            val state = rememberLazyListState()
            list = state
            LazyColumn(Modifier.fillMaxSize(), state = state) {
                item(key = "graph") {
                    WeightTrendChart(
                        summary = summary,
                        isImperial = false,
                        pickedDay = picked?.let(LocalDate::ofEpochDay),
                        onPickDay = { picked = it?.toEpochDay() },
                        modifier = Modifier.fillMaxWidth().height(200.dp)
                    )
                }
                items(40, key = { "row-$it" }) { Box(Modifier.fillMaxWidth().height(100.dp)) }
            }
        }
        frames(4)
    }

    private fun weightChart(): SemanticsNode? = described("Weight, ")

    /** Where the [index]th weigh-in sits along the chart, at [heightShare] of its height. */
    private fun weighInOnChart(index: Int, heightShare: Float): Offset {
        val bounds = weightChart()!!.boundsInRoot
        val plotLeft = bounds.left + 40f * density
        val plotWidth = bounds.width - 56f * density
        return Offset(plotLeft + plotWidth * index / (weighIns.size - 1), bounds.top + bounds.height * heightShare)
    }

    private fun scrollListTo(index: Int) {
        CoroutineScope(dispatcher + frameClock + job).launch { list.scrollToItem(index) }
        frames(4)
    }

    private val expectedTooltip: String
        get() = weightTooltipLines(summary.trend[10], isImperial = false).joinToString(", ")

    // A tap near the top of the chart, far from the dot and on no line: picked by where it falls along the chart
    @Test
    fun aTapAnywhereOverAWeighInPicksItBeforeAnythingIsDrawn() {
        openWeightList()
        assertNull(stateOf(weightChart()))

        tap(weighInOnChart(10, heightShare = 0.05f))

        assertEquals(today.minusDays(19).toEpochDay(), pickedWeighIn)
        assertEquals(expectedTooltip, stateOf(weightChart()))
    }

    @Test
    fun theWeightChartsPickSurvivesScrollingOutOfTheListAndBack() {
        openWeightList()
        tap(weighInOnChart(10, heightShare = 0.5f))
        assertEquals(expectedTooltip, stateOf(weightChart()))

        scrollListTo(35)
        // The chart has left the list: its composition is gone
        assertTrue(list.firstVisibleItemIndex > 0)
        assertNull(weightChart())

        scrollListTo(0)
        assertNotNull(weightChart())
        assertEquals(today.minusDays(19).toEpochDay(), pickedWeighIn)
        assertEquals(expectedTooltip, stateOf(weightChart()))
    }

    @Test
    fun anUpOrDownDragOverTheWeightChartScrollsTheListAndPicksNothing() {
        openWeightList()
        val start = weighInOnChart(15, heightShare = 0.8f)

        drag(start, listOf(start.copy(y = start.y - 20f * density), start.copy(y = start.y - 60f * density), start.copy(y = start.y - 120f * density)))

        assertNull(pickedWeighIn)
        assertTrue("the list scrolled to ${list.firstVisibleItemScrollOffset}", list.firstVisibleItemScrollOffset > 0)
    }

    // ----- The calories chart

    private lateinit var page: ScrollState
    private var pickedBar by mutableStateOf<LocalDate?>(null)

    /** Four logged days in a row before today, then today. */
    private val cells = (4L downTo 0L).map { daysAgo ->
        val date = today.minusDays(daysAgo)
        val kcal = listOf(1800.0, 2100.0, 2500.0, 1500.0, 600.0)[4 - daysAgo.toInt()]
        HeatmapCellData(
            date = date,
            dayOfWeek = date.dayOfWeek.value,
            caloriesLogged = kcal,
            dailyGoalCalories = 2000.0,
            percentageOfGoal = (kcal / 20.0).roundToInt(),
            category = CalendarPerformanceConfig.evaluatePerformance(kcal, 2000.0),
            isEligible = true,
            isFuture = false
        )
    }

    private fun openCaloriesChart() {
        activity.setContent(parent = recomposer) {
            val state = rememberScrollState()
            page = state
            Column(Modifier.fillMaxSize().verticalScroll(state)) {
                CaloriesPerDayChart(
                    chart = caloriesChart(cells, weekly = false, today = today),
                    rangeLabel = ConsistencyInterval.DAYS_30.label,
                    today = today,
                    pickedStart = pickedBar,
                    onPick = { pickedBar = it },
                    modifier = Modifier.fillMaxWidth().height(150.dp)
                )
                Box(Modifier.fillMaxWidth().height(4000.dp))
            }
        }
        frames(4)
    }

    private fun caloriesChartNode(): SemanticsNode = described("Calories per day")!!

    /** The middle of the [slot]th bar's place, half way down the chart. */
    private fun bar(slot: Int): Offset {
        val bounds = caloriesChartNode().boundsInRoot
        val plotLeft = bounds.left + 34f * density
        val plotWidth = bounds.width - 36f * density
        return Offset(plotLeft + plotWidth * (slot + 0.5f) / cells.size, bounds.top + bounds.height / 2f)
    }

    private fun tooltipOf(slot: Int): String {
        val chart = caloriesChart(cells, weekly = false, today = today)
        return calorieTooltipLines(chart.bars[slot], weekly = false, today = today).joinToString(", ")
    }

    @Test
    fun aTapOnTheCaloriesChartPicksTheBarUnderIt() {
        openCaloriesChart()

        tap(bar(2))

        assertEquals(today.minusDays(2), pickedBar)
        assertEquals(tooltipOf(2), stateOf(caloriesChartNode()))
    }

    @Test
    fun aSidewaysDragMovesThePickFromBarToBarAndKeepsThePageStill() {
        openCaloriesChart()
        val start = bar(0)

        drag(start, listOf(start.copy(x = start.x + 12f * density), bar(1), bar(2), bar(3)))

        assertEquals(today.minusDays(1), pickedBar)
        assertEquals(tooltipOf(3), stateOf(caloriesChartNode()))
        assertEquals(0, page.value)
    }

    @Test
    fun anUpOrDownDragOverTheCaloriesChartScrollsThePageAndPicksNothing() {
        openCaloriesChart()
        val start = bar(1)

        drag(start, listOf(start.copy(y = start.y - 20f * density), start.copy(y = start.y - 60f * density), start.copy(y = start.y - 100f * density)))

        assertNull(pickedBar)
        assertTrue("the page scrolled by ${page.value}", page.value > 0)
    }
}
