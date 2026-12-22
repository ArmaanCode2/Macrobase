package com.macrobase.app.core.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The keyboard. The app is edge to edge and its window is resized (adjustResize), so the keyboard
 * arrives as an inset and each screen makes room for it once, with imePadding on the area that holds
 * its fields. A dialog and a sheet are windows of their own and need none.
 */

/** The least height a form keeps for its fields: one field with its label and its error line. */
private val MinFormHeight = 96.dp

/** Whether a bar [barHeight] tall may stay above the keyboard in [areaHeight], what is left over it. */
internal fun barFitsOverKeyboard(areaHeight: Dp, barHeight: Dp): Boolean = areaHeight - barHeight >= MinFormHeight

/**
 * True while a bar pinned at the end of a form is to be drawn: always without the keyboard, and
 * above the keyboard only when the field in use keeps room too. On a phone held sideways it does
 * not, and the bar is back once the keyboard closes. Heights in pixels, as they were measured.
 */
@Composable
fun rememberBarIsShown(areaHeightPx: Int, barHeightPx: Int): Boolean {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val area by rememberUpdatedState(areaHeightPx)
    val bar by rememberUpdatedState(barHeightPx)
    val isShown by remember(keyboard, density) {
        // Read while the keyboard slides, but the screen is drawn again only when the answer changes
        derivedStateOf { keyboard.getBottom(density) == 0 || with(density) { barFitsOverKeyboard(area.toDp(), bar.toDp()) } }
    }
    return isShown
}

/**
 * What a form leaves under its scrolling content for a bar [barHeight] tall that is pinned over it:
 * with the keyboard up all of it, so the field in use is brought into view above the bar and not
 * behind it. Without the keyboard the content scrolls under the bar's fade, as always.
 */
@Composable
fun keyboardBarInset(barHeight: Dp): Dp {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val isUp by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    return if (isUp) barHeight else 0.dp
}
