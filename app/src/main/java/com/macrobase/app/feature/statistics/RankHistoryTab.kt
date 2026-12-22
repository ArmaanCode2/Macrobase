package com.macrobase.app.feature.statistics

import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbEmptyState
import com.macrobase.app.core.util.AppDates
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macrobase.app.core.config.RankScoringConfig
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.domain.model.rank.BestRank
import com.macrobase.app.domain.model.rank.PastSeason
import com.macrobase.app.domain.model.rank.RankProfile
import com.macrobase.app.domain.model.rank.RatingPoint
import com.macrobase.app.domain.model.rank.ratingToRankTier
import com.macrobase.app.domain.model.windowStart
import com.macrobase.app.feature.rank.bestRankLine
import com.macrobase.app.feature.weight.WeightGraphHelper
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** The spans the Rank History tab can show. */
enum class RankHistoryInterval(val label: String) {
    DAYS_30("30 days"),
    DAYS_90("90 days"),
    SEASON("This season"),
    ALL("All")
}

/** The Rank History tab: the rating after each day that ended, and each season's best rank. */
data class RankHistoryUiState(
    val interval: RankHistoryInterval = RankHistoryInterval.DAYS_30,
    val points: List<RatingPoint> = emptyList(),
    val bestThisSeason: BestRank? = null,
    val pastSeasons: List<PastSeason> = emptyList(),
    /** The day each season after the first started, where the graph draws a dashed line. */
    val resetDates: List<LocalDate> = emptyList(),
    /** False until a first rank was established in any season. */
    val hasRank: Boolean = false,
    /** This season has fewer than 7 logged days, so no rank of its own yet. */
    val seasonIsProvisional: Boolean = false,
    /** Dates from another year than this one name their year: the ViewModel's clock gives it. */
    val currentYear: Int,
    val isLoading: Boolean = true
)

/**
 * [profile]'s ratings within [interval]. The day ranges count back from the last day that ended,
 * as the other averages do, since today is not in the rating until it ends.
 */
internal fun rankHistoryPoints(profile: RankProfile, interval: RankHistoryInterval, today: LocalDate): List<RatingPoint> {
    val lastEndedDay = today.minusDays(1)
    val from = when (interval) {
        RankHistoryInterval.DAYS_30 -> windowStart(lastEndedDay, 30)
        RankHistoryInterval.DAYS_90 -> windowStart(lastEndedDay, 90)
        RankHistoryInterval.SEASON -> profile.season?.start ?: LocalDate.MIN
        RankHistoryInterval.ALL -> LocalDate.MIN
    }
    return profile.ratingHistory.filter { !it.date.isBefore(from) }
}

internal fun rankHistoryState(profile: RankProfile, interval: RankHistoryInterval, today: LocalDate) = RankHistoryUiState(
    interval = interval,
    points = rankHistoryPoints(profile, interval, today),
    bestThisSeason = profile.bestThisSeason,
    pastSeasons = profile.pastSeasons,
    resetDates = (profile.pastSeasons.map { it.season } + listOfNotNull(profile.season))
        .filter { it.number > 1 }
        .map { it.start },
    hasRank = profile.ratingHistory.isNotEmpty(),
    seasonIsProvisional = profile.isProvisional,
    currentYear = today.year,
    isLoading = false
)

/**
 * The ratings the graph's height covers: from the start of the lowest rank in [points] to the
 * start of the rank above the highest, so a low rank is not a flat line along the bottom.
 */
internal fun rankAxisRange(points: List<RatingPoint>): IntRange {
    val perRank = RankScoringConfig.RR_PER_RANK
    val low = (points.minOfOrNull { it.rating } ?: 0) / perRank * perRank
    val high = ((points.maxOfOrNull { it.rating } ?: 0) / perRank + 1) * perRank
    return low..high.coerceAtMost(perRank * RankScoringConfig.TOTAL_RANKS)
}

/**
 * Where the "Reset" label starts for a reset line at [lineX]: [gap] right of the line, or [gap]
 * left of it when it would run past [rightLimit] (a reset near the chart's last day), never left
 * of the canvas.
 */
internal fun rankResetLabelX(lineX: Float, labelWidth: Float, gap: Float, rightLimit: Float): Float =
    if (lineX + gap + labelWidth <= rightLimit) lineX + gap else (lineX - gap - labelWidth).coerceAtLeast(0f)

/**
 * The indexes of [points] that stand alone in their season on the graph: no day of the same season
 * just before or after them, so the season's line has no length there and needs a dot to show.
 */
internal fun rankLonePoints(points: List<RatingPoint>): List<Int> = points.indices.filter { i ->
    val season = points[i].seasonNumber
    points.getOrNull(i - 1)?.seasonNumber != season && points.getOrNull(i + 1)?.seasonNumber != season
}

/** "12 Oct \u2022 Fat Bear I \u2022 83 RR", as the rank screen names a day; another year's day names its year. */
internal fun rankPointLabel(point: RatingPoint, currentYear: Int): String =
    "${graphDate(point.date, currentYear)} \u2022 " +
        "${ratingToRankTier(point.rating).displayName} \u2022 ${point.rating % RankScoringConfig.RR_PER_TIER} RR"

/** "12 Oct", or "12 Oct 2026" for a day in another year than [currentYear]. */
internal fun graphDate(date: LocalDate, currentYear: Int): String =
    AppDates.day(date, currentYear)

/** "29 Aug 2026 \u2013 28 Aug 2027 \u2022 best Gym Cat II". */
internal fun pastSeasonLine(past: PastSeason): String {
    val span = "${AppDates.dayWithYear(past.season.start)} \u2013 ${AppDates.dayWithYear(past.season.nextReset.minusDays(1))}"
    val best = past.best
    return if (best == null) "$span \u2022 no rank" else "$span \u2022 best ${best.rankTier.displayName}"
}

/** Collects the rank only while this tab is on screen: building it replays the whole diary. */
@Composable
internal fun RankHistoryTabRoute(viewModel: StatisticsViewModel) {
    val state by viewModel.rankHistory.collectAsStateWithLifecycle()
    RankHistoryTab(state = state, onSelectInterval = viewModel::onSelectRankInterval)
}

/**
 * Rank history: the range chips, then the rank over time (the chart, or why it is empty), the
 * best rank this season and the past seasons; or the loading or no-rank text.
 */
@Composable
internal fun RankHistoryTab(state: RankHistoryUiState, onSelectInterval: (RankHistoryInterval) -> Unit) {
    StatsPage(
        chips = {
            RankHistoryInterval.entries.forEach { interval ->
                MbChip(
                    text = interval.label,
                    selected = state.interval == interval,
                    onClick = { onSelectInterval(interval) }
                )
            }
        }
    ) {
        when {
            state.isLoading -> StatsFirstLoad()
            !state.hasRank -> MbEmptyState(
                icon = Ph.Trophy.light,
                title = RANK_EMPTY_TITLE,
                text = RANK_EMPTY_TEXT,
                actionText = STATS_LOG_FOOD,
                onAction = LocalStatsActions.current.onLogFood,
                actionIcon = Ph.Plus.regular
            )
            else -> RankHistoryContent(state)
        }
    }
}

@Composable
private fun RankHistoryContent(state: RankHistoryUiState) {
    StatsSectionHeading(text = "Rank over time")
    Text(
        text = "Your rank after each day that ended. Tap the line for a day. A dashed line marks a yearly reset.",
        style = StatsNoteStyle,
        color = AppColors.TextSecondary,
        modifier = Modifier.padding(top = 4.dp)
    )
    Spacer(modifier = Modifier.height(10.dp))

    MbPanel(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 10.dp)
    ) {
        if (state.points.isEmpty()) {
            Text(
                text = if (state.seasonIsProvisional && state.interval == RankHistoryInterval.SEASON) {
                    "This season's rank starts after 7 logged days."
                } else {
                    "No ranked days in this range."
                },
                style = AppTypography.Body2,
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)
            )
        } else {
            RankHistoryGraph(
                points = state.points,
                resetDates = state.resetDates,
                currentYear = state.currentYear,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            )
        }
    }

    val best = state.bestThisSeason
    if (best != null) {
        Text(
            text = bestRankLine(best),
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 10.dp)
        )
    }

    if (state.pastSeasons.isNotEmpty()) {
        Spacer(modifier = Modifier.height(AppSpacing.sectionGap))
        StatsSectionHeading(text = "Past seasons")
        Spacer(modifier = Modifier.height(10.dp))
        MbPanel(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = AppSpacing.panelPadding, vertical = 4.dp)
        ) {
            // The latest first
            state.pastSeasons.asReversed().forEachIndexed { index, past ->
                if (index > 0) HorizontalDivider(color = AppColors.Divider, thickness = 1.dp)
                Text(
                    text = pastSeasonLine(past),
                    style = AppTypography.Body2,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(vertical = 10.dp)
                )
            }
        }
    }
}

/**
 * The rating after each day in [points], the oldest first (design.txt C18), with a gridline at
 * the start of each rank the graph covers, labelled with the rank's name. Days are placed by date;
 * each season is its own line, and a dashed line marks the day a new season started, from
 * [resetDates]. Tapping shows the nearest day with a dashed guide, a hollow dot and its label.
 */
@Composable
private fun RankHistoryGraph(points: List<RatingPoint>, resetDates: List<LocalDate>, currentYear: Int, modifier: Modifier = Modifier) {
    val axis = remember(points) { rankAxisRange(points) }
    val firstDay = points.first().date.toEpochDay()
    val lastDay = points.last().date.toEpochDay()
    val textMeasurer = rememberTextMeasurer()

    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    // Where the last draw put each point, for the tap; not state, so drawing does not recompose
    val pointOffsets = remember { mutableListOf<Offset>() }

    Canvas(
        modifier = modifier.pointerInput(points) {
            detectTapGestures { tap ->
                // The day under the finger, by x alone, so a flat line is easy to hit
                selectedIndex = pointOffsets.indices.minByOrNull { abs(pointOffsets[it].x - tap.x) }
            }
        }
    ) {
        val paddingLeft = 4.dp.toPx()
        val paddingRight = 8.dp.toPx()
        val paddingTop = 12.dp.toPx()
        val paddingBottom = 22.dp.toPx()
        val plotWidth = size.width - paddingLeft - paddingRight
        val plotHeight = size.height - paddingTop - paddingBottom
        val plotBottom = paddingTop + plotHeight
        val axisSpan = (axis.last - axis.first).coerceAtLeast(1)

        fun yOf(rating: Int) = paddingTop + plotHeight - (rating - axis.first).toFloat() / axisSpan * plotHeight
        fun xOf(date: LocalDate) = if (lastDay == firstDay) {
            paddingLeft + plotWidth / 2f
        } else {
            paddingLeft + (date.toEpochDay() - firstDay).toFloat() / (lastDay - firstDay) * plotWidth
        }

        // 1. A gridline where each rank the graph covers starts, named above it
        for (rating in axis step RankScoringConfig.RR_PER_RANK) {
            val y = yOf(rating)
            drawLine(AppColors.ChartGrid, Offset(paddingLeft, y), Offset(size.width - paddingRight, y), strokeWidth = 1.dp.toPx())
            if (rating < axis.last) {
                val label = textMeasurer.measure(ratingToRankTier(rating).rank.displayName, ChartLabelStyle)
                drawText(label, topLeft = Offset(paddingLeft + 2.dp.toPx(), y - 3.dp.toPx() - label.size.height))
            }
        }

        // 2. The day a new season started
        val offsets = points.map { Offset(xOf(it.date), yOf(it.rating)) }
        pointOffsets.clear()
        pointOffsets.addAll(offsets)
        val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        for (reset in resetDates) {
            if (reset.toEpochDay() in firstDay..lastDay) {
                val x = xOf(reset)
                drawLine(
                    color = AppColors.TextMuted,
                    start = Offset(x, paddingTop),
                    end = Offset(x, plotBottom),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashes
                )
                // Left of the line when a reset near the last day would cut it off at the right (audit BUG-015)
                val label = textMeasurer.measure("Reset", ChartLabelStyle)
                val labelX = rankResetLabelX(x, label.size.width.toFloat(), gap = 3.dp.toPx(), rightLimit = size.width - paddingRight)
                drawText(label, topLeft = Offset(labelX, paddingTop))
            }
        }

        // 3. The tapped day's guide, under the line
        val selected = selectedIndex?.takeIf { it in points.indices && it in offsets.indices }
        if (selected != null) drawChartGuide(offsets[selected].x, paddingTop, plotBottom)

        // 4. The rating, one line per season, and the newest day's dot
        val path = Path()
        points.forEachIndexed { i, point ->
            val o = offsets[i]
            if (i == 0 || point.seasonNumber != points[i - 1].seasonNumber) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        drawPath(path, AppColors.ChartLine, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // A season with one day in range has no line: a dot of the line's colour shows it (BUG-015)
        for (i in rankLonePoints(points)) {
            if (i != offsets.lastIndex) drawCircle(AppColors.ChartLine, radius = 3.dp.toPx(), center = offsets[i])
        }
        drawChartEndDot(offsets.last())

        // 5. The first and last dates
        val firstLabel = textMeasurer.measure(graphDate(points.first().date, currentYear), ChartLabelStyle)
        drawText(firstLabel, topLeft = Offset(paddingLeft, size.height - firstLabel.size.height))
        if (points.size > 1) {
            val lastLabel = textMeasurer.measure(graphDate(points.last().date, currentYear), ChartLabelStyle)
            drawText(lastLabel, topLeft = Offset(size.width - paddingRight - lastLabel.size.width, size.height - lastLabel.size.height))
        }

        // 6. The tapped day: a hollow dot and its label
        if (selected != null) {
            val at = offsets[selected]
            if (selected != offsets.lastIndex) drawChartHollowDot(at)

            val label = textMeasurer.measure(rankPointLabel(points[selected], currentYear), ChartTooltipStyle)
            val bounds = WeightGraphHelper.calculateTooltipBounds(
                point = at,
                tooltipWidth = label.size.width + 16.dp.toPx(),
                tooltipHeight = label.size.height + 10.dp.toPx(),
                canvasWidth = size.width,
                canvasHeight = size.height,
                marginPx = 4.dp.toPx()
            )
            drawChartTooltipBox(bounds)
            drawText(
                label,
                topLeft = Offset(
                    bounds.leftX + (bounds.width - label.size.width) / 2f,
                    bounds.topY + (bounds.height - label.size.height) / 2f
                )
            )
        }
    }
}
