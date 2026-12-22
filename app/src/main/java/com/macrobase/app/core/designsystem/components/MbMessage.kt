package com.macrobase.app.core.designsystem.components

import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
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

/**
 * A one-line confirmation: "Logged to Breakfast", or "Entry deleted" with an Undo. [undo] marks a
 * message whose leaving makes what it offers to take back final ([MbMessages.showUndo]).
 */
data class MbMessage(
    val id: Long,
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val undo: Boolean = false
)

private const val MESSAGE_BASE_MS = 1_600L
private const val MESSAGE_PER_CHARACTER_MS = 40L
private const val MESSAGE_LONGEST_MS = 4_000L
private const val MESSAGE_ACCESSIBLE_LONGEST_MS = 10_000L
private const val MESSAGE_WITH_ACTION_LONGEST_MS = 120_000L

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
 * screen's own buttons. One with an action ([hasAction]) stays as long as the phone asks, so
 * someone who set thirty seconds to take action gets thirty seconds to reach Undo, but never past
 * two minutes: older Android versions can answer "for ever" for a message with a button while a
 * screen reader is on, and the pill would then never leave.
 */
internal fun messageTimeoutMs(time: Long, recommended: Long?, hasAction: Boolean = false): Long {
    val longest = if (hasAction) MESSAGE_WITH_ACTION_LONGEST_MS else MESSAGE_ACCESSIBLE_LONGEST_MS
    return (recommended ?: time).coerceIn(time, maxOf(time, longest))
}

/**
 * What a screen reader is told when the message appears: its text, and the name of its action
 * when it has one ("Entry deleted. Undo"), so someone who cannot see the pill hears that there is
 * a button. The visible text stays as it is, and the action stays its own button.
 */
internal fun messageAnnouncement(text: String, actionLabel: String?): String =
    if (actionLabel.isNullOrBlank()) text else "${text.trim().trimEnd('.')}. $actionLabel"

/**
 * Whether the pill is on screen: there is a message, and it is not the one on its way out. A
 * message on its way out ([leavingId]) is still the current one while it fades, so its action
 * still works until it is gone.
 */
internal fun messagePillShown(current: MbMessage?, leavingId: Long?): Boolean =
    current != null && current.id != leavingId

/**
 * Whether a tap on the pill's body dismisses it: only when the message has no action. One with an
 * action (Undo, View) is not a button, as a snackbar is not: a tap that just misses "Undo" must not
 * send "Entry deleted" away, since its leaving makes the delete final, and a screen reader must
 * not offer "double-tap to dismiss" on it. The action stays its own button. The same condition
 * draws the action ([actionLabel] not null).
 */
internal fun messagePillDismissesOnTap(actionLabel: String?): Boolean = actionLabel == null

/**
 * How a message leaves when its time is up or it is tapped away: the pill fades out first, and
 * only then is the message dismissed. While it fades it is still [MbMessages.current], so its
 * action (Undo) still works, once. A message acted on or replaced in that time is left alone.
 */
internal class MbMessageLeave(private val messages: MbMessages) {
    /** The message that is fading out, or null. */
    var leavingId: Long? by mutableStateOf(null)
        private set

    /** Whether the pill is on screen ([messagePillShown]). */
    val pillShown: Boolean
        get() = messagePillShown(messages.current, leavingId)

    /** The whole way out of the message [id]: the fade, its time, the dismiss. */
    suspend fun leave(id: Long) {
        start(id)
        delay(MbMotion.ExitMs.toLong())
        finish(id)
    }

    /** The message [id] starts to fade out, if it is still the one on screen. It is not dismissed yet. */
    fun start(id: Long) {
        if (messages.current?.id == id) leavingId = id
    }

    /** The fade has had its time: the message [id] is dismissed, unless a newer one took its place or it was acted on. */
    fun finish(id: Long) {
        messages.dismiss(id)
        if (leavingId == id) leavingId = null
    }
}

/**
 * Whether a new message takes the place of [current], the one on screen ([messageReplaces] is the
 * rule [MbMessages] follows). An Undo ([undo]) always does: a second delete makes the first one
 * final, as it always has. Over an Undo nothing else does, since its leaving would make the delete
 * final while the user may still want it back. Anything replaces any other message, one with
 * "View" too: "Added to basket" kept on screen would hide "Logged 1 food", and its View would open
 * a basket that is empty by then.
 */
internal fun messageReplaces(current: MbMessage?, undo: Boolean): Boolean =
    current == null || undo || !current.undo

/**
 * The app's messages. One shows at a time. A new one replaces the one on screen, the newest thing
 * the user did being the one to confirm, unless the one on screen is an Undo ([messageReplaces]):
 * then the new one is not shown. Its vibration (played by the screen that posted it) says it
 * happened, and a screen reader is told its words ([notShown]).
 */
class MbMessages {
    private var lastId = 0L

    var current: MbMessage? by mutableStateOf(null)
        private set

    private val _notShown = Channel<String>(capacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The words of each message an Undo kept off the screen, once, for a screen reader. */
    val notShown: Flow<String> = _notShown.receiveAsFlow()

    /**
     * Shows a message and returns its id, so the screen that posted it can [dismiss] it on leaving;
     * or null when it was not shown, because the message on screen is an Undo this one would take
     * away ([messageReplaces]). A message that was not shown has no id, so nothing can be
     * dismissed, acted on or waited for in its name.
     */
    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null): Long? =
        post(MbMessage(0L, text, actionLabel, onAction))

    /**
     * Shows an Undo, whose leaving makes what it takes back final, and returns its id. It is always
     * shown: it replaces any message, an earlier Undo too, and only another Undo replaces it.
     */
    fun showUndo(text: String, actionLabel: String, onAction: () -> Unit): Long =
        checkNotNull(post(MbMessage(0L, text, actionLabel, onAction, undo = true)))

    private fun post(message: MbMessage): Long? {
        if (!messageReplaces(current, undo = message.undo)) {
            // Without its action, which is on no screen to be reached
            _notShown.trySend(message.text)
            return null
        }
        lastId += 1
        current = message.copy(id = lastId)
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
    val view = LocalView.current
    LaunchedEffect(messages, view) {
        messages.notShown.collect { text -> view.announceForAccessibility(text) }
    }
    // A message whose time is up or that was tapped away fades out, then it is dismissed
    val leave = remember(messages) { MbMessageLeave(messages) }
    val scope = rememberCoroutineScope()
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
            leave.leave(current.id)
        } else {
            delay(MbMotion.ExitMs.toLong())
            last = null
        }
    }
    val shown = current ?: last

    AnimatedVisibility(
        visible = leave.pillShown,
        modifier = modifier,
        enter = fadeIn(tween(MbMotion.LabelMs, easing = MbMotion.Ease)) +
            slideInVertically(tween(MbMotion.LabelMs, easing = MbMotion.Ease)) { it / 2 },
        exit = fadeOut(tween(MbMotion.ExitMs, easing = MbMotion.Ease))
    ) {
        if (shown != null) {
            MbMessagePill(
                message = shown,
                onAction = { messages.act(shown.id) },
                onDismiss = { scope.launch { leave.leave(shown.id) } }
            )
        }
    }
}

/**
 * The pill itself: the toast colours, an outline, the text and its action, centred in its band. A
 * tap on a pill without an action dismisses it; a pill with one is not a button, so only its action
 * acts ([messagePillDismissesOnTap]). Either way a tap on the pill never reaches what is underneath,
 * and with an action no tap anywhere across the band does: a tap just beside Undo that opened a
 * screen over Home would make the delete final.
 */
@Composable
internal fun MbMessagePill(
    message: MbMessage,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = {}
) {
    MbMessageBand(takesEveryTap = !messagePillDismissesOnTap(message.actionLabel), modifier = modifier) {
        MessagePillRow(message, onAction, onDismiss)
    }
}

/**
 * The band a message's [pill] sits in, the pill centred with 16 dp to spare on each side. With
 * [takesEveryTap] (a message with an action, which is not a button) the band is the full width and
 * takes every tap on it, as a snackbar's surface does, so a tap that misses the action never lands
 * on the screen underneath. Otherwise the band is only as wide as the pill and its margins, and
 * the pill's own tap dismisses it.
 */
@Composable
internal fun MbMessageBand(takesEveryTap: Boolean, modifier: Modifier = Modifier, pill: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .then(if (takesEveryTap) Modifier.pointerInput(Unit) { }.fillMaxWidth() else Modifier)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        pill()
    }
}

/** The pill drawn in [MbMessagePill]'s band: as wide as its words, at most the band's width. */
@Composable
private fun MessagePillRow(message: MbMessage, onAction: () -> Unit, onDismiss: () -> Unit) {
    val shape = AppShapes.Button
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(AppColors.ToastFill)
            .border(1.dp, AppColors.Edge2, shape)
            .then(
                if (messagePillDismissesOnTap(message.actionLabel)) {
                    Modifier.mbClickable(pressedScale = 1f, role = null, onClickLabel = "Dismiss", onClick = onDismiss)
                } else {
                    Modifier
                }
            )
            .semantics {
                liveRegion = LiveRegionMode.Polite
                // Announced with the action's name; the text below is the same words without it
                contentDescription = messageAnnouncement(message.text, message.actionLabel)
            }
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
                // Said by the pill's own description, so it is not read twice
                .clearAndSetSemantics { }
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
