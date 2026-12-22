package com.macrobase.app.core.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import com.macrobase.app.core.designsystem.Dimensions

/**
 * At least 48 dp to touch around a control that is drawn smaller, without moving anything: the
 * control still takes the room it is drawn in, and what can be touched reaches past it on every
 * side. Leave 8 dp or so between two small controls, so that their areas do not overlap.
 *
 * [around] goes before the click and [drawn] after it, before what gives the control its look:
 * `modifier.then(touch.around).mbClickable(...).then(touch.drawn).heightIn(min = 40.dp).clip(...)`.
 */
@Stable
class MbTouchArea internal constructor() {
    // Both modifiers sit on one element, so they are always measured together, [around] first
    private var given = Constraints()
    private var drawnWidth = 0
    private var drawnHeight = 0

    val around: Modifier = Modifier.layout { measurable, constraints ->
        given = constraints
        val area = measurable.measure(Constraints())
        layout(drawnWidth, drawnHeight) {
            area.place((drawnWidth - area.width) / 2, (drawnHeight - area.height) / 2)
        }
    }

    val drawn: Modifier = Modifier.layout { measurable, _ ->
        val content = measurable.measure(given)
        drawnWidth = content.width
        drawnHeight = content.height
        val least = Dimensions.MinTouchTarget.roundToPx()
        val width = maxOf(content.width, least)
        val height = maxOf(content.height, least)
        layout(width, height) {
            content.place((width - content.width) / 2, (height - content.height) / 2)
        }
    }
}

@Composable
fun rememberMbTouchArea(): MbTouchArea = remember { MbTouchArea() }
