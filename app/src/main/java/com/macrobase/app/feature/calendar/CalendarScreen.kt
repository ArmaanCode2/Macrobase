package com.macrobase.app.feature.calendar

import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.Flow
import com.macrobase.app.core.util.stateKeptWhileAway
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import com.macrobase.app.domain.repository.PreferencesRepository
import androidx.compose.foundation.shape.CircleShape
import com.macrobase.app.feature.statistics.statsReloading
import com.macrobase.app.core.util.AppDates
import kotlinx.coroutines.flow.combine
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.navigation.LocalDockInset
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.usecase.GetCalendarAdherenceUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import com.macrobase.app.core.util.DeviceClock
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

data class CalendarDayCellModel(
    val date: LocalDate,
    val dayNumber: Int,
    val isCurrentMonth: Boolean,
    val isToday: Boolean,
    val isFuture: Boolean,
    val loggedCalories: Double,
    val calorieGoal: Double,
    val performanceCategory: CalendarPerformanceConfig.PerformanceCategory,
    /** A day drawn before its month has loaded: its number and place are known, how it went is not. */
    val isPlaceholder: Boolean = false,
    /** Marked "Done logging" on Home: a small mark in its corner. Joined in the ViewModel, not saved with the month. */
    val isFinished: Boolean = false,
    /**
     * A day of the month before the first diary entry with calories: there was nothing to miss yet,
     * so it is neither counted nor drawn as missed, but has a faint dashed outline of its own.
     * Worked out in the ViewModel, not saved with the month.
     */
    val isBeforeFirstLog: Boolean = false
)

data class CalendarUiState(
    val displayedYearMonth: YearMonth = YearMonth.now(),
    val dayCells: List<CalendarDayCellModel> = emptyList(),
    val daysMissed: Int = 0,
    val greenPercentage: Int = 0,
    val isLoading: Boolean = false,
    /** True once the month's days have arrived; the first state is drawn before they do. */
    val isLoaded: Boolean = false,
    val today: LocalDate = LocalDate.now(),
    /**
     * The month shown is the one asked for, but worked out from the data as it was before a change
     * since (a restored backup, food logged elsewhere): it shows dimmed until the new one arrives.
     */
    val isReloading: Boolean = false
)

/**
 * The days of [yearMonth]'s grid in order, Sunday first: the last days of the month before that
 * fill its first week, the month itself, and the first days of the next month that fill its last
 * week. Always whole weeks, so it also says how many rows the grid has ([calendarWeekRows]).
 */
internal fun calendarGridDates(yearMonth: YearMonth): List<LocalDate> {
    val first = yearMonth.atDay(1)
    // Sunday = 0, Monday = 1, ..., Saturday = 6
    val leading = first.dayOfWeek.value % 7
    val filled = leading + yearMonth.lengthOfMonth()
    val trailing = (7 - filled % 7) % 7
    return (-leading until yearMonth.lengthOfMonth() + trailing).map { first.plusDays(it.toLong()) }
}

/** How many week rows [yearMonth]'s grid has: 4, 5 or 6. */
internal fun calendarWeekRows(yearMonth: YearMonth): Int = calendarGridDates(yearMonth).size / 7

/**
 * [yearMonth]'s grid before its days have loaded: every day in its place with its number, none
 * judged yet. The grid has its final size from the first frame, and the days only take their colours.
 */
internal fun calendarPlaceholderCells(yearMonth: YearMonth, today: LocalDate): List<CalendarDayCellModel> =
    calendarGridDates(yearMonth).map { date ->
        CalendarDayCellModel(
            date = date,
            dayNumber = date.dayOfMonth,
            isCurrentMonth = YearMonth.from(date) == yearMonth,
            isToday = date == today,
            isFuture = date.isAfter(today),
            loggedCalories = 0.0,
            calorieGoal = 0.0,
            performanceCategory = CalendarPerformanceConfig.PerformanceCategory.EMPTY_MISSED,
            isPlaceholder = true
        )
    }

/** The cells the grid draws for [state]: its days once they have loaded, their placeholders until then. */
internal fun calendarCellsToShow(state: CalendarUiState): List<CalendarDayCellModel> =
    if (state.dayCells.isNotEmpty()) state.dayCells else calendarPlaceholderCells(state.displayedYearMonth, state.today)

/** The "Days missed" tile's value; a dash until the month has loaded, never "0 days". */
internal fun calendarMissedText(daysMissed: Int, loaded: Boolean): String =
    if (loaded) "$daysMissed ${if (daysMissed == 1) "day" else "days"}" else "-"

/**
 * The line under the legend: what "on target" means, by the rule the colours follow
 * ([CalendarPerformanceConfig.evaluatePerformance]): "On target means over 85% and up to 105% of
 * the day's calorie target."
 */
fun onTargetRuleText(): String {
    val low = (CalendarPerformanceConfig.OPTIMAL_MIN_RATIO * 100.0).roundToInt()
    val high = (CalendarPerformanceConfig.OPTIMAL_MAX_RATIO * 100.0).roundToInt()
    return "On target means over $low% and up to $high% of the day's calorie target."
}

/**
 * The day the calendar starts counting from: the first diary entry with calories ([firstEntry]),
 * or an earlier day of [month] with calories logged, which the two reads can show for a moment
 * while a new entry lands. Null when nothing with calories was ever logged.
 */
internal fun calendarFirstLogDay(firstEntry: LocalDate?, month: List<CalendarDaySummary>): LocalDate? =
    (listOfNotNull(firstEntry) + month.filter { it.loggedCalories > 0.0 }.map { it.date }).minOrNull()

/**
 * Whether [day] counts in the month's summary, as a missed or a logged day: a day before [today],
 * or today once [calories] are logged (BUG-032), and never a day before [firstLog], the first day
 * with calories; with nothing with calories ever logged ([firstLog] null) no day counts. The Consistency view
 * counts the same days.
 */
internal fun calendarDayCounts(day: LocalDate, today: LocalDate, calories: Double, firstLog: LocalDate?): Boolean {
    if (firstLog == null || day.isBefore(firstLog)) return false
    return day.isBefore(today) || (day == today && calories > 0.0)
}

/** The cells with each day marked "Done logging" on Home flagged, as [finishedDays] holds them. */
internal fun withFinishedDays(cells: List<CalendarDayCellModel>, finishedDays: Set<LocalDate>): List<CalendarDayCellModel> =
    if (finishedDays.isEmpty() && cells.none { it.isFinished }) cells else cells.map { it.copy(isFinished = it.date in finishedDays) }

/**
 * Whether the days drawn are of the month the header names: after an arrow or a swipe the header
 * names the month asked for ([chosenMonth]) at once, while the days and the summary are still the
 * month before's, dimmed, until the new month's arrive. Until then a tap on a day opens nothing:
 * "15" under "January" would open 15 December.
 */
internal fun calendarShowsChosenMonth(chosenMonth: YearMonth?, shownMonth: YearMonth): Boolean =
    chosenMonth == null || chosenMonth == shownMonth

/**
 * Whether [cell] has the faint dashed outline of a day before the first log: a day of the month
 * shown, before the first diary entry with calories, so neither missed nor still to come.
 */
internal fun calendarCellIsBeforeFirstLog(cell: CalendarDayCellModel): Boolean =
    cell.isCurrentMonth && !cell.isPlaceholder && cell.isBeforeFirstLog

/** The "Days on target" tile's value; a dash until the month has loaded, never "0%". */
internal fun calendarOnTargetText(greenPercentage: Int, loaded: Boolean): String = if (loaded) "$greenPercentage%" else "-"

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(
    private val getCalendarAdherenceUseCase: GetCalendarAdherenceUseCase,
    private val clock: Clock = DeviceClock,
    /** Where the days marked "Done logging" come from; null marks none. */
    preferencesRepository: PreferencesRepository? = null
) : ViewModel() {

    private val _displayedYearMonth = MutableStateFlow(YearMonth.now(clock))
    val displayedYearMonth: StateFlow<YearMonth> = _displayedYearMonth.asStateFlow()

    // Today as of the last time the screen was shown, so a calendar kept open overnight moves on (BUG-029)
    private val today = MutableStateFlow(LocalDate.now(clock))

    /** How many times the data behind the months has changed: a month kept from an older count dims until the new one arrives. */
    private val dataGeneration: Flow<Long> = getCalendarAdherenceUseCase.observeDataGeneration().distinctUntilChanged()

    /**
     * The day of the first diary entry with calories, read once for every month: a month change
     * no longer reads it again. Shared with its last value, never a made-up null at first, as null
     * would draw every past day as before the first log for a moment.
     */
    private val firstLogDate: SharedFlow<LocalDate?> = getCalendarAdherenceUseCase.observeFirstLogDate()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    /** A month worked out, with the data's count it was asked for at. */
    private class KeptMonth(val generation: Long, val state: CalendarUiState)

    // Each summary carries the goal in force on its day, so a goal change never recolours history (BUG-049).
    // The first entry with calories joins the month here, so the saved month means what it did
    private val month: Flow<KeptMonth> = combine(_displayedYearMonth, today, dataGeneration) { ym, day, generation -> Triple(ym, day, generation) }
        .distinctUntilChanged()
        .flatMapLatest { (ym, day, generation) ->
            combine(
                getCalendarAdherenceUseCase.observe(ym.year, ym.monthValue),
                firstLogDate
            ) { summaries, firstEntry -> KeptMonth(generation, calculateMonthState(ym, summaries, day, calendarFirstLogDay(firstEntry, summaries))) }
        }

    val uiState: StateFlow<CalendarUiState> = combine(
        month,
        // The finished days join the month here, so marking one neither reloads it nor changes what is saved
        (preferencesRepository?.observeFinishedDays() ?: flowOf(emptySet())).distinctUntilChanged(),
        dataGeneration,
        _displayedYearMonth
    ) { kept, finishedDays, generation, chosen ->
        kept.state.copy(
            dayCells = withFinishedDays(kept.state.dayCells, finishedDays),
            // Only for the month asked for: the month before's days already dim while the new month loads
            isReloading = kept.generation != generation && kept.state.displayedYearMonth == chosen
        )
    }.stateKeptWhileAway(
        scope = viewModelScope,
        stopTimeoutMs = 5000,
        // The month and today are known before any day is: the grid is drawn for them at once
        initialValue = CalendarUiState(displayedYearMonth = YearMonth.now(clock), today = LocalDate.now(clock)),
        generation = dataGeneration,
        // A change while away dims the kept month from the first frame back
        markStale = { state -> if (state.isLoaded && state.displayedYearMonth == _displayedYearMonth.value) state.copy(isReloading = true) else state }
    )

    fun onPreviousMonth() {
        showMonth(_displayedYearMonth.value.minusMonths(1))
    }

    fun onNextMonth() {
        showMonth(_displayedYearMonth.value.plusMonths(1))
    }

    fun onSelectMonth(yearMonth: YearMonth) {
        showMonth(yearMonth)
    }

    // Whether the calendar shows the current month, so it moves on with it when a new month starts
    private var followsCurrentMonth = true

    private fun showMonth(yearMonth: YearMonth) {
        _displayedYearMonth.value = yearMonth
        followsCurrentMonth = yearMonth == YearMonth.now(clock)
    }

    /**
     * The screen is shown again. A kept calendar that showed the current month moves on to the
     * month it is now; one the user moved to another month stays there.
     */
    fun onShown() {
        val month = YearMonth.now(clock)
        // A month the user moved to that has since become the current one follows it from now on,
        // as a tracker's picked day does (BUG-029)
        if (_displayedYearMonth.value == month) followsCurrentMonth = true
        if (followsCurrentMonth) _displayedYearMonth.value = month
        today.value = LocalDate.now(clock)
    }

    private fun calculateMonthState(
        yearMonth: YearMonth,
        summaries: List<CalendarDaySummary>,
        today: LocalDate,
        firstLog: LocalDate?
    ): CalendarUiState {
        val summariesMap = summaries.associateBy { it.date.dayOfMonth }
        // Days outside the month are padding and are never judged; they show the nearest day's goal
        val firstGoal = summaries.firstOrNull()?.calorieGoal ?: 0.0
        val lastGoal = summaries.lastOrNull()?.calorieGoal ?: 0.0

        val firstDayOfMonth = yearMonth.atDay(1)

        // The same days, in the same places, as the grid drawn before this month had loaded
        val cellModels = calendarGridDates(yearMonth).map { date ->
            val isFuture = date.isAfter(today)
            if (YearMonth.from(date) != yearMonth) {
                // A padding day of the month before or after
                CalendarDayCellModel(
                    date = date,
                    dayNumber = date.dayOfMonth,
                    isCurrentMonth = false,
                    isToday = date == today,
                    isFuture = isFuture,
                    loggedCalories = 0.0,
                    calorieGoal = if (date.isBefore(firstDayOfMonth)) firstGoal else lastGoal,
                    performanceCategory = CalendarPerformanceConfig.PerformanceCategory.EMPTY_MISSED
                )
            } else {
                val summary = summariesMap[date.dayOfMonth]
                val loggedCal = summary?.loggedCalories ?: 0.0
                val dayGoal = summary?.calorieGoal ?: 0.0

                val category = if (isFuture && loggedCal <= 0.0) {
                    CalendarPerformanceConfig.PerformanceCategory.EMPTY_MISSED
                } else {
                    CalendarPerformanceConfig.evaluatePerformance(loggedCal, dayGoal)
                }

                CalendarDayCellModel(
                    date = date,
                    dayNumber = date.dayOfMonth,
                    isCurrentMonth = true,
                    isToday = date == today,
                    isFuture = isFuture,
                    loggedCalories = loggedCal,
                    calorieGoal = dayGoal,
                    performanceCategory = category,
                    // Before the first day with calories: not a missed day, so not drawn as one
                    isBeforeFirstLog = date.isBefore(today) && (firstLog == null || date.isBefore(firstLog))
                )
            }
        }

        // Metrics Calculation:
        // Eligible days: past days of the displayed month, and today once something is logged.
        // Until then today is not a missed day, as in the rank and the heatmap (BUG-032, D7). Nor is
        // a day before the first day with calories, as in the Consistency view
        val currentMonthCells = cellModels.filter { it.isCurrentMonth }
        val eligiblePastOrTodayDays = currentMonthCells.filter { calendarDayCounts(it.date, today, it.loggedCalories, firstLog) }

        val daysMissed = eligiblePastOrTodayDays.count { it.loggedCalories <= 0.0 }
        val loggedDays = eligiblePastOrTodayDays.filter { it.loggedCalories > 0.0 }
        val optimalDays = loggedDays.filter { it.performanceCategory == CalendarPerformanceConfig.PerformanceCategory.OPTIMAL_TARGET }

        val greenPercentage = if (loggedDays.isNotEmpty()) {
            ((optimalDays.size.toDouble() / loggedDays.size.toDouble()) * 100.0).roundToInt()
        } else 0

        return CalendarUiState(
            displayedYearMonth = yearMonth,
            dayCells = cellModels,
            daysMissed = daysMissed,
            greenPercentage = greenPercentage,
            isLoading = false,
            isLoaded = true,
            today = today
        )
    }
}


@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel,
    onDateClick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()

    FoodLoggingCalendar(
        uiState = uiState,
        onPreviousMonth = { viewModel.onPreviousMonth() },
        onNextMonth = { viewModel.onNextMonth() },
        onDateClick = onDateClick,
        modifier = modifier,
        // The pinned header already names this screen "Food logging calendar"
        showTitle = false
    )
}

/** The weekday row over the grid, Sunday first like the grid. */
private val WeekDayLabels = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

/** The gap between calendar cells, across and down. */
private val CalendarCellGap = 6.dp

/**
 * The food logging calendar, shown by Statistics' Calendar view and by the Calendar screen: the
 * month with its arrows, the days coloured by how each went against its goal, the legend, the
 * month's summary and the hint. A sideways swipe on the days changes the month, and tapping a day
 * of the month opens it. The content scrolls under the pinned header and ends clear of the dock.
 * [showTitle] shows the "Food logging calendar" heading, for a screen whose header names it otherwise.
 * [chosenMonth], when given, is the month as last asked for: the header names it at once, and the
 * days of the month before stay, dimmed, until its own arrive.
 */
@Composable
fun FoodLoggingCalendar(
    uiState: CalendarUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onDateClick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    chosenMonth: YearMonth? = null
) {
    val scrollState = rememberScrollState()
    ReportContentScrolled(scrollState.rememberIsScrolled())

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = AppSpacing.screenMargin)
    ) {
        Spacer(modifier = Modifier.height(AppSpacing.sm))
        if (showTitle) {
            Text(
                text = "Food logging calendar",
                style = AppTypography.Header2,
                color = AppColors.TextPrimary,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(modifier = Modifier.height(AppSpacing.md))
        }

        // 1. The month and its arrows (not part of the swipe area)
        CalendarMonthHeader(
            yearMonth = chosenMonth ?: uiState.displayedYearMonth,
            onPreviousMonth = onPreviousMonth,
            onNextMonth = onNextMonth
        )

        Spacer(modifier = Modifier.height(AppSpacing.sm))

        // 2. The weekday row and the days: only this area handles sideways swipes
        val monthMatches = calendarShowsChosenMonth(chosenMonth, uiState.displayedYearMonth)
        var dragOffsetX by remember { mutableFloatStateOf(0f) }
        val density = LocalDensity.current
        val swipeThresholdPx = remember(density) { with(density) { 48.dp.toPx() } }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statsReloading(chosenMonth != null && chosenMonth != uiState.displayedYearMonth)
                // The month asked for, worked out before a change to the data: dimmed until the new one arrives
                .statsReloading(uiState.isReloading)
                .pointerInput(uiState.displayedYearMonth) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragOffsetX = 0f },
                        onDragCancel = { dragOffsetX = 0f },
                        onDragEnd = {
                            if (dragOffsetX < -swipeThresholdPx) {
                                // Swiped left -> advance to Next Month
                                onNextMonth()
                            } else if (dragOffsetX > swipeThresholdPx) {
                                // Swiped right -> go back to Previous Month
                                onPreviousMonth()
                            }
                            dragOffsetX = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            dragOffsetX += dragAmount
                            // Consume pointer change once horizontal intent is confirmed
                            if (kotlin.math.abs(dragOffsetX) > 10f) {
                                change.consume()
                            }
                        }
                    )
                },
            verticalArrangement = Arrangement.spacedBy(CalendarCellGap)
        ) {
            CalendarWeekHeader()

            // 7-column grid of day cells. Before the month's days arrive it is already this tall:
            // the days are in their places, and only their colours are still to come
            calendarCellsToShow(uiState).chunked(7).forEach { rowCells ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CalendarCellGap)
                ) {
                    rowCells.forEach { cell ->
                        CalendarDayCell(
                            cell = cell,
                            // The month before's days, dimmed, open nothing (calendarShowsChosenMonth)
                            onClick = { if (monthMatches) onDateClick(cell.date) },
                            enabled = monthMatches,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 3. What each colour means (not part of the swipe area), and what "on target" means
        CalendarLegend()
        Text(
            text = onTargetRuleText(),
            style = AppTypography.Caption,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 10.dp)
        )

        Spacer(modifier = Modifier.height(14.dp))

        // 4. The month's summary, dimmed with the days while they are the month before's
        CalendarPerformanceSummary(
            daysMissed = uiState.daysMissed,
            greenPercentage = uiState.greenPercentage,
            loaded = uiState.isLoaded,
            modifier = Modifier.statsReloading(!monthMatches).statsReloading(uiState.isReloading)
        )

        // 5. The hint
        Text(
            text = "Tap on any date on the calendar to review or add foods.",
            style = AppTypography.Body2.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 10.dp)
        )

        Spacer(modifier = Modifier.height(LocalDockInset.current + 16.dp))
    }
}

/**
 * The month and year between the previous and next month arrows.
 */
@Composable
fun CalendarMonthHeader(
    yearMonth: YearMonth,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    modifier: Modifier = Modifier
) {

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        MbIconButton(
            icon = Ph.CaretLeft.light,
            contentDescription = "Previous month",
            onClick = onPreviousMonth,
            iconSize = 20.dp
        )
        Text(
            text = AppDates.month(yearMonth),
            style = AppTypography.Header2,
            color = AppColors.TextPrimary
        )
        MbIconButton(
            icon = Ph.CaretRight.light,
            contentDescription = "Next month",
            onClick = onNextMonth,
            iconSize = 20.dp
        )
    }
}

/**
 * The weekday names over the grid's seven columns, Sunday first.
 */
@Composable
fun CalendarWeekHeader(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CalendarCellGap)
    ) {
        WeekDayLabels.forEach { wd ->
            Text(
                text = wd,
                style = AppTypography.Caption.copy(fontSize = 11.sp),
                color = AppColors.TextMuted,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * A day's fill and number colour (design.txt section 2, calendar cells). Days of the next or
 * previous month are padding and show their number faintly with no fill; an upcoming day with
 * nothing logged has no fill yet; every other day takes its performance colour. A day whose month
 * has not loaded has no fill either: the "Missed" fill would say something not known yet; nor
 * does a day before the first day with calories, which was not missed.
 */
internal fun calendarCellColors(cell: CalendarDayCellModel): Pair<Color, Color> = when {
    !cell.isCurrentMonth -> Color.Transparent to AppColors.TextMuted.copy(alpha = 0.35f)
    cell.isPlaceholder -> Color.Transparent to AppColors.TextMuted
    cell.isBeforeFirstLog -> Color.Transparent to AppColors.TextMuted
    cell.isFuture && cell.performanceCategory == CalendarPerformanceConfig.PerformanceCategory.EMPTY_MISSED ->
        Color.Transparent to AppColors.TextMuted
    else -> CalendarPerformanceConfig.getColorForCategory(cell.performanceCategory) to
        CalendarPerformanceConfig.getTextColorForCategory(cell.performanceCategory)
}

/**
 * One square day of the grid, radius 10, in its performance colour. Today has a light ring; a day
 * before the first log a faint dashed outline. Only days of the displayed month can be tapped, and
 * none while [enabled] is false (the days are still the month before's).
 */
@Composable
fun CalendarDayCell(
    cell: CalendarDayCellModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val (fill, ink) = calendarCellColors(cell)
    val shape = AppShapes.CalendarCell

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .mbClickable(enabled = enabled && cell.isCurrentMonth, pressedScale = 0.92f, onClick = onClick)
            .clip(shape)
            .background(fill)
            .then(
                if (cell.isToday && cell.isCurrentMonth) Modifier.border(2.dp, AppColors.TextPrimary, shape) else Modifier
            )
            .then(if (calendarCellIsBeforeFirstLog(cell)) Modifier.drawBehind { drawBeforeFirstLogOutline() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "${cell.dayNumber}",
            style = AppTypography.Body1.copy(fontSize = 14.sp, lineHeight = 18.sp),
            color = ink
        )
        // Marked "Done logging": a dot in the top right corner, in the number's ink so it shows on every fill
        if (cell.isFinished && cell.isCurrentMonth) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(ink)
            )
        }
    }
}

/**
 * A day before the first log: a 1 dp outline in the divider colour, dashed, inside the cell's
 * rounded square, so it reads as neither "Missed" (a fill), nor to come (a solid outline on the
 * heatmap, nothing in the Calendar), nor padding (nothing). [corner] is the square's corner radius.
 */
internal fun DrawScope.drawBeforeFirstLogOutline(corner: Float = 10.dp.toPx()) {
    val stroke = 1.dp.toPx()
    drawRoundRect(
        color = AppColors.Divider,
        topLeft = Offset(stroke / 2f, stroke / 2f),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(corner - stroke / 2f),
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())))
    )
}

/** The legend's name for a day before the first log. */
internal const val BEFORE_FIRST_LOG_LEGEND = "Before your first log"

/**
 * What each of the five cell colours means, from a missed day to a day well over the goal, the
 * dashed outline of a day before the first log, and the mark on a day marked "Done logging".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarLegend(modifier: Modifier = Modifier) {
    val items = listOf(
        "Missed" to AppColors.CalendarEmpty,
        "Under" to AppColors.CalendarGreenSubtle,
        "On target" to AppColors.CalendarGreenOptimal,
        "Over" to AppColors.CalendarRedWarning,
        "Well over" to AppColors.CalendarRedAlert
    )

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { (label, color) ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(color)
                )
                Text(text = label, style = AppTypography.Caption, color = AppColors.TextSecondary)
            }
        }
        // The dashed outline of a day before the first log
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .drawBehind { drawBeforeFirstLogOutline(corner = 3.dp.toPx()) }
            )
            Text(text = BEFORE_FIRST_LOG_LEGEND, style = AppTypography.Caption, color = AppColors.TextSecondary)
        }
        // The mark a finished day carries in its corner
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(AppColors.CalendarEmpty),
                contentAlignment = Alignment.TopEnd
            ) {
                Box(
                    modifier = Modifier
                        .padding(1.dp)
                        .size(3.dp)
                        .clip(CircleShape)
                        .background(AppColors.TextPrimary)
                )
            }
            Text(text = "Marked done", style = AppTypography.Caption, color = AppColors.TextSecondary)
        }
    }
}

/**
 * The month's summary: days missed and the share of logged days on target, as two tiles.
 */
@Composable
fun CalendarPerformanceSummary(
    daysMissed: Int,
    greenPercentage: Int,
    modifier: Modifier = Modifier,
    /** False until the month has loaded: both tiles then show a dash, never "0 days" and "0%". */
    loaded: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
    ) {
        CalendarSummaryTile(
            label = "Days missed",
            value = calendarMissedText(daysMissed, loaded),
            valueColor = when {
                !loaded -> AppColors.TextMuted
                daysMissed > 0 -> AppColors.TextPrimary
                else -> AppColors.AccentStrong
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        CalendarSummaryTile(
            label = "Days on target",
            value = calendarOnTargetText(greenPercentage, loaded),
            valueColor = if (loaded) AppColors.AccentStrong else AppColors.TextMuted,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun CalendarSummaryTile(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    MbPanel(
        modifier = modifier,
        shape = AppShapes.CardSmall,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = label, style = AppTypography.Caption, color = AppColors.TextSecondary)
        Text(text = value, style = AppTypography.Header1, color = valueColor)
    }
}
