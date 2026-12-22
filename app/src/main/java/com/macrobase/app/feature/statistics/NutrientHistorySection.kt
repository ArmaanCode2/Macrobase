package com.macrobase.app.feature.statistics

import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.components.MbChipRow
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.domain.model.NutrientAverage
import com.macrobase.app.domain.model.SecondaryNutrient
import com.macrobase.app.domain.model.SecondaryNutrientHistory
import java.time.LocalDate
import java.util.Locale

/** A secondary nutrient's name, as the food detail page names it. */
internal fun secondaryNutrientLabel(nutrient: SecondaryNutrient): String = when (nutrient) {
    SecondaryNutrient.FIBER -> "Fiber"
    SecondaryNutrient.SUGAR -> "Sugar"
    SecondaryNutrient.SODIUM -> "Sodium"
    SecondaryNutrient.SATURATED_FAT -> "Saturated fat"
    SecondaryNutrient.TRANS_FAT -> "Trans fat"
    SecondaryNutrient.CHOLESTEROL -> "Cholesterol"
    SecondaryNutrient.POTASSIUM -> "Potassium"
    SecondaryNutrient.CALCIUM -> "Calcium"
    SecondaryNutrient.IRON -> "Iron"
}

/**
 * A nutrient amount's number: milligrams whole with a thousands separator ("2,300"); grams with
 * one decimal under 10 ("0.4", "0.0" for a stated zero) and whole from 10 ("18"), and iron as grams
 * are, since a day has only a few milligrams of it. Always rounded, never cut down.
 */
internal fun nutrientAmountNumber(value: Double, nutrient: SecondaryNutrient): String {
    // Rounded to a tenth before choosing, so 9.97 reads "10" as 10.0 does, not "10.0"
    val tenths = (value * 10.0).roundToInt() / 10.0
    val smallAmounts = nutrient.unit == "g" || nutrient == SecondaryNutrient.IRON
    return if (smallAmounts && tenths < 10.0) String.format(Locale.US, "%.1f", tenths) else statsWholeNumber(value)
}

/** A nutrient amount with its unit: "18 g", "2,300 mg". */
internal fun nutrientAmountText(value: Double, nutrient: SecondaryNutrient): String = "${nutrientAmountNumber(value, nutrient)} ${nutrient.unit}"

/** The big number: the average, or "-" when no counted day stated the nutrient. */
internal fun nutrientAverageNumber(average: NutrientAverage, nutrient: SecondaryNutrient): String =
    average.average?.let { nutrientAmountNumber(it, nutrient) } ?: "-"

/**
 * The muted line under the average: "from 5 of 7 days" when only some counted days stated it,
 * a sentence when none did, nothing when every one did.
 */
internal fun nutrientAverageNote(average: NutrientAverage, nutrient: SecondaryNutrient): String? = when {
    average.average == null -> "No food on these days stated its ${secondaryNutrientLabel(nutrient).lowercase(Locale.US)}."
    average.isPartial -> "from ${average.statedDays} of ${average.countedDays} days"
    else -> null
}

/** The small title over the chart: "Fiber per day", or "Fiber per day, a bar a week" over 30 and 90 days. */
internal fun nutrientChartTitle(nutrient: SecondaryNutrient, weekly: Boolean): String =
    "${secondaryNutrientLabel(nutrient)} per day" + if (weekly) ", a bar a week" else ""

/**
 * A nutrient's target line, if the user has one anywhere in the app. The app keeps none for these
 * nutrients (goals hold calories and the macro split only; the rank's thresholds are scoring rules,
 * not the user's targets), so there is no line, and none is made up.
 */
internal fun secondaryNutrientTarget(@Suppress("UNUSED_PARAMETER") nutrient: SecondaryNutrient): Double? = null

/** What a screen reader says for the chart: "Fiber per day, 30 days, average 18 g", or that no day stated it. */
internal fun nutrientChartDescription(nutrient: SecondaryNutrient, rangeLabel: String, average: NutrientAverage): String {
    val what = "${secondaryNutrientLabel(nutrient)} per day"
    val value = average.average ?: return "$what, $rangeLabel, not stated on any day"
    return "$what, $rangeLabel, average ${nutrientAmountText(value, nutrient)}"
}

/** The chart of [nutrient] over [history]'s counted days that stated it, a bar a day or a week. */
internal fun nutrientChart(history: SecondaryNutrientHistory, nutrient: SecondaryNutrient, request: AveragesSectionsRequest): StatsBarsChart {
    val values = history.days.mapNotNull { day -> nutrient.of(day)?.let { day.date to it } }.toMap()
    return statsBarsChart(request.from, request.to, values, statsSectionChartIsWeekly(request.interval), secondaryNutrientTarget(nutrient))
}

/**
 * Section 2, other nutrients over time: chips pick one of the secondary nutrients the diary keeps;
 * its average per counted day (over the days that stated it, saying so when that is only some, a
 * dash when none did), then a bar a day (7 days) or a week's average (30 and 90 days) of it.
 */
@Composable
internal fun NutrientHistorySection(
    history: SecondaryNutrientHistory,
    request: AveragesSectionsRequest,
    today: LocalDate,
    modifier: Modifier = Modifier
) {
    var chosenName by rememberSaveable { mutableStateOf(SecondaryNutrient.FIBER.name) }
    val nutrient = SecondaryNutrient.entries.firstOrNull { it.name == chosenName } ?: SecondaryNutrient.FIBER
    // The bar picked on the chart, by its first day; another range or nutrient clears it
    var pickedBar by rememberSaveable(request.range.toString(), nutrient.name) { mutableStateOf<Long?>(null) }
    val average = remember(history, nutrient) { history.average(nutrient) }
    val chart = remember(history, nutrient, request) { nutrientChart(history, nutrient, request) }

    Column(modifier = modifier) {
        StatsSectionHeading(text = "Other nutrients")
        Spacer(modifier = Modifier.height(10.dp))
        MbChipRow(modifier = Modifier.selectableGroup(), contentPadding = PaddingValues(0.dp)) {
            SecondaryNutrient.entries.forEach { option ->
                MbChip(
                    text = secondaryNutrientLabel(option),
                    selected = option == nutrient,
                    onClick = { chosenName = option.name }
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        MbPanel(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = nutrientAverageNumber(average, nutrient),
                    style = AppTypography.BigStat,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.alignByBaseline()
                )
                if (average.average != null) {
                    Text(
                        text = "${nutrient.unit} / day",
                        style = AppTypography.HeroUnit,
                        modifier = Modifier
                            .alignByBaseline()
                            .padding(start = 8.dp)
                    )
                }
            }
            nutrientAverageNote(average, nutrient)?.let { note ->
                Text(text = note, style = AppTypography.Caption, color = AppColors.TextMuted, modifier = Modifier.padding(top = 4.dp))
            }
            if (chart.bars.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(text = nutrientChartTitle(nutrient, chart.weekly), style = AppTypography.Caption, color = AppColors.TextSecondary)
                Spacer(modifier = Modifier.height(6.dp))
                StatsBarChart(
                    chart = chart,
                    color = AppColors.ChartLine,
                    unit = nutrient.unit,
                    valueText = { nutrientAmountText(it, nutrient) },
                    targetLabel = chart.target?.let { "Target ${nutrientAmountText(it, nutrient)}" },
                    description = nutrientChartDescription(nutrient, request.interval.label, average),
                    today = today,
                    pickedStart = pickedBar?.let(LocalDate::ofEpochDay),
                    onPick = { pickedBar = it?.toEpochDay() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                )
            }
        }
    }
}
