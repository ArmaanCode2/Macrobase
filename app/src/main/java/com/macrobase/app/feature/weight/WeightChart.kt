package com.macrobase.app.feature.weight

import com.macrobase.app.core.designsystem.components.scrubReachedNewPoint
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.core.designsystem.components.chartScrub
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.util.AppDates
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.statistics.ChartLabelStyle
import com.macrobase.app.feature.statistics.ChartTooltipStyle
import com.macrobase.app.feature.statistics.drawChartEndDot
import com.macrobase.app.feature.statistics.drawChartGuide
import com.macrobase.app.feature.statistics.drawChartHollowDot
import com.macrobase.app.feature.statistics.drawChartTooltipBox
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/**
 * How far past the weigh-ins' own axis a goal weight may sit and still be drawn, as a share of
 * that axis' span: the axis then grows to take it in. Further away, the goal shows only in the
 * line under the tiles, so a goal far off does not squash the weigh-ins into a flat band.
 */
internal const val WEIGHT_GOAL_AXIS_REACH = 0.15

/** The weight chart's side axis, and whether the goal weight is drawn on it. */
internal data class WeightChartScale(val axis: WeightAxis, val showsGoal: Boolean)

/**
 * The axis for weights from [lowest] to [highest] and a goal weight [goal], all in the unit shown.
 * A goal inside the axis is drawn on it; one within [WEIGHT_GOAL_AXIS_REACH] of the axis' span
 * beyond either end widens the axis to take it in; one further off, or none, is not drawn.
 */
internal fun weightChartScale(lowest: Double, highest: Double, goal: Double?): WeightChartScale {
    val axis = weightAxis(lowest, highest)
    if (goal == null || goal <= 0.0) return WeightChartScale(axis, showsGoal = false)
    if (goal >= axis.min && goal <= axis.max) return WeightChartScale(axis, showsGoal = true)
    val outside = if (goal < axis.min) axis.min - goal else goal - axis.max
    return if (outside <= axis.range * WEIGHT_GOAL_AXIS_REACH) {
        WeightChartScale(weightAxis(minOf(lowest, highest, goal), maxOf(lowest, highest, goal)), showsGoal = true)
    } else {
        WeightChartScale(axis, showsGoal = false)
    }
}

/** The Change tile's note: the change as a share of the start, "1.5%"; empty without one. */
internal fun weightChangePercentText(percent: Double?): String =
    percent?.let { "${String.format(Locale.US, "%.1f", abs(it))}%" } ?: ""

/** The Pace tile's note: "a week" under a pace in kg or lb; nothing under "Steady" or no pace. */
internal fun weightPaceNote(paceKgPerWeek: Double?, steady: Boolean = false): String =
    if (paceKgPerWeek == null || steady || abs(paceKgPerWeek) < WEIGHT_PACE_STEADY_KG) "" else "a week"

/**
 * The Trend tile's note: the last weigh-in up to the range's end, "Last 88.0 kg", so the scale's
 * own number sits next to the trend; empty without one.
 */
internal fun weightLastWeighInNote(summary: WeightSummary, isImperial: Boolean): String =
    summary.lastWeighInKg?.let { "Last ${formatWeightValue(it, isImperial)}" } ?: ""

/**
 * The line under the tiles: the goal weight, then the projected day when there is one, "Goal
 * 75.0 kg \u2022 At this pace: around 14 Mar". Null without a goal weight. The goal is always
 * named here, as the chart draws it only when it is near the weigh-ins.
 */
internal fun weightGoalLine(summary: WeightSummary, isImperial: Boolean): String? {
    val goal = summary.goalKg ?: return null
    val goalText = "Goal ${formatWeightValue(goal, isImperial)}"
    val projection = summary.projection ?: return goalText
    return "$goalText \u2022 ${weightProjectionText(projection, summary.today)}"
}

/** A picked weigh-in's tooltip, a line each: the day, the weight, the trend on that day. */
internal fun weightTooltipLines(point: WeightTrendPoint, isImperial: Boolean): List<String> = listOf(
    AppDates.dayOnly(point.date),
    formatWeightValue(point.weightKg, isImperial),
    "Trend ${formatWeightValue(point.trendKg, isImperial)}"
)

/**
 * What a screen reader says for the chart, in one line: "Weight, 12 weigh-ins from 3 Nov to 2 Dec,
 * trend 79.8 kg, -0.4 kg a week, goal 75.0 kg".
 */
internal fun weightChartDescription(summary: WeightSummary, isImperial: Boolean): String {
    val trend = summary.trend
    if (trend.isEmpty()) return "Weight, no weigh-ins"
    val parts = mutableListOf<String>()
    if (trend.size == 1) {
        parts += "Weight, 1 weigh-in on ${AppDates.day(trend.first().date, summary.today)}"
        parts += formatWeightValue(trend.first().weightKg, isImperial)
    } else {
        parts += "Weight, ${trend.size} weigh-ins from ${AppDates.day(trend.first().date, summary.today)} " +
            "to ${AppDates.day(trend.last().date, summary.today)}"
        parts += "trend ${formatWeightValue(summary.currentKg, isImperial)}"
        summary.pace?.let { parts += weightPaceText(it.kgPerWeek, isImperial, it.isSteady) }
    }
    summary.goalKg?.let { parts += "goal ${formatWeightValue(it, isImperial)}" }
    return parts.joinToString(", ")
}

/**
 * The weight tiles, the same on Stats and on the Weight screen: the trend weight at the range's end
 * with the last weigh-in under it, the trend's change over the range (green toward the goal weight,
 * red away from it) and the weekly pace of the last 28 days; then the goal weight and the projected
 * day, when there are.
 */
@Composable
internal fun WeightSummaryTiles(summary: WeightSummary, isImperial: Boolean, modifier: Modifier = Modifier) {
    val change = summary.changeKg
    val changeColor = if (change != null) {
        weightChangeColor(weightChangeTone(summary.startKg, summary.currentKg, summary.goalKg))
    } else {
        AppColors.TextSecondary
    }
    val pace = summary.pace
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WeightSummaryTile(
                label = "Trend",
                value = formatWeightValue(summary.currentKg, isImperial),
                note = weightLastWeighInNote(summary, isImperial),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            WeightSummaryTile(
                label = "Change",
                value = formatWeightDelta(change, isImperial),
                valueColor = changeColor,
                note = weightChangePercentText(summary.changePercent),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            WeightSummaryTile(
                label = "Pace",
                value = pace?.let { weightPaceValue(it.kgPerWeek, isImperial, it.isSteady) } ?: "--",
                note = weightPaceNote(pace?.kgPerWeek, pace?.isSteady == true),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        weightGoalLine(summary, isImperial)?.let { line ->
            Text(
                text = line,
                style = AppTypography.Body2,
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(top = 8.dp, start = 2.dp)
            )
        }
    }
}

/** One tile: a small panel with the label, the value and a note under it; read as one. */
@Composable
private fun WeightSummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = AppColors.TextPrimary,
    note: String = ""
) {
    MbPanel(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = AppShapes.CardSmall,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = label, style = AppTypography.Caption, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text = value, style = AppTypography.ValueMd, color = valueColor, maxLines = 1)
        if (note.isNotEmpty()) {
            Text(text = note, style = AppTypography.Caption, color = AppColors.TextMuted, maxLines = 1)
        }
    }
}

/** The weigh-ins and trend of [WeightSummary] in the unit shown, with the axis that fits them. */
private class ShownWeights(summary: WeightSummary, private val isImperial: Boolean) {
    private fun shown(kg: Double) = if (isImperial) UnitConversions.kgToLbs(kg) else kg

    val days: List<WeightEntry> = summary.trend.map { WeightEntry(date = it.date, weightKg = it.weightKg) }
    val weights: List<Double> = summary.trend.map { shown(it.weightKg) }
    val trends: List<Double> = summary.trend.map { shown(it.trendKg) }
    val goal: Double? = summary.goalKg?.let(::shown)
    val scale: WeightChartScale = run {
        val all = weights + trends
        weightChartScale(all.minOrNull() ?: 50.0, all.maxOrNull() ?: 100.0, goal)
    }
}

/**
 * The weight chart (design.txt C18), the same on Stats and on the Weight screen. Each weigh-in is a
 * dot, joined to the next by a thin line and placed by its date; the trend runs over them as a
 * smooth, brighter line with the area under it, ending in a dot ringed in the canvas colour. A goal
 * weight near the weigh-ins is a dashed line marked "Goal". One weigh-in is a single dot with its
 * weight. The unit and the weights label the side, up to five dates the bottom.
 *
 * [pickedDay] is the weigh-in shown in a tooltip (its day, weight and trend), with a dashed guide
 * and a hollow dot. The caller keeps it, keyed by the range, so it outlives the chart scrolling out
 * of view. A finger picks with [chartScrub]:
 * - a tap picks the weigh-in within 32 dp of it ([WeightGraphHelper.findNearestPointIndex]) and
 *   keeps it; a tap away from every weigh-in clears it ([onPickDay] with null);
 * - a sideways drag moves the pick to the nearest weigh-in along the chart, with a light tick on
 *   each new one, and lifting keeps the last;
 * - an up or down drag picks nothing and scrolls the page.
 * A screen reader reads the chart in one line, and the picked weigh-in's tooltip after it.
 */
@Composable
internal fun WeightTrendChart(
    summary: WeightSummary,
    isImperial: Boolean,
    pickedDay: LocalDate?,
    onPickDay: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier
) {
    val shown = remember(summary, isImperial) { ShownWeights(summary, isImperial) }
    val axis = shown.scale.axis
    val textMeasurer = rememberTextMeasurer()
    val smallStyle = remember { ChartLabelStyle.copy(color = AppColors.TextSecondary) }
    val description = remember(summary, isImperial) { weightChartDescription(summary, isImperial) }
    val pick by rememberUpdatedState(onPickDay)
    val pickedNow by rememberUpdatedState(pickedDay)
    val haptics = rememberMbHaptics()
    val picked = summary.trend.indexOfFirst { it.date == pickedDay }.takeIf { it >= 0 }
    val tooltip = picked?.let { weightTooltipLines(summary.trend[it], isImperial).joinToString(", ") }
    // Where the last draw put each weigh-in, for the finger; not state, so drawing does not recompose
    val pointOffsets = remember { mutableListOf<Offset>() }
    val tapReach = with(LocalDensity.current) { 32.dp.toPx() }

    Canvas(
        modifier = modifier
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .semantics {
                contentDescription = description
                if (tooltip != null) stateDescription = tooltip
            }
            .chartScrub(
                pointXs = { pointOffsets.map { it.x } },
                onTap = { tap ->
                    val index = WeightGraphHelper.findNearestPointIndex(tap, pointOffsets, tapReach)
                    pick(index?.let { summary.trend.getOrNull(it)?.date })
                }
            ) { index ->
                val day = summary.trend.getOrNull(index)?.date
                // A tick for each weigh-in the finger reaches, none for the one already picked
                if (scrubReachedNewPoint(pickedNow, day)) haptics.tick()
                pick(day)
            }
    ) {
        val width = size.width
        val height = size.height
        val paddingLeft = 40.dp.toPx()
        val paddingBottom = 24.dp.toPx()
        // Room above the top gridline for the unit
        val paddingTop = 22.dp.toPx()
        val paddingRight = 16.dp.toPx()
        val plotHeight = height - paddingTop - paddingBottom
        val plotBottom = paddingTop + plotHeight

        // 1. The unit, then the gridlines with their weights, right-aligned left of the plot
        val unitLabel = textMeasurer.measure(if (isImperial) "lb" else "kg", ChartLabelStyle)
        drawText(textLayoutResult = unitLabel, topLeft = Offset(paddingLeft - 8.dp.toPx() - unitLabel.size.width, 0f))
        val ySteps = axis.lines - 1
        for (i in 0..ySteps) {
            val yPos = paddingTop + plotHeight - (i.toFloat() / ySteps.toFloat()) * plotHeight
            drawLine(
                color = AppColors.ChartGrid,
                start = Offset(paddingLeft, yPos),
                end = Offset(width - paddingRight, yPos),
                strokeWidth = 1.dp.toPx()
            )
            val label = textMeasurer.measure(axis.label(i), ChartLabelStyle)
            drawText(textLayoutResult = label, topLeft = Offset(paddingLeft - 8.dp.toPx() - label.size.width, yPos - label.size.height / 2f))
        }

        // 2. The goal weight, dashed, named at its right end
        val goal = shown.goal
        if (shown.scale.showsGoal && goal != null) {
            val y = paddingTop + plotHeight - ((goal - axis.min) / axis.range).toFloat() * plotHeight
            drawLine(
                color = AppColors.TextSecondary,
                start = Offset(paddingLeft, y),
                end = Offset(width - paddingRight, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
            )
            val label = textMeasurer.measure("Goal", ChartLabelStyle)
            val above = y - 2.dp.toPx() - label.size.height
            drawText(label, topLeft = Offset(width - paddingRight - label.size.width, if (above >= 0f) above else y + 2.dp.toPx()))
        }

        if (shown.days.isEmpty()) return@Canvas
        fun offsets(values: List<Double>) = WeightGraphHelper.calculatePointOffsets(
            entries = shown.days,
            weights = values,
            minW = axis.min,
            rangeW = axis.range,
            width = width,
            height = height,
            paddingLeft = paddingLeft,
            paddingRight = paddingRight,
            paddingTop = paddingTop,
            paddingBottom = paddingBottom
        )
        val dots = offsets(shown.weights)
        val trendDots = offsets(shown.trends)
        pointOffsets.clear()
        pointOffsets.addAll(dots)
        val selected = picked?.takeIf { it in dots.indices }

        if (dots.size == 1) {
            // 3. One weigh-in: its dot and its weight above it
            drawChartEndDot(dots.first())
            val value = textMeasurer.measure(formatWeightValue(summary.trend.first().weightKg, isImperial), ChartTooltipStyle.copy(color = AppColors.TextPrimary))
            drawText(value, topLeft = Offset(dots.first().x - value.size.width / 2f, dots.first().y - 10.dp.toPx() - value.size.height))
        } else {
            // 3. The trend's area, the picked day's guide, the weigh-ins, then the trend line on top
            val trendPath = Path()
            val areaPath = Path()
            trendPath.moveTo(trendDots.first().x, trendDots.first().y)
            areaPath.moveTo(trendDots.first().x, plotBottom)
            areaPath.lineTo(trendDots.first().x, trendDots.first().y)
            for (i in 0 until trendDots.size - 1) {
                val p0 = trendDots[i]
                val p1 = trendDots[i + 1]
                val controlX = (p0.x + p1.x) / 2f
                trendPath.cubicTo(controlX, p0.y, controlX, p1.y, p1.x, p1.y)
                areaPath.cubicTo(controlX, p0.y, controlX, p1.y, p1.x, p1.y)
            }
            areaPath.lineTo(trendDots.last().x, plotBottom)
            areaPath.close()
            drawPath(path = areaPath, color = AppColors.ChartArea)

            if (selected != null) drawChartGuide(dots[selected].x, paddingTop, plotBottom)

            val weighInPath = Path()
            dots.forEachIndexed { i, dot -> if (i == 0) weighInPath.moveTo(dot.x, dot.y) else weighInPath.lineTo(dot.x, dot.y) }
            drawPath(path = weighInPath, color = AppColors.TextMuted, style = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round))
            dots.forEach { drawCircle(color = AppColors.TextSecondary, radius = 2.5.dp.toPx(), center = it) }

            drawPath(
                path = trendPath,
                color = AppColors.ChartLine,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawChartEndDot(trendDots.last())
        }

        // 4. The dates: up to 5, evenly spaced over the days shown, kept inside the canvas
        val firstDay = shown.days.first().date
        val lastDay = shown.days.last().date
        val plotWidth = width - paddingLeft - paddingRight
        weightAxisDates(firstDay, lastDay).forEach { day ->
            val label = textMeasurer.measure(AppDates.dayOnly(day), ChartLabelStyle)
            val x = paddingLeft + WeightGraphHelper.dateFraction(day, firstDay, lastDay) * plotWidth
            val maxLeft = (width - label.size.width).coerceAtLeast(0f)
            drawText(textLayoutResult = label, topLeft = Offset((x - label.size.width / 2f).coerceIn(0f, maxLeft), height - label.size.height))
        }

        // 5. The picked weigh-in: a hollow dot, and its day, weight and trend in a tooltip
        if (selected != null) {
            val at = dots[selected]
            if (dots.size > 1) drawChartHollowDot(at)
            val lines = weightTooltipLines(summary.trend[selected], isImperial)
            val layouts = listOf(
                textMeasurer.measure(lines[0], smallStyle),
                textMeasurer.measure(lines[1], ChartTooltipStyle),
                textMeasurer.measure(lines[2], smallStyle)
            )
            val padX = 10.dp.toPx()
            val padY = 6.dp.toPx()
            val bounds = WeightGraphHelper.calculateTooltipBounds(
                point = at,
                tooltipWidth = layouts.maxOf { it.size.width } + 2 * padX,
                tooltipHeight = layouts.sumOf { it.size.height }.toFloat() + 2 * padY,
                canvasWidth = width,
                canvasHeight = height,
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
