package com.macrobase.app.feature.weight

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
import com.macrobase.app.core.designsystem.components.MbConfirmDialog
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
import com.macrobase.app.core.util.PendingDelete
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
        WeightTimeInterval.ALL_TIME -> LocalDate.of(2000, 1, 1) to today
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
    val today: LocalDate = LocalDate.now()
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
    private val clock: java.time.Clock = com.macrobase.app.core.util.DeviceClock
) : ViewModel() {

    private val day = TrackedDay(clock)
    val selectedDate: StateFlow<LocalDate> = day.selected

    private val _selectedInterval = MutableStateFlow(WeightTimeInterval.LAST_30_DAYS)
    val selectedInterval: StateFlow<WeightTimeInterval> = _selectedInterval.asStateFlow()

    private val _customFromDate = MutableStateFlow(windowStart(LocalDate.now(clock), 30))
    val customFromDate: StateFlow<LocalDate> = _customFromDate.asStateFlow()

    private val _customToDate = MutableStateFlow(LocalDate.now(clock))
    val customToDate: StateFlow<LocalDate> = _customToDate.asStateFlow()

    val uiState: StateFlow<WeightUiState> = combine(
        day.selected,
        _selectedInterval,
        _customFromDate,
        _customToDate,
        day.today
    ) { selDate, interval, customFrom, customTo, today ->
        val (from, to) = interval.dateRange(today, customFrom, customTo)
        DateRangeParams(selDate, interval, from, to, today)
    }.flatMapLatest { params ->
        combine(
            getWeightHistoryUseCase(params.fromDate, params.toDate),
            getWeightForDateUseCase(params.selectedDate),
            preferencesRepository.observePreferences()
        ) { entries, dateEntry, prefs ->
            val sortedEntries = entries.sortedBy { it.date }
            val metrics = calculateMetrics(sortedEntries, prefs.targetWeightKg)

            WeightUiState(
                selectedDate = params.selectedDate,
                selectedInterval = params.interval,
                fromDate = params.fromDate,
                toDate = params.toDate,
                entries = sortedEntries,
                metrics = metrics,
                unitSystem = prefs.unitSystem,
                targetWeightKg = prefs.targetWeightKg,
                selectedDateWeight = dateEntry,
                isLoading = false,
                isLoaded = true,
                today = params.today
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = WeightUiState()
    )

    private data class DateRangeParams(
        val selectedDate: LocalDate,
        val interval: WeightTimeInterval,
        val fromDate: LocalDate,
        val toDate: LocalDate,
        val today: LocalDate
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

    /** Saves and deletes, and the message of the last one that failed (BUG-022). */
    val writes = SafeWrites(viewModelScope)

    /** [onSaved] runs once the weigh-in is stored, so its dialog stays open if it was not (BUG-022). */
    fun logWeight(date: LocalDate, weightKg: Double, note: String? = null, onSaved: () -> Unit = {}) {
        writes.launch(onSaved) { addWeightEntryUseCase(date, weightKg, note) }
    }

    /** The weigh-in a delete button asked about, by its day. */
    val pendingDelete = PendingDelete<LocalDate>()

    /**
     * The dialogs open on this screen. Held here and not in saved state: a rotation keeps them, a
     * save that ends after one still closes them, and an app the system restarted comes back with
     * none open, so a weight typed for one day is never saved to the day it restarted on.
     */
    val logDialogOpen = mutableStateOf(false)
    val entryBeingEdited = mutableStateOf<WeightEntry?>(null)

    /** Names this ViewModel's lifetime: text typed in a dialog is restored only while it lives. */
    val dialogSession: String = java.util.UUID.randomUUID().toString()

    /** [onDeleted] runs once the weigh-in is gone; a delete that failed shows its message instead. */
    fun confirmDelete(onDeleted: () -> Unit = {}) {
        pendingDelete.confirm()?.let { deleteWeight(it, onDeleted) }
    }

    fun deleteWeight(date: LocalDate, onDeleted: () -> Unit = {}) {
        writes.launch(onSaved = onDeleted) { deleteWeightEntryUseCase(date) }
    }

    fun deleteWeightById(id: Long) {
        writes.launch { deleteWeightEntryUseCase(id) }
    }
}

/**
 * An interval's name for its chip, in sentence case ("1 Year" shows as "1 year"). The enum's
 * label stays as it is.
 */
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
 * of the graph's height, never the "log at least 2" line: that line is for a range known to hold
 * fewer than two.
 */
internal fun weightGraphPanel(loaded: Boolean, entryCount: Int): WeightGraphPanel = when {
    !loaded -> WeightGraphPanel.LOADING
    entryCount >= 2 -> WeightGraphPanel.GRAPH
    else -> WeightGraphPanel.NEEDS_MORE
}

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
    val deleteRequest by viewModel.pendingDelete.request.collectAsState()
    deleteRequest?.let {
        MbConfirmDialog(
            title = "Delete ${it.label}?",
            text = "It also leaves your trend graph, and this cannot be undone.",
            confirmText = "Delete",
            // Deleted: felt once it is gone
            onConfirm = { viewModel.confirmDelete { deleteHaptics.confirm() } },
            onDismiss = { viewModel.pendingDelete.cancel() }
        )
    }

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

        // 4. Start / Current / Change
        item(key = "stats", contentType = "stats") {
            val startDisplay = formatWeightValue(page.metrics.startWeightKg, pageIsImperial)
            val currentDisplay = formatWeightValue(page.metrics.currentWeightKg, pageIsImperial)
            val deltaVal = page.metrics.deltaWeightKg
            val deltaDisplay = formatWeightDelta(deltaVal, pageIsImperial)
            val percentDisplay = page.metrics.percentageChange?.let { "(${String.format(Locale.US, "%.1f", abs(it))}%)" } ?: ""

            // Coloured by whether it moves towards the goal weight, so a gain is not red for someone bulking
            val changeColor = if (deltaVal != null) {
                weightChangeColor(
                    weightChangeTone(page.metrics.startWeightKg, page.metrics.currentWeightKg, page.metrics.targetWeightKg)
                )
            } else AppColors.TextSecondary

            Row(
                modifier = homeRowMotion(rowMotion)
                    .then(margin)
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WeightStatTile(label = "Start", value = startDisplay, modifier = Modifier.weight(1f).fillMaxHeight())
                WeightStatTile(label = "Current", value = currentDisplay, modifier = Modifier.weight(1f).fillMaxHeight())
                WeightStatTile(
                    label = "Change $percentDisplay".trimEnd(),
                    value = deltaDisplay,
                    valueColor = changeColor,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }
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
                    WeightGraphPanel.GRAPH -> WeightLineGraph(
                        entries = page.entries,
                        isImperial = pageIsImperial,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(WeightGraphHeight)
                    )
                    WeightGraphPanel.NEEDS_MORE -> Text(
                        text = "Log at least 2 weight entries to generate progress graph",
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
                            onClick = { viewModel.pendingDelete.ask(entry.date, "$displayWeight on $displayDate") },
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
        val prefillKg = remember { uiState.selectedDateWeight?.weightKg }
        var inputWeight by rememberSaveable(key = "weight-log-${viewModel.dialogSession}") {
            mutableStateOf(prefillKg?.let { weightPrefillText(it, isImperial) } ?: "")
        }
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

/** One of the Start / Current / Change tiles: a small panel with a caption and the value. */
@Composable
private fun WeightStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = AppColors.TextPrimary
) {
    MbPanel(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = AppShapes.CardSmall,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = AppTypography.Caption,
            color = AppColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(text = value, style = AppTypography.ValueMd, color = valueColor)
    }
}

/** The From or To day of the range, as a field-like button that opens the date picker. */
@Composable
private fun RangeDateButton(text: String, highlighted: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = AppShapes.InputBox
    Row(
        modifier = modifier
            .height(44.dp)
            .mbClickable(pressedScale = 0.98f, onClick = onClick)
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

/**
 * The weight line graph (design.txt C18), also shown by Statistics: a smooth line with the area
 * below it, the latest point as a dot ringed in the canvas colour, gridlines with their weights and
 * dates along the bottom. A tap selects the nearest point and shows its date and weight in a chip.
 */
@Composable
fun WeightLineGraph(
    entries: List<WeightEntry>,
    isImperial: Boolean,
    modifier: Modifier = Modifier
) {

    val weights = remember(entries, isImperial) {
        entries.map {
            if (isImperial) UnitConversions.kgToLbs(it.weightKg) else it.weightKg
        }
    }

    // The axis in the shown unit: round steps, so no two gridlines print the same number
    val axis = remember(weights) { weightAxis(weights.minOrNull() ?: 50.0, weights.maxOrNull() ?: 100.0) }
    val minW = axis.min
    val rangeW = axis.range

    val textMeasurer = rememberTextMeasurer()
    val axisStyle = remember { AppTypography.Caption.copy(fontSize = 10.sp, lineHeight = 12.sp, color = AppColors.TextMuted) }
    val tooltipDateStyle = remember { AppTypography.Caption.copy(fontSize = 10.sp, lineHeight = 13.sp, color = AppColors.TextSecondary) }
    val tooltipWeightStyle = remember { AppTypography.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp, color = AppColors.TextPrimary) }

    val graphDescription = remember(entries, isImperial) {
        if (entries.isEmpty()) {
            "Weight graph"
        } else {
            "Weight from ${formatWeightValue(entries.first().weightKg, isImperial)} to ${formatWeightValue(entries.last().weightKg, isImperial)}"
        }
    }

    // Interactive tooltip state: resets when entries or date interval changes
    var selectedIndex by remember(entries) { mutableStateOf<Int?>(null) }
    var currentPointOffsets by remember { mutableStateOf<List<Offset>>(emptyList()) }

    Canvas(
        modifier = modifier
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .semantics { contentDescription = graphDescription }
            .pointerInput(entries, isImperial) {
                detectTapGestures { tapOffset ->
                    val points = currentPointOffsets
                    if (points.isNotEmpty()) {
                        val hitRadius = 32.dp.toPx()
                        val nearest = WeightGraphHelper.findNearestPointIndex(tapOffset, points, hitRadius)
                        selectedIndex = nearest
                    } else {
                        selectedIndex = null
                    }
                }
            }
    ) {
        val width = size.width
        val height = size.height
        val paddingLeft = 40.dp.toPx()
        val paddingBottom = 24.dp.toPx()
        // Room above the top gridline for the unit
        val paddingTop = 22.dp.toPx()
        val paddingRight = 16.dp.toPx()

        val plotHeight = height - paddingTop - paddingBottom
        val plotBottom = paddingTop + plotHeight

        // 1. The unit, then the gridlines with their weights, right-aligned left of the plot
        val unitLabel = textMeasurer.measure(if (isImperial) "lb" else "kg", axisStyle)
        drawText(textLayoutResult = unitLabel, topLeft = Offset(paddingLeft - 8.dp.toPx() - unitLabel.size.width, 0f))

        val ySteps = axis.lines - 1
        for (i in 0..ySteps) {
            val yPos = paddingTop + plotHeight - (i.toFloat() / ySteps.toFloat()) * plotHeight

            drawLine(
                color = AppColors.ChartGrid,
                start = Offset(paddingLeft, yPos),
                end = Offset(width - paddingRight, yPos),
                strokeWidth = 1.dp.toPx()
            )

            val label = textMeasurer.measure(axis.label(i), axisStyle)
            drawText(
                textLayoutResult = label,
                topLeft = Offset(paddingLeft - 8.dp.toPx() - label.size.width, yPos - label.size.height / 2f)
            )
        }

        // 2. Map Data Points to Coordinates
        val pointOffsets = WeightGraphHelper.calculatePointOffsets(
            entries = entries,
            weights = weights,
            minW = minW,
            rangeW = rangeW,
            width = width,
            height = height,
            paddingLeft = paddingLeft,
            paddingRight = paddingRight,
            paddingTop = paddingTop,
            paddingBottom = paddingBottom
        )
        currentPointOffsets = pointOffsets

        if (pointOffsets.isNotEmpty()) {
            // 3. Construct Cubic Bezier Path
            val linePath = Path()
            val fillPath = Path()

            linePath.moveTo(pointOffsets.first().x, pointOffsets.first().y)
            fillPath.moveTo(pointOffsets.first().x, plotBottom)
            fillPath.lineTo(pointOffsets.first().x, pointOffsets.first().y)

            for (i in 0 until pointOffsets.size - 1) {
                val p0 = pointOffsets[i]
                val p1 = pointOffsets[i + 1]
                val controlX = (p0.x + p1.x) / 2f

                linePath.cubicTo(controlX, p0.y, controlX, p1.y, p1.x, p1.y)
                fillPath.cubicTo(controlX, p0.y, controlX, p1.y, p1.x, p1.y)
            }

            fillPath.lineTo(pointOffsets.last().x, plotBottom)
            fillPath.close()

            val activeIdx = selectedIndex
            val selected = activeIdx?.takeIf { it in entries.indices && it in pointOffsets.indices }

            // 4. Area under the curve, the tapped day's dashed guide, then the line
            drawPath(path = fillPath, color = AppColors.ChartArea)

            if (selected != null) {
                val x = pointOffsets[selected].x
                drawLine(
                    color = AppColors.ChartLine.copy(alpha = 0.55f),
                    start = Offset(x, paddingTop),
                    end = Offset(x, plotBottom),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                )
            }

            drawPath(
                path = linePath,
                color = AppColors.ChartLine,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 5. The latest point: a dot in the line colour with a 3 dp ring in the canvas colour
            val lastPoint = pointOffsets.last()
            drawCircle(color = AppColors.Background, radius = 7.dp.toPx(), center = lastPoint)
            drawCircle(color = AppColors.ChartLine, radius = 4.dp.toPx(), center = lastPoint)

            // The tapped point, when it is not the latest: a hollow dot
            if (selected != null && selected != pointOffsets.lastIndex) {
                val pt = pointOffsets[selected]
                drawCircle(color = AppColors.Background, radius = 5.dp.toPx(), center = pt)
                drawCircle(color = AppColors.ChartLine, radius = 4.dp.toPx(), center = pt, style = Stroke(width = 2.dp.toPx()))
            }

            // 6. X-axis dates: up to 5, evenly spaced over the days shown, kept inside the canvas
            val firstDay = entries.first().date
            val lastDay = entries.last().date
            val plotWidth = width - paddingLeft - paddingRight
            weightAxisDates(firstDay, lastDay).forEach { day ->
                val label = textMeasurer.measure(AppDates.dayOnly(day), axisStyle)
                val x = paddingLeft + WeightGraphHelper.dateFraction(day, firstDay, lastDay) * plotWidth
                val maxLeft = (width - label.size.width).coerceAtLeast(0f)
                drawText(
                    textLayoutResult = label,
                    topLeft = Offset((x - label.size.width / 2f).coerceIn(0f, maxLeft), height - label.size.height)
                )
            }

            // 7. Tooltip for the tapped point: a small rounded dark chip
            if (selected != null) {
                val selPoint = pointOffsets[selected]
                val selEntry = entries[selected]

                val dateLayout = textMeasurer.measure(AppDates.dayOnly(selEntry.date), tooltipDateStyle)
                val weightLayout = textMeasurer.measure(formatWeightValue(selEntry.weightKg, isImperial), tooltipWeightStyle)

                val padX = 10.dp.toPx()
                val padY = 6.dp.toPx()
                val tooltipWidth = maxOf(dateLayout.size.width, weightLayout.size.width) + 2 * padX
                val tooltipHeight = dateLayout.size.height + weightLayout.size.height + 2 * padY
                val cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())

                val bounds = WeightGraphHelper.calculateTooltipBounds(
                    point = selPoint,
                    tooltipWidth = tooltipWidth,
                    tooltipHeight = tooltipHeight,
                    canvasWidth = width,
                    canvasHeight = height,
                    marginPx = 4.dp.toPx()
                )

                drawRoundRect(
                    color = AppColors.SheetFill,
                    topLeft = Offset(bounds.leftX, bounds.topY),
                    size = Size(bounds.width, bounds.height),
                    cornerRadius = cornerRadius
                )
                drawRoundRect(
                    color = AppColors.Edge2,
                    topLeft = Offset(bounds.leftX, bounds.topY),
                    size = Size(bounds.width, bounds.height),
                    cornerRadius = cornerRadius,
                    style = Stroke(width = 1.dp.toPx())
                )

                val centerX = bounds.leftX + bounds.width / 2f
                drawText(
                    textLayoutResult = dateLayout,
                    topLeft = Offset(centerX - dateLayout.size.width / 2f, bounds.topY + padY)
                )
                drawText(
                    textLayoutResult = weightLayout,
                    topLeft = Offset(centerX - weightLayout.size.width / 2f, bounds.topY + padY + dateLayout.size.height)
                )
            }
        }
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

/** How a change in weight reads against the goal weight. */
internal enum class WeightChangeTone { TOWARD_GOAL, AWAY_FROM_GOAL, NEUTRAL }

/**
 * Whether going from [startKg] to [currentKg] moved towards [targetKg]. A gain is progress for
 * someone bulking and a loss for someone cutting, so with no goal weight, or no change in the
 * distance to it, the change is neutral and the app does not guess. Only the distance counts: a
 * change that passes the goal and ends further from it on the other side reads as away from it.
 */
internal fun weightChangeTone(startKg: Double?, currentKg: Double?, targetKg: Double?): WeightChangeTone {
    if (startKg == null || currentKg == null || targetKg == null || targetKg <= 0.0) return WeightChangeTone.NEUTRAL
    // A change that prints as 0.0 is no change
    if (abs(currentKg - startKg) < 0.05) return WeightChangeTone.NEUTRAL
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

internal fun formatWeightDelta(deltaKg: Double?, isImperial: Boolean): String {
    if (deltaKg == null) return "--"
    val v = if (isImperial) UnitConversions.kgToLbs(deltaKg) else deltaKg
    val unit = if (isImperial) "lb" else "kg"
    val arrow = if (v < 0) "\u2193 " else if (v > 0) "\u2191 " else ""
    return "$arrow${String.format(Locale.US, "%.1f", abs(v))} $unit"
}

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
