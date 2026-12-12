package com.macrobase.app.feature.statistics

import com.macrobase.app.feature.weight.WeightGraphHelper
import com.macrobase.app.core.designsystem.components.tapPickByX
import com.macrobase.app.core.designsystem.components.scrubReachedNewPoint
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.core.designsystem.components.chartScrub
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.util.AppDates
import com.macrobase.app.domain.model.HeatmapCellData
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One bar of the calories chart: a logged day, or over the longer ranges a week's average of its
 * logged days. [slot] is its place along the chart, the day's or the week's index in the range.
 */
internal data class CalorieBar(
    val slot: Int,
    /** The day, or the week's first day in the range. */
    val start: LocalDate,
    /** The day, or the week's last day in the range. */
    val end: LocalDate,
    /** The day's kcal, or the week's average of its logged days. */
    val calories: Double,
    /** The day's goal, or the average goal of the week's logged days. */
    val goal: Double,
    /** The heatmap's category for the day, or for the week's average against its goal. */
    val category: PerformanceCategory,
    /** Today, or the week holding today: still being logged, so drawn outlined. */
    val inProgress: Boolean,
    val loggedDays: Int
)

/** The chart's side axis: from 0 up to [lines] gridlines, [step] kcal apart. */
internal data class CaloriesAxis(val step: Double, val lines: Int) {
    val max: Double get() = step * lines

    /** A gridline's kcal with a thousands separator: "2,000". */
    fun label(line: Int): String = statsWholeNumber(step * line)
}

/** What the calories chart draws for a range. */
internal data class CaloriesChart(
    /** One bar a week (6 months, 1 year) instead of one a day. */
    val weekly: Boolean,
    /** The places along the chart: the range's days, or its weeks. */
    val slots: Int,
    val bars: List<CalorieBar>,
    /** The latest day's goal, where the target line is drawn; null without one. */
    val target: Double?,
    /** The average of the logged days; null when none is logged. */
    val average: Double?,
    val axis: CaloriesAxis,
    val from: LocalDate,
    val to: LocalDate
)

/** "6 months" and "1 year" show one bar a week; "30 days" and "90 days" one a day. */
internal fun caloriesChartIsWeekly(interval: ConsistencyInterval): Boolean =
    interval == ConsistencyInterval.MONTHS_6 || interval == ConsistencyInterval.YEAR_1

/** The Sunday a week starts on, as the heatmap's columns do. */
internal fun heatmapWeekStart(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value % 7).toLong())

/**
 * A day that counts as logged: food logged on a day up to today, today included once it has some.
 * The consistency score counts the same days.
 */
private fun HeatmapCellData.isLoggedDay(): Boolean = isEligible && caloriesLogged > 0.0

/** One bar for each logged day of [cells], in the heatmap's colour for that day. Future and empty days have none. */
internal fun dailyCalorieBars(cells: List<HeatmapCellData>, today: LocalDate): List<CalorieBar> =
    cells.mapIndexedNotNull { slot, cell ->
        if (!cell.isLoggedDay()) {
            null
        } else {
            CalorieBar(
                slot = slot,
                start = cell.date,
                end = cell.date,
                calories = cell.caloriesLogged,
                goal = cell.dailyGoalCalories,
                category = cell.category,
                inProgress = cell.date == today,
                loggedDays = 1
            )
        }
    }

/**
 * One bar for each Sunday-to-Saturday week of [cells] with a logged day: the average of its logged
 * days, coloured as a heatmap day with that average against the average of their goals. A week
 * with no logged day has no bar but keeps its place.
 */
internal fun weeklyCalorieBars(cells: List<HeatmapCellData>, today: LocalDate): List<CalorieBar> =
    cells.groupBy { heatmapWeekStart(it.date) }
        .toSortedMap()
        .values
        .mapIndexedNotNull { slot, week ->
            val logged = week.filter { it.isLoggedDay() }
            if (logged.isEmpty()) return@mapIndexedNotNull null
            val average = logged.map { it.caloriesLogged }.average()
            val goal = logged.map { it.dailyGoalCalories }.average()
            CalorieBar(
                slot = slot,
                start = week.first().date,
                end = week.last().date,
                calories = average,
                goal = goal,
                category = CalendarPerformanceConfig.evaluatePerformance(average, goal),
                inProgress = week.any { it.date == today },
                loggedDays = logged.size
            )
        }

/** The average kcal of the logged days of [cells] (today too once it has food), or null when none is. */
internal fun calorieAverage(cells: List<HeatmapCellData>): Double? =
    cells.filter { it.isLoggedDay() }.map { it.caloriesLogged }.takeIf { it.isNotEmpty() }?.average()

/** The goal of the latest day of [cells] that is not still to come, or null without one. */
internal fun calorieTarget(cells: List<HeatmapCellData>): Double? =
    cells.lastOrNull { !it.isFuture }?.dailyGoalCalories?.takeIf { it > 0.0 }

/** Round steps for the kcal axis. */
private val CALORIE_AXIS_STEPS = listOf(100.0, 200.0, 250.0, 500.0, 1000.0, 2000.0, 2500.0, 5000.0, 10000.0)

/**
 * The axis for bars and lines up to [highest] kcal: the smallest round step that reaches it in at
 * most 3 gridlines, and never fewer than 2.
 */
internal fun caloriesAxis(highest: Double): CaloriesAxis {
    val top = highest.coerceAtLeast(0.0)
    for (step in CALORIE_AXIS_STEPS) {
        val lines = ceil(top / step).roundToInt()
        if (lines <= 3) return CaloriesAxis(step, lines.coerceAtLeast(2))
    }
    return CaloriesAxis(ceil(top / 3.0 / 10000.0) * 10000.0, 3)
}

/** A bar's height for [calories] on an axis up to [axisMax], over a plot [plotHeight] tall. */
internal fun calorieBarHeight(calories: Double, axisMax: Double, plotHeight: Float): Float =
    if (axisMax <= 0.0) 0f else ((calories / axisMax).coerceIn(0.0, 1.0) * plotHeight).toFloat()

/** The middle of [slot] of [slots] across a plot from [plotLeft], [plotWidth] wide. */
internal fun calorieSlotCenter(slot: Int, slots: Int, plotLeft: Float, plotWidth: Float): Float =
    plotLeft + (slot + 0.5f) / slots.coerceAtLeast(1) * plotWidth

/** A bar's width: two thirds of its slot, between [minWidth] and [maxWidth]. */
internal fun calorieBarWidth(slots: Int, plotWidth: Float, minWidth: Float, maxWidth: Float): Float =
    (plotWidth / slots.coerceAtLeast(1) * 2f / 3f).coerceIn(minWidth, maxWidth)

/** The chart for [cells], a range's heatmap days, one bar a day or a week. */
internal fun caloriesChart(cells: List<HeatmapCellData>, weekly: Boolean, today: LocalDate): CaloriesChart {
    val bars = if (weekly) weeklyCalorieBars(cells, today) else dailyCalorieBars(cells, today)
    val slots = if (weekly) cells.map { heatmapWeekStart(it.date) }.distinct().size else cells.size
    val target = calorieTarget(cells)
    val average = calorieAverage(cells)
    val highest = maxOf(bars.maxOfOrNull { it.calories } ?: 0.0, target ?: 0.0, average ?: 0.0)
    return CaloriesChart(
        weekly = weekly,
        slots = slots,
        bars = bars,
        target = target,
        average = average,
        axis = caloriesAxis(highest),
        from = cells.firstOrNull()?.date ?: today,
        to = cells.lastOrNull()?.date ?: today
    )
}

/** The small title over the chart. */
internal fun caloriesChartTitle(weekly: Boolean): String =
    if (weekly) "Calories per day, a bar a week" else "Calories per day"

/** The target line's label: "Target 2,000". */
internal fun calorieTargetLabel(target: Double): String = "Target ${statsWholeNumber(target)}"

/** The average line's label: "Avg 1,850". */
internal fun calorieAverageLabel(average: Double): String = "Avg ${statsWholeNumber(average)}"

/**
 * A picked bar's tooltip, a line each: the day ("8 Dec") or the week ("Week of 6 Dec"), its kcal
 * ("1,850 kcal", "500 kcal so far" for today, "1,850 kcal a day" for a week's average) and its
 * goal ("of 2,000"), left out without one.
 */
internal fun calorieTooltipLines(bar: CalorieBar, weekly: Boolean): List<String> {
    val day = if (weekly) "Week of ${AppDates.dayOnly(bar.start)}" else AppDates.dayOnly(bar.start)
    val kcal = "${statsWholeNumber(bar.calories)} kcal" + when {
        weekly -> " a day"
        bar.inProgress -> " so far"
        else -> ""
    }
    return listOfNotNull(day, kcal, bar.goal.takeIf { it > 0.0 }?.let { "of ${statsWholeNumber(it)}" })
}

/** How far from a bar a tap still picks it: half its slot, and never under [minReach]. */
internal fun calorieTapReach(slots: Int, plotWidth: Float, minReach: Float): Float =
    maxOf(plotWidth / slots.coerceAtLeast(1) / 2f, minReach)

/**
 * What a screen reader says for the chart, in one line: "Calories per day, 30 days, average 1,850
 * of 2,000", or "Calories per day by week, 1 year, ..." for the weekly bars.
 */
internal fun caloriesChartDescription(chart: CaloriesChart, rangeLabel: String): String {
    val what = if (chart.weekly) "Calories per day by week" else "Calories per day"
    val average = chart.average ?: return "$what, $rangeLabel, nothing logged"
    val target = chart.target?.let { " of ${statsWholeNumber(it)}" } ?: ""
    return "$what, $rangeLabel, average ${statsWholeNumber(average)}$target"
}

/**
 * The calories chart of the Consistency view for [cells], with its small title; nothing when no day
 * of the range is logged (the heatmap under it already says so). [pickedStart] is the first day of
 * the picked bar, kept by the caller for the range.
 */
@Composable
internal fun CaloriesChartSection(
    cells: List<HeatmapCellData>,
    interval: ConsistencyInterval,
    today: LocalDate,
    pickedStart: LocalDate?,
    onPick: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier
) {
    val chart = remember(cells, interval, today) { caloriesChart(cells, caloriesChartIsWeekly(interval), today) }
    if (chart.bars.isEmpty()) return
    Column(modifier = modifier) {
        Text(text = caloriesChartTitle(chart.weekly), style = AppTypography.Caption, color = AppColors.TextSecondary)
        Spacer(modifier = Modifier.height(6.dp))
        CaloriesPerDayChart(
            chart = chart,
            rangeLabel = interval.label,
            pickedStart = pickedStart,
            onPick = onPick,
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
        )
    }
}

/**
 * Calories per day as bars, from 0 to a round maximum with 2 or 3 labelled gridlines. Each bar is
 * coloured as its heatmap day; today's (or this week's) is outlined, as it is still being logged.
 * The day's target is a dashed line and the average a solid one, each with its label, at opposite
 * ends so the two never overlap. The first and last days of the range sit under the ends.
 *
 * The bar starting on [pickedStart] shows a dashed guide and a tooltip: its day, its kcal and its
 * goal. A finger picks with [chartScrub]: a tap picks the bar within reach ([calorieTapReach]) and
 * keeps it, a tap away from every bar clears it; a sideways drag moves the pick from bar to bar
 * with a light tick on each, and lifting keeps the last; an up or down drag scrolls the page.
 * A screen reader reads the chart in one line, and the picked bar's tooltip after it.
 */
@Composable
private fun CaloriesPerDayChart(
    chart: CaloriesChart,
    rangeLabel: String,
    pickedStart: LocalDate?,
    onPick: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val description = remember(chart, rangeLabel) { caloriesChartDescription(chart, rangeLabel) }
    val pick by rememberUpdatedState(onPick)
    val pickedNow by rememberUpdatedState(pickedStart)
    val haptics = rememberMbHaptics()
    val picked = chart.bars.indexOfFirst { it.start == pickedStart }.takeIf { it >= 0 }
    val tooltip = picked?.let { calorieTooltipLines(chart.bars[it], chart.weekly) }
    // Where the last draw put each bar and how far a tap reaches; not state, so drawing does not recompose
    val barXs = remember { mutableListOf<Float>() }
    val tapReach = remember { floatArrayOf(0f) }
    val minReach = with(LocalDensity.current) { 16.dp.toPx() }

    Canvas(
        modifier = modifier
            .semantics {
                contentDescription = description
                if (tooltip != null) stateDescription = tooltip.joinToString(", ")
            }
            .chartScrub(
                pointXs = { barXs.toList() },
                onTap = { tap -> pick(tapPickByX(tap.x, barXs, tapReach[0])?.let { chart.bars.getOrNull(it)?.start }) }
            ) { index ->
                val start = chart.bars.getOrNull(index)?.start
                // A tick for each bar the finger reaches, none for the one already picked
                if (scrubReachedNewPoint(pickedNow, start)) haptics.tick()
                pick(start)
            }
    ) {
        val paddingLeft = 34.dp.toPx()
        val paddingRight = 2.dp.toPx()
        // Room above the top gridline for the unit, and under the bars for the dates
        val paddingTop = 16.dp.toPx()
        val paddingBottom = 18.dp.toPx()
        val plotWidth = size.width - paddingLeft - paddingRight
        val plotHeight = size.height - paddingTop - paddingBottom
        val plotBottom = paddingTop + plotHeight
        val plotRight = size.width - paddingRight
        fun yOf(kcal: Double) = plotBottom - calorieBarHeight(kcal, chart.axis.max, plotHeight)

        // 1. The unit, the base line, and the gridlines with their kcal, right-aligned left of the plot
        val unit = textMeasurer.measure("kcal", ChartLabelStyle)
        drawText(unit, topLeft = Offset(paddingLeft - 6.dp.toPx() - unit.size.width, 0f))
        drawLine(AppColors.ChartGrid, Offset(paddingLeft, plotBottom), Offset(plotRight, plotBottom), strokeWidth = 1.dp.toPx())
        for (line in 1..chart.axis.lines) {
            val y = yOf(chart.axis.step * line)
            drawLine(AppColors.ChartGrid, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = 1.dp.toPx())
            val label = textMeasurer.measure(chart.axis.label(line), ChartLabelStyle)
            drawText(label, topLeft = Offset(paddingLeft - 6.dp.toPx() - label.size.width, y - label.size.height / 2f))
        }

        // 2. The picked bar's guide, then the bars in the heatmap's colours; the day still being
        // logged only outlined
        val xs = chart.bars.map { calorieSlotCenter(it.slot, chart.slots, paddingLeft, plotWidth) }
        barXs.clear()
        barXs.addAll(xs)
        tapReach[0] = calorieTapReach(chart.slots, plotWidth, minReach)
        if (picked != null) drawChartGuide(xs[picked], paddingTop, plotBottom)
        val barWidth = calorieBarWidth(chart.slots, plotWidth, minWidth = 1.dp.toPx(), maxWidth = 14.dp.toPx())
        chart.bars.forEachIndexed { i, bar ->
            val x = xs[i]
            val top = yOf(bar.calories)
            val color = CalendarPerformanceConfig.getColorForCategory(bar.category)
            if (bar.inProgress) {
                val stroke = min(1.5.dp.toPx(), barWidth / 4f)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x - barWidth / 2f + stroke / 2f, top + stroke / 2f),
                    size = Size(barWidth - stroke, (plotBottom - top - stroke).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(min(barWidth / 2f, 3.dp.toPx())),
                    style = Stroke(width = stroke)
                )
            } else {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x - barWidth / 2f, top),
                    size = Size(barWidth, plotBottom - top),
                    cornerRadius = CornerRadius(min(barWidth / 2f, 3.dp.toPx()))
                )
            }
        }

        // 3. The target, dashed and named at the right end; the average, solid and named at the left
        chart.target?.let { target ->
            val y = yOf(target)
            drawLine(
                color = AppColors.TextSecondary,
                start = Offset(paddingLeft, y),
                end = Offset(plotRight, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            )
            val label = textMeasurer.measure(calorieTargetLabel(target), ChartLabelStyle.copy(color = AppColors.TextSecondary))
            drawLineLabel(label, rightX = plotRight, leftX = null, lineY = y)
        }
        chart.average?.let { average ->
            val y = yOf(average)
            drawLine(AppColors.ChartLine, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = 1.dp.toPx())
            val label = textMeasurer.measure(calorieAverageLabel(average), ChartLabelStyle.copy(color = AppColors.ChartLine))
            drawLineLabel(label, rightX = null, leftX = paddingLeft + 2.dp.toPx(), lineY = y)
        }

        // 4. The range's first and last days under its ends
        val first = textMeasurer.measure(AppDates.dayOnly(chart.from), ChartLabelStyle)
        drawText(first, topLeft = Offset(paddingLeft, size.height - first.size.height))
        val last = textMeasurer.measure(AppDates.dayOnly(chart.to), ChartLabelStyle)
        drawText(last, topLeft = Offset(plotRight - last.size.width, size.height - last.size.height))

        // 5. The picked bar's tooltip, over its top
        if (picked != null && tooltip != null) {
            val smallStyle = ChartLabelStyle.copy(color = AppColors.TextSecondary)
            val layouts = tooltip.mapIndexed { i, line -> textMeasurer.measure(line, if (i == 1) ChartTooltipStyle else smallStyle) }
            val padX = 10.dp.toPx()
            val padY = 6.dp.toPx()
            val bounds = WeightGraphHelper.calculateTooltipBounds(
                point = Offset(xs[picked], yOf(chart.bars[picked].calories)),
                tooltipWidth = layouts.maxOf { it.size.width } + 2 * padX,
                tooltipHeight = layouts.sumOf { it.size.height }.toFloat() + 2 * padY,
                canvasWidth = size.width,
                canvasHeight = size.height,
                marginPx = 4.dp.toPx()
            )
            drawChartTooltipBox(bounds)
            var top = bounds.topY + padY
            val centerX = bounds.leftX + bounds.width / 2f
            layouts.forEach { layout ->
                drawText(layout, topLeft = Offset(centerX - layout.size.width / 2f, top))
                top += layout.size.height
            }
        }
    }
}

/**
 * A line's label just above it, on a backing of the canvas colour so a bar under it does not hide
 * it; below the line when there is no room above. Placed from [leftX], or ending at [rightX].
 */
private fun DrawScope.drawLineLabel(label: TextLayoutResult, rightX: Float?, leftX: Float?, lineY: Float) {
    val gap = 2.dp.toPx()
    val pad = 2.dp.toPx()
    val x = leftX ?: ((rightX ?: 0f) - label.size.width - pad)
    val above = lineY - gap - label.size.height
    val y = if (above >= 0f) above else lineY + gap
    drawRect(
        color = AppColors.Background.copy(alpha = 0.7f),
        topLeft = Offset(x - pad, y),
        size = Size(label.size.width + 2 * pad, label.size.height.toFloat())
    )
    drawText(label, topLeft = Offset(x, y))
}
