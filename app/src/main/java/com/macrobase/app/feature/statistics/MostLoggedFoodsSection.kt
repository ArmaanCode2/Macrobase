package com.macrobase.app.feature.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.domain.model.MostLoggedFood

/** How often a food was logged: "1 time", "12 times". */
internal fun timesLoggedText(times: Int): String = if (times == 1) "1 time" else "${statsWholeNumber(times.toDouble())} times"

/** A food's total kcal over the counted days: "3,450 kcal". */
internal fun mostLoggedCaloriesText(food: MostLoggedFood): String = "${statsWholeNumber(food.totalCalories)} kcal"

/** The line under a food's name: how often, and why a row that does not open is only text: "12 times, Recipe". */
internal fun mostLoggedFoodNote(food: MostLoggedFood): String = timesLoggedText(food.timesLogged) + when {
    food.isRecipe -> " \u2022 Recipe"
    !food.canOpen -> " \u2022 No longer in your foods"
    else -> ""
}

/** What a screen reader says for a row: its name, how often, its kcal, and what it is when it does not open. */
internal fun mostLoggedFoodDescription(food: MostLoggedFood): String =
    "${food.foodName}, logged ${timesLoggedText(food.timesLogged)}, ${mostLoggedCaloriesText(food)} in all" + when {
        food.isRecipe -> ", a recipe"
        !food.canOpen -> ", no longer in your foods"
        else -> ""
    }

/**
 * Section 3, most logged foods: the five foods logged most often over the counted days (ties by
 * their kcal), each with the name it was logged under, how many times, and its total kcal. A row
 * whose food the food detail page can open opens it, as Search does; one whose food is gone (or a
 * recipe, which the page does not show) is plain text.
 */
@Composable
internal fun MostLoggedFoodsSection(foods: List<MostLoggedFood>, onOpenFood: (Long) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        StatsSectionHeading(text = "Most logged foods")
        Text(
            text = "By times logged on these days",
            style = StatsNoteStyle,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        MbPanel(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
        ) {
            foods.forEachIndexed { index, food ->
                if (index > 0) HorizontalDivider(color = AppColors.Divider)
                MostLoggedFoodRow(food = food, onOpen = { onOpenFood(food.foodId) })
            }
        }
    }
}

/** One food: its name over how often, its kcal, and an arrow when it opens. At least 48 dp tall. */
@Composable
private fun MostLoggedFoodRow(food: MostLoggedFood, onOpen: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .then(if (food.canOpen) Modifier.mbClickable(pressedScale = 0.98f, onClickLabel = "Open food", onClick = onOpen) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = mostLoggedFoodDescription(food) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = food.foodName,
                style = AppTypography.Body1,
                color = AppColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(text = mostLoggedFoodNote(food), style = AppTypography.Caption, color = AppColors.TextSecondary)
        }
        Text(
            text = mostLoggedCaloriesText(food),
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.widthIn(min = 64.dp)
        )
        if (food.canOpen) {
            MbIcon(icon = Ph.CaretRight.light, contentDescription = null, size = 16.dp, tint = AppColors.TextMuted)
        } else {
            Spacer(modifier = Modifier.size(16.dp))
        }
    }
}
