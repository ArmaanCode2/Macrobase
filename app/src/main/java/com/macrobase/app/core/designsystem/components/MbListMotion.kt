package com.macrobase.app.core.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.first

/**
 * What the rows of a lazy list carry, frame by frame (`homeRowMotion` turns it into a modifier).
 *
 * - [None]: no animation node. Every change shows at once. A list frame in which no row on screen
 *   has the node resets the list's animator (Compose foundation 1.7.8,
 *   LazyLayoutItemAnimator.onMeasured calls reset(), which leaves it an empty map of the rows it had).
 * - [Still]: the node, with no fade in and no fade out. Always the one frame after [None]: against
 *   that empty map every row is new, and a new row with no fade in is simply there
 *   (LazyLayoutItemAnimation.animateAppearance returns at once) and is never offset (a new row gets
 *   initializeAnimation, never animatePlacementDelta). So the animator learns where every row is
 *   without fading any in. A list never changes while its rows are still: a row moved then would
 *   be drawn a frame at its old place (animatePlacementDelta sets the offset at once and clears it a
 *   frame later).
 * - [Moving]: the node with the design's specs: a new row fades in, the rows below slide and a
 *   removed row fades out. Only after a [Still] frame, so no row fades in that was already there.
 */
enum class MbRowMotion { None, Still, Moving }

/**
 * What a screen with a list of rows has on screen: its [content] (the state it draws), and what
 * its rows carry ([rows]).
 */
data class MbListShown<T>(val content: T, val rows: MbRowMotion = MbRowMotion.None)

/**
 * The rows one frame on while what is shown stays as it is: once the list has loaded ([settled])
 * from [MbRowMotion.None] to [MbRowMotion.Still] to [MbRowMotion.Moving], one step a frame; while
 * it has not, no node.
 */
fun mbRowMotionNext(rows: MbRowMotion, settled: Boolean): MbRowMotion = when {
    !settled -> MbRowMotion.None
    rows == MbRowMotion.None -> MbRowMotion.Still
    else -> MbRowMotion.Moving
}

/** What the rows carry on screen: with animations removed in the system, never a node. */
fun mbRowMotionShown(rows: MbRowMotion, reducedMotion: Boolean): MbRowMotion =
    if (reducedMotion) MbRowMotion.None else rows

/**
 * What the screen shows one frame after [shown], given what its ViewModel holds now ([current]).
 * It is Home's rule for its rows (`homeShownNext`), for any screen with one list.
 *
 * - A row came or went in the list on screen ([sameList] says [current] is still that list, such
 *   as the same loaded day): shown at once; with moving rows the rows fade and slide. Still rows
 *   start moving first (a frame), since a still list never changes.
 * - Another list (another day or range), or the first list to load: every row would change in one
 *   go and the list would play as a shuffle. So the rows lose their node for one frame (a row that
 *   leaves plays the animation it had in the frame before), then the list is swapped with no node,
 *   then the rows are still for a frame, and only then do they move again.
 * - Nothing to change: the rows step towards moving once the list has loaded ([settled],
 *   [mbRowMotionNext]), and not before, so nothing slides while the screen is still opening.
 *
 * The screen is never more than four frames behind its ViewModel.
 */
fun <T> mbListShownNext(
    shown: MbListShown<T>,
    current: T,
    settled: (T) -> Boolean,
    sameList: (T, T) -> Boolean
): MbListShown<T> = when {
    current == shown.content -> {
        val rows = mbRowMotionNext(shown.rows, settled(current))
        if (rows == shown.rows) shown else shown.copy(rows = rows)
    }
    sameList(shown.content, current) ->
        if (shown.rows == MbRowMotion.Still) shown.copy(rows = MbRowMotion.Moving) else shown.copy(content = current)
    shown.rows != MbRowMotion.None -> shown.copy(rows = MbRowMotion.None)
    else -> MbListShown(content = current, rows = MbRowMotion.None)
}

/**
 * What a screen with a list draws: [current] moved one step a frame ([mbListShownNext]). The first
 * frame is [current] as it is, with no node on the rows. A step waits for a frame, so the frame
 * before it is laid out as it is: that is what lets a whole list be swapped in one piece.
 */
@Composable
fun <T> rememberMbListShown(current: T, settled: (T) -> Boolean, sameList: (T, T) -> Boolean): MbListShown<T> {
    val latest by rememberUpdatedState(current)
    val isSettled by rememberUpdatedState(settled)
    val isSameList by rememberUpdatedState(sameList)
    val page = remember { mutableStateOf(MbListShown(current)) }
    LaunchedEffect(page) {
        while (true) {
            // Asleep until the page is behind; then one step a frame, each with the newest state
            snapshotFlow { mbListShownNext(page.value, latest, isSettled, isSameList) != page.value }.first { it }
            withFrameNanos { }
            page.value = mbListShownNext(page.value, latest, isSettled, isSameList)
        }
    }
    return page.value
}
