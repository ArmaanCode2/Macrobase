package com.macrobase.app.core.designsystem.components

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.util.SafeWrites

/**
 * A save or delete that failed (BUG-022). It stays until the user closes it; a dialog behind it
 * stays open. Each failure is also felt, once, as it is shown: the "failed" vibration.
 */
@Composable
fun WriteFailedDialog(writes: SafeWrites) {
    val haptics = rememberMbHaptics()
    // One vibration for each failure as it happens, never one for each time this is drawn
    LaunchedEffect(writes, haptics) {
        writes.failures.collect { haptics.reject() }
    }
    val message by writes.error.collectAsState()
    val text = message ?: return
    MbDialog(
        onDismiss = writes::dismiss,
        title = "Not saved",
        confirmText = "OK",
        onConfirm = writes::dismiss,
        dismissText = null
    ) {
        Text(text = text, style = AppTypography.Body1, color = AppColors.TextPrimary)
    }
}
