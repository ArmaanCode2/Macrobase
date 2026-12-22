package com.macrobase.app.core.designsystem.components

import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** The point nearest to [x] along a chart, by its x alone, or null when there are no points. */
internal fun nearestIndexByX(x: Float, pointXs: List<Float>): Int? =
    pointXs.indices.minByOrNull { abs(pointXs[it] - x) }

/**
 * Whether a drag that moved the pick from [before] to [after] reached a new point, so a tick plays
 * once for each point passed and never for the point already picked.
 */
internal fun <T> scrubReachedNewPoint(before: T?, after: T?): Boolean = after != null && after != before

/** The least a finger travels along a chart from one tick to the next. */
val ScrubTickTravel: Dp = 8.dp

/** The least time from one tick of a drag to the next, in milliseconds. */
internal const val SCRUB_TICK_INTERVAL_MS = 40L

/**
 * Whether a drag that reached a new point ticks: only after at least [minTravelPx] of travel and
 * [minIntervalMs] since the last tick, so a finger across a year of daily points ticks a few times
 * a second instead of on nearly every move.
 */
internal fun scrubTickDue(travelPx: Float, elapsedMs: Long, minTravelPx: Float, minIntervalMs: Long = SCRUB_TICK_INTERVAL_MS): Boolean =
    travelPx >= minTravelPx && elapsedMs >= minIntervalMs

/**
 * Where and when a drag last ticked, for [scrubTickDue]. The first new point of a drag always ticks;
 * [reset] when the drag ends, so the next drag starts afresh.
 */
internal class ScrubTicks(private val minTravelPx: Float, private val minIntervalMs: Long = SCRUB_TICK_INTERVAL_MS) {
    private var lastX = Float.NaN
    private var lastMs = 0L

    /** Whether the new point at [x], reached at [nowMs], ticks; if it does, it is the last tick from now on. */
    fun tickAt(x: Float, nowMs: Long): Boolean {
        val due = lastX.isNaN() || scrubTickDue(abs(x - lastX), nowMs - lastMs, minTravelPx, minIntervalMs)
        if (due) {
            lastX = x
            lastMs = nowMs
        }
        return due
    }

    fun reset() {
        lastX = Float.NaN
    }
}

/**
 * The point a tap at [x] picks: the nearest along the chart when it is within [reach] of it, or
 * null for a tap away from every point, which clears the pick.
 */
internal fun tapPickByX(x: Float, pointXs: List<Float>, reach: Float): Int? =
    nearestIndexByX(x, pointXs)?.takeIf { abs(pointXs[it] - x) <= reach }

/** What a finger moving on a chart is doing, once it has moved far enough to tell. */
internal enum class ScrubMove { UNDECIDED, SIDEWAYS, UP_OR_DOWN }

/**
 * Whether a finger that has moved [movedX] and [movedY] in all is scrubbing along the chart or
 * scrolling the page under it. Undecided until it has moved past [slop] one way or the other.
 */
internal fun scrubMove(movedX: Float, movedY: Float, slop: Float): ScrubMove = when {
    abs(movedX) > slop && abs(movedX) > abs(movedY) -> ScrubMove.SIDEWAYS
    abs(movedY) > slop -> ScrubMove.UP_OR_DOWN
    else -> ScrubMove.UNDECIDED
}

/**
 * Lets a finger pick a chart's points. A tap picks the point nearest to it; a drag along the chart
 * moves to each point in turn. [onSelect] is told an index only when it changes within a drag, so
 * a tick on each new point plays once per point. A drag that goes up or down picks nothing and is
 * left to the page's scroll. [onScrubEnd] runs when the finger lifts after a drag along the chart,
 * for a caller that wants the selection cleared then; a tap's pick stays until the caller clears it.
 *
 * Without [onTap], a tap picks the nearest point through [onSelect], however far away it is. With
 * it, a tap goes to [onTap] with where it landed instead, and the caller picks or clears (a tap
 * away from every point, say, with [tapPickByX]); [onSelect] then hears only drags.
 *
 * [pointXs] gives the points' x positions as last drawn. The callbacks may change between
 * recompositions without stopping a drag in progress.
 */
fun Modifier.chartScrub(
    pointXs: () -> List<Float>,
    onScrubEnd: () -> Unit = {},
    onTap: ((Offset) -> Unit)? = null,
    onSelect: (Int) -> Unit
): Modifier = composed {
    val xs by rememberUpdatedState(pointXs)
    val select by rememberUpdatedState(onSelect)
    val end by rememberUpdatedState(onScrubEnd)
    val tap by rememberUpdatedState(onTap)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var picked: Int? = null
            fun pick(x: Float) {
                val index = nearestIndexByX(x, xs()) ?: return
                if (index != picked) {
                    picked = index
                    select(index)
                }
            }
            var movedX = 0f
            var movedY = 0f
            var move = ScrubMove.UNDECIDED
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    // Lifted without moving away: a tap, which picks the point and goes no further
                    if (move == ScrubMove.UNDECIDED && !change.isConsumed) {
                        change.consume()
                        val tapped = tap
                        if (tapped != null) tapped(change.position) else pick(change.position.x)
                    }
                    break
                }
                val moved = change.positionChange()
                movedX += moved.x
                movedY += moved.y
                if (move == ScrubMove.UNDECIDED) move = scrubMove(movedX, movedY, viewConfiguration.touchSlop)
                // An up or down drag: the page's scroll takes it from here, and nothing is picked
                if (move == ScrubMove.UP_OR_DOWN) break
                if (move == ScrubMove.SIDEWAYS) {
                    change.consume()
                    pick(change.position.x)
                }
            }
            // Only a drag ends: a tap's point stays picked, or it would show and clear in one go
            if (picked != null && move == ScrubMove.SIDEWAYS) end()
        }
    }
}

/**
 * A chart's room left of its plot for the numbers on its axis: [atNormalSize], and more at a larger
 * font ([fontScale]), so "3,000" is not cut at the edge of the screen.
 */
internal fun chartLeftPadding(atNormalSize: Dp, fontScale: Float): Dp = atNormalSize * fontScale.coerceAtLeast(1f)

/** The point after [picked] of [count], or before it; the last one, the newest, when none is picked. Null at the ends. */
internal fun chartStepPick(picked: Int?, count: Int, step: Int): Int? =
    if (picked == null) (count - 1).takeIf { it >= 0 } else (picked + step).takeIf { it in 0 until count }

/**
 * What a finger does by sliding along a chart, for a screen reader: "Next day" and "Previous day"
 * in the chart's actions menu ([what] names a point) pick the point beside the one picked, which the
 * chart's state then reads out.
 */
internal fun SemanticsPropertyReceiver.chartPickActions(what: String, count: Int, picked: Int?, onPick: (Int) -> Unit) {
    if (count == 0) return
    fun action(label: String, step: Int) = CustomAccessibilityAction(label) {
        chartStepPick(picked, count, step)?.let(onPick) != null
    }
    customActions = listOf(action("Previous $what", -1), action("Next $what", 1))
}
