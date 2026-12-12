package com.macrobase.app.core.designsystem.components

import com.macrobase.app.core.util.wholeNumber
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Dimensions
import com.macrobase.app.domain.model.Food
import kotlin.math.roundToInt

/**
 * Standard full-width hero button: the design's primary gradient pill with dark ink. A different
 * [backgroundColor] draws a solid pill in that colour instead.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backgroundColor: Color = AppColors.Primary
) {
    if (backgroundColor == AppColors.Primary) {
        MbButton(text = text, onClick = onClick, modifier = modifier.fillMaxWidth(), enabled = enabled)
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(Dimensions.ButtonHeightMentor)
                .alpha(if (enabled) 1f else AppColors.DisabledAlpha)
                .mbClickable(enabled = enabled, onClick = onClick)
                .clip(AppShapes.Button)
                .background(backgroundColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = AppTypography.Button,
                color = if (backgroundColor.luminance() > 0.4f) AppColors.OnPrimary else AppColors.TextPrimary
            )
        }
    }
}

/**
 * 3-Column Macro Progress Indicator Strip (P, C, F)
 */
@Composable
fun MacroProgressStrip(
    proteinGrams: Double,
    carbsGrams: Double,
    fatGrams: Double,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(Dimensions.MacroStripHeight)
            .background(AppColors.Background),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Protein
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "${proteinGrams.roundToInt()}g ", style = AppTypography.Header3, color = AppColors.MacroProtein)
            Text(text = "Protein", style = AppTypography.Body2, color = AppColors.TextSecondary)
        }
        Box(modifier = Modifier.size(width = 1.dp, height = 20.dp).background(AppColors.Divider))
        // Carbs
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "${carbsGrams.roundToInt()}g ", style = AppTypography.Header3, color = AppColors.MacroCarbs)
            Text(text = "Carb", style = AppTypography.Body2, color = AppColors.TextSecondary)
        }
        Box(modifier = Modifier.size(width = 1.dp, height = 20.dp).background(AppColors.Divider))
        // Fat
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "${fatGrams.roundToInt()}g ", style = AppTypography.Header3, color = AppColors.MacroFat)
            Text(text = "Fat", style = AppTypography.Body2, color = AppColors.TextSecondary)
        }
    }
}

/**
 * A food in search and recent lists: the row tile with the food's name, what its calories are for,
 * and the calories. The calorie number on the right is per that basis (BUG-036).
 */
@Composable
fun FoodResultItem(
    food: Food,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    MbRowTile(
        title = food.name,
        subtitle = food.listSubtitle,
        icon = com.macrobase.app.core.designsystem.Ph.BowlFood.light,
        value = wholeNumber(food.nutrition.calories),
        onClick = onClick,
        modifier = modifier
    )
}
