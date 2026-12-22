package com.macrobase.app.core.designsystem.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography

/** Asks before something is lost. Only [confirmText] goes ahead; anything else leaves things as they are. */
@Composable
fun MbConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = "Cancel"
) {
    MbDialog(
        onDismiss = onDismiss,
        title = title,
        confirmText = confirmText,
        onConfirm = onConfirm,
        dismissText = dismissText,
        confirmKind = MbButtonKind.Danger
    ) {
        Text(text = text, style = AppTypography.Body1, color = AppColors.TextPrimary)
    }
}
