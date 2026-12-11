package com.macrobase.app.core.designsystem.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppBrushes
import com.macrobase.app.core.designsystem.AppColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The number shown part-way through a count from [from] to [to]. Once [fraction] reaches 1 it is
 * exactly [to], so the count always lands on the true value and never on one a step short of it.
 */
internal fun countingValue(from: Double, to: Double, fraction: Float): Double =
    if (fraction >= 1f) to else from + (to - from) * fraction.coerceAtLeast(0f)

/** A whole number with a thousands separator, rounded and never cut: 1999.8 reads "2,000". */
internal fun wholeNumberText(value: Double): String =
    if (value.isNaN() || value.isInfinite()) "-" else String.format(Locale.US, "%,d", value.roundToInt())

/**
 * A number that counts to its new value when [value] changes, over [durationMs] (the rings' time
 * by default, so a total beside a ring moves with it). It first shows [value] as it is. When
 * [resetKey] changes it shows the new value at once with no count: pass what the number belongs
 * to, so it never counts up from an empty first state or from one day's total to another's. The
 * key must arrive in the same state as the value (the day and the loaded flag of the summary the
 * number is read from, not a separate "selected day" that changes a frame earlier), or the reset
 * happens on the old value and the new one is counted to. A value that is not a number shows a
 * dash. A screen reader hears the true value, not the numbers on the way. With animations
 * removed in the system it changes at once.
 *
 * [color] is left to [style] unless given.
 */
@Composable
fun MbAnimatedNumber(
    value: Double,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    resetKey: Any? = null,
    durationMs: Int = MbMotion.RingMs,
    format: (Double) -> String = ::wholeNumberText
) {
    var from by remember(resetKey) { mutableDoubleStateOf(value) }
    var target by remember(resetKey) { mutableDoubleStateOf(value) }
    val progress = remember(resetKey) { Animatable(1f) }
    LaunchedEffect(value, resetKey) {
        if (value.isNaN() || value.isInfinite() || target.isNaN() || target.isInfinite()) {
            // To or from a value that is not a number there is nothing to count through
            from = value
            target = value
            progress.snapTo(1f)
        } else if (value != target) {
            // From wherever the count has got to, so a second change mid-count does not jump back
            from = countingValue(from, target, progress.value)
            target = value
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMs, easing = MbMotion.Ease))
        }
    }
    val isNumber = !value.isNaN() && !value.isInfinite()
    val spoken = if (isNumber) format(value) else "-"
    Text(
        text = if (isNumber) format(countingValue(from, target, progress.value)) else "-",
        style = style,
        color = color,
        maxLines = 1,
        modifier = modifier.clearAndSetSemantics { contentDescription = spoken }
    )
}

/**
 * A progress bar whose fill glides to [fraction] (0 to 1) over [durationMs], the rings' time by
 * default. The fill is read only while drawing, so its movement redraws the bar and nothing else.
 * [brush] spans the filled part, as the calorie bar's gradient does.
 */
@Composable
fun MbAnimatedBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    brush: Brush = AppBrushes.BrandGradient,
    track: Color = AppColors.BarTrack,
    height: Dp = 6.dp,
    durationMs: Int = MbMotion.RingMs
) {
    val shown = animateFloatAsState(
        targetValue = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMs, easing = MbMotion.Ease),
        label = "barFill"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(track)
            .drawBehind {
                val filled = size.width * shown.value
                if (filled > 0f) {
                    // Drawn in a scope as wide as the fill, so the brush spans the fill
                    inset(left = 0f, top = 0f, right = size.width - filled, bottom = 0f) {
                        drawRoundRect(brush = brush, cornerRadius = CornerRadius(size.height / 2f))
                    }
                }
            }
    )
}
