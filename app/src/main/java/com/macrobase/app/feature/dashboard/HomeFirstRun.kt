package com.macrobase.app.feature.dashboard

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbPanel

/**
 * Whether Home shows its first-run card: the calorie target on screen is one the user never chose,
 * because neither the goals nor the profile were ever saved and the app is still on its own
 * default. Saving either one (the Profile tab saves both, and so does restoring a backup) takes
 * the card away for good.
 */
internal fun showsSetTargetCard(profileSaved: Boolean, goalsSaved: Boolean): Boolean = !profileSaved && !goalsSaved

internal const val SET_TARGET_TITLE = "Set your calorie target"
internal const val SET_TARGET_ACTION = "Set target"

/** What the first-run card says about the target in use: "MacroBase is using 2,000 kcal a day until you set your own." */
internal fun setTargetText(calorieGoal: Double): String =
    "MacroBase is using ${formatKcal(calorieGoal)} kcal a day until you set your own."

/**
 * Home's first-run card: a new user sees "0 / 2,000 kcal" against a target they never chose, so
 * this says where the number comes from and opens the Profile tab to set their own. It has no
 * dismiss button and stores nothing: it shows while [showsSetTargetCard] holds and leaves by itself.
 */
@Composable
internal fun SetTargetCard(calorieGoal: Double, onSetTarget: () -> Unit, modifier: Modifier = Modifier) {
    MbPanel(modifier = modifier.fillMaxWidth()) {
        Text(
            text = SET_TARGET_TITLE,
            style = AppTypography.Header3,
            color = AppColors.TextPrimary,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = setTargetText(calorieGoal),
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp)
        )
        MbButton(
            text = SET_TARGET_ACTION,
            onClick = onSetTarget,
            kind = MbButtonKind.Secondary,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}
