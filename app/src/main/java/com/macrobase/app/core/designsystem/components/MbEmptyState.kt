package com.macrobase.app.core.designsystem.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography

/**
 * A place with nothing in it yet: an icon circle, what is missing, one line on what to do, and
 * the button that does it. The icon is one of the app's own (a [com.macrobase.app.core.designsystem.Ph]
 * drawable), and so is the button's [actionIcon] ("+" is an icon, not part of the words). Without
 * [text] it is the title alone; without [actionText] and [onAction] it is a message alone.
 */
@Composable
fun MbEmptyState(
    @DrawableRes icon: Int,
    title: String,
    text: String?,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    @DrawableRes actionIcon: Int? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.xl, vertical = AppSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        MbIconCircle(icon = icon, size = 56.dp, iconSize = 26.dp)
        Text(
            text = title,
            style = AppTypography.Header2,
            color = AppColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = AppSpacing.lg)
        )
        if (text != null) {
            Text(
                text = text,
                style = AppTypography.Body2,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = AppSpacing.sm)
            )
        }
        if (actionText != null && onAction != null) {
            MbButton(text = actionText, onClick = onAction, icon = actionIcon, modifier = Modifier.padding(top = AppSpacing.xl))
        }
    }
}
