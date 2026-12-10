package com.macrobase.app.core.designsystem.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs

/** The point nearest to [x] along a chart, by its x alone, or null when there are no points. */
internal fun nearestIndexByX(x: Float, pointXs: List<Float>): Int? =
    pointXs.indices.minByOrNull { abs(pointXs[it] - x) }

/**
 * Lets a finger pick a chart's points: a touch picks the point nearest to it, and dragging along
 * the chart moves to each point in turn. Only a drag that is clearly sideways is kept, so an up or
 * down drag still scrolls the page under the chart.
 *
 * [pointXs] gives the points' x positions as last drawn; [onSelect] is told the index picked.
 */
fun Modifier.chartScrub(pointXs: () -> List<Float>, onSelect: (Int) -> Unit): Modifier =
    pointerInput(pointXs, onSelect) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            nearestIndexByX(down.position.x, pointXs())?.let(onSelect)
            var movedX = 0f
            var movedY = 0f
            var sideways = false
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val moved = change.positionChange()
                movedX += moved.x
                movedY += moved.y
                if (!sideways) {
                    val slop = viewConfiguration.touchSlop
                    if (abs(movedX) > slop && abs(movedX) > abs(movedY)) {
                        sideways = true
                    } else if (abs(movedY) > slop) {
                        // An up or down drag: the page's scroll takes it from here
                        break
                    }
                }
                if (sideways) {
                    change.consume()
                    nearestIndexByX(change.position.x, pointXs())?.let(onSelect)
                }
            }
        }
    }
