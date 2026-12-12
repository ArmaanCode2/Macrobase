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
 * What a screen with a list of rows has on screen: its [content] (the state it draws), and whether
 * the list's rows fade and slide when the list changes.
 */
data class MbListShown<T>(val content: T, val rowsAnimate: Boolean = false)

/**
 * What the screen shows one frame after [shown], given what its ViewModel holds now ([current]).
 * It is Home's rule for its rows (`homeShownNext`), for any screen with one list.
 *
 * - A row came or went in the list on screen ([sameList] says [current] is still that list, such
 *   as the same loaded day): shown at once, so the rows fade and slide.
 * - Another list (another day or range), or the first list to load: every row would change in one
 *   go and the list would play as a shuffle. So the rows are made still for one frame, then the
 *   change is made in one step, rows still. A row that leaves plays the animation it had in the
 *   frame before, which is why the switch comes first; a row that arrives takes the one it has in
 *   the frame it arrives in. Still rows keep their animation node, with specs that do nothing
 *   (`homeRowMotion`): a list with no node on any row resets its animator and then fades every
 *   row in.
 * - Nothing to change: the rows animate once the list has loaded ([settled]), and not before, so
 *   nothing slides while the screen is still opening.
 *
 * The screen is never more than these two frames behind its ViewModel.
 */
fun <T> mbListShownNext(
    shown: MbListShown<T>,
    current: T,
    settled: (T) -> Boolean,
    sameList: (T, T) -> Boolean
): MbListShown<T> = when {
    current == shown.content -> {
        val animate = settled(current)
        if (shown.rowsAnimate == animate) shown else shown.copy(rowsAnimate = animate)
    }
    sameList(shown.content, current) -> shown.copy(content = current)
    shown.rowsAnimate -> shown.copy(rowsAnimate = false)
    else -> MbListShown(content = current, rowsAnimate = false)
}

/**
 * What a screen with a list draws: [current] moved one step a frame ([mbListShownNext]). The first
 * frame is [current] as it is, with still rows. A step waits for a frame, so the frame before it
 * is laid out as it is: that is what lets a whole list be swapped in one piece.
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
