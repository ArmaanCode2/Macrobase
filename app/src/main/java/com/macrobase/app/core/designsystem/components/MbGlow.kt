package com.macrobase.app.core.designsystem.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The glow's two halves: up quickly, then away. About 600 ms in all. */
internal const val GLOW_IN_MS = 180
internal const val GLOW_OUT_MS = 420

/** How many steps the light falls off in, outwards from the element. */
private const val GlowSteps = 6

/**
 * One short pulse of light behind an element, for something that was just reached: a day done, the
 * target hit, a new rank. It is played by the event itself ([pulse]) and never by showing a screen,
 * and it leaves nothing behind. With reduced motion, do not play it.
 */
@Stable
class MbGlow {
    private val light = Animatable(0f)

    /** How bright it is now, 0 when it is not playing. */
    val strength: Float get() = light.value

    suspend fun pulse() {
        light.snapTo(0f)
        light.animateTo(1f, tween(GLOW_IN_MS, easing = MbMotion.Ease))
        light.animateTo(0f, tween(GLOW_OUT_MS, easing = MbMotion.Ease))
    }
}

/**
 * Draws [glow] behind an element with rounded corners, reaching [reach] past it. Read while
 * drawing, so the pulse redraws this element and lays out nothing.
 */
fun Modifier.mbGlow(glow: MbGlow, color: Color, cornerRadius: Dp, reach: Dp = 12.dp): Modifier = drawBehind {
    val strength = glow.strength
    if (strength <= 0f) return@drawBehind
    // Rounded boxes one inside the other: where they overlap, near the element, the light adds up
    for (step in 1..GlowSteps) {
        val spread = reach.toPx() * step / GlowSteps
        drawRoundRect(
            color = color.copy(alpha = strength * 0.6f / GlowSteps),
            topLeft = Offset(-spread, -spread),
            size = Size(size.width + 2 * spread, size.height + 2 * spread),
            cornerRadius = CornerRadius(cornerRadius.toPx() + spread)
        )
    }
}
