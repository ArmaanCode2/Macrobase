package com.macrobase.app.feature.statistics

import com.macrobase.app.core.designsystem.components.chartPickActions
import com.macrobase.app.core.designsystem.components.chartLeftPadding
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.components.ScrubTickTravel
import com.macrobase.app.core.designsystem.components.ScrubTicks
import com.macrobase.app.core.designsystem.components.chartScrub
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.core.designsystem.components.scrubReachedNewPoint
import com.macrobase.app.core.designsystem.components.tapPickByX
import com.macrobase.app.core.util.AppDates
import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.feature.weight.WeightGraphHelper
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One bar of a Stats section's chart (the other nutrients, water): a day's value, or over 30 and
 * 90 days a week's average of the days that have one. [slot] is its place along the chart.
 */
internal data class StatsBar(
    val slot: Int,
    /** The day, or the week's first day in the range. */
    val start: LocalDate,
    /** The day, or the week's last day in the range. */
    val end: LocalDate,
    val value: Double,
    /** The days the bar is of: 1 for a day; for a week, those with a value. */
    val days: Int
)

/** A section chart's side axis: from 0 up to [lines] gridlines, [step] apart. */
internal data class StatsBarAxis(val step: Double, val lines: Int) {
    val max: Double get() = step * lines
}

/** What a section chart draws for a range. */
internal data class StatsBarsChart(
    /** One bar a week (30 and 90 days) instead of one a day (7 days). */
    val weekly: Boolean,
    /** The places along the chart: the range's days, or its weeks. */
    val slots: Int,
    val bars: List<StatsBar>,
    /** The target or goal drawn as a dashed line; null draws none. */
    val target: Double?,
    val axis: StatsBarAxis,
    val from: LocalDate,
    val to: LocalDate
)

/** 7 days show a bar a day; 30 and 90 days a bar a week, as the brief's sections ask. */
internal fun statsSectionChartIsWeekly(interval: MacroInterval): Boolean = interval != MacroInterval.DAYS_7

/**
 * The axis for bars and a line up to [highest]: the smallest round step (1, 2, 2.5 or 5 times a
 * power of ten, so 0.25 g and 2,500 mL both work) that reaches it in at most 3 gridlines, and never
 * fewer than 2. Nothing above 0: a 2-line axis of 1.
 */
internal fun statsBarAxis(highest: Double): StatsBarAxis {
    if (highest <= 0.0 || highest.isNaN()) return StatsBarAxis(1.0, 2)
    val roughStep = highest / 3.0
    val power = 10.0.pow(floor(log10(roughStep)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * power }.first { ceil(highest / it - 1e-9) <= 3.0 }
    val lines = ceil(highest / step - 1e-9).roundToInt().coerceAtLeast(2)
    return StatsBarAxis(step, lines)
}

/**
 * A gridline's number: whole with a thousands separator ("2,500"), or with as many decimals as its
 * [step] needs ("0.25", "0.075"), up to three, so evenly spaced lines never read 0.03, 0.05, 0.08.
 */
internal fun statsAxisNumber(value: Double, step: Double = value): String {
    if (abs(value - value.roundToInt()) < 1e-6) return wholeNumber(value)
    val decimals = (1..2).firstOrNull { places -> (step * 10.0.pow(places)).let { abs(it - it.roundToInt()) < 1e-6 } } ?: 3
    return String.format(Locale.US, "%.${decimals}f", value).trimEnd('0').trimEnd('.')
}

/**
 * The bars for the days [from] to [to] with [values] (a day missing from it has no value, and no
 * bar): one a day, or with [weekly] one for each Sunday-to-Saturday week, the heatmap's weeks,
 * at the average of its days that have a value. A week with none keeps its place, with no bar.
 * Returns the bars and the number of places.
 */
internal fun statsBars(from: LocalDate, to: LocalDate, values: Map<LocalDate, Double>, weekly: Boolean): Pair<List<StatsBar>, Int> {
    val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
    if (!weekly) {
        val bars = days.mapIndexedNotNull { slot, day -> values[day]?.let { StatsBar(slot, day, day, it, 1) } }
        return bars to days.size
    }
    val weeks = days.groupBy { heatmapWeekStart(it) }.toSortedMap().values.toList()
    val bars = weeks.mapIndexedNotNull { slot, week ->
        val stated = week.mapNotNull { values[it] }
        if (stated.isEmpty()) null else StatsBar(slot, week.first(), week.last(), stated.average(), stated.size)
    }
    return bars to weeks.size
}

/**
 * The chart for the days [from] to [to] with [values] and an optional [target] line. One day logged
 * far over the rest is drawn clipped with a marker, instead of flattening every other bar, on an
 * axis sized as the calories chart's is ([calorieAxisCap]). Only ever one, a slip in logging: days
 * of a nutrient really do differ (three days of eggs in a week are no mistake), so when more than
 * one bar is over that axis, or with no [target] the one is under [LONE_OUTLIER_TIMES] times the
 * next, it reaches the tallest. Bars at 0 (a day with no water, a stated zero) are left out of the
 * sizing, so a range of mostly empty days does not shrink the axis under the days that have some.
 */
internal fun statsBarsChart(from: LocalDate, to: LocalDate, values: Map<LocalDate, Double>, weekly: Boolean, target: Double?): StatsBarsChart {
    val (bars, slots) = statsBars(from, to, values, weekly)
    val goal = target?.takeIf { it > 0.0 }
    val tallest = bars.maxOfOrNull { it.value } ?: 0.0
    val cap = calorieAxisCap(bars.map { it.value }.filter { it > 0.0 }, goal)?.takeIf { axis ->
        val next = bars.map { it.value }.sortedDescending().getOrNull(1) ?: 0.0
        bars.count { it.value > axis } == 1 && (goal != null || tallest >= LONE_OUTLIER_TIMES * next)
    }
    val highest = maxOf(cap?.let { min(tallest, it) } ?: tallest, goal ?: 0.0)
    return StatsBarsChart(weekly, slots, bars, goal, statsBarAxis(highest), from, to)
}

/** With no target, how many times the next bar one day must be to be drawn clipped: a slip in logging, not a rich day. */
private const val LONE_OUTLIER_TIMES = 20.0

/** A picked bar's tooltip, a line each: the day ("8 Dec") or the week ("Week of 6 Dec"), then its value ("18 g", "18 g a day"). */
internal fun statsBarTooltipLines(bar: StatsBar, weekly: Boolean, today: LocalDate, valueText: (Double) -> String): List<String> {
    val day = if (weekly) "Week of ${AppDates.day(bar.start, today)}" else AppDates.day(bar.start, today)
    return listOf(day, valueText(bar.value) + if (weekly) " a day" else "")
}

/** Where each bar of [chart] sits along a chart [width] wide; none before it has a width. */
internal fun statsBarXs(chart: StatsBarsChart, width: Float, paddingLeft: Float, paddingRight: Float): List<Float> {
    if (width <= 0f) return emptyList()
    val plotWidth = width - paddingLeft - paddingRight
    return chart.bars.map { calorieSlotCenter(it.slot, chart.slots, paddingLeft, plotWidth) }
}

/** Room left of a section chart's plot, for the axis numbers. */
private val StatsBarChartPaddingLeft = 34.dp

/** Room right of a section chart's plot. */
private val StatsBarChartPaddingRight = 2.dp

/**
 * A Stats section's bars, drawn as the calories chart draws its own (its slots, widths, axis room,
 * labels, guide, tooltip and clipped-bar marker): from 0 to a round maximum with 2 or 3 labelled
 * gridlines and [unit] over them, the bars in [color], the [StatsBarsChart.target] as a dashed line
 * labelled [targetLabel] at the right, the range's first and last days under its ends.
 *
 * The bar starting on [pickedStart] shows a dashed guide and a tooltip. A finger picks with
 * [chartScrub], as on the calories chart: a tap picks the bar within reach and keeps it, a tap away
 * from every bar clears it; a sideways drag moves the pick from bar to bar with a light tick, and an
 * up or down drag scrolls the page. A screen reader reads [description], then the picked bar.
 */
@Composable
internal fun StatsBarChart(
    chart: StatsBarsChart,
    color: Color,
    unit: String,
    valueText: (Double) -> String,
    targetLabel: String?,
    description: String,
    today: LocalDate,
    pickedStart: LocalDate?,
    onPick: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val pick by rememberUpdatedState(onPick)
    val pickedNow by rememberUpdatedState(pickedStart)
    val haptics = rememberMbHaptics()
    val picked = chart.bars.indexOfFirst { it.start == pickedStart }.takeIf { it >= 0 }
    val tooltip = picked?.let { statsBarTooltipLines(chart.bars[it], chart.weekly, today, valueText) }
    val density = LocalDensity.current
    val minReach = with(density) { 16.dp.toPx() }
    val paddingLeftPx = with(density) { chartLeftPadding(StatsBarChartPaddingLeft, fontScale).toPx() }
    val paddingRightPx = with(density) { StatsBarChartPaddingRight.toPx() }
    // The width as last laid out; not state, so a new width does not recompose
    val chartWidth = remember { floatArrayOf(0f) }
    val chartNow by rememberUpdatedState(chart)
    fun barXs() = statsBarXs(chartNow, chartWidth[0], paddingLeftPx, paddingRightPx)
    val ticks = remember(density) { ScrubTicks(with(density) { ScrubTickTravel.toPx() }) }

    Canvas(
        modifier = modifier
            .onSizeChanged { chartWidth[0] = it.width.toFloat() }
            .semantics {
                contentDescription = description
                if (tooltip != null) stateDescription = tooltip.joinToString(", ")
                chartPickActions(if (chart.weekly) "week" else "day", chart.bars.size, picked) { pick(chart.bars[it].start) }
            }
            .chartScrub(
                pointXs = { barXs() },
                onScrubEnd = { ticks.reset() },
                onTap = { tap ->
                    val reach = calorieTapReach(chartNow.slots, chartWidth[0] - paddingLeftPx - paddingRightPx, minReach)
                    pick(tapPickByX(tap.x, barXs(), reach)?.let { chartNow.bars.getOrNull(it)?.start })
                }
            ) { index ->
                val start = chart.bars.getOrNull(index)?.start
                if (scrubReachedNewPoint(pickedNow, start) && ticks.tickAt(barXs().getOrElse(index) { 0f }, SystemClock.uptimeMillis())) {
                    haptics.tick()
                }
                pick(start)
            }
    ) {
        val unitLabel = textMeasurer.measure(unit, ChartLabelStyle)
        val first = textMeasurer.measure(calorieAxisDateLabel(chart.from, chart.weekly, today), ChartLabelStyle)
        val last = textMeasurer.measure(calorieAxisDateLabel(chart.to, chart.weekly, today), ChartLabelStyle)
        val paddingLeft = chartLeftPadding(StatsBarChartPaddingLeft, fontScale).toPx()
        val paddingRight = StatsBarChartPaddingRight.toPx()
        val paddingTop = chartTopPadding(unitLabel.size.height.toFloat(), gap = 2.dp.toPx())
        val paddingBottom = chartBottomPadding(maxOf(first.size.height, last.size.height).toFloat(), gap = 6.dp.toPx())
        val plotWidth = size.width - paddingLeft - paddingRight
        val plotHeight = size.height - paddingTop - paddingBottom
        val plotBottom = paddingTop + plotHeight
        val plotRight = size.width - paddingRight
        fun yOf(value: Double) = plotBottom - calorieBarHeight(value, chart.axis.max, plotHeight)

        // 1. The unit, the base line, and the gridlines with their numbers, right-aligned left of the plot
        drawText(unitLabel, topLeft = Offset(paddingLeft - 6.dp.toPx() - unitLabel.size.width, 0f))
        drawLine(AppColors.ChartGrid, Offset(paddingLeft, plotBottom), Offset(plotRight, plotBottom), strokeWidth = 1.dp.toPx())
        for (line in 1..chart.axis.lines) {
            val y = yOf(chart.axis.step * line)
            drawLine(AppColors.ChartGrid, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = 1.dp.toPx())
            val label = textMeasurer.measure(statsAxisNumber(chart.axis.step * line, chart.axis.step), ChartLabelStyle)
            drawText(label, topLeft = Offset(paddingLeft - 6.dp.toPx() - label.size.width, y - label.size.height / 2f))
        }

        // 2. The picked bar's guide, then the bars; a bar above the axis drawn to the top with a marker
        val xs = statsBarXs(chart, size.width, paddingLeft, paddingRight)
        if (picked != null) drawChartGuide(xs[picked], paddingTop, plotBottom)
        val barWidth = calorieBarWidth(chart.slots, plotWidth, minWidth = 1.dp.toPx(), maxWidth = 14.dp.toPx())
        chart.bars.forEachIndexed { i, bar ->
            val x = xs[i]
            val top = yOf(bar.value)
            drawRoundRect(
                color = color,
                topLeft = Offset(x - barWidth / 2f, top),
                size = Size(barWidth, plotBottom - top),
                cornerRadius = CornerRadius(min(barWidth / 2f, 3.dp.toPx()))
            )
            if (calorieBarIsClipped(bar.value, chart.axis.max)) drawClippedBarMarker(x, top, barWidth, color)
        }

        // 3. The target, dashed over a dark edge so it shows across the bars, with its label at the right
        val target = chart.target
        if (target != null) {
            val y = yOf(target)
            val halo = 1.dp.toPx()
            val lineWidth = 1.dp.toPx()
            val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            drawLine(AppColors.Background, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = lineWidth + 2 * halo, pathEffect = dashes)
            drawLine(AppColors.TextSecondary, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = lineWidth, pathEffect = dashes)
            if (targetLabel != null) {
                val label = textMeasurer.measure(targetLabel, ChartLabelStyle.copy(color = AppColors.TextSecondary))
                drawLineLabel(label, rightX = plotRight, leftX = null, lineY = y)
            }
        }

        // 4. The range's first and last days under its ends
        drawText(first, topLeft = Offset(paddingLeft, size.height - first.size.height))
        drawText(last, topLeft = Offset(plotRight - last.size.width, size.height - last.size.height))

        // 5. The picked bar's tooltip, over its top
        if (picked != null && tooltip != null) {
            val smallStyle = ChartLabelStyle.copy(color = AppColors.TextSecondary)
            val layouts = tooltip.mapIndexed { i, line -> textMeasurer.measure(line, if (i == 1) ChartTooltipStyle else smallStyle) }
            val padX = 10.dp.toPx()
            val padY = 6.dp.toPx()
            val bounds = WeightGraphHelper.calculateTooltipBounds(
                point = Offset(xs[picked], yOf(chart.bars[picked].value)),
                tooltipWidth = layouts.maxOf { it.size.width } + 2 * padX,
                tooltipHeight = layouts.sumOf { it.size.height }.toFloat() + 2 * padY,
                canvasWidth = size.width,
                canvasHeight = size.height,
                marginPx = 4.dp.toPx()
            )
            drawChartTooltipBox(bounds)
            var lineTop = bounds.topY + padY
            val centerX = bounds.leftX + bounds.width / 2f
            layouts.forEach { layout ->
                drawText(layout, topLeft = Offset(centerX - layout.size.width / 2f, lineTop))
                lineTop += layout.size.height
            }
        }
    }
}
