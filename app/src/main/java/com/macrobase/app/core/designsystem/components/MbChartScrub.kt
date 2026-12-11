package com.macrobase.app.core.designsystem.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs

/** The point nearest to [x] along a chart, by its x alone, or null when there are no points. */
internal fun nearestIndexByX(x: Float, pointXs: List<Float>): Int? =
    pointXs.indices.minByOrNull { abs(pointXs[it] - x) }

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
 * moves to each point in turn. [onSelect] is told an index only when it changes, so a tick on each
 * new point plays once per point. A drag that goes up or down picks nothing and is left to the
 * page's scroll. [onScrubEnd] runs when the finger lifts after a drag along the chart, for a
 * caller that wants the selection cleared then; a tap's pick stays until the caller clears it.
 *
 * A tap always picks the nearest point, however far away it is: a caller that wants a tap away
 * from every point to clear the selection decides that in [onSelect] from the tap it is given.
 *
 * [pointXs] gives the points' x positions as last drawn. The callbacks may change between
 * recompositions without stopping a drag in progress.
 */
fun Modifier.chartScrub(
    pointXs: () -> List<Float>,
    onScrubEnd: () -> Unit = {},
    onSelect: (Int) -> Unit
): Modifier = composed {
    val xs by rememberUpdatedState(pointXs)
    val select by rememberUpdatedState(onSelect)
    val end by rememberUpdatedState(onScrubEnd)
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
                        pick(change.position.x)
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
