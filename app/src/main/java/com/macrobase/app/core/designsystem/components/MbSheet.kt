package com.macrobase.app.core.designsystem.components

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import kotlinx.coroutines.launch

/** A 1 px line along a rounded top edge only, drawn over the content: the sheet's Edge-2 border. */
fun Modifier.topEdgeBorder(color: Color, radius: Dp): Modifier = drawWithContent {
    drawContent()
    val stroke = 1.dp.toPx()
    val r = radius.toPx()
    val half = stroke / 2f
    val path = Path().apply {
        moveTo(half, r)
        arcTo(Rect(half, half, half + 2 * r, half + 2 * r), 180f, 90f, false)
        lineTo(size.width - r - half, half)
        arcTo(Rect(size.width - 2 * r - half, half, size.width - half, half + 2 * r), 270f, 90f, false)
    }
    drawPath(path, color, style = Stroke(width = stroke))
}

/**
 * Slides a sheet away once one of its buttons has done its job, where removing it would make it
 * vanish in one frame: [hide] (the sheet's own slide), then [dismiss], then [then]. The work
 * itself is started before this is called, so it never waits for the slide.
 *
 * [dismiss] runs whenever this is entered, whether the slide finishes, is cut short (Back, a
 * finger on the sheet) or its caller is cancelled, so no sheet is left behind with its buttons
 * spent. It does not run if the caller's coroutine was cancelled before it started this.
 *
 * [then] is what follows on the screen (a message, the next screen). It runs once, after
 * [dismiss], also after a slide that was cut short, because the work is already done. It does
 * not run when the caller's coroutine was cancelled, for example by a rotation in the 0.3 s of
 * the slide: the write is done then, but its confirmation is not shown.
 */
internal suspend fun slideSheetAway(hide: suspend () -> Unit, dismiss: () -> Unit, then: () -> Unit = {}) {
    try {
        hide()
    } finally {
        // Read before anything else runs: a slide cut short leaves this coroutine alive, a screen that left does not
        val screenIsThere = currentCoroutineContext().isActive
        dismiss()
        if (screenIsThere) then()
    }
}

/**
 * C10 Bottom sheet: #0A0D0B with 28 dp top corners and an Edge-2 top line, a grab handle, the title
 * at the top left with a close "X" at the top right, the content, then an optional footer row of
 * actions. [onDismiss] runs after the sheet has slid away. [onClose] replaces what the close button
 * does, for a sheet with steps that goes back a step instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MbSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    scrollable: Boolean = true,
    onClose: (() -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)? = null,
    titleLiveRegion: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val close: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = sheetState,
        shape = AppShapes.BottomSheet,
        containerColor = AppColors.SheetFill,
        contentColor = AppColors.TextPrimary,
        tonalElevation = 0.dp,
        scrimColor = AppColors.Scrim,
        dragHandle = {
            // The top line is drawn here, inside the sheet: the sheet's own modifier sits outside
            // its drag offset, so a line drawn there stays at the top of the screen
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .topEdgeBorder(AppColors.Edge2, 28.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 2.dp)
                        .size(width = 40.dp, height = 4.dp)
                        .background(AppColors.DividerStrong, RoundedCornerShape(2.dp))
                )
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = 16.dp)
            ) {
                if (title != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            style = AppTypography.Header1,
                            color = AppColors.TextPrimary,
                            modifier = Modifier.weight(1f).semantics {
                                heading()
                                if (titleLiveRegion) liveRegion = LiveRegionMode.Polite
                            }
                        )
                        MbIconButton(icon = Ph.X.light, contentDescription = "Close", onClick = onClose ?: close, tint = AppColors.TextSecondary)
                    }
                }
                content()
            }
            if (footer != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = footer
                )
            } else {
                Box(modifier = Modifier.padding(bottom = 16.dp))
            }
        }
    }
}
