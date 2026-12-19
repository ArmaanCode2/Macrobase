package com.macrobase.app.feature.weight

import com.macrobase.app.core.util.AppDates
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.model.windowStart
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * How far one day moves the trend toward a weigh-in: a tenth of the gap, the common "trend
 * weight". A weigh-in after a gap of several days moves it as far as that many daily weigh-ins
 * would ([weightTrendStep]), so weighing once a week follows the scale as closely as every day.
 */
internal const val WEIGHT_TREND_SMOOTHING = 0.1

/** Under this many kilograms a week the pace reads "Steady", and it projects no date. */
internal const val WEIGHT_PACE_STEADY_KG = 0.05

/** The days, ending at the range's end, whose weigh-ins the weekly pace is worked out over. */
internal const val WEIGHT_PACE_WINDOW_DAYS = 28L

/** The fewest days from the first weigh-in to the last in that window that a weekly pace is worked out over. */
internal const val WEIGHT_PACE_MIN_SPAN_DAYS = 7L

/** The fewest days from the first weigh-in to the last in that window that a projected date is worked out over. */
internal const val WEIGHT_PROJECTION_MIN_SPAN_DAYS = 14L

/** The oldest the last weigh-in may be, in days, for a projected date: an older one says little about now. */
internal const val WEIGHT_PROJECTION_MAX_AGE_DAYS = 14L

/** How far ahead a projected date may be: further than this, there is no projection. */
internal const val WEIGHT_PROJECTION_MAX_YEARS = 2L

/** A distance to the goal weight under this many kilograms prints as none: the goal is reached. */
private const val GOAL_REACHED_KG = 0.05

/** The first day the weigh-ins behind the trend are read from; "All time" starts on it too. */
internal val WEIGHT_HISTORY_START: LocalDate = LocalDate.of(2000, 1, 1)

/** One weigh-in day: its weight in kilograms (the day's average if it has several) and the trend on it. */
data class WeightTrendPoint(val date: LocalDate, val weightKg: Double, val trendKg: Double)

/**
 * How far a weigh-in [gapDays] after the one before moves the trend toward itself: 1 - 0.9^gap.
 * A tenth for the next day; about a half for a week, as seven daily weigh-ins would move it.
 */
internal fun weightTrendStep(gapDays: Long): Double =
    1.0 - (1.0 - WEIGHT_TREND_SMOOTHING).pow(gapDays.coerceAtLeast(1L).toDouble())

/**
 * The trend weight on each weigh-in day, oldest first: it starts at the first weigh-in, and each
 * weigh-in moves it [weightTrendStep] of the way toward that day's weight, by the days since the
 * one before. A day with several weigh-ins counts once, at their average.
 */
internal fun weightTrend(entries: List<WeightEntry>): List<WeightTrendPoint> {
    val days = entries
        .groupBy { it.date }
        .toSortedMap()
        .map { (date, dayEntries) -> date to dayEntries.map { it.weightKg }.average() }
    var trend = 0.0
    var previous: LocalDate? = null
    return days.map { (date, weightKg) ->
        val before = previous
        trend = if (before == null) {
            weightKg
        } else {
            trend + weightTrendStep(date.toEpochDay() - before.toEpochDay()) * (weightKg - trend)
        }
        previous = date
        WeightTrendPoint(date, weightKg, trend)
    }
}

/** Days from the first weigh-in in [trend] to the last; 0 for none or one. */
internal fun weightTrendSpanDays(trend: List<WeightTrendPoint>): Long =
    if (trend.isEmpty()) 0L else trend.last().date.toEpochDay() - trend.first().date.toEpochDay()

/** The weigh-in days of [points] in the [WEIGHT_PACE_WINDOW_DAYS] days ending [end], [end] included. */
internal fun weightPaceWindow(points: List<WeightTrendPoint>, end: LocalDate): List<WeightTrendPoint> {
    val start = windowStart(end, WEIGHT_PACE_WINDOW_DAYS)
    return points.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
}

/**
 * A weekly pace: [kgPerWeek], kilograms per 7 days, and whether it reads "Steady" ([isSteady]):
 * too small to count, or no larger than the weigh-ins' own day-to-day swing.
 */
data class WeightPace(val kgPerWeek: Double, val isSteady: Boolean)

/**
 * How fast the weight moves, from the weigh-ins themselves (each day's average), not the trend: the
 * least-squares slope over the [WEIGHT_PACE_WINDOW_DAYS] days ending [end], in kilograms per 7 days.
 * Only those days count, so a long range that turned from loss to regain reads as the regain.
 *
 * Null with fewer than two weigh-ins there or under [WEIGHT_PACE_MIN_SPAN_DAYS] from the first to
 * the last. It is steady under [WEIGHT_PACE_STEADY_KG] a week, or when the slope is not more than
 * twice its standard error, which is the weigh-ins' swing and not a pace (with three weigh-ins or
 * more; with two there is no error to judge, so only the first rule counts).
 */
internal fun weeklyPaceKg(points: List<WeightTrendPoint>, end: LocalDate): WeightPace? {
    val window = weightPaceWindow(points, end)
    if (window.size < 2 || weightTrendSpanDays(window) < WEIGHT_PACE_MIN_SPAN_DAYS) return null
    val firstDay = window.first().date.toEpochDay()
    val days = window.map { (it.date.toEpochDay() - firstDay).toDouble() }
    val kgs = window.map { it.weightKg }
    val meanDay = days.average()
    val meanKg = kgs.average()
    var covariance = 0.0
    var variance = 0.0
    for (i in window.indices) {
        val dx = days[i] - meanDay
        covariance += dx * (kgs[i] - meanKg)
        variance += dx * dx
    }
    if (variance == 0.0) return null
    val slopePerDay = covariance / variance
    val kgPerWeek = slopePerDay * 7.0
    val tooSmall = abs(kgPerWeek) < WEIGHT_PACE_STEADY_KG
    val withinSwing = window.size >= 3 && run {
        val intercept = meanKg - slopePerDay * meanDay
        val squaredResiduals = window.indices.sumOf { i ->
            val residual = kgs[i] - (intercept + slopePerDay * days[i])
            residual * residual
        }
        val standardError = sqrt(squaredResiduals / (window.size - 2) / variance)
        abs(slopePerDay) <= 2.0 * standardError
    }
    return WeightPace(kgPerWeek, isSteady = tooSmall || withinSwing)
}

/**
 * The day the trend would reach [goalKg] at [pace], or null when there is no fair estimate.
 * [points] is the trend over every weigh-in up to [end], the range's end. There is one only when:
 * - a goal is set and the pace is not steady;
 * - the range ends [today] (a past range's pace says nothing about the days to come);
 * - the weigh-ins of the pace's window span at least [WEIGHT_PROJECTION_MIN_SPAN_DAYS];
 * - the last weigh-in is at most [WEIGHT_PROJECTION_MAX_AGE_DAYS] old;
 * - the goal is not reached by the trend yet, and the pace moves the trend toward it;
 * - the day is after [today] and at most [WEIGHT_PROJECTION_MAX_YEARS] from it.
 * It is counted from [today], with the trend carried to it from the last weigh-in (a day without a
 * weigh-in keeps the trend where it was): today plus distance / pace weeks. Counted from the last
 * weigh-in instead, a trend a few days from the goal named a day that had already passed.
 */
internal fun weightProjectionDate(
    points: List<WeightTrendPoint>,
    pace: WeightPace?,
    goalKg: Double?,
    end: LocalDate,
    today: LocalDate
): LocalDate? {
    if (goalKg == null || goalKg <= 0.0 || pace == null || pace.isSteady) return null
    if (end.isBefore(today)) return null
    val upToEnd = points.filter { !it.date.isAfter(end) }
    val last = upToEnd.lastOrNull() ?: return null
    if (weightTrendSpanDays(weightPaceWindow(upToEnd, end)) < WEIGHT_PROJECTION_MIN_SPAN_DAYS) return null
    if (today.toEpochDay() - last.date.toEpochDay() > WEIGHT_PROJECTION_MAX_AGE_DAYS) return null
    // The trend today: the last weigh-in's, carried
    val distanceKg = goalKg - last.trendKg
    if (abs(distanceKg) < GOAL_REACHED_KG) return null
    // Moving away from the goal: no day would ever come
    if (distanceKg.sign != pace.kgPerWeek.sign) return null
    val days = distanceKg / pace.kgPerWeek * 7.0
    // Compared before rounding, so a pace that would take centuries never overflows
    val latest = today.plusYears(WEIGHT_PROJECTION_MAX_YEARS)
    if (days > (latest.toEpochDay() - today.toEpochDay()).toDouble()) return null
    return today.plusDays(days.roundToLong()).takeIf { it.isAfter(today) }
}

/** "At this pace: around 14 Mar", an estimate and never a promise; a day in another year names its year. */
internal fun weightProjectionText(date: LocalDate, today: LocalDate): String =
    "At this pace: around ${AppDates.day(date, today)}"

/** Whether a pace of [paceKgPerWeek] reads "Steady": [steady] says so, or it is under [WEIGHT_PACE_STEADY_KG]. */
private fun paceIsSteady(paceKgPerWeek: Double, steady: Boolean): Boolean =
    steady || abs(paceKgPerWeek) < WEIGHT_PACE_STEADY_KG

/**
 * The weekly pace's number in the user's unit with one decimal and its sign, "-0.4 kg" or
 * "+0.3 lb"; "Steady" for a [steady] pace (see [WeightPace.isSteady]) or one under
 * [WEIGHT_PACE_STEADY_KG] a week, judged in kilograms in either unit.
 */
internal fun weightPaceValue(paceKgPerWeek: Double, isImperial: Boolean, steady: Boolean = false): String {
    if (paceIsSteady(paceKgPerWeek, steady)) return "Steady"
    val pace = if (isImperial) UnitConversions.kgToLbs(paceKgPerWeek) else paceKgPerWeek
    return "${String.format(Locale.US, "%+.1f", pace)} ${if (isImperial) "lb" else "kg"}"
}

/** The weekly pace in words: "-0.4 kg a week", "+0.3 lb a week", or "Steady". */
internal fun weightPaceText(paceKgPerWeek: Double, isImperial: Boolean, steady: Boolean = false): String {
    val value = weightPaceValue(paceKgPerWeek, isImperial, steady)
    return if (paceIsSteady(paceKgPerWeek, steady)) value else "$value a week"
}

/**
 * What the weight tiles and chart show for one range. The trend is worked out over every weigh-in
 * up to the range's end and only then cut to the range, so the trend on a day is the same on every
 * range and on both screens.
 */
data class WeightSummary(
    /** The range's weigh-in days, each with the trend on it: what the chart draws. */
    val trend: List<WeightTrendPoint> = emptyList(),
    /** The goal weight, or null when none is set. */
    val goalKg: Double? = null,
    /** The pace over the 28 days ending at the range's end, or null when there is none. */
    val pace: WeightPace? = null,
    /** The estimated day the goal is reached, or null when there is no fair estimate. */
    val projection: LocalDate? = null,
    val today: LocalDate = LocalDate.now(),
    /**
     * The trend on the range's first day: on the last weigh-in up to that day (a day without one
     * carries the trend), or on the first weigh-in when the user's first weigh-in is inside the range.
     */
    val startKg: Double? = trend.firstOrNull()?.trendKg,
    /** The trend as the range ends: on the last weigh-in up to its end, in the range or before it. */
    val currentKg: Double? = trend.lastOrNull()?.trendKg,
    /** The last weigh-in up to the range's end, the day's average if it has several. */
    val lastWeighInKg: Double? = trend.lastOrNull()?.weightKg
) {
    val paceKgPerWeek: Double? get() = pace?.kgPerWeek

    /** How far the trend moved over the range; null when the range holds no weigh-in. */
    val changeKg: Double?
        get() {
            if (trend.isEmpty()) return null
            val start = startKg ?: return null
            val current = currentKg ?: return null
            return current - start
        }

    /** [changeKg] as a share of [startKg], in percent. */
    val changePercent: Double?
        get() {
            val start = startKg?.takeIf { it > 0.0 } ?: return null
            return changeKg?.let { it / start * 100.0 }
        }
}

/**
 * The summary for the range [from] to [to]: [history] is the user's weigh-ins (any order; those
 * after [to] are left out), so the trend runs over all of them before it is cut to the range. The
 * pace covers the 28 days ending [to], and the projection is made only when [to] is [today].
 */
fun weightSummary(
    history: List<WeightEntry>,
    goalKg: Double?,
    today: LocalDate,
    from: LocalDate = WEIGHT_HISTORY_START,
    to: LocalDate = today
): WeightSummary {
    val all = weightTrend(history.filter { !it.date.isAfter(to) })
    val inRange = all.filter { !it.date.isBefore(from) }
    val atStart = all.lastOrNull { !it.date.isAfter(from) }
    val pace = weeklyPaceKg(all, to)
    val goal = goalKg?.takeIf { it > 0.0 }
    return WeightSummary(
        trend = inRange,
        goalKg = goal,
        pace = pace,
        projection = weightProjectionDate(all, pace, goal, to, today),
        today = today,
        startKg = (atStart ?: inRange.firstOrNull())?.trendKg,
        currentKg = all.lastOrNull()?.trendKg,
        lastWeighInKg = all.lastOrNull()?.weightKg
    )
}
