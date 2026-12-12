package com.macrobase.app.feature.weight

import com.macrobase.app.core.util.AppDates
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.WeightEntry
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sign

/**
 * How far each day's trend moves toward that day's weigh-in: a tenth of the gap, the common
 * "trend weight". A day without a weigh-in leaves the trend where it was.
 */
internal const val WEIGHT_TREND_SMOOTHING = 0.1

/** Under this many kilograms a week the trend reads "Steady", and it projects no date. */
internal const val WEIGHT_PACE_STEADY_KG = 0.05

/** The fewest days from the first weigh-in to the last that a weekly pace is worked out over. */
internal const val WEIGHT_PACE_MIN_SPAN_DAYS = 7L

/** The fewest days from the first weigh-in to the last that a projected date is worked out over. */
internal const val WEIGHT_PROJECTION_MIN_SPAN_DAYS = 14L

/** How far ahead a projected date may be: further than this, there is no projection. */
internal const val WEIGHT_PROJECTION_MAX_YEARS = 2L

/** A distance to the goal weight under this many kilograms prints as none: the goal is reached. */
private const val GOAL_REACHED_KG = 0.05

/** One weigh-in day: its weight in kilograms (the day's average if it has several) and the trend on it. */
data class WeightTrendPoint(val date: LocalDate, val weightKg: Double, val trendKg: Double)

/**
 * The trend weight on each weigh-in day, oldest first: it starts at the first weigh-in, and each
 * day moves [WEIGHT_TREND_SMOOTHING] of the way toward that day's weight. Days without a weigh-in
 * carry the trend unchanged, so only the weigh-ins move it. A day with several weigh-ins counts
 * once, at their average.
 */
internal fun weightTrend(entries: List<WeightEntry>): List<WeightTrendPoint> {
    val days = entries
        .groupBy { it.date }
        .toSortedMap()
        .map { (date, dayEntries) -> date to dayEntries.map { it.weightKg }.average() }
    var trend = 0.0
    return days.mapIndexed { index, (date, weightKg) ->
        trend = if (index == 0) weightKg else trend + WEIGHT_TREND_SMOOTHING * (weightKg - trend)
        WeightTrendPoint(date, weightKg, trend)
    }
}

/** Days from the first weigh-in in [trend] to the last; 0 for none or one. */
internal fun weightTrendSpanDays(trend: List<WeightTrendPoint>): Long =
    if (trend.isEmpty()) 0L else trend.last().date.toEpochDay() - trend.first().date.toEpochDay()

/**
 * How fast the trend moves, in kilograms per 7 days: the least-squares slope of the trend over
 * [trend]'s days. Null with fewer than two weigh-ins or under [WEIGHT_PACE_MIN_SPAN_DAYS] from the
 * first to the last, too short to tell a pace from a day's swing.
 */
internal fun weeklyPaceKg(trend: List<WeightTrendPoint>): Double? {
    if (trend.size < 2 || weightTrendSpanDays(trend) < WEIGHT_PACE_MIN_SPAN_DAYS) return null
    val firstDay = trend.first().date.toEpochDay()
    val days = trend.map { (it.date.toEpochDay() - firstDay).toDouble() }
    val meanDay = days.average()
    val meanKg = trend.map { it.trendKg }.average()
    var covariance = 0.0
    var variance = 0.0
    trend.forEachIndexed { i, point ->
        val dx = days[i] - meanDay
        covariance += dx * (point.trendKg - meanKg)
        variance += dx * dx
    }
    if (variance == 0.0) return null
    return covariance / variance * 7.0
}

/**
 * The day the trend would reach [goalKg] at [paceKgPerWeek], counted from [today], or null when
 * there is no fair estimate. There is one only when a goal is set, the weigh-ins span at least
 * [WEIGHT_PROJECTION_MIN_SPAN_DAYS], the pace is at least [WEIGHT_PACE_STEADY_KG] a week, the goal
 * is not reached yet and the trend moves toward it, and the day is at most
 * [WEIGHT_PROJECTION_MAX_YEARS] away.
 */
internal fun weightProjectionDate(
    trend: List<WeightTrendPoint>,
    paceKgPerWeek: Double?,
    goalKg: Double?,
    today: LocalDate
): LocalDate? {
    if (goalKg == null || goalKg <= 0.0 || paceKgPerWeek == null || trend.isEmpty()) return null
    if (weightTrendSpanDays(trend) < WEIGHT_PROJECTION_MIN_SPAN_DAYS) return null
    if (abs(paceKgPerWeek) < WEIGHT_PACE_STEADY_KG) return null
    val distanceKg = goalKg - trend.last().trendKg
    if (abs(distanceKg) < GOAL_REACHED_KG) return null
    // Moving away from the goal: no day would ever come
    if (distanceKg.sign != paceKgPerWeek.sign) return null
    val days = distanceKg / paceKgPerWeek * 7.0
    // Compared before rounding, so a pace that would take centuries never overflows
    val latest = today.plusYears(WEIGHT_PROJECTION_MAX_YEARS)
    if (days > (latest.toEpochDay() - today.toEpochDay()).toDouble()) return null
    return today.plusDays(days.roundToLong())
}

/** "At this pace: around 14 Mar", an estimate and never a promise; a day in another year names its year. */
internal fun weightProjectionText(date: LocalDate, today: LocalDate): String =
    "At this pace: around ${AppDates.day(date, today)}"

/**
 * The weekly pace's number in the user's unit with one decimal and its sign, "-0.4 kg" or
 * "+0.3 lb"; "Steady" under [WEIGHT_PACE_STEADY_KG] a week, judged in kilograms in either unit.
 */
internal fun weightPaceValue(paceKgPerWeek: Double, isImperial: Boolean): String {
    if (abs(paceKgPerWeek) < WEIGHT_PACE_STEADY_KG) return "Steady"
    val pace = if (isImperial) UnitConversions.kgToLbs(paceKgPerWeek) else paceKgPerWeek
    return "${String.format(Locale.US, "%+.1f", pace)} ${if (isImperial) "lb" else "kg"}"
}

/** The weekly pace in words: "-0.4 kg a week", "+0.3 lb a week", or "Steady". */
internal fun weightPaceText(paceKgPerWeek: Double, isImperial: Boolean): String {
    val value = weightPaceValue(paceKgPerWeek, isImperial)
    return if (abs(paceKgPerWeek) < WEIGHT_PACE_STEADY_KG) value else "$value a week"
}

/**
 * What the weight tiles and chart show for one range: the trend over its weigh-ins and the figures
 * worked out from it. The tiles describe the trend line, so the change is the trend's own, from
 * the first weigh-in (where the trend starts) to the trend now.
 */
data class WeightSummary(
    val trend: List<WeightTrendPoint> = emptyList(),
    /** The goal weight, or null when none is set. */
    val goalKg: Double? = null,
    val paceKgPerWeek: Double? = null,
    /** The estimated day the goal is reached, or null when there is no fair estimate. */
    val projection: LocalDate? = null,
    val today: LocalDate = LocalDate.now()
) {
    /** The trend on the last weigh-in day: the weight now. */
    val currentKg: Double? get() = trend.lastOrNull()?.trendKg

    /** Where the trend starts: the first weigh-in. */
    val startKg: Double? get() = trend.firstOrNull()?.trendKg

    /** How far the trend moved over the range; null without weigh-ins. */
    val changeKg: Double?
        get() {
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

/** The trend, pace and projection for [entries] (any order) with [goalKg], projected from [today]. */
fun weightSummary(entries: List<WeightEntry>, goalKg: Double?, today: LocalDate): WeightSummary {
    val trend = weightTrend(entries)
    val pace = weeklyPaceKg(trend)
    val goal = goalKg?.takeIf { it > 0.0 }
    return WeightSummary(
        trend = trend,
        goalKg = goal,
        paceKgPerWeek = pace,
        projection = weightProjectionDate(trend, pace, goal, today),
        today = today
    )
}
