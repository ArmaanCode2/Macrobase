package com.macrobase.app.feature.weight

import com.macrobase.app.core.designsystem.components.chartPickActions
import com.macrobase.app.core.designsystem.components.chartLeftPadding
import com.macrobase.app.feature.statistics.drawLineLabel
import com.macrobase.app.core.designsystem.components.scrubReachedNewPoint
import com.macrobase.app.core.designsystem.components.ScrubTickTravel
import com.macrobase.app.core.designsystem.components.ScrubTicks
import android.os.SystemClock
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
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
import com.macrobase.app.feature.statistics.chartBottomPadding
import com.macrobase.app.feature.statistics.chartTopPadding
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

/** Room left of the weight chart's plot, for the weights. */
private val WeightChartPaddingLeft: Dp = 40.dp

/** Room right of the weight chart's plot, so the last dot and the end of the trend are not cut. */
private val WeightChartPaddingRight: Dp = 16.dp

/**
 * Where each of [days] sits along a weight chart [width] wide, as the chart places its weigh-ins
 * by date ([WeightGraphHelper.calculatePointOffsets]): worked out from the layout, so a finger
 * finds them before anything is drawn. None before the chart has a width.
 */
internal fun weightPointXs(days: List<LocalDate>, width: Float, paddingLeft: Float, paddingRight: Float): List<Float> {
    if (days.isEmpty() || width <= 0f) return emptyList()
    val plotWidth = width - paddingLeft - paddingRight
    return days.map { paddingLeft + WeightGraphHelper.dateFraction(it, days.first(), days.last()) * plotWidth }
}

/**
 * [weightPointXs] for the days and width last asked for, worked out again only when either
 * changes: a finger asks on every move, and a year of daily weigh-ins is 365 positions each time.
 */
internal class WeightPointXsMemo(private val paddingLeft: Float, private val paddingRight: Float) {
    private var days: List<LocalDate>? = null
    private var width = Float.NaN
    private var xs: List<Float> = emptyList()

    /** Where each of [days] sits along a chart [width] wide; the same list while neither changes. */
    fun at(days: List<LocalDate>, width: Float): List<Float> {
        if (days !== this.days || width != this.width) {
            this.days = days
            this.width = width
            xs = weightPointXs(days, width, paddingLeft, paddingRight)
        }
        return xs
    }
}

/**
 * Whether the weight chart's dates name their year: on "1 year", "All time" and a custom range,
 * when any weigh-in drawn ([trend]) is in another year than [today]'s, a range whose weigh-ins are
 * all in a past year included. A month either side of New Year on the shorter ranges reads clearly
 * without it.
 */
internal fun weightChartNamesYears(interval: WeightTimeInterval, trend: List<WeightTrendPoint>, today: LocalDate): Boolean =
    (interval == WeightTimeInterval.ONE_YEAR || interval == WeightTimeInterval.ALL_TIME || interval == WeightTimeInterval.CUSTOM) &&
        trend.any { it.date.year != today.year }

/**
 * A date under the weight chart or in its tooltip: "13 Dec", or with [namesYears] "13 Dec 2025"
 * for a day in another year than [today]'s ([weightChartNamesYears]).
 */
internal fun weightChartDate(date: LocalDate, namesYears: Boolean, today: LocalDate): String =
    if (namesYears) AppDates.day(date, today) else AppDates.dayOnly(date)

/** How far along the chart a tap reaches: half a weigh-in's share of the plot, never under [minReach]. */
internal fun weightTapReach(points: Int, plotWidth: Float, minReach: Float): Float =
    maxOf(plotWidth / points.coerceAtLeast(1) / 2f, minReach)

/**
 * The weigh-in a tap at [tapX] picks: the nearest along the chart, by its x alone, within [reach];
 * null for a tap away from every weigh-in, which clears the pick. How high the tap lands does not
 * count, so a tap on the trend line over or under a weigh-in picks it, as on the calories chart.
 */
internal fun weightTapPick(tapX: Float, pointXs: List<Float>, reach: Float): Int? =
    WeightGraphHelper.findNearestPointIndex(Offset(tapX, 0f), pointXs.map { Offset(it, 0f) }, reach)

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

/**
 * The Pace tile's note: "a week" under a pace in kg or lb; "yet" under "Not clear" ([unclear]), so
 * the tile reads "Not clear yet"; nothing under "Steady" or no pace. A pace worked out over more
 * than 28 days ([windowDays], as the last 28 held too few weigh-ins) says so: "a week, over 6
 * weeks", or "over 6 weeks" alone under "Not clear".
 */
internal fun weightPaceNote(
    paceKgPerWeek: Double?,
    steady: Boolean = false,
    unclear: Boolean = false,
    windowDays: Long = WEIGHT_PACE_WINDOW_DAYS
): String {
    if (paceKgPerWeek == null) return ""
    val words = when {
        steady || abs(paceKgPerWeek) < WEIGHT_PACE_STEADY_KG -> ""
        unclear -> if (windowDays > WEIGHT_PACE_WINDOW_DAYS) "" else "yet"
        else -> "a week"
    }
    return listOf(words, weightPaceWeeksText(windowDays)).filter { it.isNotEmpty() }.joinToString(", ")
}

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

/**
 * A picked weigh-in's tooltip, a line each: the day, the weight, the trend on that day. With
 * [yearsBy], a day in another year than that day names its year ([weightChartNamesYears]).
 */
internal fun weightTooltipLines(point: WeightTrendPoint, isImperial: Boolean, yearsBy: LocalDate? = null): List<String> = listOf(
    if (yearsBy != null) AppDates.day(point.date, yearsBy) else AppDates.dayOnly(point.date),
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
        summary.pace?.let {
            // As the tile reads: "Not clear yet", or "Not clear over 6 weeks"
            val words = if (it.isUnclear && it.isWidened) "Not clear" else weightPaceText(it.kgPerWeek, isImperial, it.isSteady, it.isUnclear)
            parts += listOf(words, weightPaceWeeksText(it.windowDays)).filter { part -> part.isNotEmpty() }.joinToString(" ")
        }
    }
    summary.goalKg?.let { parts += "goal ${formatWeightValue(it, isImperial)}" }
    return parts.joinToString(", ")
}

/**
 * The weight tiles, the same on Stats and on the Weight screen: the trend weight at the range's end
 * with the last weigh-in under it, the trend's change over the range (green toward the goal weight,
 * red away from it) and the weekly pace of the last 28 days (or up to 12 weeks for a weigher with
 * too few weigh-ins in 28 days, which its note names); then the goal weight and the projected day,
 * when there are.
 */
@Composable
internal fun WeightSummaryTiles(summary: WeightSummary, isImperial: Boolean, modifier: Modifier = Modifier) {
    val change = summary.changeKg
    val changeColor = if (change != null) {
        weightChangeColor(weightChangeTone(summary.startKg, summary.currentKg, summary.goalKg, isImperial))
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
                value = pace?.let { weightPaceValue(it.kgPerWeek, isImperial, it.isSteady, it.isUnclear) } ?: "--",
                note = weightPaceNote(pace?.kgPerWeek, pace?.isSteady == true, pace?.isUnclear == true, pace?.windowDays ?: WEIGHT_PACE_WINDOW_DAYS),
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
            // Two lines at most: "a week, over 12 weeks" does not fit a third of the row
            Text(text = note, style = AppTypography.Caption, color = AppColors.TextMuted, maxLines = 2)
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
 * of view. With [namesYears] ([weightChartNamesYears]) the dates under the chart and in the tooltip
 * name another year than the summary's today. A finger picks with [chartScrub]:
 * - a tap picks the nearest weigh-in along the chart, by x, within half a weigh-in's share of the
 *   plot and at least 16 dp ([weightTapPick]), and keeps it; a tap away from every weigh-in clears
 *   it ([onPickDay] with null);
 * - a sideways drag moves the pick to the nearest weigh-in along the chart, with a light tick on
 *   a new one at most every 8 dp and 40 ms ([ScrubTicks]), and lifting keeps the last;
 * - an up or down drag picks nothing and scrolls the page.
 * A screen reader reads the chart in one line, and the picked weigh-in's tooltip after it.
 */
@Composable
internal fun WeightTrendChart(
    summary: WeightSummary,
    isImperial: Boolean,
    pickedDay: LocalDate?,
    onPickDay: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier,
    namesYears: Boolean = false
) {
    val shown = remember(summary, isImperial) { ShownWeights(summary, isImperial) }
    val yearsBy = if (namesYears) summary.today else null
    val axis = shown.scale.axis
    val textMeasurer = rememberTextMeasurer()
    val smallStyle = remember { ChartLabelStyle.copy(color = AppColors.TextSecondary) }
    val description = remember(summary, isImperial) { weightChartDescription(summary, isImperial) }
    val pick by rememberUpdatedState(onPickDay)
    val pickedNow by rememberUpdatedState(pickedDay)
    val haptics = rememberMbHaptics()
    // Worked out once per summary and pick, not on every recomposition
    val picked = remember(summary.trend, pickedDay) { summary.trend.indexOfFirst { it.date == pickedDay }.takeIf { it >= 0 } }
    val tooltip = picked?.let { weightTooltipLines(summary.trend[it], isImperial, yearsBy).joinToString(", ") }
    val density = LocalDensity.current
    val paddingLeftPx = with(density) { chartLeftPadding(WeightChartPaddingLeft, fontScale).toPx() }
    val paddingRightPx = with(density) { WeightChartPaddingRight.toPx() }
    val minTapReach = with(density) { 16.dp.toPx() }
    val ticks = remember(density) { ScrubTicks(with(density) { ScrubTickTravel.toPx() }) }
    // The chart's width as last laid out, and so where its weigh-ins are along it; not state, so
    // a new width does not recompose. The days are listed once per summary, and their places once
    // per days and width, however often a finger asks
    val chartWidth = remember { floatArrayOf(0f) }
    val days by rememberUpdatedState(remember(summary.trend) { summary.trend.map { it.date } })
    val xs = remember(paddingLeftPx, paddingRightPx) { WeightPointXsMemo(paddingLeftPx, paddingRightPx) }
    fun pointXs() = xs.at(days, chartWidth[0])

    Canvas(
        modifier = modifier
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .onSizeChanged { chartWidth[0] = it.width.toFloat() }
            .semantics {
                contentDescription = description
                if (tooltip != null) stateDescription = tooltip
                chartPickActions("weigh-in", summary.trend.size, picked) { pick(summary.trend[it].date) }
            }
            .chartScrub(
                pointXs = { pointXs() },
                onScrubEnd = { ticks.reset() },
                onTap = { tap ->
                    val placed = pointXs()
                    val reach = weightTapReach(placed.size, chartWidth[0] - paddingLeftPx - paddingRightPx, minTapReach)
                    pick(weightTapPick(tap.x, placed, reach)?.let { summary.trend.getOrNull(it)?.date })
                }
            ) { index ->
                val day = summary.trend.getOrNull(index)?.date
                // A tick for each weigh-in the finger reaches, none for the one already picked, and
                // on a dense chart one only every 8 dp and 40 ms
                if (scrubReachedNewPoint(pickedNow, day) && ticks.tickAt(pointXs().getOrElse(index) { 0f }, SystemClock.uptimeMillis())) {
                    haptics.tick()
                }
                pick(day)
            }
    ) {
        val width = size.width
        val height = size.height
        val paddingLeft = chartLeftPadding(WeightChartPaddingLeft, fontScale).toPx()
        val unitLabel = textMeasurer.measure(if (isImperial) "lb" else "kg", ChartLabelStyle)
        // Room above the top gridline for the unit and under the plot for the dates, from the
        // labels' own height (a date is as tall as the unit), so a larger font never runs them
        // into the plot or into the top gridline's weight, as on the calories chart
        val paddingTop = chartTopPadding(unitLabel.size.height.toFloat(), gap = 2.dp.toPx())
        val paddingBottom = chartBottomPadding(unitLabel.size.height.toFloat(), gap = 12.dp.toPx())
        val paddingRight = WeightChartPaddingRight.toPx()
        val plotHeight = height - paddingTop - paddingBottom
        val plotBottom = paddingTop + plotHeight

        // 1. The unit, then the gridlines with their weights, right-aligned left of the plot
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

        // 2. The goal weight, dashed; it is named at its left end once the lines are drawn (the
        // trend's end dot is at the right)
        val goal = shown.goal
        val goalY = if (shown.scale.showsGoal && goal != null) {
            paddingTop + plotHeight - ((goal - axis.min) / axis.range).toFloat() * plotHeight
        } else {
            null
        }
        if (goalY != null) {
            drawLine(
                color = AppColors.TextSecondary,
                start = Offset(paddingLeft, goalY),
                end = Offset(width - paddingRight, goalY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
            )
        }
        // "Goal" over a backing of the canvas colour, as the calories chart's labels are, so the
        // trend line, its area or a weigh-in under it never hides it
        fun drawGoalLabel() {
            if (goalY == null) return
            drawLineLabel(textMeasurer.measure("Goal", ChartLabelStyle), rightX = null, leftX = paddingLeft + 2.dp.toPx(), lineY = goalY)
        }

        if (shown.days.isEmpty()) {
            drawGoalLabel()
            return@Canvas
        }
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
        drawGoalLabel()

        // 4. The dates: up to 5, evenly spaced over the days shown, kept inside the canvas; with
        // their year where the range reaches into another one
        val firstDay = shown.days.first().date
        val lastDay = shown.days.last().date
        val plotWidth = width - paddingLeft - paddingRight
        weightAxisDates(firstDay, lastDay).forEach { day ->
            val label = textMeasurer.measure(weightChartDate(day, namesYears, summary.today), ChartLabelStyle)
            val x = paddingLeft + WeightGraphHelper.dateFraction(day, firstDay, lastDay) * plotWidth
            val maxLeft = (width - label.size.width).coerceAtLeast(0f)
            drawText(textLayoutResult = label, topLeft = Offset((x - label.size.width / 2f).coerceIn(0f, maxLeft), height - label.size.height))
        }

        // 5. The picked weigh-in: a hollow dot, and its day, weight and trend in a tooltip
        if (selected != null) {
            val at = dots[selected]
            if (dots.size > 1) drawChartHollowDot(at)
            val lines = weightTooltipLines(summary.trend[selected], isImperial, yearsBy)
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
