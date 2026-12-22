package com.macrobase.app.feature.statistics

import com.macrobase.app.core.designsystem.Ph
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.macrobase.app.domain.model.ConsistencyStatistics

/**
 * Where a Stats empty state's button leads: [onLogFood] opens the food search for the meal of the
 * time of day and today, as the "+" sheet's search does; [onLogWeight] opens the Weight screen with
 * its log dialog; [onGoHome] opens today's Home, where a day is marked done; [onOpenFood] opens a
 * food's detail page, as Search does (the Averages view's most logged foods). Given once around the
 * views, so a view's own call (such as the two that only take the ViewModel) needs no new argument.
 */
@Immutable
internal class StatsActions(
    val onLogFood: () -> Unit,
    val onLogWeight: () -> Unit,
    val onGoHome: () -> Unit = {},
    val onOpenFood: (Long) -> Unit = {}
) {
    /** What [action]'s button does. */
    fun forEmptyState(action: StatsEmptyAction): () -> Unit = when (action) {
        StatsEmptyAction.LOG_FOOD -> onLogFood
        StatsEmptyAction.GO_HOME -> onGoHome
    }
}

/** The empty states' actions; none outside the Stats screen. */
internal val LocalStatsActions = staticCompositionLocalOf { StatsActions(onLogFood = {}, onLogWeight = {}) }

/** The empty states' button words. */
internal const val STATS_LOG_FOOD = "Log food"
internal const val STATS_LOG_WEIGHT = "Log weight"
internal const val STATS_GO_HOME = "Go to Home"

/** The button under the Averages and Patterns empty states, with its words and icon. */
internal enum class StatsEmptyAction(val text: String, val icon: Ph) {
    /** Logged days: "Log food", to the food search. */
    LOG_FOOD(STATS_LOG_FOOD, Ph.Plus),

    /** Finished days: "Go to Home", where the sentence above it says days are marked done. */
    GO_HOME(STATS_GO_HOME, Ph.House)
}

/**
 * The Averages and Patterns empty states' button: counting finished days only, they ask for days
 * marked done on Home, so the button goes to Home (today); counting every logged day, "Log food".
 */
internal fun statsEmptyAction(finishedDaysOnly: Boolean): StatsEmptyAction =
    if (finishedDaysOnly) StatsEmptyAction.GO_HOME else StatsEmptyAction.LOG_FOOD

/** Weight, for a range with no weigh-in. */
internal const val WEIGHT_EMPTY_TITLE = "No weigh-ins in this range"
internal const val WEIGHT_EMPTY_TEXT = "Log your weight to see its trend and weekly pace here."

/** Consistency, for a range with no day logged. */
internal const val CONSISTENCY_EMPTY_TITLE = "No days logged in this range"
internal const val CONSISTENCY_EMPTY_TEXT = "Each day you log food shows here, coloured by its calories against your target."

/** Averages, when no day counts; the sentence under it is [averagesEmptyMessage]. */
internal const val AVERAGES_EMPTY_TITLE = "No averages yet"

/** Patterns, below the days they need; the sentence under it is [patternsNeedMoreText]. */
internal const val PATTERNS_EMPTY_TITLE = "Not enough days yet"

/** Rank history, before a first rank. */
internal const val RANK_EMPTY_TITLE = "No rank yet"
internal const val RANK_EMPTY_TEXT = "Log 7 days to get your first rank."

/**
 * Whether the Consistency view shows its empty state: its figures have arrived and no day of the
 * range has food logged, today included. Days before the first log and an empty today count as
 * none, so a new user sees the way to start instead of a grid with nothing in it.
 */
internal fun consistencyIsEmpty(stats: ConsistencyStatistics?): Boolean = stats != null && stats.loggedDaysCount == 0
