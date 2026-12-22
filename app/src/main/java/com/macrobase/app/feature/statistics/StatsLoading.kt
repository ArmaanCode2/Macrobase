package com.macrobase.app.feature.statistics

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.components.MbDelayedProgress
import com.macrobase.app.core.designsystem.components.MbMotion
import kotlinx.coroutines.delay

/**
 * How long figures may take to load again before the old ones dim: MbDelayedProgress's delay, so a
 * quick reload changes nothing on screen.
 */
internal const val STATS_RELOAD_DIM_DELAY_MS = 300L

/** How strongly the old figures show while new ones load. */
internal const val STATS_RELOAD_DIM_ALPHA = 0.4f

/** The old figures' opacity: dimmed once a reload has outlasted [STATS_RELOAD_DIM_DELAY_MS], whole otherwise. */
internal fun statsReloadAlpha(dimmed: Boolean): Float = if (dimmed) STATS_RELOAD_DIM_ALPHA else 1f

/** The room a view's figures take while they load for the first time: a panel's height. */
private val StatsFirstLoadHeight = 240.dp

/**
 * The one loading look of every Stats view. Figures loading for the first time: this box, the
 * height of a panel, empty and then a spinner after MbDelayedProgress' delay, never a "no data"
 * line. Figures loading again (another range, the other switch): the old ones stay in place, at
 * their size, and dim ([statsReloading]) until the new ones arrive.
 */
@Composable
internal fun StatsFirstLoad(modifier: Modifier = Modifier) {
    MbDelayedProgress(
        modifier = modifier
            .fillMaxWidth()
            .height(StatsFirstLoadHeight)
    )
}

/**
 * Whether the old figures are dimmed: once [reloading] has lasted [STATS_RELOAD_DIM_DELAY_MS] (a
 * quicker reload changes nothing on screen), and no longer as soon as it ends.
 */
@Composable
internal fun rememberStatsReloadDimmed(reloading: Boolean): Boolean {
    var dimmed by remember { mutableStateOf(false) }
    LaunchedEffect(reloading) {
        if (reloading) {
            delay(STATS_RELOAD_DIM_DELAY_MS)
            dimmed = true
        } else {
            dimmed = false
        }
    }
    return dimmed
}

/**
 * Dims the old figures while [reloading], once that has lasted [STATS_RELOAD_DIM_DELAY_MS], and
 * brings them back when it ends ([rememberStatsReloadDimmed]). The opacity is read while drawing,
 * so it redraws without recomposing; with animations off it changes at once.
 */
@Composable
internal fun Modifier.statsReloading(reloading: Boolean): Modifier {
    val dimmed = rememberStatsReloadDimmed(reloading)
    val alpha by animateFloatAsState(
        targetValue = statsReloadAlpha(dimmed),
        animationSpec = tween(if (dimmed) MbMotion.ExitMs else MbMotion.TabEnterMs, easing = MbMotion.Ease),
        label = "statsReload"
    )
    return this.graphicsLayer { this.alpha = alpha }
}

/**
 * Switching Stats views: the new view fades in over [MbMotion.TabEnterMs] as the old one fades out
 * over [MbMotion.ExitMs], with no slide; with animations off ([reducedMotion]) it changes at once.
 */
internal fun statsViewTransition(reducedMotion: Boolean): AnimatedContentTransitionScope<Int>.() -> ContentTransform = {
    if (reducedMotion) {
        EnterTransition.None togetherWith ExitTransition.None
    } else {
        fadeIn(tween(MbMotion.TabEnterMs, easing = MbMotion.Ease)) togetherWith
            fadeOut(tween(MbMotion.ExitMs, easing = MbMotion.Ease))
    }
}
