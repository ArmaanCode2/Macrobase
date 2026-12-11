package com.macrobase.app.core.designsystem.components

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** How far a row must be dragged, as a share of its actions' width, for letting go to open it. */
internal const val SWIPE_ROW_OPEN_FRACTION = 0.4f

/** A sideways flick at least this fast opens or closes a row, however short it was. */
internal val SwipeRowFlickSpeed: Dp = 400.dp

/**
 * Whether a row let go at [offsetPx] (0 closed, minus [actionsWidthPx] fully open), moving at
 * [velocityPxPerSecond] (negative towards open), settles open. A flick decides by its direction;
 * a slow release decides by how far the row was dragged.
 */
internal fun swipeSettlesOpen(
    offsetPx: Float,
    actionsWidthPx: Float,
    velocityPxPerSecond: Float,
    flickPxPerSecond: Float
): Boolean = when {
    actionsWidthPx <= 0f -> false
    velocityPxPerSecond <= -flickPxPerSecond -> true
    velocityPxPerSecond >= flickPxPerSecond -> false
    else -> offsetPx < -actionsWidthPx * SWIPE_ROW_OPEN_FRACTION
}

/** A row shifted no further than this many pixels counts as closed: a tap on it is a tap on the row's item. */
internal const val SWIPE_ROW_OPEN_SLOP_PX = 10f

/**
 * Whether a row at [offsetPx] (0 closed, negative towards open) counts as open, so a tap closes it
 * and does not open its item. A row in the last few pixels of sliding shut already looks closed,
 * so it counts as closed.
 */
internal fun swipeRowIsOpen(offsetPx: Float): Boolean = offsetPx < -SWIPE_ROW_OPEN_SLOP_PX

/** Whether a row at [offsetPx] is shut to within half a pixel, so there is nothing left to close. */
internal fun swipeRowIsShut(offsetPx: Float): Boolean = abs(offsetPx) <= 0.5f

/**
 * One of a swipe row's actions as a screen reader is offered it: someone who cannot swipe the row
 * reaches "Copy" or "Delete" from the row's actions menu. [onAction] is what the visible button does.
 */
class MbSwipeRowAction(val label: String, val onAction: () -> Unit)

/** [actions] as the custom accessibility actions of the row. Each one runs its action and reports it handled. */
internal fun swipeRowCustomActions(actions: List<MbSwipeRowAction>): List<CustomAccessibilityAction> =
    actions.map { action ->
        CustomAccessibilityAction(action.label) {
            action.onAction()
            true
        }
    }

/** What a swipe row's content is given besides its two arguments. */
class MbSwipeRowScope internal constructor(private val actions: () -> List<MbSwipeRowAction>) {
    /**
     * Offers the row's accessibility actions on this element. Put it on the element that carries
     * the row's own click: a screen reader shows an element's actions only on the element it
     * focuses, which is the clickable one.
     */
    fun Modifier.swipeRowActions(): Modifier = semantics {
        val offered = actions()
        if (offered.isNotEmpty()) customActions = swipeRowCustomActions(offered)
    }
}

/**
 * A row that slides left over its [actions]. Dragging it past 40% of their width, or flicking it,
 * opens it; the tick plays as the drag reaches that point. [revealed] is owned by the caller, so a
 * list can keep one row open at a time and close it when it scrolls.
 *
 * [content] draws the row itself (its fill, outline and click). It is told whether the row is open
 * (past its last few pixels, [swipeRowIsOpen]), so it can square its right corners against the
 * actions, and is given `close`, which slides the row shut and does nothing on a row that is shut
 * already. Its own tap should close a row that is open: `if (isOpen) close() else onClick()`.
 *
 * A screen reader cannot swipe. Pass what the actions do as [accessibilityActions] and put
 * `Modifier.swipeRowActions()` on the content's clickable element, so they are in its actions menu.
 *
 * The actions stay on the right and the row slides left in every layout direction, so it always
 * moves with the finger. In a list, give each row its own key (`items(key = ...)` does), so one
 * row's position is never shown on another.
 */
@Composable
fun MbSwipeRow(
    revealed: Boolean,
    onRevealChange: (Boolean) -> Unit,
    actionsWidth: Dp,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    accessibilityActions: List<MbSwipeRowAction> = emptyList(),
    content: @Composable MbSwipeRowScope.(isOpen: Boolean, close: () -> Unit) -> Unit
) {
    val density = LocalDensity.current
    val actionsWidthPx = with(density) { actionsWidth.toPx() }
    val flickPx = with(density) { SwipeRowFlickSpeed.toPx() }
    val offsetX = remember { Animatable(if (revealed) -actionsWidthPx else 0f) }
    val scope = rememberCoroutineScope()
    val settle = remember { tween<Float>(durationMillis = MbMotion.SwipeMs, easing = MbMotion.Ease) }
    val isOpen by remember { derivedStateOf { swipeRowIsOpen(offsetX.value) } }
    val offeredActions by rememberUpdatedState(accessibilityActions)
    val rowScope = remember { MbSwipeRowScope { offeredActions } }
    val haptics = rememberMbHaptics()
    val reveal by rememberUpdatedState(onRevealChange)
    // Whether letting go now would open the row, so the tick plays once as a drag reaches that point
    var pastOpen by remember { mutableStateOf(false) }

    // The caller opened or closed the row (another row opened, the list scrolled, the row was tapped)
    LaunchedEffect(revealed, actionsWidthPx) {
        val target = if (revealed) -actionsWidthPx else 0f
        if (abs(offsetX.value - target) > 0.5f) offsetX.animateTo(target, settle)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
    ) {
        // The actions take the row's own size, so the row is measured once, and are drawn only
        // while the row is open or being dragged
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = if (offsetX.value < 0f) 1f else 0f }
        ) {
            // Left to right in every layout direction, as the row itself slides: the last action
            // is always the one a short swipe uncovers first
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier
                        .align(AbsoluteAlignment.CenterRight)
                        .width(actionsWidth)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .absoluteOffset { IntOffset(offsetX.value.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        // Read where the row is when the move is applied, so no move is lost
                        scope.launch {
                            val moved = (offsetX.value + delta).coerceIn(-actionsWidthPx, 0f)
                            offsetX.snapTo(moved)
                            val nowPastOpen = moved < -actionsWidthPx * SWIPE_ROW_OPEN_FRACTION
                            if (nowPastOpen && !pastOpen) haptics.reachedOpen()
                            pastOpen = nowPastOpen
                        }
                    },
                    onDragStarted = { pastOpen = offsetX.value < -actionsWidthPx * SWIPE_ROW_OPEN_FRACTION },
                    onDragStopped = { velocity ->
                        val open = swipeSettlesOpen(offsetX.value, actionsWidthPx, velocity, flickPx)
                        // Told first, so another open row starts closing as this one settles
                        reveal(open)
                        offsetX.animateTo(if (open) -actionsWidthPx else 0f, settle)
                    }
                )
        ) {
            rowScope.content(isOpen) {
                // A row that is shut has nothing to close: a second slide would only hold up the tap
                if (!swipeRowIsShut(offsetX.value)) {
                    scope.launch {
                        reveal(false)
                        offsetX.animateTo(0f, settle)
                    }
                }
            }
        }
    }
}

/** One action behind a swipe row: a filled block the height of the row, with its name. */
@Composable
fun RowScope.MbSwipeAction(text: String, fill: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .weight(1f)
            .fillMaxHeight()
            .background(fill)
            .mbClickable(pressedScale = 0.96f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, style = AppTypography.Body1.copy(fontSize = 13.5.sp), color = AppColors.OnCopy, maxLines = 1)
    }
}
