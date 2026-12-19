package com.macrobase.app.feature.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.chartScrub
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.core.designsystem.components.scrubReachedNewPoint
import com.macrobase.app.core.designsystem.components.tapPickByX
import com.macrobase.app.domain.model.HeatmapCellData
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.min

/** One weekday of the Patterns window: its counted days' average kcal against the average of their targets. */
data class WeekdayCalories(
    val weekday: DayOfWeek,
    /** The counted days of this weekday in the window. */
    val days: Int,
    /** Their average kcal; null without any. */
    val averageCalories: Double?,
    /** The average of their own calorie targets; null without any. */
    val averageTarget: Double?
) {
    /** The heatmap's category for the average against the target, as the calories chart colours a week; null without both. */
    val category: PerformanceCategory?
        get() {
            val average = averageCalories ?: return null
            val target = averageTarget ?: return null
            return CalendarPerformanceConfig.evaluatePerformance(average, target)
        }
}

/**
 * The Patterns window's weekdays, Monday to Sunday: for each, the average kcal of its counted days
 * and the average of their own targets. A day counts as the findings count it: calories logged on
 * it and, when [finishedDays] is given (the Finished days switch), marked done. A weekday with no
 * counted day has no average.
 */
internal fun weekdayCalorieAverages(cells: List<HeatmapCellData>, finishedDays: Set<LocalDate>?): List<WeekdayCalories> {
    val counted = cells.filter { it.caloriesLogged > 0.0 && (finishedDays == null || it.date in finishedDays) }
    val byWeekday = counted.groupBy { it.date.dayOfWeek }
    return DayOfWeek.entries.map { weekday ->
        val days = byWeekday[weekday].orEmpty()
        WeekdayCalories(
            weekday = weekday,
            days = days.size,
            averageCalories = days.map { it.caloriesLogged }.takeIf { it.isNotEmpty() }?.average(),
            averageTarget = days.map { it.dailyGoalCalories }.filter { it > 0.0 }.takeIf { it.isNotEmpty() }?.average()
        )
    }
}

/** The target line across the strip: the average target of every counted day, or null without one. */
internal fun weekdayStripTarget(weekdays: List<WeekdayCalories>): Double? {
    val withTarget = weekdays.filter { it.days > 0 && it.averageTarget != null }
    val days = withTarget.sumOf { it.days }
    if (days == 0) return null
    return withTarget.sumOf { (it.averageTarget ?: 0.0) * it.days } / days
}

/** How much higher than the tallest average or the target the strip reaches, so the top bar has room. */
internal const val WEEKDAY_STRIP_HEADROOM = 1.15

/** The kcal the strip's full height stands for. */
internal fun weekdayStripTop(weekdays: List<WeekdayCalories>, target: Double?): Double =
    maxOf(weekdays.maxOfOrNull { it.averageCalories ?: 0.0 } ?: 0.0, target ?: 0.0) * WEEKDAY_STRIP_HEADROOM

/** "Saturday". */
private fun weekdayName(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, Locale.US)

/** The short name under a column: "Mon". */
internal fun weekdayShortName(day: DayOfWeek): String = day.getDisplayName(TextStyle.SHORT, Locale.US)

/**
 * A picked weekday read out: "Saturday: 2,450 kcal on average over 4 days, target 2,000"; "Monday:
 * no logged days", or "no finished days" when only the days marked done count ([finishedDaysOnly]).
 */
internal fun weekdayReading(day: WeekdayCalories, finishedDaysOnly: Boolean = false): String {
    val average = day.averageCalories
        ?: return "${weekdayName(day.weekday)}: no ${if (finishedDaysOnly) "finished" else "logged"} days"
    val target = day.averageTarget?.let { ", target ${statsWholeNumber(it)}" } ?: ""
    return "${weekdayName(day.weekday)}: ${statsWholeNumber(average)} kcal on average over ${day.days} ${if (day.days == 1) "day" else "days"}$target"
}

/** The strip for a screen reader, in one line: "Average calories by weekday: Monday 1,950, ..., Sunday none; target 2,000". */
internal fun weekdayStripDescription(weekdays: List<WeekdayCalories>, target: Double?): String {
    val days = weekdays.joinToString(", ") { "${weekdayName(it.weekday)} ${it.averageCalories?.let(::statsWholeNumber) ?: "none"}" }
    return "Average calories by weekday: $days" + (target?.let { "; target ${statsWholeNumber(it)}" } ?: "")
}

/** The strip's line when no weekday is picked. */
internal const val WEEKDAY_STRIP_HINT = "Tap or drag along the days to read each one."

/**
 * Seven columns, Monday to Sunday: each weekday's average kcal over the Patterns window as a bar in
 * the calories chart's colour for its category against its own average target, with the target
 * dashed across. A finger picks a day as on the other charts ([chartScrub]): a tap on or near a
 * column, or a drag along them with a light tick on each new one; the picked day's numbers read
 * out under the strip ([weekdayReading]). A screen reader hears the seven averages in one line.
 */
@Composable
internal fun WeekdayStrip(weekdays: List<WeekdayCalories>, modifier: Modifier = Modifier, finishedDaysOnly: Boolean = false) {
    val target = remember(weekdays) { weekdayStripTarget(weekdays) }
    val top = remember(weekdays, target) { weekdayStripTop(weekdays, target) }
    val description = remember(weekdays, target) { weekdayStripDescription(weekdays, target) }
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    val pickedNow by rememberUpdatedState(picked)
    val reading = picked?.let { weekdays.getOrNull(it) }?.let { weekdayReading(it, finishedDaysOnly) }
    val textMeasurer = rememberTextMeasurer()
    val haptics = rememberMbHaptics()
    val minReach = with(LocalDensity.current) { 16.dp.toPx() }
    // The strip's width as last laid out, and so where its columns are; not state, so a new width does not recompose
    val width = remember { floatArrayOf(0f) }
    fun columnXs(): List<Float> = if (width[0] <= 0f) emptyList() else weekdays.indices.map { calorieSlotCenter(it, weekdays.size, 0f, width[0]) }

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .onSizeChanged { width[0] = it.width.toFloat() }
                .semantics {
                    contentDescription = description
                    if (reading != null) stateDescription = reading
                }
                .chartScrub(
                    pointXs = { columnXs() },
                    onTap = { tap -> picked = tapPickByX(tap.x, columnXs(), calorieTapReach(weekdays.size, width[0], minReach)) }
                ) { index ->
                    if (scrubReachedNewPoint(pickedNow, index)) haptics.tick()
                    picked = index
                }
        ) {
            val targetLabel = target?.let { textMeasurer.measure(calorieTargetLabel(it), ChartLabelStyle.copy(color = AppColors.TextSecondary)) }
            // Room over the bars for the target's label
            val plotTop = (targetLabel?.size?.height?.toFloat() ?: 0f) + 4.dp.toPx()
            val plotBottom = size.height - 1.dp.toPx()
            val plotHeight = plotBottom - plotTop
            fun yOf(kcal: Double) = plotBottom - calorieBarHeight(kcal, top, plotHeight)
            val barWidth = calorieBarWidth(weekdays.size, size.width, minWidth = 6.dp.toPx(), maxWidth = 28.dp.toPx())
            val xs = weekdays.indices.map { calorieSlotCenter(it, weekdays.size, 0f, size.width) }

            picked?.takeIf { it in xs.indices }?.let { drawChartGuide(xs[it], plotTop, plotBottom) }
            drawLine(AppColors.ChartGrid, Offset(0f, plotBottom), Offset(size.width, plotBottom), strokeWidth = 1.dp.toPx())
            weekdays.forEachIndexed { i, day ->
                val average = day.averageCalories ?: return@forEachIndexed
                val barTop = yOf(average)
                drawRoundRect(
                    color = calorieBarColor(day.category ?: PerformanceCategory.EMPTY_MISSED),
                    topLeft = Offset(xs[i] - barWidth / 2f, barTop),
                    size = Size(barWidth, plotBottom - barTop),
                    cornerRadius = CornerRadius(min(barWidth / 2f, 4.dp.toPx()))
                )
            }
            // The target, dashed over a dark edge so it shows across the bars, named at its left end
            if (target != null && targetLabel != null) {
                val y = yOf(target)
                val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                drawLine(AppColors.Background, Offset(0f, y), Offset(size.width, y), strokeWidth = 3.dp.toPx(), pathEffect = dashes)
                drawLine(AppColors.TextSecondary, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(), pathEffect = dashes)
                drawText(targetLabel, topLeft = Offset(0f, (y - 2.dp.toPx() - targetLabel.size.height).coerceAtLeast(0f)))
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            weekdays.forEachIndexed { i, day ->
                Text(
                    text = weekdayShortName(day.weekday),
                    style = AppTypography.Caption.copy(fontSize = 11.sp),
                    color = if (picked == i) AppColors.TextPrimary else AppColors.TextMuted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Text(
            text = reading ?: WEEKDAY_STRIP_HINT,
            style = AppTypography.Caption,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}
