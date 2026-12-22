package com.macrobase.app.feature.dashboard

import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.CalendarPerformanceConfig.PerformanceCategory
import java.time.LocalDate

/** What Home says when a day is marked "Done logging". */
internal const val DAY_DONE_MESSAGE = "Day done"

/** What Home says when today's calories reach the target's zone. */
internal const val ON_TARGET_MESSAGE = "On target for today"

/** A day's calories and target as Home showed them. */
internal data class CaloriesSeen(val date: LocalDate, val eaten: Double, val goal: Double) {
    private val category: PerformanceCategory get() = CalendarPerformanceConfig.evaluatePerformance(eaten, goal)

    /** In the zone the calendar calls on target: over 85% of the target, up to 105%. */
    val isOnTarget: Boolean get() = category == PerformanceCategory.OPTIMAL_TARGET

    val isBelowTarget: Boolean
        get() = goal > 0.0 && (category == PerformanceCategory.UNDER_BUDGET || category == PerformanceCategory.EMPTY_MISSED)
}

/**
 * Whether food just took [today]'s calories from below the on-target zone into it: Home showed the
 * same day below it [before], with the same target. A new target that moves the zone over what was
 * eaten is not food reaching it, and the first picture after the app opens is not a change.
 */
internal fun reachesTarget(before: CaloriesSeen?, now: CaloriesSeen, today: LocalDate): Boolean =
    before != null && now.date == today && before.date == today && before.goal == now.goal &&
        before.isBelowTarget && now.isOnTarget
