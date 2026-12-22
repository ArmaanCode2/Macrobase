package com.macrobase.app.feature.statistics

import com.macrobase.app.core.util.wholeNumber
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.domain.model.MealCalories
import com.macrobase.app.domain.model.MealCaloriesBreakdown
import com.macrobase.app.domain.model.MealGroup
import com.macrobase.app.domain.model.MealType

/** A meal group's name: the app's meal names, the three snacks together as "Snacks". */
internal fun mealGroupLabel(group: MealGroup): String = when (group) {
    MealGroup.BREAKFAST -> mealLabel(MealType.BREAKFAST)
    MealGroup.LUNCH -> mealLabel(MealType.LUNCH)
    MealGroup.DINNER -> mealLabel(MealType.DINNER)
    MealGroup.SNACKS -> "Snacks"
}

/**
 * A meal group's colour in the split bar and beside its row: the greens of the calories chart from
 * light to dark through the day, and the snacks grey, so none is taken for a macro's colour.
 */
internal fun mealGroupColor(group: MealGroup): Color = when (group) {
    MealGroup.BREAKFAST -> AppColors.AccentStrong
    MealGroup.LUNCH -> AppColors.ChartBarOn
    MealGroup.DINNER -> AppColors.ChartBarUnder
    MealGroup.SNACKS -> AppColors.TextSecondary
}

/** A meal's row: "650 kcal", the average a counted day ([MealCaloriesBreakdown.wholeCalories]), with a thousands separator. */
internal fun mealCaloriesText(kcal: Int): String = "${wholeNumber(kcal)} kcal"

/** The note under the heading: "Average a day over 12 logged days". */
internal fun mealCaloriesNote(countedDays: Int, finishedDaysOnly: Boolean): String =
    "Average a day over $countedDays ${if (finishedDaysOnly) "finished" else "logged"} ${if (countedDays == 1) "day" else "days"}"

/** What a screen reader says for the split bar: "Breakfast 25%, Lunch 35%, Dinner 30%, Snacks 10%". */
internal fun mealSplitDescription(breakdown: MealCaloriesBreakdown): String =
    breakdown.meals.joinToString(", ") { "${mealGroupLabel(it.group)} ${it.percent}%" }

/**
 * Section 1, calories by meal: the share of the counted days' calories each meal group takes, as
 * one stacked bar, then a row per group (breakfast, lunch, dinner, snacks, in the app's meal order)
 * with its average kcal a counted day and its percent. A group with no entries reads 0 kcal, 0%.
 */
@Composable
internal fun MealCaloriesSection(breakdown: MealCaloriesBreakdown, finishedDaysOnly: Boolean, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        StatsSectionHeading(text = "Calories by meal")
        Text(
            text = mealCaloriesNote(breakdown.countedDays, finishedDaysOnly),
            style = StatsNoteStyle,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        MbPanel(modifier = Modifier.fillMaxWidth()) {
            MealSplitBar(breakdown)
            Spacer(modifier = Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val kcal = breakdown.wholeCalories
                breakdown.meals.forEachIndexed { i, meal -> MealCaloriesRow(meal, kcal[i]) }
            }
        }
    }
}

/** The groups' shares side by side in one bar, with a gap between them as their greens are close. */
@Composable
private fun MealSplitBar(breakdown: MealCaloriesBreakdown) {
    val total = breakdown.averageTotal
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(CircleShape)
            .background(AppColors.BarTrack)
            .semantics { contentDescription = mealSplitDescription(breakdown) },
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (total > 0.0) {
            breakdown.meals.forEach { meal ->
                val share = (meal.averageCalories / total).toFloat()
                if (share > 0f) {
                    Box(modifier = Modifier.weight(share).fillMaxSize().background(mealGroupColor(meal.group)))
                }
            }
        }
    }
}

/** One group: its colour, its name, its average kcal a day and its percent. */
@Composable
private fun MealCaloriesRow(meal: MealCalories, kcal: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(mealGroupColor(meal.group)))
        Spacer(modifier = Modifier.width(AppSpacing.md))
        Text(text = mealGroupLabel(meal.group), style = AppTypography.Body2, color = AppColors.TextPrimary, modifier = Modifier.weight(1f))
        Text(text = mealCaloriesText(kcal), style = AppTypography.Body2, color = AppColors.TextSecondary)
        Text(
            text = "${meal.percent}%",
            style = AppTypography.Body2,
            color = AppColors.TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 48.dp)
        )
    }
}
