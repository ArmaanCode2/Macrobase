package com.macrobase.app.feature.preferences

import androidx.compose.ui.platform.LocalDensity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbIcon

/** The one line above Profile's Save button. */
internal enum class ProfileSaveNotice { NONE, ERROR, UNSAVED, SAVED }

/**
 * What the line above Save says. Why the last save failed comes first. "Unsaved changes" shows
 * only while the form holds something that differs from what is stored ([hasPendingChanges]);
 * with nothing pending there is no such line. The saved confirmation shows after a save until the
 * next edit, and gives way to "Unsaved changes" for anything typed while that save ran.
 */
internal fun profileSaveNotice(saveError: String?, hasPendingChanges: Boolean, showSavedMessage: Boolean): ProfileSaveNotice = when {
    saveError != null -> ProfileSaveNotice.ERROR
    hasPendingChanges -> ProfileSaveNotice.UNSAVED
    showSavedMessage -> ProfileSaveNotice.SAVED
    else -> ProfileSaveNotice.NONE
}

/**
 * How far above the bottom of the screen's area the Save button's bar ends: above the dock on the
 * Profile tab ([dockInset], which holds the navigation bar's inset), and directly above the
 * keyboard while it is up, when the dock is hidden and the screen's area already ends at the
 * keyboard. Never both. Zero where there is no dock (the screen pushed over another).
 */
internal fun profileSaveBarBottom(imeVisible: Boolean, dockInset: Dp): Dp = if (imeVisible) 0.dp else dockInset

/** The fade over the form at the top of the bar, as Food Detail's and the Basket's pinned bars have. */
internal val ProfileSaveBarFade = 16.dp

/**
 * How much of the bottom of the screen's area the scrolling form leaves to the Save bar: the space
 * under the bar ([saveBarBottom]) and the bar itself ([saveBarHeight]), but not the bar's fade,
 * which lies over the form's last 16 dp. The form's scroll area ends there, so a field the
 * keyboard brings into view is never behind the bar, and no row is hidden under it.
 */
internal fun profileFormBottomInset(saveBarBottom: Dp, saveBarHeight: Dp): Dp =
    (saveBarBottom + saveBarHeight - ProfileSaveBarFade).coerceAtLeast(0.dp)

/** The text of the "nothing saved yet" line. */
internal const val PROFILE_UNSAVED_TEXT = "Unsaved changes"

/** The text of the confirmation a save leaves (decision D7). */
internal const val PROFILE_SAVED_TEXT = "Preferences and goals saved successfully!"

/**
 * Profile's Save button, pinned over a short fade at the bottom of the screen and outside its
 * scrolling form, so it can be reached from any field. One line above it says why a save failed,
 * that changes are waiting, or that they were saved. [bottomInset] is the space under the bar
 * ([profileSaveBarBottom]); the bar's black reaches down through it, so the form never shows
 * between the bar and the dock. [onHeightPx] is told the bar's height above that space.
 */
@Composable
internal fun ProfileSaveBar(
    notice: ProfileSaveNotice,
    saveError: String?,
    saveEnabled: Boolean,
    onSave: () -> Unit,
    bottomInset: Dp,
    onHeightPx: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    // The fade is the bar's top padding and no taller, however much space is under the bar
    val fadePx = with(LocalDensity.current) { ProfileSaveBarFade.toPx() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 1f to AppColors.Background, startY = 0f, endY = fadePx))
            .padding(bottom = bottomInset)
            .onSizeChanged { onHeightPx(it.height) }
            .padding(start = AppSpacing.screenMargin, end = AppSpacing.screenMargin, top = ProfileSaveBarFade, bottom = 12.dp)
    ) {
        when (notice) {
            ProfileSaveNotice.NONE -> Unit
            // Why the last save failed, or what still blocks it (BUG-026)
            ProfileSaveNotice.ERROR -> SaveNoticeLine(
                text = saveError.orEmpty(),
                icon = Ph.WarningCircle.light,
                color = AppColors.ProgressOver
            )
            ProfileSaveNotice.UNSAVED -> SaveNoticeLine(
                text = PROFILE_UNSAVED_TEXT,
                icon = Ph.PencilSimple.light,
                color = AppColors.TextSecondary
            )
            // Save confirmation (decision D7)
            ProfileSaveNotice.SAVED -> SaveNoticeLine(
                text = PROFILE_SAVED_TEXT,
                icon = Ph.CheckCircle.light,
                color = AppColors.Success
            )
        }
        MbButton(
            text = "Save preferences and goals",
            onClick = onSave,
            enabled = saveEnabled,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** The bar's one line: a small icon and its text, read out when it changes. */
@Composable
private fun SaveNoticeLine(text: String, @DrawableRes icon: Int, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MbIcon(icon = icon, contentDescription = null, size = 16.dp, tint = color)
        Text(text = text, style = AppTypography.Body2, color = color)
    }
}
