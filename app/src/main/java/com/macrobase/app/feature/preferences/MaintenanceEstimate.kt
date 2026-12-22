package com.macrobase.app.feature.preferences

import com.macrobase.app.feature.weight.WEIGHT_PACE_MIN_SPAN_DAYS
import java.time.temporal.ChronoUnit
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.model.statsCountedDays
import com.macrobase.app.domain.usecase.IntakeDays
import com.macrobase.app.feature.weight.WEIGHT_PACE_MAX_WINDOW_DAYS
import com.macrobase.app.feature.weight.WeightPace
import com.macrobase.app.feature.weight.weeklyPaceKg
import com.macrobase.app.feature.weight.weightPaceText
import com.macrobase.app.feature.weight.weightPaceWeeksText
import com.macrobase.app.feature.weight.weightTrend
import java.time.LocalDate
import kotlin.math.roundToInt

/** The days before today the estimate looks at. Today is still being logged, so it is left out. */
internal const val MAINTENANCE_WINDOW_DAYS = 28L

/** How many of those days need food: fewer say too little about what is usually eaten. */
internal const val MAINTENANCE_MIN_DAYS = 21

/**
 * How many weigh-ins those days need. With fewer, the pace is read from up to 12 weeks, and a loss
 * from two months ago would be set against what was eaten this month; and two equal weigh-ins would
 * pass for a steady weight.
 */
internal const val MAINTENANCE_MIN_WEIGH_INS = 3

/** About what a kilogram of body weight holds, in kcal. */
private const val KCAL_PER_KG = 7700.0

/** Outside this, the days or the weigh-ins are wrong, not the person. */
private val LIKELY_MAINTENANCE_KCAL = 1000.0..6000.0

/** What the user's own days say about the calories that keep their weight, or what is missing to say it. */
sealed interface MaintenanceEstimate {
    /** [kcal] a day, to the nearest 10, from [days] days (only finished ones with [finishedOnly]) and the weight's [pace]. */
    data class Ready(val kcal: Int, val days: Int, val finishedOnly: Boolean, val pace: WeightPace) : MaintenanceEstimate

    /** [more] days are missing. */
    data class NeedsDays(val more: Int, val finishedOnly: Boolean) : MaintenanceEstimate

    /** Fewer than [MAINTENANCE_MIN_WEIGH_INS] weigh-ins in those days, or too close together for any pace. */
    data object NeedsWeighIns : MaintenanceEstimate

    /** The weigh-ins swing more than they move. */
    data object UnclearWeight : MaintenanceEstimate

    /** The numbers lead somewhere no person's maintenance is. */
    data object Unlikely : MaintenanceEstimate
}

/**
 * The calories that would have kept the weight as it was over the [MAINTENANCE_WINDOW_DAYS] days
 * before [today]: the average eaten, less what the weight's weekly change held ([KCAL_PER_KG] a
 * kilogram). Losing weight on 2,000 kcal means maintenance is above 2,000.
 *
 * When any of those days is marked "Done logging", only the marked ones count: a day the user did
 * not finish would pull the average down. The pace is Weight's own ([weeklyPaceKg]): a steady one is
 * no change, and an unclear one gives no estimate.
 */
internal fun maintenanceEstimate(intake: IntakeDays, weighIns: List<WeightEntry>, today: LocalDate): MaintenanceEstimate {
    val end = today.minusDays(1)
    val start = today.minusDays(MAINTENANCE_WINDOW_DAYS)
    val inWindow = intake.calories.filterKeys { !it.isBefore(start) && !it.isAfter(end) }
    val finishedOnly = intake.finished.any { !it.isBefore(start) && !it.isAfter(end) }
    val days = statsCountedDays(inWindow, intake.finished.takeIf { finishedOnly })
    if (days.size < MAINTENANCE_MIN_DAYS) return MaintenanceEstimate.NeedsDays(MAINTENANCE_MIN_DAYS - days.size, finishedOnly)

    // Three in a row say nothing of these weeks either: without a week between the first and the last,
    // the pace would again be the one of the months before
    val weighedDays = weighIns.map { it.date }.filter { it in start..end }.distinct()
    if (weighedDays.size < MAINTENANCE_MIN_WEIGH_INS || ChronoUnit.DAYS.between(weighedDays.min(), weighedDays.max()) < WEIGHT_PACE_MIN_SPAN_DAYS) {
        return MaintenanceEstimate.NeedsWeighIns
    }
    val pace = weeklyPaceKg(weightTrend(weighIns.filter { !it.date.isAfter(end) }), end) ?: return MaintenanceEstimate.NeedsWeighIns
    if (pace.isUnclear) return MaintenanceEstimate.UnclearWeight

    val weeklyChangeKg = if (pace.isSteady) 0.0 else pace.kgPerWeek
    val kcal = days.map { inWindow.getValue(it) }.average() - weeklyChangeKg * KCAL_PER_KG / 7.0
    if (kcal !in LIKELY_MAINTENANCE_KCAL) return MaintenanceEstimate.Unlikely
    return MaintenanceEstimate.Ready((kcal / 10.0).roundToInt() * 10, days.size, finishedOnly, pace)
}

/** The first weigh-in day an estimate on [today] can read: the furthest back a pace reaches. */
internal fun maintenanceWeighInsFrom(today: LocalDate): LocalDate = today.minusDays(WEIGHT_PACE_MAX_WINDOW_DAYS)

/** The estimate's first line: "Your estimate: about 2,350 kcal a day", or what is missing for one. */
internal fun maintenanceEstimateTitle(estimate: MaintenanceEstimate): String = when (estimate) {
    is MaintenanceEstimate.Ready -> "Your estimate: about ${wholeNumber(estimate.kcal)} kcal a day"
    is MaintenanceEstimate.NeedsDays -> {
        val days = if (estimate.more == 1) "1 more day" else "${estimate.more} more days"
        if (estimate.finishedOnly) "Finish $days for your own estimate" else "Log $days for your own estimate"
    }
    MaintenanceEstimate.NeedsWeighIns -> "Log your weight for your own estimate"
    MaintenanceEstimate.UnclearWeight -> "No estimate yet: your weight trend is not clear"
    MaintenanceEstimate.Unlikely -> "No estimate: your logs and your weight do not fit together"
}

/** The line under it: what the estimate is based on, or what would give one. */
internal fun maintenanceEstimateBasis(estimate: MaintenanceEstimate, isImperial: Boolean): String = when (estimate) {
    is MaintenanceEstimate.Ready -> {
        val kind = if (estimate.finishedOnly) "finished" else "logged"
        val weight = if (estimate.pace.isSteady) {
            "a steady weight"
        } else {
            "a weight change of ${weightPaceText(estimate.pace.kgPerWeek, isImperial)}"
        }
        val weeks = weightPaceWeeksText(estimate.pace.windowDays).let { if (it.isEmpty()) "" else " $it" }
        "From ${estimate.days} $kind days in the last $MAINTENANCE_WINDOW_DAYS and $weight$weeks. An estimate, not medical advice."
    }
    is MaintenanceEstimate.NeedsDays -> if (estimate.finishedOnly) {
        "It needs $MAINTENANCE_MIN_DAYS of the last $MAINTENANCE_WINDOW_DAYS days marked \"Done logging\", and your weight."
    } else {
        "It needs $MAINTENANCE_MIN_DAYS of the last $MAINTENANCE_WINDOW_DAYS days with food, and your weight."
    }
    MaintenanceEstimate.NeedsWeighIns -> "It needs $MAINTENANCE_MIN_WEIGH_INS weigh-ins from the last $MAINTENANCE_WINDOW_DAYS days, over a week or more."
    MaintenanceEstimate.UnclearWeight -> "It goes up and down more than it moves. More weigh-ins make it clear."
    MaintenanceEstimate.Unlikely -> "Check that whole days are logged and that no weigh-in is mistyped."
}

/** Said in place of "Use this" once the field holds the estimate: the button saves nothing itself. */
internal const val MAINTENANCE_FILLED_TEXT = "It is in the field above. Save to use it from tomorrow."

/**
 * The estimate under Profile's "Maintenance calories". "Use this" only fills that field
 * ([onUse]); nothing changes until the user saves. [fieldKcal] is what the field holds now.
 */
@Composable
internal fun MaintenanceEstimateNotice(
    estimate: MaintenanceEstimate,
    isImperial: Boolean,
    fieldKcal: Double?,
    /** The field holds a number that is not saved yet. */
    isUnsaved: Boolean,
    onUse: (Int) -> Unit
) {
    NoticePanel(icon = Ph.TrendUp.light, tint = AppColors.TextSecondary) {
        Text(text = maintenanceEstimateTitle(estimate), style = AppTypography.Body2, color = AppColors.TextPrimary)
        Text(text = maintenanceEstimateBasis(estimate, isImperial), style = NoteStyle, color = AppColors.TextSecondary)
        if (estimate is MaintenanceEstimate.Ready) {
            if (fieldKcal != estimate.kcal.toDouble()) {
                InlineAction(text = "Use this", onClick = { onUse(estimate.kcal) })
            } else if (isUnsaved) {
                Text(text = MAINTENANCE_FILLED_TEXT, style = NoteStyle, color = AppColors.TextPrimary)
            }
        }
    }
}
