package com.macrobase.app.core.designsystem.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppTypography
import kotlinx.coroutines.delay

/** A one-line confirmation: "Logged to Breakfast", or "Entry deleted" with an Undo. */
data class MbMessage(
    val id: Long,
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

private const val MESSAGE_BASE_MS = 1_600L
private const val MESSAGE_PER_CHARACTER_MS = 40L
private const val MESSAGE_LONGEST_MS = 4_000L

/**
 * How long a message stays: long enough to read its text, and the full four seconds when it
 * offers an action such as Undo, so the action can be reached.
 */
internal fun messageDurationMs(text: String, hasAction: Boolean): Long =
    if (hasAction) {
        MESSAGE_LONGEST_MS
    } else {
        (MESSAGE_BASE_MS + MESSAGE_PER_CHARACTER_MS * text.length).coerceAtMost(MESSAGE_LONGEST_MS)
    }

/**
 * The app's messages. One shows at a time, and a new one replaces the one on screen: the newest
 * thing the user did is the one to confirm.
 */
class MbMessages {
    private var lastId = 0L

    var current: MbMessage? by mutableStateOf(null)
        private set

    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        lastId += 1
        current = MbMessage(lastId, text, actionLabel, onAction)
    }

    /** Hides [id]'s message; a newer one that replaced it stays. */
    fun dismiss(id: Long) {
        if (current?.id == id) current = null
    }
}

/** The messages of the screen's scaffold. Outside one (a preview, a test) they go nowhere. */
val LocalMbMessages = staticCompositionLocalOf { MbMessages() }

/**
 * Shows [messages]' current message as a pill: it rises and fades in, stays for its time and fades
 * out. A screen reader announces it. With animations removed in the system it appears and leaves
 * at once.
 */
@Composable
fun MbMessageHost(messages: MbMessages, modifier: Modifier = Modifier) {
    val current = messages.current
    // The message last shown stays drawn while it fades out
    var last by remember { mutableStateOf<MbMessage?>(null) }
    LaunchedEffect(current?.id) {
        if (current != null) {
            last = current
            delay(messageDurationMs(current.text, hasAction = current.actionLabel != null))
            messages.dismiss(current.id)
        }
    }
    val shown = current ?: last

    AnimatedVisibility(
        visible = current != null,
        modifier = modifier,
        enter = fadeIn(tween(MbMotion.LabelMs, easing = MbMotion.Ease)) +
            slideInVertically(tween(MbMotion.LabelMs, easing = MbMotion.Ease)) { it / 2 },
        exit = fadeOut(tween(MbMotion.ExitMs))
    ) {
        if (shown != null) MbMessagePill(message = shown, onAction = {
            shown.onAction?.invoke()
            messages.dismiss(shown.id)
        })
    }
}

/** The pill itself: the toast colours, an outline, the text and its action. */
@Composable
internal fun MbMessagePill(message: MbMessage, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val shape = AppShapes.Button
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .defaultMinSize(minHeight = 44.dp)
            .clip(shape)
            .background(AppColors.ToastFill)
            .border(1.dp, AppColors.Edge2, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 18.dp, end = if (message.actionLabel != null) 6.dp else 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message.text,
            style = AppTypography.Body1,
            color = AppColors.ToastInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(vertical = 10.dp)
        )
        if (message.actionLabel != null) {
            Text(
                text = message.actionLabel,
                style = AppTypography.Button,
                color = AppColors.Primary,
                maxLines = 1,
                modifier = Modifier
                    .clip(shape)
                    .mbClickable(pressedScale = 0.96f, onClick = onAction)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            )
        }
    }
}
