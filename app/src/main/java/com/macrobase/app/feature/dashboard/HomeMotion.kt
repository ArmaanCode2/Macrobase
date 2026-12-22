package com.macrobase.app.feature.dashboard

import androidx.compose.animation.core.snap
import com.macrobase.app.core.designsystem.components.MbRowMotion
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import com.macrobase.app.core.designsystem.components.MbMotion
import kotlin.math.roundToInt

// One spec of each kind for every row, so a row's modifier is equal from one composition to the next
private val HomeRowFadeIn: FiniteAnimationSpec<Float> = tween(MbMotion.LabelMs, easing = MbMotion.Ease)
private val HomeRowPlacement: FiniteAnimationSpec<IntOffset> = tween(MbMotion.SwipeMs, easing = MbMotion.Ease)
private val HomeRowFadeOut: FiniteAnimationSpec<Float> = tween(MbMotion.ExitMs, easing = MbMotion.Ease)
private val HomeRowSnap: FiniteAnimationSpec<IntOffset> = snap()

/**
 * The three specs of a list row's `animateItem`. [placement] is never null: with all three null
 * `animateItem` adds no node at all (LazyItemScopeImpl.animateItem returns the modifier as it is).
 */
internal data class RowMotionSpecs(
    val fadeIn: FiniteAnimationSpec<Float>?,
    val placement: FiniteAnimationSpec<IntOffset>,
    val fadeOut: FiniteAnimationSpec<Float>?
)

/** Moving rows: a new row fades in, the rows below slide to their new place and a removed row fades out. */
internal val RowsMoving = RowMotionSpecs(fadeIn = HomeRowFadeIn, placement = HomeRowPlacement, fadeOut = HomeRowFadeOut)

/**
 * Still rows: no fade in and no fade out. The placement is never used (still rows are new to the
 * animator and the list does not change under them), it only keeps the node.
 */
internal val RowsStill = RowMotionSpecs(fadeIn = null, placement = HomeRowSnap, fadeOut = null)

/** The specs a row gets for [rows]: null for no node at all. */
internal fun rowMotionSpecs(rows: MbRowMotion): RowMotionSpecs? = when (rows) {
    MbRowMotion.None -> null
    MbRowMotion.Still -> RowsStill
    MbRowMotion.Moving -> RowsMoving
}

/**
 * How a row of Home's list (and of Weight's and Water's) moves when the list changes ([MbRowMotion]):
 * with no node every change shows at once, which is how a whole day is swapped for another
 * ([homeShownNext], [com.macrobase.app.core.designsystem.components.mbListShownNext]); the frame
 * after, the rows are still; then a new row fades in, the rows below slide to their new place and a
 * removed row fades out.
 *
 * Every item of those lists carries it, the header and panels as well as the rows, on the item's
 * outermost layout. A frame in which no item on screen has the node resets the list's animator, and
 * the rows scrolled back into view after it would fade in as if new: with every item noded, a
 * plain scroll always has a noded item on screen. The node does more than add parent data: in
 * foundation 1.7.8 each item that carries it gets its own graphics layer, made when the node is
 * added and released when it is taken off, so on each change between None and Still. The layer does
 * not clip by default, and gestures inside the item are untouched.
 */
internal fun LazyItemScope.homeRowMotion(rows: MbRowMotion): Modifier {
    val specs = rowMotionSpecs(rows) ?: return Modifier
    return Modifier.animateItem(fadeInSpec = specs.fadeIn, placementSpec = specs.placement, fadeOutSpec = specs.fadeOut)
}

/**
 * A day replacing another on Home: the new one fades in while sliding a sixth of its width from
 * [side] (1 the right, -1 the left), and the old one leaves the other way, more quickly. With
 * [side] 0 the new day is simply there.
 */
internal fun daySlide(side: Int): ContentTransform {
    val enter = if (side == 0) {
        EnterTransition.None
    } else {
        fadeIn(tween(MbMotion.TabEnterMs, easing = MbMotion.Ease)) +
            slideInHorizontally(tween(MbMotion.TabEnterMs, easing = MbMotion.Ease)) { width -> side * daySlideDistance(width) }
    }
    val exit = if (side == 0) {
        ExitTransition.None
    } else {
        fadeOut(tween(MbMotion.ExitMs, easing = MbMotion.Ease)) +
            slideOutHorizontally(tween(MbMotion.ExitMs, easing = MbMotion.Ease)) { width -> -side * daySlideDistance(width) }
    }
    // Not clipped to its own box: a sliding day is cut by the panel's edge, not by the panel's padding
    return ContentTransform(targetContentEnter = enter, initialContentExit = exit, sizeTransform = SizeTransform(clip = false))
}

/**
 * What Home's page draws: a [HomePage] moved one step a frame towards the diary's day, the day
 * picked and the first-run card. A step waits for a frame, so the frame before it is laid out as
 * it is: that is what lets a day be swapped in one piece, and lets Home open on the picture it drew
 * last before it moves to what the diary holds now.
 */
@Composable
internal fun rememberHomeShown(viewModel: HomeViewModel): HomeShown {
    val current by viewModel.day.collectAsState()
    val selectedDate by viewModel.selectedDate.collectAsState()
    val setTargetCard by viewModel.showSetTargetCard.collectAsState()
    val backupReminder by viewModel.backupReminder.collectAsState()
    val page = remember {
        HomePage(
            HomeShown(
                day = homeDayOnOpen(viewModel.lastDrawnDay, current, selectedDate),
                setTargetCard = setTargetCard,
                backupReminder = backupReminder
            )
        )
    }
    LaunchedEffect(page) {
        while (true) {
            // Asleep until the page is behind; then one step a frame, each with the newest values
            snapshotFlow { page.isBehind(current, selectedDate, setTargetCard, backupReminder) }.first { it }
            withFrameNanos { }
            page.step(current, selectedDate, setTargetCard, backupReminder)
        }
    }
    SideEffect { viewModel.lastDrawnDay = page.shown.day }
    return page.shown
}

/**
 * A bar's fill that glides to [target] over the rings' time. When [resetKey] changes, and while
 * [atOnce] is true, it shows [target] at once. With animations removed in the system it always
 * changes at once.
 */
@Composable
internal fun rememberGlidingFill(target: Float, resetKey: Any?, atOnce: Boolean): State<Float> {
    val fill = remember(resetKey) { Animatable(target) }
    LaunchedEffect(target, atOnce, resetKey) {
        // The rings' 700 ms on purpose, as the kcal number and the meal totals: they all move together with the rings
        if (atOnce) fill.snapTo(target) else fill.animateTo(target, tween(MbMotion.RingMs, easing = MbMotion.Ease))
    }
    return fill.asState()
}

/**
 * As wide as [fraction] of the space it is given. The fraction is read while laying out, so a fill
 * that moves every frame lays out this one box and recomposes nothing.
 */
internal fun Modifier.fractionOfWidth(fraction: State<Float>): Modifier = layout { measurable, constraints ->
    val width = if (constraints.hasBoundedWidth) (constraints.maxWidth * fraction.value.coerceIn(0f, 1f)).roundToInt() else 0
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(width, placeable.height) { placeable.place(0, 0) }
}
