package com.macrobase.app.core.designsystem.components

import androidx.compose.ui.semantics.paneTitle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppTypography

/**
 * A dialog in the app's own look, for a decision that must interrupt: the sheet fill with the
 * sheets' outline, a title, the content and a row of the app's buttons, the confirming one last.
 * The content scrolls when it is taller than the screen allows, so nothing in it scrolls the same
 * way by itself.
 *
 * [dismissText] null leaves out the second button. [dismissOnBackPress] and
 * [dismissOnClickOutside] false keep it open while something must finish. Two buttons too wide to
 * sit side by side stack, the confirming one last. [icon] sits above the title (a warning, a
 * result).
 */
@Composable
fun MbDialog(
    onDismiss: () -> Unit,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = "Cancel",
    confirmKind: MbButtonKind = MbButtonKind.Primary,
    confirmEnabled: Boolean = true,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = dismissOnBackPress, dismissOnClickOutside = dismissOnClickOutside)
    ) {
        MbDialogSurface(
            title = title,
            confirmText = confirmText,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            modifier = modifier,
            dismissText = dismissText,
            confirmKind = confirmKind,
            confirmEnabled = confirmEnabled,
            icon = icon,
            content = content
        )
    }
}

/**
 * The same dialog with buttons of its own, for the few that the confirm and dismiss pair does not
 * fit: a stack of choices, a button that is there only some of the time. [buttons] sits where the
 * pair would; [MbDialogButtonRow] lays a row out as the pair is. [buttons] null leaves the dialog
 * without any, for work that has to finish before it closes.
 *
 * [scrollContent] false leaves the content in the height the screen allows without scrolling it,
 * for a dialog with a list of its own: the list is then the one thing that scrolls, and what sits
 * above it (a search field) stays in view. Such content gives its list a weight, and scrolls any
 * other tall part itself.
 */
@Composable
fun MbDialog(
    onDismiss: () -> Unit,
    title: String,
    buttons: (@Composable ColumnScope.() -> Unit)?,
    modifier: Modifier = Modifier,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    scrollContent: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = dismissOnBackPress, dismissOnClickOutside = dismissOnClickOutside)
    ) {
        MbDialogPanel(
            title = title,
            buttons = buttons,
            modifier = modifier,
            icon = icon,
            scrollContent = scrollContent,
            content = content
        )
    }
}

/** The dialog's panel, apart from its window, so it can be shown in a preview. */
@Composable
internal fun MbDialogSurface(
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = "Cancel",
    confirmKind: MbButtonKind = MbButtonKind.Primary,
    confirmEnabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    MbDialogPanel(
        title = title,
        buttons = {
            MbDialogButtonRow {
                if (dismissText != null) {
                    MbButton(text = dismissText, onClick = onDismiss, kind = MbButtonKind.Secondary)
                }
                MbButton(text = confirmText, onClick = onConfirm, kind = confirmKind, enabled = confirmEnabled)
            }
        },
        modifier = modifier,
        icon = icon,
        content = content
    )
}

/**
 * The panel with any buttons: the icon, the title, the content (scrolling unless [scrollContent]
 * is false), then [buttons].
 */
@Composable
internal fun MbDialogPanel(
    title: String,
    buttons: (@Composable ColumnScope.() -> Unit)?,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    scrollContent: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = AppShapes.Dialog
    // A dialog is its own window: text and icons without a colour of their own take the app's ink
    CompositionLocalProvider(LocalContentColor provides AppColors.TextPrimary) {
        Column(
            modifier = modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(AppColors.SheetFill)
                .border(1.dp, AppColors.Edge2, shape)
                // A screen reader says "Dialog" as it opens, as it does for Material's; the title is its heading
                .semantics { paneTitle = "Dialog" }
                .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 20.dp)
        ) {
            if (icon != null) {
                icon()
                Spacer(modifier = Modifier.height(12.dp))
            }
            Text(
                text = title,
                style = AppTypography.Header1,
                color = AppColors.TextPrimary,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(if (scrollContent) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                content = content
            )
            if (buttons != null) {
                Spacer(modifier = Modifier.height(20.dp))
                buttons()
            }
        }
    }
}

/**
 * A dialog's buttons in a row at its end, the confirming one last. A flow, so labels too long to
 * share a line at a large font size stack instead of being cut.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MbDialogButtonRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        content()
    }
}
