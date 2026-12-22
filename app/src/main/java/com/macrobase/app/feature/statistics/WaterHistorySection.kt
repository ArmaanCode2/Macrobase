package com.macrobase.app.feature.statistics

import com.macrobase.app.core.util.AppDates
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.WaterHistory
import com.macrobase.app.feature.water.waterAmountNumber
import com.macrobase.app.feature.water.waterAmountText
import com.macrobase.app.feature.water.waterUnit
import java.time.LocalDate

/** The note under the heading while the switch counts finished days only: water is not tied to them. */
internal const val WATER_EVERY_DAY_NOTE = "Water counts every day of the range, not only finished days."

/** "Counted from 2 Dec, your first day with water": the range starts before any water was logged. Null when it does not. */
internal fun waterCountedFromText(history: WaterHistory, today: LocalDate): String? =
    history.countedFrom?.let { "Counted from ${AppDates.day(it, today)}, your first day with water." }

/** "Goal met on 3 of 7 days"; null without a water goal, or before any day counts. */
internal fun waterGoalMetText(history: WaterHistory, goalMl: Double): String? =
    if (goalMl <= 0.0 || history.days.isEmpty()) null else "Goal met on ${history.daysGoalMet(goalMl)} of ${history.days.size} ${if (history.days.size == 1) "day" else "days"}"

/** The small title over the chart: "Water per day", or "Water per day, a bar a week" over 30 and 90 days. */
internal fun waterChartTitle(weekly: Boolean): String = "Water per day" + if (weekly) ", a bar a week" else ""

/** What a screen reader says for the chart: "Water per day, 7 days, average 1,850 mL, goal 2,500 mL". */
internal fun waterChartDescription(history: WaterHistory, rangeLabel: String, goalMl: Double, isImperial: Boolean): String {
    val goal = if (goalMl > 0.0) ", goal ${waterAmountText(goalMl, isImperial)}" else ""
    return "Water per day, $rangeLabel, average ${waterAmountText(history.averageMl, isImperial)}$goal"
}

/**
 * The chart for [history] in the user's unit: a bar a day, or a week's average per calendar day
 * (days with no water counting as 0), against the goal line.
 */
internal fun waterChart(history: WaterHistory, request: AveragesSectionsRequest, goalMl: Double, isImperial: Boolean): StatsBarsChart {
    fun shown(ml: Double) = if (isImperial) UnitConversions.mlToFlOz(ml) else ml
    val values = history.days.associate { it.date to shown(it.totalMl) }
    return statsBarsChart(request.from, request.to, values, statsSectionChartIsWeekly(request.interval), goalMl.takeIf { it > 0.0 }?.let(::shown))
}

/**
 * Section 4, water: the average water a calendar day of the range (water is not tied to logged or
 * finished days, which a muted line says while the switch counts finished days), the days the
 * daily goal was met, and a bar a day (7 days) or a week (30 and 90) against the goal line, in mL
 * or fl oz as the Water screen shows them.
 */
@Composable
internal fun WaterHistorySection(
    history: WaterHistory,
    request: AveragesSectionsRequest,
    goalMl: Double,
    isImperial: Boolean,
    today: LocalDate,
    modifier: Modifier = Modifier
) {
    var pickedBar by rememberSaveable(request.range.toString()) { mutableStateOf<Long?>(null) }
    val chart = remember(history, request, goalMl, isImperial) { waterChart(history, request, goalMl, isImperial) }
    val anyWater = history.days.any { it.totalMl > 0.0 }

    Column(modifier = modifier) {
        StatsSectionHeading(text = "Water")
        if (request.finishedOnly) {
            Text(text = WATER_EVERY_DAY_NOTE, style = StatsNoteStyle, color = AppColors.TextMuted, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(modifier = Modifier.height(10.dp))
        MbPanel(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    // No day counted is no average, not an average of nothing
                    text = if (history.days.isEmpty()) "-" else waterAmountNumber(history.averageMl, isImperial),
                    style = AppTypography.BigStat,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.alignByBaseline()
                )
                Text(
                    text = "${waterUnit(isImperial)} / day",
                    style = AppTypography.HeroUnit,
                    modifier = Modifier
                        .alignByBaseline()
                        .padding(start = 8.dp)
                )
            }
            waterGoalMetText(history, goalMl)?.let { line ->
                Text(
                    text = "$line, goal ${waterAmountText(goalMl, isImperial)}",
                    style = AppTypography.Caption,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            waterCountedFromText(history, today)?.let { line ->
                Text(text = line, style = AppTypography.Caption, color = AppColors.TextMuted, modifier = Modifier.padding(top = 4.dp))
            }
            if (!anyWater) {
                Text(
                    text = "No water logged on these days.",
                    style = AppTypography.Caption,
                    color = AppColors.TextMuted,
                    modifier = Modifier.padding(top = 4.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(14.dp))
                Text(text = waterChartTitle(chart.weekly), style = AppTypography.Caption, color = AppColors.TextSecondary)
                Spacer(modifier = Modifier.height(6.dp))
                StatsBarChart(
                    chart = chart,
                    color = AppColors.WaterCyan,
                    unit = waterUnit(isImperial),
                    valueText = { "${statsWholeNumber(it)} ${waterUnit(isImperial)}" },
                    targetLabel = chart.target?.let { "Goal ${statsWholeNumber(it)}" },
                    description = waterChartDescription(history, request.interval.label, goalMl, isImperial),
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
