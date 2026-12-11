package com.macrobase.app.core.designsystem.components

import androidx.compose.ui.platform.LocalAccessibilityManager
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
private const val MESSAGE_ACCESSIBLE_LONGEST_MS = 10_000L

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
 * How long a message really stays, given what the phone recommends for its own [time] (a screen
 * reader, Switch Access or "Time to take action" asks for longer). Never shorter than [time]. A
 * message that only says something never stays past ten seconds, so it does not sit over the
 * screen's own buttons. One with an action ([hasAction]) stays as long as the phone asks: someone
 * who set thirty seconds to take action gets thirty seconds to reach Undo.
 */
internal fun messageTimeoutMs(time: Long, recommended: Long?, hasAction: Boolean = false): Long {
    val asked = (recommended ?: time).coerceAtLeast(time)
    return if (hasAction) asked else asked.coerceAtMost(maxOf(time, MESSAGE_ACCESSIBLE_LONGEST_MS))
}

/**
 * Whether the pill is on screen: there is a message, and it is not the one on its way out. A
 * message on its way out ([leavingId]) is still the current one while it fades, so its action
 * still works until it is gone.
 */
internal fun messagePillShown(current: MbMessage?, leavingId: Long?): Boolean =
    current != null && current.id != leavingId

/**
 * The app's messages. One shows at a time, and a new one replaces the one on screen: the newest
 * thing the user did is the one to confirm.
 */
class MbMessages {
    private var lastId = 0L

    var current: MbMessage? by mutableStateOf(null)
        private set

    /** Shows a message and returns its id, so the screen that posted it can [dismiss] it on leaving. */
    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null): Long {
        lastId += 1
        current = MbMessage(lastId, text, actionLabel, onAction)
        return lastId
    }

    /** Hides [id]'s message; a newer one that replaced it stays. */
    fun dismiss(id: Long) {
        if (current?.id == id) current = null
    }

    /**
     * Runs [id]'s action and hides the message. It runs once: the pill stays on screen while it
     * fades, and a second tap in that time finds the message gone and does nothing.
     */
    fun act(id: Long) {
        val message = current?.takeIf { it.id == id } ?: return
        current = null
        message.onAction?.invoke()
    }
}

/** The messages of the screen's scaffold. Outside one (a preview, a test) they go nowhere. */
val LocalMbMessages = staticCompositionLocalOf { MbMessages() }

/**
 * Shows [messages]' current message as a pill: it rises and fades in, stays for its time and fades
 * out. A screen reader announces it. With animations removed in the system it appears and leaves
 * at once.
 *
 * When its time is up, or it is tapped away, the pill fades out first and the message is dismissed
 * only once it has gone. While it fades it is still the current message, so a tap on its action
 * (Undo) in those last moments still works, once. A message replaced by a newer one goes at once.
 */
@Composable
fun MbMessageHost(messages: MbMessages, modifier: Modifier = Modifier) {
    val current = messages.current
    val accessibility = LocalAccessibilityManager.current
    // The message last shown stays drawn while it fades out, and is let go once it has
    var last by remember { mutableStateOf<MbMessage?>(null) }
    // The message whose time is up or that was tapped away: it fades out, then it is dismissed
    var leavingId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(current?.id) {
        if (current != null) {
            last = current
            val hasAction = current.actionLabel != null
            val time = messageDurationMs(current.text, hasAction)
            // Longer when the phone asks for it (a screen reader, Switch Access), as a snackbar does
            delay(
                messageTimeoutMs(
                    time,
                    accessibility?.calculateRecommendedTimeoutMillis(
                        originalTimeoutMillis = time,
                        containsText = true,
                        containsControls = hasAction
                    ),
                    hasAction
                )
            )
            leavingId = current.id
        } else {
            delay(MbMotion.ExitMs.toLong())
            last = null
        }
    }
    LaunchedEffect(leavingId) {
        val leaving = leavingId ?: return@LaunchedEffect
        delay(MbMotion.ExitMs.toLong())
        // Gone from the screen: only now is it dismissed. A newer message, or one already acted on, is left alone
        messages.dismiss(leaving)
    }
    val shown = current ?: last

    AnimatedVisibility(
        visible = messagePillShown(current, leavingId),
        modifier = modifier,
        enter = fadeIn(tween(MbMotion.LabelMs, easing = MbMotion.Ease)) +
            slideInVertically(tween(MbMotion.LabelMs, easing = MbMotion.Ease)) { it / 2 },
        exit = fadeOut(tween(MbMotion.ExitMs, easing = MbMotion.Ease))
    ) {
        if (shown != null) {
            MbMessagePill(
                message = shown,
                onAction = { messages.act(shown.id) },
                onDismiss = { leavingId = shown.id }
            )
        }
    }
}

/**
 * The pill itself: the toast colours, an outline, the text and its action. A tap on the pill
 * dismisses it and never reaches what is underneath.
 */
@Composable
internal fun MbMessagePill(
    message: MbMessage,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = {}
) {
    val shape = AppShapes.Button
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(AppColors.ToastFill)
            .border(1.dp, AppColors.Edge2, shape)
            .mbClickable(pressedScale = 1f, role = null, onClickLabel = "Dismiss", onClick = onDismiss)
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
                    .padding(horizontal = 12.dp, vertical = 14.dp)
            )
        }
    }
}
