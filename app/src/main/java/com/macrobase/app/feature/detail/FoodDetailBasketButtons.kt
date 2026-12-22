package com.macrobase.app.feature.detail

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * Whether Food Detail's basket buttons fit side by side at their full width: the optional
 * [leading] button (0 when there is none), the quieter [second] button at its full width and the
 * main [primary] button at its full width, with [gap] between each, in [available]. All in pixels.
 */
internal fun basketButtonsFitOneRow(available: Int, leading: Int, second: Int, primary: Int, gap: Int): Boolean {
    val leadingSpace = if (leading > 0) leading + gap else 0
    return leadingSpace + second + gap + primary <= available
}

/**
 * Food Detail's row of buttons: the optional [leading] button (remove from basket, delete the
 * entry), the quieter [second] one ("Add to basket", "Keep in basket", or a diary entry's "Copy")
 * and the main [primary] one ("Log 1 food", or a diary entry's "Save changes"). Side by side when every label fits at full length, the main
 * button taking the rest of the row; otherwise stacked, so no label is cut at a large font on a
 * narrow phone: [leading] and [second] share the first row, and [primary] fills the row below it,
 * where the thumb is.
 */
@Composable
internal fun FoodDetailBasketButtons(
    leading: (@Composable () -> Unit)?,
    second: @Composable () -> Unit,
    primary: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Layout(contents = listOf(leading ?: NoLeading, second, primary), modifier = modifier) { measurables, constraints ->
        val gap = ButtonGap.roundToPx()
        val width = constraints.maxWidth
        val lead = measurables[0].firstOrNull()
        val sec = measurables[1].first()
        val pri = measurables[2].first()
        val leadWidth = lead?.maxIntrinsicWidth(Constraints.Infinity) ?: 0
        val secWidth = sec.maxIntrinsicWidth(Constraints.Infinity)
        val priWidth = pri.maxIntrinsicWidth(Constraints.Infinity)

        val leadPlaced = lead?.measure(Constraints())
        val leadSpace = if (leadPlaced != null && leadPlaced.width > 0) leadPlaced.width + gap else 0
        if (basketButtonsFitOneRow(width, leadWidth, secWidth, priWidth, gap)) {
            val secPlaced = sec.measure(Constraints.fixedWidth(secWidth))
            val priPlaced = pri.measure(Constraints.fixedWidth((width - leadSpace - secPlaced.width - gap).coerceAtLeast(0)))
            val height = maxOf(leadPlaced?.height ?: 0, secPlaced.height, priPlaced.height)
            layout(width, height) {
                leadPlaced?.placeRelative(0, (height - leadPlaced.height) / 2)
                secPlaced.placeRelative(leadSpace, (height - secPlaced.height) / 2)
                priPlaced.placeRelative(leadSpace + secPlaced.width + gap, (height - priPlaced.height) / 2)
            }
        } else {
            val secPlaced = sec.measure(Constraints.fixedWidth((width - leadSpace).coerceAtLeast(0)))
            val priPlaced = pri.measure(Constraints.fixedWidth(width))
            val top = maxOf(leadPlaced?.height ?: 0, secPlaced.height)
            val rowGap = StackGap.roundToPx()
            layout(width, top + rowGap + priPlaced.height) {
                leadPlaced?.placeRelative(0, (top - leadPlaced.height) / 2)
                secPlaced.placeRelative(leadSpace, (top - secPlaced.height) / 2)
                priPlaced.placeRelative(0, top + rowGap)
            }
        }
    }
}

/** No leading button: an empty slot, which measures nothing. */
private val NoLeading: @Composable () -> Unit = {}

/** The space between the buttons in a row, as the bar's other rows have. */
private val ButtonGap = 10.dp

/** The space between the two rows when the buttons stack. */
private val StackGap = 10.dp
