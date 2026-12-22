package com.macrobase.app.feature.weight

import androidx.compose.foundation.layout.heightIn
import com.macrobase.app.core.designsystem.components.rememberMbTouchArea
import kotlinx.coroutines.flow.first
import com.macrobase.app.core.designsystem.components.UndoDeleteMessage
import com.macrobase.app.core.util.UndoableDelete
import com.macrobase.app.core.util.RunningDeletes
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharedFlow
import androidx.compose.runtime.MutableState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.Flow
import com.macrobase.app.core.util.onLane
import kotlinx.coroutines.CoroutineDispatcher
import com.macrobase.app.core.designsystem.components.mbRowMotionShown
import androidx.compose.ui.unit.Dp
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.feature.dashboard.homeRowMotion
import com.macrobase.app.core.designsystem.components.rememberReducedMotion
import com.macrobase.app.core.designsystem.components.rememberMbListShown
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import com.macrobase.app.core.designsystem.components.MbDelayedProgress
import com.macrobase.app.core.designsystem.components.MbDialog
import com.macrobase.app.core.designsystem.components.rememberSearchFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.KeyboardActions
import com.macrobase.app.core.util.AppDates
import com.macrobase.app.core.designsystem.components.WriteFailedDialog
import com.macrobase.app.core.util.SafeWrites
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.components.MbChipRow
import com.macrobase.app.core.designsystem.components.MbDatePickerDialog
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbRowTile
import com.macrobase.app.core.designsystem.components.MbTextField
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.core.util.TrackedDay
import com.macrobase.app.core.util.formatDecimalInput
import com.macrobase.app.core.util.parseDecimalInput
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.model.windowStart
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.AddWeightEntryUseCase
import com.macrobase.app.domain.usecase.DeleteWeightEntryUseCase
import com.macrobase.app.domain.usecase.GetWeightForDateUseCase
import com.macrobase.app.domain.usecase.GetWeightHistoryUseCase
import com.macrobase.app.feature.basket.basketDateLabel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

enum class WeightTimeInterval(val label: String) {
    LAST_30_DAYS("Last 30 days"),
    LAST_3_MONTHS("Last 3 months"),
    LAST_6_MONTHS("Last 6 months"),
    ONE_YEAR("1 Year"),
    ALL_TIME("All Time"),
    CUSTOM("Custom")
}

/**
 * The days [this] covers, ending [today]. "Last 30 days" is today and the 29 before it, and the
 * month and year ranges leave out the extra day at the start (BUG-033).
 */
fun WeightTimeInterval.dateRange(today: LocalDate, customFrom: LocalDate, customTo: LocalDate): Pair<LocalDate, LocalDate> =
    when (this) {
        WeightTimeInterval.LAST_30_DAYS -> windowStart(today, 30) to today
        WeightTimeInterval.LAST_3_MONTHS -> today.minusMonths(3).plusDays(1) to today
        WeightTimeInterval.LAST_6_MONTHS -> today.minusMonths(6).plusDays(1) to today
        WeightTimeInterval.ONE_YEAR -> today.minusYears(1).plusDays(1) to today
        WeightTimeInterval.ALL_TIME -> WEIGHT_HISTORY_START to today
        WeightTimeInterval.CUSTOM -> (if (customFrom.isAfter(customTo)) customTo else customFrom) to customTo
    }

data class WeightMetrics(
    val startWeightKg: Double? = null,
    val currentWeightKg: Double? = null,
    val deltaWeightKg: Double? = null,
    val percentageChange: Double? = null,
    val targetWeightKg: Double? = null,
    val deltaToTargetKg: Double? = null
)

data class WeightUiState(
    val selectedDate: LocalDate = LocalDate.now(),
    val selectedInterval: WeightTimeInterval = WeightTimeInterval.LAST_30_DAYS,
    val fromDate: LocalDate = windowStart(LocalDate.now(), 30),
    val toDate: LocalDate = LocalDate.now(),
    val entries: List<WeightEntry> = emptyList(),
    val metrics: WeightMetrics = WeightMetrics(),
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val targetWeightKg: Double? = null,
    val selectedDateWeight: WeightEntry? = null,
    val isLoading: Boolean = false,
    /** True once the day's own figures have arrived; the first state is drawn before they do. */
    val isLoaded: Boolean = false,
    val today: LocalDate = LocalDate.now(),
    /** The trend, pace and projection the tiles and the chart show for the range. */
    val summary: WeightSummary = WeightSummary()
) {
    val hasSufficientDataForGraph: Boolean
        get() = entries.size >= 2
}

@OptIn(ExperimentalCoroutinesApi::class)
class WeightViewModel(
    private val getWeightHistoryUseCase: GetWeightHistoryUseCase,
    private val getWeightForDateUseCase: GetWeightForDateUseCase,
    private val addWeightEntryUseCase: AddWeightEntryUseCase,
    private val deleteWeightEntryUseCase: DeleteWeightEntryUseCase,
    private val preferencesRepository: PreferencesRepository,
    private val clock: java.time.Clock = com.macrobase.app.core.util.DeviceClock,
    /** Where the range's figures are worked out, off the main thread; null works them out where collected (tests). */
    private val calculationDispatcher: CoroutineDispatcher? = null,
    runningDeletes: RunningDeletes = RunningDeletes()
) : ViewModel() {

    private val day = TrackedDay(clock)
    val selectedDate: StateFlow<LocalDate> = day.selected

    private val _selectedInterval = MutableStateFlow(WeightTimeInterval.LAST_30_DAYS)
    val selectedInterval: StateFlow<WeightTimeInterval> = _selectedInterval.asStateFlow()

    private val _customFromDate = MutableStateFlow(windowStart(LocalDate.now(clock), 30))
    val customFromDate: StateFlow<LocalDate> = _customFromDate.asStateFlow()

    private val _customToDate = MutableStateFlow(LocalDate.now(clock))
    val customToDate: StateFlow<LocalDate> = _customToDate.asStateFlow()

    /** The days the range covers, and today: all the range's figures depend on. */
    private val range: Flow<WeightRange> = combine(
        _selectedInterval,
        _customFromDate,
        _customToDate,
        day.today
    ) { interval, customFrom, customTo, today ->
        val (from, to) = interval.dateRange(today, customFrom, customTo)
        WeightRange(from, to, today)
    }.distinctUntilChanged()

    /**
     * Every weigh-in there is, read once and shared: a new range works its figures out from the
     * weigh-ins already read instead of reading the whole table again (audit of 8d2c60b, item 4).
     */
    private val weightHistory: SharedFlow<List<WeightEntry>> = getWeightHistoryUseCase()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    /** Saves and deletes, and the message of the last one that failed (BUG-022). */
    val writes = SafeWrites(viewModelScope)

    /**
     * The weigh-in whose delete waits for its Undo, by row id and not by its day: a weight logged for
     * that day meanwhile is a new row, which neither the wait hides nor the delete takes.
     */
    val undoableDelete = UndoableDelete<Long>(
        scope = viewModelScope,
        writes = writes,
        running = runningDeletes,
        awaitDropped = { id ->
            weightHistory.first { history -> history.none { it.id == id } }
            getWeightForDateUseCase(day.selected.value).first { it?.id != id }
        },
        delete = { id -> deleteWeightEntryUseCase(id) }
    )

    override fun onCleared() = undoableDelete.commitOnCleared()

    /** The weigh-ins on screen: all but one whose delete waits, so the trend and the pace leave it out too. */
    private val shownHistory: Flow<List<WeightEntry>> = combine(weightHistory, undoableDelete.hidden) { history, hidden ->
        if (hidden.isEmpty()) history else history.filterNot { it.id in hidden }
    }

    /** The goal weight, the only preference the range's figures read. */
    private val targetWeightKg: Flow<Double?> = preferencesRepository.observePreferences().map { it.targetWeightKg }.distinctUntilChanged()

    /**
     * The range's weigh-ins, metrics and summary, from every weigh-in there is: the trend runs over
     * all of them, then the range is cut from them, so the trend is the same on every range and on
     * Stats. Worked out off the main thread, and again only when the range, the day, the weigh-ins
     * or the goal weight change: a step of the date ribbon, a chip with the same days or another
     * preference reads and works out nothing, and another range reads nothing again.
     */
    private val rangeFigures: Flow<WeightRangeFigures> = range.flatMapLatest { r ->
        combine(shownHistory, targetWeightKg) { history, targetWeightKg ->
            val inRange = history.filter { !it.date.isBefore(r.from) && !it.date.isAfter(r.to) }.sortedBy { it.date }
            WeightRangeFigures(
                range = r,
                entries = inRange,
                metrics = calculateMetrics(inRange, targetWeightKg),
                summary = weightSummary(history, targetWeightKg, r.today, r.from, r.to)
            )
        }.onLane(calculationDispatcher)
    }

    /**
     * The day on the ribbon with its own weigh-in, as one pair: the weigh-in shown is always the
     * day's, never the day before's while the new day's read is on its way (audit BUG-011). Today
     * comes with it, so the two never disagree after midnight while the range's figures are still
     * being worked out for the new day (audit of 8d2c60b, item 6).
     */
    private val shownDay: Flow<ShownDay> = combine(
        day.selected.flatMapLatest { date -> getWeightForDateUseCase(date).map { entry -> date to entry } },
        day.today,
        undoableDelete.hidden
    ) { (date, entry), today, hidden -> ShownDay(date, entry?.takeIf { it.id !in hidden }, today) }

    private class ShownDay(val date: LocalDate, val entry: WeightEntry?, val today: LocalDate)

    val uiState: StateFlow<WeightUiState> = combine(
        shownDay,
        _selectedInterval,
        rangeFigures,
        preferencesRepository.observePreferences().map { it.unitSystem to it.targetWeightKg }.distinctUntilChanged()
    ) { shown, interval, figures, (unitSystem, targetWeightKg) ->
        val selectedDate = shown.date
        val dateEntry = shown.entry
        WeightUiState(
            selectedDate = selectedDate,
            selectedInterval = interval,
            fromDate = figures.range.from,
            toDate = figures.range.to,
            entries = figures.entries,
            metrics = figures.metrics,
            unitSystem = unitSystem,
            targetWeightKg = targetWeightKg,
            selectedDateWeight = dateEntry,
            isLoading = false,
            isLoaded = true,
            today = shown.today,
            summary = figures.summary
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = firstState()
    )

    /** The state before any figure has arrived, dated by the clock this ViewModel was given. */
    private fun firstState(): WeightUiState {
        val today = LocalDate.now(clock)
        return WeightUiState(
            selectedDate = today,
            fromDate = windowStart(today, 30),
            toDate = today,
            today = today,
            summary = WeightSummary(today = today)
        )
    }

    private data class WeightRange(val from: LocalDate, val to: LocalDate, val today: LocalDate)

    private class WeightRangeFigures(
        val range: WeightRange,
        val entries: List<WeightEntry>,
        val metrics: WeightMetrics,
        val summary: WeightSummary
    )

    private fun calculateMetrics(entries: List<WeightEntry>, targetWeightKg: Double?): WeightMetrics {
        if (entries.isEmpty()) {
            return WeightMetrics(targetWeightKg = targetWeightKg)
        }
        val start = entries.first().weightKg
        val current = entries.last().weightKg
        val delta = current - start
        val percent = if (start > 0.0) (delta / start) * 100.0 else 0.0
        val deltaTarget = targetWeightKg?.let { current - it }

        return WeightMetrics(
            startWeightKg = start,
            currentWeightKg = current,
            deltaWeightKg = delta,
            percentageChange = percent,
            targetWeightKg = targetWeightKg,
            deltaToTargetKg = deltaTarget
        )
    }

    fun onSelectDate(date: LocalDate) = day.select(date)

    fun onPreviousDay() = day.shift(-1)

    fun onNextDay() = day.shift(1)

    fun onSelectInterval(interval: WeightTimeInterval) {
        _selectedInterval.value = interval
    }

    fun onSetCustomRange(from: LocalDate, to: LocalDate) {
        _customFromDate.value = from
        _customToDate.value = to
        _selectedInterval.value = WeightTimeInterval.CUSTOM
    }

    /** The screen is shown again: left on today, it moves to the new day, and so does its range (BUG-006). */
    fun refreshDay() = day.refresh()

    /** [onSaved] runs once the weigh-in is stored, so its dialog stays open if it was not (BUG-022). */
    fun logWeight(date: LocalDate, weightKg: Double, note: String? = null, onSaved: () -> Unit = {}) {
        // A day holds one weigh-in: this one takes the place of the deleted one, so its Undo would bring nothing back
        val deleted = undoableDelete.waiting.value
        if (weightHistory.replayCache.firstOrNull()?.any { it.id == deleted && it.date == date } == true) undoableDelete.commit()
        writes.launch(onSaved) { addWeightEntryUseCase(date, weightKg, note) }
    }

    /**
     * The dialogs open on this screen. Held here and not in saved state: a rotation keeps them, a
     * save that ends after one still closes them, and an app the system restarted comes back with
     * none open, so a weight typed for one day is never saved to the day it restarted on.
     */
    val logDialogOpen = mutableStateOf(false)
    val entryBeingEdited = mutableStateOf<WeightEntry?>(null)

    /** Names this ViewModel's lifetime: text typed in a dialog is restored only while it lives. */
    val dialogSession: String = java.util.UUID.randomUUID().toString()
}

/**
 * An interval's name for its chip, in sentence case ("1 Year" shows as "1 year"). The enum's
 * label stays as it is.
 */
/**
 * The weight the log dialog starts from: the weigh-in of the day [state] is on, or none. Only a
 * weigh-in of that very day counts, so a dialog never offers the day before's weight for a new day.
 */
internal fun weightLogPrefillKg(state: WeightUiState): Double? =
    state.selectedDateWeight?.takeIf { it.date == state.selectedDate }?.weightKg

/**
 * The log dialog's starting weight and its field's text, for the day [state] is on. Both start
 * again when that day changes: tapped just after midnight, the dialog's first frame can still hold
 * the day before (its weight read before the day moved on), and the next frame's new day must not
 * keep that weight in the field (audit BUG-011). What is typed is kept while the day stays, through
 * a rotation, for as long as the ViewModel named by [session] lives.
 */
@Composable
internal fun rememberWeightLogInput(state: WeightUiState, isImperial: Boolean, session: String): Pair<Double?, MutableState<String>> {
    val prefillKg = remember(state.selectedDate) { weightLogPrefillKg(state) }
    val input = rememberSaveable(state.selectedDate, key = "weight-log-$session") {
        mutableStateOf(prefillKg?.let { weightPrefillText(it, isImperial) } ?: "")
    }
    return prefillKg to input
}

/** Saving replaces the entry of the day on screen, so the button names that day (BUG-028). */
internal fun weightButtonLabel(hasEntry: Boolean, date: LocalDate, today: LocalDate): String =
    if (hasEntry) "Edit ${basketDateLabel(date, today)}" else "Log weight"

/**
 * Whether the "Log weight" / "Edit" button acts for [state]: only once the day's figures have
 * arrived. Before that it says "Log weight" for a day that may have a weigh-in, and its dialog
 * would open empty. It looks the same meanwhile: the answer takes a frame or two, and a dimmed
 * button lighting up would be a jump.
 */
internal fun weightLogButtonActs(state: WeightUiState): Boolean = state.isLoaded

internal fun weightIntervalChipLabel(interval: WeightTimeInterval): String =
    interval.label.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }

/** What the graph's panel holds. */
internal enum class WeightGraphPanel { LOADING, GRAPH, NEEDS_MORE }

/**
 * The graph's panel for [entryCount] weigh-ins. Until the first answer it is a quiet placeholder
 * of the graph's height, never the "no weigh-ins" line: that line is for a range known to hold
 * none. One weigh-in is a chart of its own, a single dot with its weight.
 */
internal fun weightGraphPanel(loaded: Boolean, entryCount: Int): WeightGraphPanel = when {
    !loaded -> WeightGraphPanel.LOADING
    entryCount >= 1 -> WeightGraphPanel.GRAPH
    else -> WeightGraphPanel.NEEDS_MORE
}

/** The graph's panel for a range with no weigh-ins. */
internal const val WEIGHT_GRAPH_EMPTY_TEXT = "No weigh-ins in this range."

/** The logs heading: with the count once the range has loaded, and without a "(0)" before that. */
internal fun weightLogsTitle(count: Int, loaded: Boolean): String = if (loaded) "Weight logs ($count)" else "Weight logs"

/** The line shown in place of the logs: only for a loaded range with none, never while it is still loading. */
internal fun weightLogsEmptyText(count: Int, loaded: Boolean): String? =
    if (loaded && count == 0) "No weight logs for this interval." else null

/**
 * Whether [to] is still the list [from] had on screen: the same loaded range. Only then is a
 * change one weigh-in coming or going, which the rows show by fading and sliding. Another range
 * (a chip, a custom day, midnight) and the first range to load swap the whole list, rows still.
 */
internal fun weightListIsTheSame(from: WeightUiState, to: WeightUiState): Boolean =
    from.isLoaded && to.isLoaded && from.fromDate == to.fromDate && from.toDate == to.toDate

/** A weigh-in's key in the list: its day. Saving a day's weight again replaces the row under a new id, the day stays. */
internal fun weightLogKey(entry: WeightEntry): String = "entry-${entry.date.toEpochDay()}"

/** The height of the weight graph, and of its placeholder while the weigh-ins load. */
private val WeightGraphHeight = 200.dp

/** Which end of the custom range the date picker sets. */
private enum class RangeEnd { FROM, TO }

/**
 * The weight tracker. The scaffold draws the pinned "Weight" header with its back arrow, so this
 * screen starts with the date ribbon; [onNavigateBack] stays for the navigation graph.
 */
@Composable
fun WeightScreen(
    viewModel: WeightViewModel,
    onNavigateBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    openLogOnStart: Boolean = false
) {
    val uiState by viewModel.uiState.collectAsState()
    val isImperial = uiState.unitSystem == UnitSystem.IMPERIAL
    val unitLabel = if (isImperial) "lb" else "kg"


    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDay()
        onPauseOrDispose { }
    }

    WriteFailedDialog(viewModel.writes)
    val deleteHaptics = rememberMbHaptics()
    // "Weigh-in deleted" with its Undo, and what makes a waiting delete real
    UndoDeleteMessage(viewModel.undoableDelete, "Weigh-in deleted")

    // The open dialogs are kept across a rotation by the ViewModel; what is typed in them is saved
    // for as long as that ViewModel lives
    var showLogDialog by viewModel.logDialogOpen

    // "Log weight" from Home or the "+" sheet opens the dialog once; coming back to this screen
    // later must not open it again
    var startLogHandled by rememberSaveable { mutableStateOf(false) }
    // Only once the day's figures have arrived, so the dialog opens knowing whether the day
    // already has a weight (it then shows it, and does not open the keyboard over an empty field)
    LaunchedEffect(openLogOnStart, uiState.isLoaded) {
        if (openLogOnStart && !startLogHandled && uiState.isLoaded) {
            startLogHandled = true
            showLogDialog = true
        }
    }
    var entryToEdit by viewModel.entryBeingEdited
    var rangeEndToPick by remember { mutableStateOf<RangeEnd?>(null) }

    // What the page draws: the ViewModel's state, a frame behind. One weigh-in coming or going in
    // the range on screen makes the rows fade and slide; another range, and the first one to
    // load, are swapped in one piece with the rows still
    val shown = rememberMbListShown(uiState, settled = WeightUiState::isLoaded, sameList = ::weightListIsTheSame)
    val page = shown.content
    // With animations removed in the system nothing moves: every change shows at once
    val reducedMotion = rememberReducedMotion()
    val rowMotion = mbRowMotionShown(shown.rows, reducedMotion)
    val pageIsImperial = page.unitSystem == UnitSystem.IMPERIAL
    // Newest first
    val logs = remember(page.entries) { page.entries.reversed() }

    // The weigh-in picked on the chart, by its day: kept here, above the list, so it is still picked
    // when the chart scrolls out of view and back, and through a rotation; another range clears it
    var pickedWeighIn by rememberSaveable(page.fromDate, page.toDate) { mutableStateOf<Long?>(null) }

    val listState = rememberLazyListState()
    ReportContentScrolled(listState.rememberIsScrolled())
    val margin = Modifier.padding(horizontal = AppSpacing.screenMargin)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState
    ) {
        // 1. Date ribbon
        item(key = "ribbon", contentType = "ribbon") {
            TrackerDateRibbon(
                label = AppDates.weekdayAndDay(page.selectedDate, page.today),
                onPrevious = { viewModel.onPreviousDay() },
                onNext = { viewModel.onNextDay() },
                modifier = homeRowMotion(rowMotion).then(margin)
            )
        }

        // 2. Interval chips, scrolling sideways from edge to edge
        item(key = "intervals", contentType = "intervals") {
            MbChipRow(
                modifier = homeRowMotion(rowMotion).padding(top = 4.dp),
                contentPadding = PaddingValues(horizontal = AppSpacing.screenMargin)
            ) {
                WeightTimeInterval.entries.forEach { interval ->
                    MbChip(
                        text = weightIntervalChipLabel(interval),
                        selected = page.selectedInterval == interval,
                        onClick = { viewModel.onSelectInterval(interval) }
                    )
                }
            }
        }

        // 3. From / To: picking either day sets a custom range
        item(key = "range", contentType = "range") {
            Row(
                modifier = homeRowMotion(rowMotion)
                    .then(margin)
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RangeDateButton(
                    text = "From ${AppDates.day(page.fromDate, page.today)}",
                    highlighted = page.selectedInterval == WeightTimeInterval.CUSTOM,
                    onClick = { rangeEndToPick = RangeEnd.FROM },
                    modifier = Modifier.weight(1f)
                )
                RangeDateButton(
                    text = "To ${AppDates.day(page.toDate, page.today)}",
                    highlighted = page.selectedInterval == WeightTimeInterval.CUSTOM,
                    onClick = { rangeEndToPick = RangeEnd.TO },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 4. Trend / Change / Pace, and the goal and the projected day under them (Stats shows the same)
        item(key = "stats", contentType = "stats") {
            WeightSummaryTiles(
                summary = page.summary,
                isImperial = pageIsImperial,
                modifier = homeRowMotion(rowMotion)
                    .then(margin)
                    .fillMaxWidth()
                    .padding(top = 14.dp)
            )
        }

        // 5. Graph or empty state
        item(key = "graph", contentType = "graph") {
            MbPanel(
                modifier = homeRowMotion(rowMotion)
                    .then(margin)
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)
            ) {
                when (weightGraphPanel(page.isLoaded, page.entries.size)) {
                    // The graph's own height, so the panel does not grow when the weigh-ins arrive
                    WeightGraphPanel.LOADING -> MbDelayedProgress(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(WeightGraphHeight)
                    )
                    WeightGraphPanel.GRAPH -> WeightTrendChart(
                        summary = page.summary,
                        isImperial = pageIsImperial,
                        pickedDay = pickedWeighIn?.let(LocalDate::ofEpochDay),
                        onPickDay = { pickedWeighIn = it?.toEpochDay() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(WeightGraphHeight),
                        namesYears = weightChartNamesYears(page.selectedInterval, page.summary.trend, page.summary.today)
                    )
                    WeightGraphPanel.NEEDS_MORE -> Text(
                        text = WEIGHT_GRAPH_EMPTY_TEXT,
                        style = AppTypography.Body2,
                        color = AppColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 30.dp)
                    )
                }
            }
        }

        // 6. Log or edit the selected day
        item(key = "log", contentType = "log") {
            val hasSelectedDateWeight = page.selectedDateWeight != null
            MbButton(
                text = weightButtonLabel(hasSelectedDateWeight, page.selectedDate, page.today),
                // Midnight fires nothing on an open screen, so the dialog opens on the day it will save to.
                // Nothing before the day's figures have arrived (its label may not be the day's yet)
                onClick = {
                    if (weightLogButtonActs(page)) {
                        viewModel.refreshDay()
                        showLogDialog = true
                    }
                },
                icon = if (hasSelectedDateWeight) Ph.PencilSimple.regular else Ph.Plus.regular,
                modifier = homeRowMotion(rowMotion)
                    .then(margin)
                    .fillMaxWidth()
                    .padding(top = 14.dp)
            )
        }

        // 7. Weight Entries List: one row a weigh-in, each a list item of its own, so a weigh-in
        // logged or deleted fades in or out and the rows under it slide to their new place
        item(key = "logsTitle", contentType = "logsTitle") {
            // The gap to the first row is the rows' own top padding, as between rows
            TrackerSectionTitle(title = weightLogsTitle(page.entries.size, page.isLoaded), modifier = homeRowMotion(rowMotion).then(margin), bottomGap = TrackerTitleGap - AppSpacing.rowGap)
        }
        val emptyText = weightLogsEmptyText(page.entries.size, page.isLoaded)
        if (emptyText != null) {
            item(key = "noLogs", contentType = "noLogs") {
                Text(
                    text = emptyText,
                    style = AppTypography.Body2,
                    color = AppColors.TextMuted,
                    modifier = homeRowMotion(rowMotion).then(margin).padding(top = AppSpacing.rowGap)
                )
            }
        } else {
            // Keyed by the day: a day holds one weigh-in, and saving it again stores a new row
            // under a new id, which would play as one row leaving and another arriving
            itemsIndexed(logs, key = { _, entry -> weightLogKey(entry) }, contentType = { _, _ -> "entry" }) { _, entry ->
                val displayWeight = formatWeightValue(entry.weightKg, pageIsImperial)
                val displayDate = AppDates.weekdayAndDay(entry.date, page.today)

                MbRowTile(
                    title = displayWeight,
                    subtitle = displayDate,
                    icon = Ph.Scales.light,
                    // Every row the same: a row that becomes first while it slides keeps its height
                    modifier = homeRowMotion(rowMotion)
                        .then(margin)
                        .padding(top = AppSpacing.rowGap),
                    trailing = {
                        MbIconButton(
                            icon = Ph.PencilSimple.light,
                            contentDescription = "Edit $displayWeight on $displayDate",
                            onClick = { entryToEdit = entry },
                            iconSize = 19.dp
                        )
                        MbIconButton(
                            icon = Ph.Trash.light,
                            contentDescription = "Delete $displayWeight on $displayDate",
                            onClick = {
                                // The row is gone for the user now, so the delete is felt now, as on Home
                                deleteHaptics.confirm()
                                viewModel.undoableDelete.request(entry.id)
                            },
                            iconSize = 19.dp,
                            tint = AppColors.Error
                        )
                    }
                )
            }
        }

        item(key = "end", contentType = "end") {
            Spacer(modifier = homeRowMotion(rowMotion).height(AppSpacing.xxl))
        }
    }

    // From / To date picker: same days allowed as before; the picked day sets the custom range
    rangeEndToPick?.let { end ->
        MbDatePickerDialog(
            initialDate = if (end == RangeEnd.FROM) uiState.fromDate else uiState.toDate,
            onDateSelected = { picked ->
                if (end == RangeEnd.FROM) {
                    viewModel.onSetCustomRange(picked, uiState.toDate)
                } else {
                    viewModel.onSetCustomRange(uiState.fromDate, picked)
                }
            },
            onDismiss = { rangeEndToPick = null }
        )
    }

    // 8. Log Weight Dialog
    if (showLogDialog) {
        // Started again for each day, so the field never keeps the day before's weight (BUG-011)
        val (prefillKg, inputState) = rememberWeightLogInput(uiState, isImperial, viewModel.dialogSession)
        var inputWeight by inputState
        var errorMessage by remember { mutableStateOf<String?>(null) }
        // The Save button and the keyboard's Done both save through this
        val saveLog: () -> Unit = save@{
            val kg = weightFromInput(inputWeight, prefillKg, isImperial)
            val error = weightInputError(kg, isImperial)
            if (kg == null || error != null) {
                errorMessage = error
                return@save
            }
            viewModel.logWeight(uiState.selectedDate, kg, onSaved = { showLogDialog = false })
        }

        MbDialog(
            onDismiss = { showLogDialog = false },
            title = "Log body weight",
            confirmText = "Save",
            onConfirm = saveLog
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                // An empty field takes focus as the dialog opens, so the keyboard needs no
                // extra tap. Asked for in here, so it waits for the dialog's own window. A
                // field that already holds a weight waits for a tap, which also places the
                // caret: focus alone would put it before the number
                val logFocus = if (prefillKg == null) rememberSearchFocus() else null
                Text(
                    text = "Enter weight for ${AppDates.weekdayAndDay(uiState.selectedDate, uiState.today)} ($unitLabel):",
                    style = AppTypography.Body2,
                    color = AppColors.TextSecondary
                )
                MbTextField(
                    value = inputWeight,
                    onValueChange = {
                        inputWeight = it
                        errorMessage = null
                    },
                    label = "Weight ($unitLabel)",
                    suffix = unitLabel,
                    errorText = errorMessage,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { saveLog() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (logFocus != null) Modifier.focusRequester(logFocus) else Modifier)
                )
            }
        }
    }

    // 9. Edit Weight Dialog
    entryToEdit?.let { entry ->
        val initVal = weightPrefillText(entry.weightKg, isImperial)
        var editInput by rememberSaveable(key = "weight-edit-${viewModel.dialogSession}-${entry.id}") { mutableStateOf(initVal) }
        var editError by remember { mutableStateOf<String?>(null) }
        // The Save button and the keyboard's Done both save through this
        val saveEdit: () -> Unit = save@{
            val kg = weightFromInput(editInput, entry.weightKg, isImperial)
            val error = weightInputError(kg, isImperial)
            if (kg == null || error != null) {
                editError = error
                return@save
            }
            viewModel.logWeight(entry.date, kg, onSaved = { entryToEdit = null })
        }

        MbDialog(
            onDismiss = { entryToEdit = null },
            title = "Edit weight log",
            confirmText = "Save",
            onConfirm = saveEdit
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                Text(
                    text = "Update weight for ${AppDates.weekdayAndDay(entry.date, uiState.today)} ($unitLabel):",
                    style = AppTypography.Body2,
                    color = AppColors.TextSecondary
                )
                MbTextField(
                    value = editInput,
                    onValueChange = {
                        editInput = it
                        editError = null
                    },
                    label = "Weight ($unitLabel)",
                    suffix = unitLabel,
                    errorText = editError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { saveEdit() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** Previous day / the day / next day, as the app had it, with round caret buttons. */
@Composable
private fun TrackerDateRibbon(label: String, onPrevious: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        MbIconButton(
            icon = Ph.CaretLeft.light,
            contentDescription = "Previous day",
            onClick = onPrevious,
            tint = AppColors.TextPrimary
        )
        Text(
            text = label,
            style = AppTypography.Header3.copy(fontSize = 16.sp),
            color = AppColors.TextPrimary
        )
        MbIconButton(
            icon = Ph.CaretRight.light,
            contentDescription = "Next day",
            onClick = onNext,
            tint = AppColors.TextPrimary
        )
    }
}

/** The heading of a block of the tracker ("Weight logs (N)"), 22 dp below the one above; its rows follow as list items. */
/** The space under a tracker's section title, to what follows it. */
private val TrackerTitleGap = 10.dp

@Composable
private fun TrackerSectionTitle(title: String, modifier: Modifier = Modifier, bottomGap: Dp = TrackerTitleGap) {
    Text(
        text = title,
        style = AppTypography.Header2,
        color = AppColors.TextPrimary,
        modifier = modifier
            .padding(top = AppSpacing.sectionGap, bottom = bottomGap)
            .semantics { heading() }
    )
}

/** The From or To day of the range, as a field-like button that opens the date picker. */
@Composable
private fun RangeDateButton(text: String, highlighted: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = AppShapes.InputBox
    val touch = rememberMbTouchArea()
    Row(
        modifier = modifier
            .then(touch.around)
            .mbClickable(pressedScale = 0.98f, onClick = onClick)
            .then(touch.drawn)
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(AppColors.FieldFill)
            .border(1.dp, if (highlighted) AppColors.ChipOnBorder else AppColors.FieldBorder, shape)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MbIcon(icon = Ph.CalendarBlank.light, contentDescription = null, size = 16.dp, tint = AppColors.TextSecondary)
        Text(
            text = text,
            style = AppTypography.Body2,
            color = AppColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** The weight chart's side axis: [lines] gridlines from [min] upward, [step] apart. */
internal data class WeightAxis(val min: Double, val step: Double, val lines: Int) {
    val max: Double get() = min + step * (lines - 1)
    val range: Double get() = max - min

    /** A gridline's weight: one decimal for steps under 1, so half steps never print the same number twice. */
    fun label(line: Int): String = String.format(Locale.US, if (step < 1.0) "%.1f" else "%.0f", min + step * line)
}

private val WEIGHT_AXIS_STEPS = listOf(0.5, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0, 200.0, 500.0, 1000.0)

/**
 * The axis for weights from [lowest] to [highest], in the unit shown: the smallest round step that
 * covers them in at most five gridlines, for every weight a screen accepts. A flat line gets a
 * gridline below and above it.
 */
internal fun weightAxis(lowest: Double, highest: Double): WeightAxis {
    val low = minOf(lowest, highest)
    val high = maxOf(lowest, highest)
    for (step in WEIGHT_AXIS_STEPS) {
        var bottom = floor(low / step) * step
        var top = ceil(high / step) * step
        if (top - bottom < step * 2) {
            // Too flat to read: one more step above, and one below when the line sits on the floor
            top += step
            if (bottom >= low && bottom >= step) bottom -= step
        }
        val steps = ((top - bottom) / step).roundToInt()
        if (steps <= 4) return WeightAxis(bottom, step, steps + 1)
    }
    // Wider than any round step covers (weights no screen accepts): steps in thousands, as many
    // as it takes to reach the highest weight, so the line never leaves the chart
    val step = ceil((high - low) / 4.0 / 1000.0) * 1000.0
    val bottom = floor(low / step) * step
    val steps = ceil((high - bottom) / step).roundToInt().coerceAtLeast(1)
    return WeightAxis(bottom, step, steps + 1)
}

/** Up to [maxLabels] days for the date axis, evenly spread from [first] to [last], each day once. */
internal fun weightAxisDates(first: LocalDate, last: LocalDate, maxLabels: Int = 5): List<LocalDate> {
    val span = last.toEpochDay() - first.toEpochDay()
    if (span <= 0 || maxLabels < 2) return listOf(first)
    return (0 until maxLabels)
        .map { first.plusDays(((span * it).toDouble() / (maxLabels - 1)).roundToInt().toLong()) }
        .distinct()
}

internal object WeightGraphHelper {
    /** How far along the days from [first] to [last] a day sits, 0 to 1; the middle when they are one day. */
    fun dateFraction(date: LocalDate, first: LocalDate, last: LocalDate): Float {
        val span = last.toEpochDay() - first.toEpochDay()
        if (span <= 0) return 0.5f
        return ((date.toEpochDay() - first.toEpochDay()).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    fun calculatePointOffsets(
        entries: List<WeightEntry>,
        weights: List<Double>,
        minW: Double,
        rangeW: Double,
        width: Float,
        height: Float,
        paddingLeft: Float,
        paddingRight: Float,
        paddingTop: Float,
        paddingBottom: Float
    ): List<Offset> {
        if (entries.isEmpty()) return emptyList()
        val plotWidth = width - paddingLeft - paddingRight
        val plotHeight = height - paddingTop - paddingBottom
        // By date, from the first weigh-in to the last: a gap of a month is drawn wider than a day
        val firstDay = entries.first().date
        val lastDay = entries.last().date
        return entries.indices.map { i ->
            val x = paddingLeft + dateFraction(entries[i].date, firstDay, lastDay) * plotWidth
            val w = weights[i]
            val y = paddingTop + plotHeight - ((w - minW) / rangeW).toFloat() * plotHeight
            Offset(x, y)
        }
    }

    fun findNearestPointIndex(
        tapOffset: Offset,
        pointOffsets: List<Offset>,
        hitThresholdPx: Float
    ): Int? {
        if (pointOffsets.isEmpty()) return null
        var bestIndex = -1
        var minDistance = Float.MAX_VALUE
        for (i in pointOffsets.indices) {
            val dist = (pointOffsets[i] - tapOffset).getDistance()
            if (dist < minDistance && dist <= hitThresholdPx) {
                minDistance = dist
                bestIndex = i
            }
        }
        return if (bestIndex >= 0) bestIndex else null
    }

    data class TooltipBounds(
        val leftX: Float,
        val topY: Float,
        val width: Float,
        val height: Float
    )

    fun calculateTooltipBounds(
        point: Offset,
        tooltipWidth: Float,
        tooltipHeight: Float,
        canvasWidth: Float,
        canvasHeight: Float,
        marginPx: Float = 4f
    ): TooltipBounds {
        var topY = point.y - tooltipHeight - 8f
        if (topY < marginPx) {
            topY = point.y + 10f
        }
        if (topY + tooltipHeight > canvasHeight - marginPx) {
            topY = canvasHeight - marginPx - tooltipHeight
        }

        var leftX = point.x - tooltipWidth / 2f
        if (leftX < marginPx) {
            leftX = marginPx
        }
        if (leftX + tooltipWidth > canvasWidth - marginPx) {
            leftX = canvasWidth - marginPx - tooltipWidth
        }

        return TooltipBounds(
            leftX = leftX,
            topY = topY,
            width = tooltipWidth,
            height = tooltipHeight
        )
    }

    fun formatTooltipDate(date: LocalDate): String {
        return AppDates.dayOnly(date)
    }
}

internal fun formatWeightValue(kg: Double?, isImperial: Boolean): String {
    if (kg == null || kg <= 0.0) return "--"
    val v = if (isImperial) UnitConversions.kgToLbs(kg) else kg
    val unit = if (isImperial) "lb" else "kg"
    return "${String.format(Locale.US, "%.1f", v)} $unit"
}

/** How a change too small to show prints, in either unit: without an arrow. */
private const val WEIGHT_CHANGE_NONE_TEXT = "0.0"

/** How a change in weight reads against the goal weight. */
internal enum class WeightChangeTone { TOWARD_GOAL, AWAY_FROM_GOAL, NEUTRAL }

/**
 * Whether going from [startKg] to [currentKg] moved towards [targetKg]. A gain is progress for
 * someone bulking and a loss for someone cutting, so with no goal weight, or no change in the
 * distance to it, the change is neutral and the app does not guess. Only the distance counts: a
 * change that passes the goal and ends further from it on the other side reads as away from it.
 * A change that prints as "0.0" in the unit shown ([isImperial]) is no change, and one that prints
 * as "0.1 lb" is one, as [formatWeightDelta]'s arrow says.
 */
internal fun weightChangeTone(startKg: Double?, currentKg: Double?, targetKg: Double?, isImperial: Boolean = false): WeightChangeTone {
    if (startKg == null || currentKg == null || targetKg == null || targetKg <= 0.0) return WeightChangeTone.NEUTRAL
    // Judged on the number printed, as the arrow is
    if (weightChangePrintsAsNone(currentKg - startKg, isImperial)) return WeightChangeTone.NEUTRAL
    val before = abs(startKg - targetKg)
    val after = abs(currentKg - targetKg)
    return when {
        after < before -> WeightChangeTone.TOWARD_GOAL
        after > before -> WeightChangeTone.AWAY_FROM_GOAL
        else -> WeightChangeTone.NEUTRAL
    }
}

/** The Change tile's colour: green towards the goal weight, red away from it, plain otherwise. */
internal fun weightChangeColor(tone: WeightChangeTone): Color = when (tone) {
    WeightChangeTone.TOWARD_GOAL -> AppColors.Success
    WeightChangeTone.AWAY_FROM_GOAL -> AppColors.Error
    WeightChangeTone.NEUTRAL -> AppColors.TextPrimary
}

/**
 * A change in weight with an arrow for its direction (down for a loss, up for a gain). The arrow
 * follows the number shown, in the user's unit: a change that prints as "0.0" has none, so it never
 * reads as a loss of "0.0 kg", and one that prints as "0.1 lb" has one, whichever way it went.
 */
internal fun formatWeightDelta(deltaKg: Double?, isImperial: Boolean): String {
    if (deltaKg == null) return "--"
    val v = if (isImperial) UnitConversions.kgToLbs(deltaKg) else deltaKg
    val unit = if (isImperial) "lb" else "kg"
    val number = weightChangeNumber(deltaKg, isImperial)
    val arrow = if (number == WEIGHT_CHANGE_NONE_TEXT) "" else if (v < 0) "\u2193 " else "\u2191 "
    return "$arrow$number $unit"
}

/** A change's size as printed in the unit shown, one decimal, no sign: "0.1". */
private fun weightChangeNumber(deltaKg: Double, isImperial: Boolean): String =
    String.format(Locale.US, "%.1f", abs(if (isImperial) UnitConversions.kgToLbs(deltaKg) else deltaKg))

/** Whether a change prints as "0.0" in the unit shown: no change, with no arrow and no colour. */
internal fun weightChangePrintsAsNone(deltaKg: Double, isImperial: Boolean): Boolean =
    weightChangeNumber(deltaKg, isImperial) == WEIGHT_CHANGE_NONE_TEXT

/** A weight for an editable field: always with "." (BUG-027), so [parseWeightInput] reads it back. */
internal fun weightPrefillText(kg: Double, isImperial: Boolean): String =
    formatDecimalInput(if (isImperial) UnitConversions.kgToLbs(kg) else kg)

/** A typed weight in kilograms, accepting "72,5" as well as "72.5"; null when it is not a number. */
internal fun parseWeightInput(text: String, isImperial: Boolean): Double? =
    parseDecimalInput(text)?.let { if (isImperial) UnitConversions.lbsToKg(it) else it }

/** [parseWeightInput], except that an untouched pre-fill keeps the exact stored kilograms. */
internal fun weightFromInput(text: String, prefillKg: Double?, isImperial: Boolean): Double? =
    if (prefillKg != null && text == weightPrefillText(prefillKg, isImperial)) prefillKg else parseWeightInput(text, isImperial)

/** The lightest and heaviest weights a log takes, in kilograms. */
private const val MIN_WEIGHT_KG = 20.0
private const val MAX_WEIGHT_KG = 500.0

/**
 * Why a typed weight cannot be saved, or null when [kg] (null when the text is not a number) can
 * be. The bounds are written in the user's unit, as the field takes them: "between 44.1 lb and
 * 1102.3 lb" for imperial, "between 20.0 kg and 500.0 kg" for metric.
 */
internal fun weightInputError(kg: Double?, isImperial: Boolean): String? = when {
    kg == null || kg <= 0.0 -> "Enter a number above 0"
    kg < MIN_WEIGHT_KG || kg > MAX_WEIGHT_KG ->
        "Weight must be between ${formatWeightValue(MIN_WEIGHT_KG, isImperial)} and ${formatWeightValue(MAX_WEIGHT_KG, isImperial)}"
    else -> null
}
