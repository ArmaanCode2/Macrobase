package com.macrobase.app.feature.statistics

import com.macrobase.app.core.designsystem.AppSpacing
import androidx.compose.foundation.layout.Column
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbEmptyState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macrobase.app.core.config.PatternsConfig
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.PatternFinding
import com.macrobase.app.domain.model.PatternsReport
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** The Patterns view: what stands out in the 28 days up to yesterday. */
data class PatternsUiState(
    /** True when only the days marked "Done logging" count, as on the Averages view. */
    val finishedDaysOnly: Boolean = false,
    val report: PatternsReport? = null,
    val isLoading: Boolean = true,
    /** The switch as last set, ahead of the report for it. */
    val chosenFinishedDaysOnly: Boolean = finishedDaysOnly,
    /** The report is of the other setting than chosen: it shows dimmed until the new one arrives. */
    val isReloading: Boolean = false,
    /** Each weekday's average kcal over the same days the report counts, Monday to Sunday. */
    val weekdays: List<WeekdayCalories> = emptyList()
)

/** One finding as a plain sentence, such as "Saturdays run 22% above your average: 2,450 vs 2,010 kcal." */
internal fun patternText(finding: PatternFinding): String = when (finding) {
    is PatternFinding.LowProteinMeal ->
        "${mealLabel(finding.meal)} gives you the least protein: ${finding.averageGrams.roundToInt()} g on average " +
            "(${mealInSentence(finding.highestMeal)} ${finding.highestGrams.roundToInt()} g)."
    is PatternFinding.HighCalorieWeekday -> {
        val percent = ((finding.averageCalories / finding.overallCalories - 1.0) * 100.0).roundToInt()
        "${weekdays(finding.weekday)} run $percent% above your average: " +
            "${kcal(finding.averageCalories)} vs ${kcal(finding.overallCalories)} kcal."
    }
    is PatternFinding.SugarPeakWeekday -> "Sugar peaks on ${weekdays(finding.weekday)}."
    is PatternFinding.SodiumPeakMeal -> "Sodium peaks at ${mealInSentence(finding.meal)}."
}

/**
 * The numbers behind a finding, under its sentence: the two averages it compares and the days it
 * rests on, out of the days counted. "2,450 vs 2,010 kcal a day \u2022 4 Saturdays of 20 days";
 * "9 g vs 24 g protein on the days each meal was logged \u2022 breakfast on 12 of 20 days" (each
 * meal's protein is its average over the days it was logged, not over every day).
 */
internal fun patternNumbers(finding: PatternFinding, report: PatternsReport): String {
    val numbers = when (finding) {
        is PatternFinding.LowProteinMeal -> "${grams(finding.averageGrams)} vs ${grams(finding.highestGrams)} protein on the days each meal was logged"
        is PatternFinding.HighCalorieWeekday -> "${kcal(finding.averageCalories)} vs ${kcal(finding.overallCalories)} kcal a day"
        is PatternFinding.SugarPeakWeekday -> "${grams(finding.sugarPer1000Kcal)} vs ${grams(finding.overallPer1000Kcal)} sugar per 1,000 kcal"
        is PatternFinding.SodiumPeakMeal -> "${kcal(finding.sodiumPer1000Kcal)} mg vs ${kcal(finding.overallPer1000Kcal)} mg sodium per 1,000 kcal"
    }
    val days = when (finding) {
        is PatternFinding.LowProteinMeal -> mealDaysText(finding.meal, report.proteinDays, report)
        is PatternFinding.HighCalorieWeekday -> weekdayDaysText(finding.weekday, report)
        is PatternFinding.SugarPeakWeekday -> weekdayDaysText(finding.weekday, report)
        is PatternFinding.SodiumPeakMeal -> mealDaysText(finding.meal, report.mealDays, report)
    }
    return "$numbers \u2022 $days"
}

/** "4 Saturdays of 20 days", "1 Saturday of 20 days". */
private fun weekdayDaysText(day: DayOfWeek, report: PatternsReport): String {
    val count = report.weekdayDays[day] ?: 0
    val name = day.getDisplayName(TextStyle.FULL, Locale.US)
    return "$count ${if (count == 1) name else "${name}s"} of ${countedDaysText(report)}"
}

/** "breakfast on 12 of 20 days". */
private fun mealDaysText(meal: MealType, mealDays: Map<MealType, Int>, report: PatternsReport): String =
    "${mealInSentence(meal)} on ${mealDays[meal] ?: 0} of ${countedDaysText(report)}"

private fun countedDaysText(report: PatternsReport): String = "${report.countedDays} ${if (report.countedDays == 1) "day" else "days"}"

/** Whole grams: "9 g". */
private fun grams(value: Double): String = "${value.roundToInt()} g"

/** What the view says below the minimum: the days still to log, or to mark done in finished mode. */
internal fun patternsNeedMoreText(daysNeeded: Int, finishedDaysOnly: Boolean): String {
    val days = if (daysNeeded == 1) "1 more day" else "$daysNeeded more days"
    return if (finishedDaysOnly) {
        "Mark $days as done on Home to see your patterns."
    } else {
        "Log $days to see your patterns."
    }
}

/** A meal's name inside a sentence: "lunch", "late snack", but "AM snack" keeps its capitals. */
private fun mealInSentence(meal: MealType): String {
    val label = mealLabel(meal)
    return if (label.length > 1 && label[1].isLowerCase()) label.replaceFirstChar { it.lowercase() } else label
}

/** "Saturdays". */
private fun weekdays(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, Locale.US) + "s"

/** Whole calories with a thousands separator, as "2,450". */
private fun kcal(value: Double): String = String.format(Locale.US, "%,d", value.roundToInt())

/** Collects the patterns only while this view is on screen. */
@Composable
internal fun PatternsTabRoute(viewModel: StatisticsViewModel) {
    val state by viewModel.patterns.collectAsStateWithLifecycle()
    PatternsTab(state = state, onSetFinishedDaysOnly = viewModel::onSetFinishedDaysOnly)
}

/**
 * Patterns: the Logged days / Finished days chips (the Averages switch), then up to four findings,
 * or how many more days it needs, or that nothing stands out.
 */
@Composable
internal fun PatternsTab(state: PatternsUiState, onSetFinishedDaysOnly: (Boolean) -> Unit) {
    StatsPage(
        chips = {
            MbChip(
                text = "Logged days",
                selected = !state.chosenFinishedDaysOnly,
                onClick = { onSetFinishedDaysOnly(false) }
            )
            MbChip(
                text = "Finished days",
                selected = state.chosenFinishedDaysOnly,
                onClick = { onSetFinishedDaysOnly(true) }
            )
        },
        reloading = state.isReloading
    ) {
        val report = state.report
        when {
            state.isLoading || report == null -> StatsFirstLoad()
            // Finished days only: the sentence asks to mark days done on Home, and the button goes there
            report.daysNeeded > 0 -> statsEmptyAction(state.finishedDaysOnly).let { action ->
                MbEmptyState(
                    icon = Ph.ChartBar.light,
                    title = PATTERNS_EMPTY_TITLE,
                    text = patternsNeedMoreText(report.daysNeeded, state.finishedDaysOnly),
                    actionText = action.text,
                    onAction = LocalStatsActions.current.forEmptyState(action),
                    actionIcon = action.icon.regular
                )
            }
            report.findings.isEmpty() -> {
                StatsMessagePanel(text = "Nothing stands out in the last ${PatternsConfig.WINDOW_DAYS} days.")
                PatternsWeekdaysSection(weekdays = state.weekdays, finishedDaysOnly = state.finishedDaysOnly)
            }
            else -> {
                PatternsContent(report = report, finishedDaysOnly = state.finishedDaysOnly)
                PatternsWeekdaysSection(weekdays = state.weekdays, finishedDaysOnly = state.finishedDaysOnly)
            }
        }
    }
}

@Composable
private fun PatternsContent(report: PatternsReport, finishedDaysOnly: Boolean) {
    val dayKind = if (finishedDaysOnly) "finished" else "logged"
    StatsSectionHeading(text = "What stands out")
    Text(
        text = "From the ${PatternsConfig.WINDOW_DAYS} days up to yesterday: ${report.countedDays} $dayKind ${if (report.countedDays == 1) "day" else "days"}",
        style = StatsNoteStyle,
        color = AppColors.TextSecondary,
        modifier = Modifier.padding(top = 4.dp)
    )
    Spacer(modifier = Modifier.height(10.dp))

    MbPanel(modifier = Modifier.fillMaxWidth()) {
        report.findings.forEachIndexed { index, finding ->
            if (index > 0) {
                HorizontalDivider(color = AppColors.Divider, modifier = Modifier.padding(vertical = 12.dp))
            }
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .padding(top = 7.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(AppColors.Accent)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(text = patternText(finding), style = AppTypography.Body1, color = AppColors.TextPrimary)
                    // The numbers the sentence rests on
                    Text(
                        text = patternNumbers(finding, report),
                        style = AppTypography.Caption,
                        color = AppColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

/**
 * Each weekday's average kcal over the same window and days as the findings, against the target,
 * under them; nothing when no day counts.
 */
@Composable
private fun PatternsWeekdaysSection(weekdays: List<WeekdayCalories>, finishedDaysOnly: Boolean) {
    if (weekdays.none { it.days > 0 }) return
    Spacer(modifier = Modifier.height(AppSpacing.sectionGap))
    StatsSectionHeading(text = "Calories by weekday")
    Text(
        text = "Each weekday's average over the same days, against your target",
        style = StatsNoteStyle,
        color = AppColors.TextSecondary,
        modifier = Modifier.padding(top = 4.dp)
    )
    Spacer(modifier = Modifier.height(10.dp))
    MbPanel(modifier = Modifier.fillMaxWidth()) {
        WeekdayStrip(weekdays = weekdays, finishedDaysOnly = finishedDaysOnly)
    }
}
