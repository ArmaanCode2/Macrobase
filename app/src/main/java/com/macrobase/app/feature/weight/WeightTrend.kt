package com.macrobase.app.feature.weight

import com.macrobase.app.core.util.AppDates
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.model.windowStart
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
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

/** The pace's words when its slope is no larger than the weigh-ins' own swing ([WeightPace.isUnclear]). */
internal const val WEIGHT_PACE_UNCLEAR_TEXT = "Not clear yet"

/** The days, ending at the range's end, whose weigh-ins the weekly pace is worked out over. */
internal const val WEIGHT_PACE_WINDOW_DAYS = 28L

/**
 * The fewest weigh-in days the pace's window should hold: a window of [WEIGHT_PACE_WINDOW_DAYS]
 * with fewer reaches further back, a week at a time, until it holds this many. A weekly weigher has
 * only 4 or 5 in 28 days, too few to tell a real 0.5 kg a week from the scale's swing.
 */
internal const val WEIGHT_PACE_MIN_WEIGH_INS = 6

/** How much of the pace from further back the last 28 days must show themselves for it to stand. */
internal const val WEIGHT_PACE_AGREES = 0.5

/** The furthest back the pace's window reaches, in days: 12 weeks. */
internal const val WEIGHT_PACE_MAX_WINDOW_DAYS = 84L

/** The fewest days from the first weigh-in to the last in that window that a weekly pace is worked out over. */
internal const val WEIGHT_PACE_MIN_SPAN_DAYS = 7L

/** The fewest days from the first weigh-in to the last in that window that a projected date is worked out over. */
internal const val WEIGHT_PROJECTION_MIN_SPAN_DAYS = 14L

/**
 * The fewest weigh-ins in that window for a projected date: two always lie on a straight line, so
 * they say nothing about how much of their slope is the scale's day-to-day swing.
 */
internal const val WEIGHT_PROJECTION_MIN_WEIGH_INS = 3

/**
 * How far before a range's first day its starting trend may be carried from: an older weigh-in
 * says little about that day, so the range then starts from its own first weigh-in.
 */
internal const val WEIGHT_START_CARRY_DAYS = 28L

/** The oldest the last weigh-in may be, in days, for a projected date: an older one says little about now. */
internal const val WEIGHT_PROJECTION_MAX_AGE_DAYS = 14L

/** How far ahead a projected date may be: further than this, there is no projection. */
internal const val WEIGHT_PROJECTION_MAX_YEARS = 2L

/** A distance to the goal weight under this many kilograms prints as none: the goal is reached. */
private const val GOAL_REACHED_KG = 0.05

/** The first day the weigh-ins behind the trend are read from; "All time" starts on it too. */
internal val WEIGHT_HISTORY_START: LocalDate = LocalDate.of(2000, 1, 1)

/**
 * The last day Stats reads weigh-ins up to: every one there is, under one cache key whatever the
 * range, which [weightSummary] then cuts at the range's end. A key per range end kept a full copy
 * of the history in memory and on disk for each new day and each custom end date.
 */
internal val WEIGHT_HISTORY_END: LocalDate = LocalDate.of(9999, 12, 31)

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

/** The weigh-in days of [points] in the [days] days ending [end], [end] included. */
internal fun weightPaceWindow(points: List<WeightTrendPoint>, end: LocalDate, days: Long = WEIGHT_PACE_WINDOW_DAYS): List<WeightTrendPoint> {
    val start = windowStart(end, days)
    return points.filter { !it.date.isBefore(start) && !it.date.isAfter(end) }
}

/**
 * How many days, ending [end], the pace is worked out over: [WEIGHT_PACE_WINDOW_DAYS], or when
 * those hold fewer than [WEIGHT_PACE_MIN_WEIGH_INS] weigh-in days, whole weeks further back until
 * they do, and never more than [WEIGHT_PACE_MAX_WINDOW_DAYS]. With fewer weigh-ins than that in
 * the furthest reach, the window goes back to the oldest of them. With no weigh-in at all in the
 * 28 days it stays at 28, and there is no pace: weigh-ins from two months ago say nothing of now.
 */
internal fun weightPaceWindowDays(points: List<WeightTrendPoint>, end: LocalDate): Long {
    val recent = weightPaceWindow(points, end)
    if (recent.isEmpty() || recent.size >= WEIGHT_PACE_MIN_WEIGH_INS) return WEIGHT_PACE_WINDOW_DAYS
    val reach = weightPaceWindow(points, end, WEIGHT_PACE_MAX_WINDOW_DAYS)
    val oldestNeeded = reach.getOrNull(reach.size - WEIGHT_PACE_MIN_WEIGH_INS) ?: reach.firstOrNull() ?: return WEIGHT_PACE_WINDOW_DAYS
    val days = end.toEpochDay() - oldestNeeded.date.toEpochDay() + 1
    val weeks = ceil(days / 7.0).toLong()
    return (weeks * 7L).coerceIn(WEIGHT_PACE_WINDOW_DAYS, WEIGHT_PACE_MAX_WINDOW_DAYS)
}

/**
 * The two-sided 95% Student t critical values for 1 to 30 degrees of freedom: how many standard
 * errors a slope must be from flat before it is more than the weigh-ins' swing, with so few of them.
 */
private val STUDENT_T_95 = doubleArrayOf(
    12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228,
    2.201, 2.179, 2.160, 2.145, 2.131, 2.120, 2.110, 2.101, 2.093, 2.086,
    2.080, 2.074, 2.069, 2.064, 2.060, 2.056, 2.052, 2.048, 2.045, 2.042
)

/**
 * The 95% Student t critical value for [degreesOfFreedom]: 12.71 for 1, 4.30 for 2, 3.18 for 3,
 * coming down toward 1.96, which it is past 30. None (infinite) below 1. The pace's window holds at
 * most 28 weigh-in days, so it needs no more than 26.
 */
internal fun studentT95(degreesOfFreedom: Int): Double = when {
    degreesOfFreedom < 1 -> Double.POSITIVE_INFINITY
    degreesOfFreedom <= STUDENT_T_95.size -> STUDENT_T_95[degreesOfFreedom - 1]
    else -> 1.96
}

/**
 * A weekly pace: [kgPerWeek], kilograms per 7 days. It reads "Steady" when [isSteady], too small to
 * count (under [WEIGHT_PACE_STEADY_KG] a week); "Not clear yet" when [isUnclear], larger than that
 * but no larger than the weigh-ins' own day-to-day swing; otherwise its number ([isClear]).
 * [windowDays] is how many days it was worked out over ([weightPaceWindowDays]).
 */
data class WeightPace(
    val kgPerWeek: Double,
    val isSteady: Boolean,
    val isUnclear: Boolean = false,
    val windowDays: Long = WEIGHT_PACE_WINDOW_DAYS
) {
    /** Worked out over more than [WEIGHT_PACE_WINDOW_DAYS], as the last 28 days held too few weigh-ins. */
    val isWidened: Boolean get() = windowDays > WEIGHT_PACE_WINDOW_DAYS

    /** A pace that is neither steady nor lost in the swing: the only kind a goal date is worked out from. */
    val isClear: Boolean get() = !isSteady && !isUnclear
}

/**
 * How fast the weight moves, from the weigh-ins themselves (each day's average), not the trend: the
 * least-squares slope over the [WEIGHT_PACE_WINDOW_DAYS] days ending [end] (further back, up to 12
 * weeks, when those hold fewer than [WEIGHT_PACE_MIN_WEIGH_INS] weigh-ins: [weightPaceWindowDays]),
 * in kilograms per 7 days. Only those days count, so a long range that turned from loss to regain
 * reads as the regain. The further reach is only for when the 28 days cannot tell: when three or
 * more weigh-ins there read steady or clear, that is the pace, and a pace from further back that
 * they do not show at least half of ([WEIGHT_PACE_AGREES]) is unclear.
 *
 * Null with fewer than two weigh-ins there or under [WEIGHT_PACE_MIN_SPAN_DAYS] from the first to
 * the last. It is steady under [WEIGHT_PACE_STEADY_KG] a week. Larger than that, it is unclear when
 * the slope is no more than its standard error times the 95% Student t value for the weigh-ins'
 * count less two ([studentT95]): that much is the weigh-ins' swing and not a pace. Two weigh-ins
 * always lie on a line, with no error to judge, so their slope is unclear too: a fortnightly
 * weigher would otherwise see the scale's swing as a confident pace.
 */
internal fun weeklyPaceKg(points: List<WeightTrendPoint>, end: LocalDate): WeightPace? {
    val recent = slopePaceKg(weightPaceWindow(points, end), WEIGHT_PACE_WINDOW_DAYS)
    val windowDays = weightPaceWindowDays(points, end)
    // The last 28 days speak for themselves when they can: steady or clear, on more than two weigh-ins
    if (windowDays == WEIGHT_PACE_WINDOW_DAYS || (recent != null && !recent.isUnclear && weightPaceWindow(points, end).size >= 3)) return recent
    val widened = slopePaceKg(weightPaceWindow(points, end, windowDays), windowDays) ?: return recent
    // The weeks before only help to read the last 28 days, never overrule them: a loss that has since
    // turned to a gain, stopped or slowed to less than half is no pace to go by, and no goal date
    // comes from it. Two weigh-ins say too little to contradict anything
    val contradicted = recent != null && widened.isClear && weightPaceWindow(points, end).size >= 3 &&
        (recent.isSteady || recent.kgPerWeek / widened.kgPerWeek < WEIGHT_PACE_AGREES)
    return if (contradicted) widened.copy(isUnclear = true) else widened
}

/**
 * The least-squares slope of the weigh-ins in [window], the days of a window [windowDays] long, as a
 * weekly pace; null with too few or too close together ([weeklyPaceKg]).
 */
private fun slopePaceKg(window: List<WeightTrendPoint>, windowDays: Long): WeightPace? {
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
        abs(slopePerDay) <= studentT95(window.size - 2) * standardError
    }
    return WeightPace(kgPerWeek, isSteady = tooSmall, isUnclear = !tooSmall && (window.size < 3 || withinSwing), windowDays = windowDays)
}

/**
 * The day the trend would reach [goalKg] at [pace], or null when there is no fair estimate.
 * [points] is the trend over every weigh-in up to [end], the range's end. There is one only when:
 * - a goal is set and the pace is clear ([WeightPace.isClear]: neither steady nor within the swing);
 * - the range ends exactly [today] (a past range's pace says nothing about the days to come, and a
 *   range ending later holds no weigh-ins after today);
 * - the last [WEIGHT_PACE_WINDOW_DAYS] days, however far back the pace reaches, hold at least
 *   [WEIGHT_PROJECTION_MIN_WEIGH_INS] weigh-ins spanning at least [WEIGHT_PROJECTION_MIN_SPAN_DAYS];
 * - the last weigh-in is at most [WEIGHT_PROJECTION_MAX_AGE_DAYS] old;
 * - the goal is reached neither by the trend nor by the last weigh-in, and the pace moves the trend
 *   toward it (the trend lags the scale, so a weigh-in already at the goal would still get a day);
 * - the day is at most [WEIGHT_PROJECTION_MAX_YEARS] from [today].
 * The trend reaches the goal distance / pace weeks after the last weigh-in; the days since that
 * weigh-in are taken off, and the rest rounded up, from [today]: never today or a day before it,
 * so a goal the trend should have reached already, or a fraction of a day away, reads tomorrow.
 */
internal fun weightProjectionDate(
    points: List<WeightTrendPoint>,
    pace: WeightPace?,
    goalKg: Double?,
    end: LocalDate,
    today: LocalDate
): LocalDate? {
    if (goalKg == null || goalKg <= 0.0 || pace == null || !pace.isClear) return null
    if (end != today) return null
    val upToEnd = points.filter { !it.date.isAfter(end) }
    val last = upToEnd.lastOrNull() ?: return null
    val window = weightPaceWindow(upToEnd, end)
    if (window.size < WEIGHT_PROJECTION_MIN_WEIGH_INS) return null
    if (weightTrendSpanDays(window) < WEIGHT_PROJECTION_MIN_SPAN_DAYS) return null
    val sinceLast = today.toEpochDay() - last.date.toEpochDay()
    if (sinceLast > WEIGHT_PROJECTION_MAX_AGE_DAYS) return null
    val distanceKg = goalKg - last.trendKg
    if (abs(distanceKg) < GOAL_REACHED_KG) return null
    // Moving away from the goal: no day would ever come
    if (distanceKg.sign != pace.kgPerWeek.sign) return null
    // The scale is at the goal or past it already: the lagging trend's day would be one gone by
    if ((goalKg - last.weightKg) * distanceKg.sign < GOAL_REACHED_KG) return null
    val daysFromToday = distanceKg / pace.kgPerWeek * 7.0 - sinceLast
    // Compared before rounding, so a pace that would take centuries never overflows
    val latest = today.plusYears(WEIGHT_PROJECTION_MAX_YEARS)
    if (daysFromToday > (latest.toEpochDay() - today.toEpochDay()).toDouble()) return null
    return today.plusDays(maxOf(1L, ceil(daysFromToday).toLong()))
}

/** "At this pace: around 14 Mar", an estimate and never a promise; a day in another year names its year. */
internal fun weightProjectionText(date: LocalDate, today: LocalDate): String =
    "At this pace: around ${AppDates.day(date, today)}"

/** Whether a pace of [paceKgPerWeek] reads "Steady": [steady] says so, or it is under [WEIGHT_PACE_STEADY_KG]. */
private fun paceIsSteady(paceKgPerWeek: Double, steady: Boolean): Boolean =
    steady || abs(paceKgPerWeek) < WEIGHT_PACE_STEADY_KG

/**
 * The Pace tile's value: the weekly pace's number in the user's unit with one decimal and its
 * sign, "-0.4 kg" or "+0.3 lb"; "Steady" for a [steady] pace (see [WeightPace.isSteady]) or one
 * under [WEIGHT_PACE_STEADY_KG] a week, judged in kilograms in either unit; "Not clear" for an
 * [unclear] one (see [WeightPace.isUnclear]), its tile's note ending the words, "yet".
 */
internal fun weightPaceValue(paceKgPerWeek: Double, isImperial: Boolean, steady: Boolean = false, unclear: Boolean = false): String {
    if (paceIsSteady(paceKgPerWeek, steady)) return "Steady"
    if (unclear) return "Not clear"
    val pace = if (isImperial) UnitConversions.kgToLbs(paceKgPerWeek) else paceKgPerWeek
    return "${String.format(Locale.US, "%+.1f", pace)} ${if (isImperial) "lb" else "kg"}"
}

/** The weeks a pace was worked out over, when more than 28 days: "over 6 weeks"; empty otherwise. */
internal fun weightPaceWeeksText(windowDays: Long): String =
    if (windowDays > WEIGHT_PACE_WINDOW_DAYS) "over ${windowDays / 7L} weeks" else ""

/** The weekly pace in words: "-0.4 kg a week", "+0.3 lb a week", "Steady", or "Not clear yet". */
internal fun weightPaceText(paceKgPerWeek: Double, isImperial: Boolean, steady: Boolean = false, unclear: Boolean = false): String = when {
    paceIsSteady(paceKgPerWeek, steady) -> "Steady"
    unclear -> WEIGHT_PACE_UNCLEAR_TEXT
    else -> "${weightPaceValue(paceKgPerWeek, isImperial)} a week"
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
    /** The pace over the 28 days ending at the range's end (or up to 12 weeks: [WeightPace.windowDays]), or null when there is none. */
    val pace: WeightPace? = null,
    /** The estimated day the goal is reached, or null when there is no fair estimate. */
    val projection: LocalDate? = null,
    /**
     * The day these figures are for, from the ViewModel's clock ([weightSummary] is given it). The
     * default only dates a summary no figures have reached, which names no day; it never reads the
     * device's clock.
     */
    val today: LocalDate = WEIGHT_HISTORY_START,
    /**
     * The trend on the range's first day: on the last weigh-in up to that day (a day without one
     * carries the trend) when it is at most [WEIGHT_START_CARRY_DAYS] before it, or else on the
     * range's first weigh-in.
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
 * pace covers the 28 days ending [to], or [today] for a range that ends later (a custom range can
 * end on any day: the days to come hold no weigh-ins to shorten the window with), and the
 * projection is made only when [to] is [today]. The range's starting trend is carried from a
 * weigh-in before [from] only when it is at most [WEIGHT_START_CARRY_DAYS] old there.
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
    // One weigh-in two years before the range would otherwise set its Change
    val atStart = all.lastOrNull { !it.date.isAfter(from) }
        ?.takeIf { !it.date.isBefore(from.minusDays(WEIGHT_START_CARRY_DAYS)) }
    val pace = weeklyPaceKg(all, minOf(to, today))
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
