package com.macrobase.app.feature.statistics

import com.macrobase.app.core.designsystem.components.chartPickActions
import com.macrobase.app.core.designsystem.components.chartLeftPadding
import com.macrobase.app.feature.weight.WeightGraphHelper
import com.macrobase.app.core.designsystem.components.tapPickByX
import com.macrobase.app.core.designsystem.components.scrubReachedNewPoint
import com.macrobase.app.core.designsystem.components.ScrubTickTravel
import com.macrobase.app.core.designsystem.components.ScrubTicks
import android.os.SystemClock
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.util.AppDates
import com.macrobase.app.domain.model.HeatmapCellData
import java.time.LocalDate
import kotlin.math.abs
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
    /**
     * The day's kcal, or the week's average of its logged days that have ended; for a week whose
     * only logged day is today, today's kcal so far.
     */
    val calories: Double,
    /** The day's goal, or the average goal of the days the week's average is of. */
    val goal: Double,
    /** The heatmap's category for the day, or for the week's average against its goal. */
    val category: PerformanceCategory,
    /** Today, or the week holding today: still being logged, so drawn lighter inside an outline. */
    val inProgress: Boolean,
    /** The days behind the bar: 1 for a day; for a week, its logged days that have ended. */
    val loggedDays: Int
)

/** The chart's side axis: from 0 up to [lines] gridlines, [step] kcal apart. */
internal data class CaloriesAxis(val step: Double, val lines: Int) {
    val max: Double get() = step * lines

    /** A gridline's kcal with a thousands separator: "2,000". */
    fun label(line: Int): String = statsWholeNumber(step * line)
}

/**
 * A run of the chart's places that share one goal, from [fromSlot] up to, not including,
 * [toSlot]: a piece of the target line.
 */
internal data class CalorieTargetStep(val fromSlot: Int, val toSlot: Int, val goal: Double)

/** What the calories chart draws for a range. */
internal data class CaloriesChart(
    /** One bar a week (6 months, 1 year) instead of one a day. */
    val weekly: Boolean,
    /** The places along the chart: the range's days, or its weeks. */
    val slots: Int,
    val bars: List<CalorieBar>,
    /** The latest day's goal; null without one, and then no target line is drawn. */
    val target: Double?,
    /** The average of the logged days that have ended (today left out); null when none is logged. */
    val average: Double?,
    val axis: CaloriesAxis,
    val from: LocalDate,
    val to: LocalDate,
    /**
     * The target line: one step when the goal stayed the same over the range, a step for each
     * goal when it changed, so each bar sits against the goal it is coloured by.
     */
    val targetSteps: List<CalorieTargetStep> = emptyList()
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

/** A logged day that has ended: today's total is only partial, so averages leave it out. */
private fun HeatmapCellData.isFinishedLoggedDay(today: LocalDate): Boolean = isLoggedDay() && date != today

/** One bar for each logged day of [cells], in the heatmap's category for that day. Future and empty days have none. */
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

/** The range's weeks, Sunday to Saturday as the heatmap's columns, oldest first. */
private fun weeksOf(cells: List<HeatmapCellData>): Collection<List<HeatmapCellData>> =
    cells.groupBy { heatmapWeekStart(it.date) }.toSortedMap().values

/**
 * The bar of one week, or null when it has no logged day: the average of its logged days that have
 * ended, coloured as a heatmap day with that average against the average of their goals. Today's
 * partial total counts in neither. A week whose only logged day is today shows today so far.
 */
private fun weekBar(slot: Int, week: List<HeatmapCellData>, today: LocalDate): CalorieBar? {
    val finished = week.filter { it.isFinishedLoggedDay(today) }
    val inProgress = week.any { it.date == today }
    if (finished.isEmpty()) {
        val todayCell = week.firstOrNull { it.date == today && it.isLoggedDay() } ?: return null
        return CalorieBar(
            slot = slot,
            start = week.first().date,
            end = week.last().date,
            calories = todayCell.caloriesLogged,
            goal = todayCell.dailyGoalCalories,
            category = todayCell.category,
            inProgress = true,
            loggedDays = 0
        )
    }
    val average = finished.map { it.caloriesLogged }.average()
    val goal = finished.map { it.dailyGoalCalories }.average()
    return CalorieBar(
        slot = slot,
        start = week.first().date,
        end = week.last().date,
        calories = average,
        goal = goal,
        category = CalendarPerformanceConfig.evaluatePerformance(average, goal),
        inProgress = inProgress,
        loggedDays = finished.size
    )
}

/**
 * One bar for each Sunday-to-Saturday week of [cells] with a logged day: the average of its logged
 * days that have ended, coloured as a heatmap day with that average against the average of their
 * goals (see [weekBar]). A week with no logged day has no bar but keeps its place.
 */
internal fun weeklyCalorieBars(cells: List<HeatmapCellData>, today: LocalDate): List<CalorieBar> =
    weeksOf(cells).mapIndexedNotNull { slot, week -> weekBar(slot, week, today) }

/**
 * The average kcal of the logged days of [cells] that have ended, or null when none is. Today is
 * left out, as the Averages view leaves it out: a half-eaten day would pull the line down.
 */
internal fun calorieAverage(cells: List<HeatmapCellData>, today: LocalDate): Double? =
    cells.filter { it.isFinishedLoggedDay(today) }.map { it.caloriesLogged }.takeIf { it.isNotEmpty() }?.average()

/** The goal of the latest day of [cells] that is not still to come, or null without one. */
internal fun calorieTarget(cells: List<HeatmapCellData>): Double? =
    cells.lastOrNull { !it.isFuture }?.dailyGoalCalories?.takeIf { it > 0.0 }

/**
 * The goal of each of the chart's places: a day's own goal, or for a week the goal its bar is
 * judged against (the average of the days its bar is of), or else the average goal of its days so
 * far. A place without one, a day still to come say, takes the goal of the place before it (the
 * first ones that of the first place with one). All null when no day has a goal.
 */
internal fun calorieSlotGoals(cells: List<HeatmapCellData>, weekly: Boolean, today: LocalDate): List<Double?> {
    val raw: List<Double?> = if (!weekly) {
        cells.map { cell -> cell.dailyGoalCalories.takeIf { !cell.isFuture && it > 0.0 } }
    } else {
        weeksOf(cells).mapIndexed { slot, week ->
            weekBar(slot, week, today)?.goal?.takeIf { it > 0.0 }
                ?: week.filter { !it.isFuture && it.dailyGoalCalories > 0.0 }
                    .map { it.dailyGoalCalories }
                    .takeIf { it.isNotEmpty() }
                    ?.average()
        }
    }
    var carried: Double = raw.firstOrNull { it != null } ?: return raw.map { null }
    return raw.map { goal ->
        if (goal != null) carried = goal
        carried
    }
}

/**
 * The target line in steps: one run of places for each goal in turn ([calorieSlotGoals]). One step
 * over every place when the goal did not change within the range.
 */
internal fun calorieTargetSteps(cells: List<HeatmapCellData>, weekly: Boolean, today: LocalDate): List<CalorieTargetStep> {
    val steps = mutableListOf<CalorieTargetStep>()
    calorieSlotGoals(cells, weekly, today).forEachIndexed { slot, goal ->
        if (goal == null) return@forEachIndexed
        val last = steps.lastOrNull()
        // Under half a kcal apart is the same goal, an average that did not come out exact
        if (last != null && last.toSlot == slot && abs(last.goal - goal) < 0.5) {
            steps[steps.lastIndex] = last.copy(toSlot = slot + 1)
        } else {
            steps += CalorieTargetStep(slot, slot + 1, goal)
        }
    }
    return steps
}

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

/** The share of bars the axis is sized for: one day logged ten times over does not set it. */
internal const val CALORIE_AXIS_PERCENTILE = 0.95

/** How far above the usual bars and the goal the axis may reach. */
internal const val CALORIE_AXIS_HEADROOM = 1.25

/**
 * How many times the larger of the goal and the median bar the usual bars may reach before one is
 * taken for a mis-logged day: over 19 bars or fewer the 95th percentile is the tallest bar itself,
 * so it alone cannot keep one wrong day from setting the axis.
 */
internal const val CALORIE_AXIS_MEDIAN_REACH = 2.0

/** The [percentile] of [values] by nearest rank (0.95: the value 95% of them are at or under); null for none. */
internal fun nearestRankPercentile(values: List<Double>, percentile: Double): Double? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val rank = ceil(percentile * sorted.size).roundToInt().coerceIn(1, sorted.size)
    return sorted[rank - 1]
}

/**
 * The most kcal the axis is sized for, so one mis-logged day does not flatten every other bar,
 * however many bars there are: the usual bars reach the [CALORIE_AXIS_PERCENTILE] of
 * [barCalories], but never more than [CALORIE_AXIS_MEDIAN_REACH] times the larger of [goal] and
 * the lower median bar; the larger of that and [goal], with [CALORIE_AXIS_HEADROOM] above it (so
 * never under 1.25 x [goal]). Bars above the axis are drawn clipped ([calorieBarIsClipped]). Null
 * without bars. The lower median, so of two bars the smaller one counts: the middle of 2,000 and
 * 12,000 would be 7,000, and the cap would do nothing.
 */
internal fun calorieAxisCap(barCalories: List<Double>, goal: Double?): Double? {
    val percentile = nearestRankPercentile(barCalories, CALORIE_AXIS_PERCENTILE) ?: return null
    val median = barCalories.sorted().let { sorted -> sorted[(sorted.size - 1) / 2] }
    val usual = minOf(percentile, CALORIE_AXIS_MEDIAN_REACH * maxOf(goal ?: 0.0, median))
    return maxOf(usual, goal ?: 0.0) * CALORIE_AXIS_HEADROOM
}

/** Whether a bar of [calories] is taller than the axis up to [axisMax]: drawn to the top, with a marker over it. */
internal fun calorieBarIsClipped(calories: Double, axisMax: Double): Boolean = axisMax > 0.0 && calories > axisMax

/** A bar's height for [calories] on an axis up to [axisMax], over a plot [plotHeight] tall. */
internal fun calorieBarHeight(calories: Double, axisMax: Double, plotHeight: Float): Float =
    if (axisMax <= 0.0) 0f else ((calories / axisMax).coerceIn(0.0, 1.0) * plotHeight).toFloat()

/** The middle of [slot] of [slots] across a plot from [plotLeft], [plotWidth] wide. */
internal fun calorieSlotCenter(slot: Int, slots: Int, plotLeft: Float, plotWidth: Float): Float =
    plotLeft + (slot + 0.5f) / slots.coerceAtLeast(1) * plotWidth

/** Where [slot] of [slots] starts across a plot from [plotLeft], [plotWidth] wide ([slots] for the right end). */
internal fun calorieSlotEdge(slot: Int, slots: Int, plotLeft: Float, plotWidth: Float): Float =
    plotLeft + slot.toFloat() / slots.coerceAtLeast(1) * plotWidth

/** A bar's width: two thirds of its slot, between [minWidth] and [maxWidth]. */
internal fun calorieBarWidth(slots: Int, plotWidth: Float, minWidth: Float, maxWidth: Float): Float =
    (plotWidth / slots.coerceAtLeast(1) * 2f / 3f).coerceIn(minWidth, maxWidth)

/** How strongly the bar still being logged is filled, inside its outline. */
internal const val CALORIE_IN_PROGRESS_FILL_ALPHA = 0.35f

/** The bar still being logged: its [width] and its [outline]'s width. */
internal data class InProgressBarShape(val width: Float, val outline: Float)

/**
 * The bar still being logged, for bars [barWidth] wide: an outline a quarter of the bar, never
 * under [minOutline] (1 dp, even for the thin bars of 90 days) nor over [maxOutline]; the bar
 * widened, when it must be, so [minFill] of its light fill shows between the outline's sides.
 */
internal fun calorieInProgressBar(barWidth: Float, minOutline: Float, maxOutline: Float, minFill: Float): InProgressBarShape {
    val outline = (barWidth / 4f).coerceIn(minOutline, maxOutline)
    return InProgressBarShape(width = maxOf(barWidth, 2f * outline + minFill), outline = outline)
}

/**
 * A bar's colour for [category]: the heatmap's hue, light enough to stand at least 3:1 against the
 * panel as a graphic must (the heatmap's own cells keep the calendar's colours).
 */
internal fun calorieBarColor(category: PerformanceCategory): Color = when (category) {
    PerformanceCategory.UNDER_BUDGET -> AppColors.ChartBarUnder
    PerformanceCategory.OPTIMAL_TARGET -> AppColors.ChartBarOn
    PerformanceCategory.MODERATE_OVER -> AppColors.ChartBarOver
    PerformanceCategory.HIGH_OVER_TARGET -> AppColors.ChartBarHigh
    PerformanceCategory.EMPTY_MISSED -> AppColors.TextMuted
}

/** The outline of the bar still being logged: at least 3:1 against the panel and against every bar's light fill. */
internal val CalorieInProgressOutline: Color = AppColors.TextSecondary

/**
 * The room above a chart's plot, from its labels' measured [labelHeight]: the unit sits at the top,
 * and the top gridline's label is centred on the plot's top edge, so one and a half labels and a
 * [gap] keep the two apart at any font size. The calories and weight charts both use it.
 */
internal fun chartTopPadding(labelHeight: Float, gap: Float): Float = labelHeight * 1.5f + gap

/** The room above the calories chart's plot: [chartTopPadding]. */
internal fun caloriesChartTopPadding(labelHeight: Float, gap: Float): Float = chartTopPadding(labelHeight, gap)

/**
 * The room under a chart's plot for the dates, which sit on the chart's bottom edge: a date's
 * measured [labelHeight] and a [gap] over it, so a larger font never runs the dates into the plot.
 */
internal fun chartBottomPadding(labelHeight: Float, gap: Float): Float = labelHeight + gap

/**
 * A day under the chart's ends: "13 Dec"; over 6 months and 1 year, a day in another year than
 * [today]'s names its year, "13 Dec 2025", so a range across New Year reads right.
 */
internal fun calorieAxisDateLabel(date: LocalDate, weekly: Boolean, today: LocalDate): String =
    if (weekly) AppDates.day(date, today) else AppDates.dayOnly(date)

/** The chart for [cells], a range's heatmap days, one bar a day or a week. */
internal fun caloriesChart(cells: List<HeatmapCellData>, weekly: Boolean, today: LocalDate): CaloriesChart {
    val bars = if (weekly) weeklyCalorieBars(cells, today) else dailyCalorieBars(cells, today)
    val slots = if (weekly) cells.map { heatmapWeekStart(it.date) }.distinct().size else cells.size
    val target = calorieTarget(cells)
    val steps = if (target == null) emptyList() else calorieTargetSteps(cells, weekly, today)
    val average = calorieAverage(cells, today)
    val highestGoal = steps.maxOfOrNull { it.goal } ?: target
    val tallest = bars.maxOfOrNull { it.calories } ?: 0.0
    val cap = calorieAxisCap(bars.map { it.calories }, highestGoal)
    // The average is capped too: one 120,000 kcal day lifts it far over the usual bars, and its line
    // is then drawn at the top, its label pinned there (calorieBarHeight stops at the axis' top)
    val highest = maxOf(cap?.let { min(tallest, it) } ?: tallest, highestGoal ?: 0.0, cap?.let { min(average ?: 0.0, it) } ?: (average ?: 0.0))
    return CaloriesChart(
        weekly = weekly,
        slots = slots,
        bars = bars,
        target = target,
        average = average,
        axis = caloriesAxis(highest),
        from = cells.firstOrNull()?.date ?: today,
        to = cells.lastOrNull()?.date ?: today,
        targetSteps = steps
    )
}

/**
 * The line under the Consistency legend: the legend names the heatmap's colours, and the bars use
 * the same hues, a shade brighter so a thin bar stands out from the panel ([calorieBarColor]).
 */
internal const val CONSISTENCY_BARS_NOTE = "The calorie bars use the same colours, in brighter shades."

/** The small title over the chart. */
internal fun caloriesChartTitle(weekly: Boolean): String =
    if (weekly) "Calories per day, a bar a week" else "Calories per day"

/** The target line's label: "Target 2,000". */
internal fun calorieTargetLabel(target: Double): String = "Target ${statsWholeNumber(target)}"

/**
 * The target line's label on [chart]: the current goal ([CaloriesChart.target]), the number a
 * screen reader hears too ([caloriesChartDescription]); never a week's average of two goals, which
 * was never anyone's goal. Null without a target. It is drawn at the height of that number, so in
 * weekly mode, where the last step can be a week's average, the label still sits at what it says.
 */
internal fun caloriesChartTargetLabel(chart: CaloriesChart): String? = chart.target?.let(::calorieTargetLabel)

/** The average line's label: "Avg 1,850". */
internal fun calorieAverageLabel(average: Double): String = "Avg ${statsWholeNumber(average)}"

/**
 * A picked bar's tooltip, a line each: the day ("8 Dec") or the week ("Week of 6 Dec"), its kcal
 * ("1,850 kcal", "500 kcal so far" for today, "1,850 kcal a day" for a week's average, "so far" for
 * a week with only today logged) and its goal ("of 2,000"), left out without one. A day or week in
 * another year than [today]'s names its year, "Week of 14 Dec 2025", as a year's range can reach back.
 */
internal fun calorieTooltipLines(bar: CalorieBar, weekly: Boolean, today: LocalDate): List<String> {
    val day = if (weekly) "Week of ${AppDates.day(bar.start, today)}" else AppDates.day(bar.start, today)
    val kcal = "${statsWholeNumber(bar.calories)} kcal" + when {
        weekly && bar.loggedDays > 0 -> " a day"
        bar.inProgress -> " so far"
        else -> ""
    }
    return listOfNotNull(day, kcal, bar.goal.takeIf { it > 0.0 }?.let { "of ${statsWholeNumber(it)}" })
}

/** Room left of the calories chart's plot, for the kcal. */
private val CaloriesChartPaddingLeft = 34.dp

/** Room right of the calories chart's plot. */
private val CaloriesChartPaddingRight = 2.dp

/**
 * Where each bar of [chart] sits along a chart [width] wide, the middle of its slot: worked out
 * from the layout, so a finger finds the bars before anything is drawn. None before the chart has
 * a width.
 */
internal fun calorieBarXs(chart: CaloriesChart, width: Float, paddingLeft: Float, paddingRight: Float): List<Float> {
    if (width <= 0f) return emptyList()
    val plotWidth = width - paddingLeft - paddingRight
    return chart.bars.map { calorieSlotCenter(it.slot, chart.slots, paddingLeft, plotWidth) }
}

/** How far from a bar a tap still picks it: half its slot, and never under [minReach]. */
internal fun calorieTapReach(slots: Int, plotWidth: Float, minReach: Float): Float =
    maxOf(plotWidth / slots.coerceAtLeast(1) / 2f, minReach)

/**
 * What a screen reader says for the chart, in one line: "Calories per day, 30 days, average 1,850
 * of 2,000", or "Calories per day by week, 1 year, ..." for the weekly bars; "only today so far"
 * when today is the only day logged.
 */
internal fun caloriesChartDescription(chart: CaloriesChart, rangeLabel: String): String {
    val what = if (chart.weekly) "Calories per day by week" else "Calories per day"
    val target = chart.target?.let { " of ${statsWholeNumber(it)}" } ?: ""
    val average = chart.average
        ?: return if (chart.bars.isEmpty()) "$what, $rangeLabel, nothing logged" else "$what, $rangeLabel, only today so far$target"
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
            today = today,
            pickedStart = pickedStart,
            onPick = onPick,
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
        )
    }
}

/**
 * Calories per day as bars, from 0 to a round maximum with 2 or 3 labelled gridlines. Each bar has
 * its heatmap day's hue in a chart colour that stands out from the panel; today's (or this week's)
 * is filled lighter inside an outline, as it is still being logged. A bar above the axis (one day
 * logged far over the rest) is drawn to the top with a small marker over it. The target is a dashed
 * line, in steps when the goal changed within the range, and the average a solid one, each with its
 * label, at opposite ends so the two never overlap; both have a dark edge so they show over the
 * bars. The first and last days of the range sit under the ends.
 *
 * The bar starting on [pickedStart] shows a dashed guide and a tooltip: its day, its kcal and its
 * goal. A finger picks with [chartScrub]: a tap picks the bar within reach ([calorieTapReach]) and
 * keeps it, a tap away from every bar clears it; a sideways drag moves the pick from bar to bar
 * with a light tick on a new one at most every 8 dp and 40 ms ([ScrubTicks]), and lifting keeps
 * the last; an up or down drag scrolls the page.
 * A screen reader reads the chart in one line, and the picked bar's tooltip after it.
 */
@Composable
internal fun CaloriesPerDayChart(
    chart: CaloriesChart,
    rangeLabel: String,
    today: LocalDate,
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
    val tooltip = picked?.let { calorieTooltipLines(chart.bars[it], chart.weekly, today) }
    val density = LocalDensity.current
    val minReach = with(density) { 16.dp.toPx() }
    val paddingLeftPx = with(density) { chartLeftPadding(CaloriesChartPaddingLeft, fontScale).toPx() }
    val paddingRightPx = with(density) { CaloriesChartPaddingRight.toPx() }
    // The chart's width as last laid out, and so where its bars are; not state, so a new width does not recompose
    val chartWidth = remember { floatArrayOf(0f) }
    val chartNow by rememberUpdatedState(chart)
    fun barXs() = calorieBarXs(chartNow, chartWidth[0], paddingLeftPx, paddingRightPx)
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
                // A tick for each bar the finger reaches, none for the one already picked, and on
                // a dense chart one only every 8 dp and 40 ms
                if (scrubReachedNewPoint(pickedNow, start) && ticks.tickAt(barXs().getOrElse(index) { 0f }, SystemClock.uptimeMillis())) {
                    haptics.tick()
                }
                pick(start)
            }
    ) {
        val unit = textMeasurer.measure("kcal", ChartLabelStyle)
        val first = textMeasurer.measure(calorieAxisDateLabel(chart.from, chart.weekly, today), ChartLabelStyle)
        val last = textMeasurer.measure(calorieAxisDateLabel(chart.to, chart.weekly, today), ChartLabelStyle)
        val paddingLeft = chartLeftPadding(CaloriesChartPaddingLeft, fontScale).toPx()
        val paddingRight = CaloriesChartPaddingRight.toPx()
        // Room above the top gridline for the unit and under the bars for the dates, from the
        // labels' own height, so a larger font never runs them into the plot or each other
        val paddingTop = caloriesChartTopPadding(unit.size.height.toFloat(), gap = 2.dp.toPx())
        val paddingBottom = chartBottomPadding(maxOf(first.size.height, last.size.height).toFloat(), gap = 6.dp.toPx())
        val plotWidth = size.width - paddingLeft - paddingRight
        val plotHeight = size.height - paddingTop - paddingBottom
        val plotBottom = paddingTop + plotHeight
        val plotRight = size.width - paddingRight
        fun yOf(kcal: Double) = plotBottom - calorieBarHeight(kcal, chart.axis.max, plotHeight)

        // 1. The unit, the base line, and the gridlines with their kcal, right-aligned left of the plot
        drawText(unit, topLeft = Offset(paddingLeft - 6.dp.toPx() - unit.size.width, 0f))
        drawLine(AppColors.ChartGrid, Offset(paddingLeft, plotBottom), Offset(plotRight, plotBottom), strokeWidth = 1.dp.toPx())
        for (line in 1..chart.axis.lines) {
            val y = yOf(chart.axis.step * line)
            drawLine(AppColors.ChartGrid, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = 1.dp.toPx())
            val label = textMeasurer.measure(chart.axis.label(line), ChartLabelStyle)
            drawText(label, topLeft = Offset(paddingLeft - 6.dp.toPx() - label.size.width, y - label.size.height / 2f))
        }

        // 2. The picked bar's guide, then the bars in the chart's colours; the day still being
        // logged filled lighter inside an outline, and a bar above the axis with a marker over it
        val xs = calorieBarXs(chart, size.width, paddingLeft, paddingRight)
        if (picked != null) drawChartGuide(xs[picked], paddingTop, plotBottom)
        val barWidth = calorieBarWidth(chart.slots, plotWidth, minWidth = 1.dp.toPx(), maxWidth = 14.dp.toPx())
        val inProgressShape = calorieInProgressBar(barWidth, minOutline = 1.dp.toPx(), maxOutline = 1.5.dp.toPx(), minFill = 1.dp.toPx())
        chart.bars.forEachIndexed { i, bar ->
            val x = xs[i]
            val top = yOf(bar.calories)
            val color = calorieBarColor(bar.category)
            val width = if (bar.inProgress) inProgressShape.width else barWidth
            val corner = CornerRadius(min(width / 2f, 3.dp.toPx()))
            if (bar.inProgress) {
                val stroke = inProgressShape.outline
                drawRoundRect(
                    color = color.copy(alpha = CALORIE_IN_PROGRESS_FILL_ALPHA),
                    topLeft = Offset(x - width / 2f, top),
                    size = Size(width, plotBottom - top),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = CalorieInProgressOutline,
                    topLeft = Offset(x - width / 2f + stroke / 2f, top + stroke / 2f),
                    size = Size(width - stroke, (plotBottom - top - stroke).coerceAtLeast(0f)),
                    cornerRadius = corner,
                    style = Stroke(width = stroke)
                )
            } else {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x - width / 2f, top),
                    size = Size(width, plotBottom - top),
                    cornerRadius = corner
                )
            }
            if (calorieBarIsClipped(bar.calories, chart.axis.max)) drawClippedBarMarker(x, top, width, color)
        }

        // 3. The average, solid, then the target, dashed and in steps where the goal changed, on top:
        // each over a dark edge, so it shows across the bars, and the average's edge never hides
        // the target where the two meet. Then their labels over both lines: the average's at the
        // left, the target's (the current goal) at the right
        val halo = 1.dp.toPx()
        val lineWidth = 1.dp.toPx()
        val average = chart.average
        if (average != null) {
            val y = yOf(average)
            drawLine(AppColors.Background, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = lineWidth + 2 * halo)
            drawLine(AppColors.ChartLine, Offset(paddingLeft, y), Offset(plotRight, y), strokeWidth = lineWidth)
        }
        val lastStep = chart.targetSteps.lastOrNull()
        if (lastStep != null) {
            val path = Path()
            chart.targetSteps.forEachIndexed { i, step ->
                val y = yOf(step.goal)
                val left = if (chart.targetSteps.size == 1) paddingLeft else calorieSlotEdge(step.fromSlot, chart.slots, paddingLeft, plotWidth)
                val right = if (chart.targetSteps.size == 1) plotRight else calorieSlotEdge(step.toSlot, chart.slots, paddingLeft, plotWidth)
                if (i == 0) path.moveTo(left, y) else path.lineTo(left, y)
                path.lineTo(right, y)
            }
            val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            drawPath(path, AppColors.Background, style = Stroke(width = lineWidth + 2 * halo, pathEffect = dashes))
            drawPath(path, AppColors.TextSecondary, style = Stroke(width = lineWidth, pathEffect = dashes))
        }
        if (average != null) {
            val label = textMeasurer.measure(calorieAverageLabel(average), ChartLabelStyle.copy(color = AppColors.ChartLine))
            drawLineLabel(label, rightX = null, leftX = paddingLeft + 2.dp.toPx(), lineY = yOf(average))
        }
        val targetLabel = caloriesChartTargetLabel(chart)
        val target = chart.target
        if (lastStep != null && targetLabel != null && target != null) {
            val label = textMeasurer.measure(targetLabel, ChartLabelStyle.copy(color = AppColors.TextSecondary))
            drawLineLabel(label, rightX = plotRight, leftX = null, lineY = yOf(target))
        }

        // 4. The range's first and last days under its ends, with the year where it is needed
        drawText(first, topLeft = Offset(paddingLeft, size.height - first.size.height))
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
 * The marker over a bar drawn clipped at the axis' top: a small triangle in the bar's [color]
 * pointing up, just over the bar ([top]), at least 6 dp wide. The section charts use it too.
 */
internal fun DrawScope.drawClippedBarMarker(x: Float, top: Float, barWidth: Float, color: Color) {
    val half = maxOf(barWidth / 2f, 3.dp.toPx())
    val base = top - 1.5.dp.toPx()
    val marker = Path().apply {
        moveTo(x - half, base)
        lineTo(x + half, base)
        lineTo(x, base - 4.dp.toPx())
        close()
    }
    drawPath(marker, color)
}

/**
 * A line's label just above it, on a backing of the canvas colour at 70% so a bar or a line under
 * it does not hide it; below the line when there is no room above. Placed from [leftX], or ending
 * at [rightX]. The calories chart's target and average and the weight chart's goal use it.
 */
internal fun DrawScope.drawLineLabel(label: TextLayoutResult, rightX: Float?, leftX: Float?, lineY: Float) {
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
