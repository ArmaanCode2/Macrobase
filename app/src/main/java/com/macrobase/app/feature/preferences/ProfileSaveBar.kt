package com.macrobase.app.feature.preferences

import com.macrobase.app.core.designsystem.Dimensions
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
 * How far above the bottom of the screen's area the Save button's bar ends, the area already
 * ending at the keyboard ([imeBottom], the keyboard's height now): above the dock on the Profile
 * tab ([dockInset], which holds the navigation bar's inset), and directly above the keyboard once
 * the keyboard is taller than that. Never both. Read from the keyboard's height as it slides, not
 * from whether it is up, so the bar rides on it without a jump: it stays where the dock was until
 * the keyboard reaches it. Zero where there is no dock (the screen pushed over another).
 */
internal fun profileSaveBarBottom(imeBottom: Dp, dockInset: Dp): Dp = (dockInset - imeBottom).coerceAtLeast(0.dp)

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

/** The least height of form Profile keeps above a pinned Save bar; with less, Save goes to the end of the form. */
internal val ProfileFormMinHeight = 200.dp

/** The Save bar's height before it has been measured: its fade, one button and the space under the button. */
internal val ProfileSaveBarLeastHeight = ProfileSaveBarFade + Dimensions.ButtonHeightMentor + 12.dp

/**
 * Whether Save is pinned over the form: only while the form keeps at least
 * [ProfileFormMinHeight] of the screen's area ([areaHeight], which ends at the keyboard) above
 * the bar and the space under it ([profileFormBottomInset]). In landscape or split screen the
 * pinned bar and the dock leave a sliver of form, so the bar then sits at the end of the form.
 * None of the three depends on where the bar is ([saveBarHeight] is the same in both places), so
 * the choice never feeds itself.
 */
internal fun profileSaveBarPinned(areaHeight: Dp, saveBarBottom: Dp, saveBarHeight: Dp): Boolean =
    areaHeight - profileFormBottomInset(saveBarBottom, maxOf(saveBarHeight, ProfileSaveBarLeastHeight)) >= ProfileFormMinHeight

/** The text of the "nothing saved yet" line. */
internal const val PROFILE_UNSAVED_TEXT = "Unsaved changes"

/** The text of the confirmation a save leaves (decision D7), in the words Food Detail's saved edit uses. */
internal const val PROFILE_SAVED_TEXT = "Changes saved"

/**
 * Profile's Save button, pinned over a short fade at the bottom of the screen and outside its
 * scrolling form, so it can be reached from any field. One line above it says why a save failed,
 * that changes are waiting, or that they were saved. [bottomInset] is the space under the bar
 * ([profileSaveBarBottom]); the bar's black reaches down through it, so the form never shows
 * between the bar and the dock. [onHeightPx] is told the bar's height above that space.
 *
 * Not [pinned], it is the end of the form ([profileSaveBarPinned]): no fade and no side margins
 * of its own (the form has them), and the same height, so where it goes never changes it.
 */
@Composable
internal fun ProfileSaveBar(
    notice: ProfileSaveNotice,
    saveError: String?,
    saveEnabled: Boolean,
    onSave: () -> Unit,
    bottomInset: Dp,
    onHeightPx: (Int) -> Unit,
    modifier: Modifier = Modifier,
    pinned: Boolean = true
) {
    // The fade is the bar's top padding and no taller, however much space is under the bar
    val fadePx = with(LocalDensity.current) { ProfileSaveBarFade.toPx() }
    val sideMargin = if (pinned) AppSpacing.screenMargin else 0.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (pinned) {
                    Modifier.background(Brush.verticalGradient(0f to Color.Transparent, 1f to AppColors.Background, startY = 0f, endY = fadePx))
                } else {
                    Modifier
                }
            )
            .padding(bottom = bottomInset)
            .onSizeChanged { onHeightPx(it.height) }
            .padding(start = sideMargin, end = sideMargin, top = ProfileSaveBarFade, bottom = 12.dp)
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
