package com.macrobase.app

import com.macrobase.app.domain.model.ConsistencyStatistics
import com.macrobase.app.feature.statistics.RANK_EMPTY_TEXT
import com.macrobase.app.feature.statistics.STATS_LOG_FOOD
import com.macrobase.app.feature.statistics.STATS_LOG_WEIGHT
import com.macrobase.app.feature.statistics.consistencyIsEmpty
import com.macrobase.app.feature.weight.WeightGraphPanel
import com.macrobase.app.feature.weight.weightGraphPanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Each Stats view's empty state is the shared one, with one button that leads to the fix (Phase 5, step 5.6). */
class StatsEmptyStateTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    /** The MbEmptyState whose title is [titleArg] (as written in the call), up to its closing bracket. */
    private fun String.emptyStateWith(titleArg: String): String {
        val at = indexOf("title = $titleArg,")
        assertTrue("missing: $titleArg", at >= 0)
        val start = lastIndexOf("MbEmptyState(", at)
        assertTrue("not an MbEmptyState: $titleArg", start >= 0 && !substring(start, at).contains("\n)"))
        return substring(start, indexOf(")\n", at))
    }

    private val stats = source("feature/statistics/StatisticsScreen.kt")
    private val patterns = source("feature/statistics/PatternsTab.kt")
    private val rank = source("feature/statistics/RankHistoryTab.kt")

    @Test
    fun weightOffersToLogAWeighIn() {
        val state = stats.emptyStateWith("WEIGHT_EMPTY_TITLE")

        assertTrue(state.contains("icon = Ph.Scales.light,"))
        assertTrue(state.contains("actionText = STATS_LOG_WEIGHT,"))
        assertTrue(state.contains("onAction = LocalStatsActions.current.onLogWeight,"))
        assertTrue(state.contains("actionIcon = Ph.Plus.regular"))
        assertEquals("Log weight", STATS_LOG_WEIGHT)
    }

    @Test
    fun consistencyAndAveragesOfferToLogFood() {
        val consistency = stats.emptyStateWith("CONSISTENCY_EMPTY_TITLE")
        val averages = stats.emptyStateWith("AVERAGES_EMPTY_TITLE")

        assertTrue(consistency.contains("icon = Ph.CalendarCheck.light,"))
        assertTrue(averages.contains("icon = Ph.ChartPieSlice.light,"))
        // The Averages sentence stays word for word, as the empty state's text
        assertTrue(averages.contains("text = averagesEmptyMessage(uiState.finishedDaysOnly),"))
        assertTrue(consistency.contains("actionText = STATS_LOG_FOOD,"))
        assertTrue(consistency.contains("onAction = LocalStatsActions.current.onLogFood,"))
        // Averages: "Log food" counting logged days, "Go to Home" counting finished days (statsEmptyAction)
        assertTrue(stats.contains("val action = statsEmptyAction(uiState.finishedDaysOnly)"))
        assertTrue(averages.contains("actionText = action.text,"))
        assertTrue(averages.contains("onAction = LocalStatsActions.current.forEmptyState(action),"))
        assertEquals("Log food", STATS_LOG_FOOD)
        assertFalse(stats.contains("StatsMessagePanel(text = averagesEmptyMessage"))
    }

    @Test
    fun patternsAndRankHistoryKeepTheirSentencesAndOfferToLogFood() {
        val needMore = patterns.emptyStateWith("PATTERNS_EMPTY_TITLE")
        val noRank = rank.emptyStateWith("RANK_EMPTY_TITLE")

        assertTrue(needMore.contains("text = patternsNeedMoreText(report.daysNeeded, state.finishedDaysOnly),"))
        assertTrue(needMore.contains("icon = Ph.ChartBar.light,"))
        assertTrue(noRank.contains("text = RANK_EMPTY_TEXT,"))
        assertTrue(noRank.contains("icon = Ph.Trophy.light,"))
        assertEquals("Log 7 days to get your first rank.", RANK_EMPTY_TEXT)
        assertTrue(noRank.contains("onAction = LocalStatsActions.current.onLogFood,"))
        assertTrue(noRank.contains("actionIcon = Ph.Plus.regular"))
        // Patterns: "Log food" counting logged days, "Go to Home" counting finished days (statsEmptyAction)
        assertTrue(patterns.contains("report.daysNeeded > 0 -> statsEmptyAction(state.finishedDaysOnly).let { action ->"))
        assertTrue(needMore.contains("onAction = LocalStatsActions.current.forEmptyState(action),"))
        assertTrue(needMore.contains("actionIcon = action.icon.regular"))
    }

    // The buttons take their routes from LogContext, as every way of starting a log does (BUG-003)
    @Test
    fun theButtonsOpenTheSearchAndTheWeightLogForToday() {
        val graph = source("core/navigation/NavGraph.kt")

        assertTrue(graph.contains("onLogFood = { navController.navigate(LogContext(date = null, meal = homeViewModel.currentMeal()).searchRoute) },"))
        assertTrue(graph.contains("onLogWeight = { navController.navigate(LogContext(date = null, meal = homeViewModel.currentMeal()).weightLogRoute) }"))
        assertTrue(stats.contains("CompositionLocalProvider(LocalStatsActions provides actions)"))
    }

    private fun consistency(logged: Int) = ConsistencyStatistics(
        startDate = LocalDate.of(2026, 11, 13),
        endDate = LocalDate.of(2026, 12, 12),
        totalEligibleDays = 30,
        loggedDaysCount = logged,
        consistencyScorePercentage = if (logged == 0) 0 else 50
    )

    @Test
    fun consistencyIsEmptyOnlyOnceItsFiguresSayNoDayWasLogged() {
        assertTrue(consistencyIsEmpty(consistency(logged = 0)))
        assertFalse(consistencyIsEmpty(consistency(logged = 1)))
        // Not yet known is the loading look, never the empty state
        assertFalse(consistencyIsEmpty(null))
    }

    // One weigh-in is a chart of a single dot, not the empty state
    @Test
    fun oneWeighInIsAChartNotAnEmptyState() {
        assertEquals(WeightGraphPanel.GRAPH, weightGraphPanel(loaded = true, entryCount = 1))
        assertEquals(WeightGraphPanel.NEEDS_MORE, weightGraphPanel(loaded = true, entryCount = 0))
    }
}
