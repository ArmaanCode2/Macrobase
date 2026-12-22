package com.macrobase.app.feature.statistics

import com.macrobase.app.core.util.defaultAfter
import com.macrobase.app.core.util.stateKeptWhileAway
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.withTimeoutOrNull
import com.macrobase.app.feature.weight.weightChartNamesYears
import androidx.compose.ui.text.style.TextOverflow
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_END
import com.macrobase.app.core.util.onLane
import kotlinx.coroutines.CoroutineDispatcher
import com.macrobase.app.feature.calendar.onTargetRuleText
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.CancellationException
import com.macrobase.app.domain.model.StatsChoice
import androidx.compose.runtime.CompositionLocalProvider
import com.macrobase.app.core.designsystem.components.MbEmptyState
import com.macrobase.app.core.designsystem.components.rememberReducedMotion
import androidx.compose.animation.AnimatedContent
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharedFlow
import androidx.compose.runtime.saveable.rememberSaveable
import com.macrobase.app.feature.weight.weightSummary
import com.macrobase.app.feature.weight.WEIGHT_HISTORY_START
import com.macrobase.app.feature.weight.WeightGraphPanel
import com.macrobase.app.feature.weight.weightGraphPanel
import com.macrobase.app.feature.weight.WeightTrendChart
import com.macrobase.app.feature.weight.WeightSummaryTiles
import com.macrobase.app.feature.weight.WeightSummary
import com.macrobase.app.core.util.wholeNumber
import androidx.compose.foundation.ScrollState
import com.macrobase.app.core.util.AppDates
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macrobase.app.core.designsystem.components.rememberAccessibilityOn
import kotlin.math.ceil
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import com.macrobase.app.core.designsystem.components.MbMotion
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import com.macrobase.app.core.designsystem.components.MbDelayedProgress
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.config.CalendarPerformanceConfig
import com.macrobase.app.core.config.NutritionStandardConfig
import com.macrobase.app.core.config.PatternsConfig
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.components.MbChipRow
import com.macrobase.app.core.designsystem.components.MbDatePickerDialog
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbSheet
import com.macrobase.app.core.designsystem.components.WriteFailedDialog
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.navigation.DeclareDockViews
import com.macrobase.app.core.navigation.LocalDockInset
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.core.util.DeviceClock
import com.macrobase.app.core.util.SafeWrites
import com.macrobase.app.domain.model.ConsistencyStatistics
import com.macrobase.app.domain.model.HeatmapCellData
import com.macrobase.app.domain.model.MacroAveragesStatistics
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.rank.RankProfile
import com.macrobase.app.domain.model.windowStart
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.domain.usecase.rank.GetRankProfileUseCase
import com.macrobase.app.feature.calendar.CalendarLegend
import com.macrobase.app.feature.calendar.CalendarViewModel
import com.macrobase.app.feature.calendar.FoodLoggingCalendar
import com.macrobase.app.feature.weight.WeightGraphHelper
import com.macrobase.app.feature.weight.weightIntervalChipLabel
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.feature.weight.dateRange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ConsistencyInterval(val label: String) {
    DAYS_30("30 days"),
    DAYS_90("90 days"),
    MONTHS_6("6 months"),
    YEAR_1("1 year");

    /**
     * The first day of the window ending [today]. "6 months" and "1 year" are calendar months
     * and years, the same span as on the weight tab, not 180 and 365 days.
     */
    fun startDate(today: LocalDate): LocalDate = when (this) {
        DAYS_30 -> windowStart(today, 30)
        DAYS_90 -> windowStart(today, 90)
        MONTHS_6 -> WeightTimeInterval.LAST_6_MONTHS.dateRange(today, today, today).first
        YEAR_1 -> WeightTimeInterval.ONE_YEAR.dateRange(today, today, today).first
    }
}

enum class MacroInterval(val label: String, val days: Long) {
    DAYS_7("7 days", 7),
    DAYS_30("30 days", 30),
    DAYS_90("90 days", 90)
}

data class StatisticsUiState(
    val selectedTab: Int = 0,
    // Weight Section
    val weightInterval: WeightTimeInterval = WeightTimeInterval.LAST_30_DAYS,
    // The dates default to a placeholder, never the phone's clock: the ViewModel dates its first
    // state by its own clock (firstState)
    val weightFromDate: LocalDate = STATS_NO_DAY,
    val weightToDate: LocalDate = STATS_NO_DAY,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    /** The goal weight from the profile, or null when none is set. */
    val targetWeightKg: Double? = null,
    /** The weight range's trend, pace and projection, as the Weight screen shows them. */
    val weightSummary: WeightSummary = WeightSummary(),
    /** True once [weightSummary] holds the range's weigh-ins; until then the chart's panel waits quietly. */
    val weightLoaded: Boolean = false,
    // Consistency Section
    val consistencyInterval: ConsistencyInterval = ConsistencyInterval.DAYS_30,
    val consistencyStats: ConsistencyStatistics? = null,
    // Macro Averages Section
    val macroInterval: MacroInterval = MacroInterval.DAYS_30,
    val macroStats: MacroAveragesStatistics? = null,
    /** True when the averages count only the days marked "Done logging" on Home. */
    val finishedDaysOnly: Boolean = false,
    val isLoading: Boolean = false,
    /** The day these figures were worked out on: its bar on the calories chart is still in progress. */
    val today: LocalDate = STATS_NO_DAY,
    // The chips as tapped: lit at once, before the figures they ask for arrive
    val chosenWeightInterval: WeightTimeInterval = WeightTimeInterval.LAST_30_DAYS,
    val chosenConsistencyInterval: ConsistencyInterval = ConsistencyInterval.DAYS_30,
    val chosenMacroInterval: MacroInterval = MacroInterval.DAYS_30,
    /** The Logged days / Finished days switch as last set, ahead of the averages for it. */
    val chosenFinishedDaysOnly: Boolean = false,
    // A view's figures are of another range or switch than chosen: they show dimmed until the new ones arrive
    val weightReloading: Boolean = false,
    val consistencyReloading: Boolean = false,
    val macroReloading: Boolean = false,
    /** The days marked "Done logging" on Home: the heatmap marks them. Not part of the saved figures. */
    val finishedDays: Set<LocalDate> = emptySet(),
    /**
     * The day of the first diary entry with calories, or null before any: the heatmap draws the days
     * before it as such. Read with the figures, not part of the saved ones.
     */
    val firstLogDate: LocalDate? = null,
    /**
     * True once [firstLogDate] has been read: until then null means "not known yet", not "nothing
     * logged", and no day is drawn as before the first log.
     */
    val firstLogKnown: Boolean = false
)

/** The date a [StatisticsUiState] made without the ViewModel carries: a placeholder, not the phone's day. */
internal val STATS_NO_DAY: LocalDate = WEIGHT_HISTORY_START

/** How long Stats waits for the view and ranges it was left on before it opens on the defaults. */
internal const val STATS_CHOICES_WAIT_MS = 2_000L

/**
 * The state with every view's kept figures marked as reloading: shown dimmed until figures of the
 * data as it is now arrive. A view still on its first load stays as it is.
 */
internal fun StatisticsUiState.withKeptFiguresReloading(): StatisticsUiState = copy(
    weightReloading = weightLoaded,
    consistencyReloading = !isLoading,
    macroReloading = !isLoading
)

/** The Averages view's text when no day counts. */
internal fun averagesEmptyMessage(finishedDaysOnly: Boolean): String =
    if (finishedDaysOnly) {
        "Mark days as done on Home to see averages of finished days."
    } else {
        "Log meals in this period to see average macro distribution. Today counts once it ends."
    }

@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsViewModel(
    private val getStatisticsUseCase: GetStatisticsUseCase,
    private val preferencesRepository: PreferencesRepository,
    private val clock: Clock = DeviceClock,
    /** Null leaves the Rank History tab empty. */
    getRankProfileUseCase: GetRankProfileUseCase? = null,
    /** Where the weight summary is worked out, off the main thread; null works it out where collected (tests). */
    private val calculationDispatcher: CoroutineDispatcher? = null,
    /** The sections under the Averages view's macro split; null leaves them out. */
    averagesSectionUseCases: AveragesSectionUseCases? = null
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _weightInterval = MutableStateFlow(WeightTimeInterval.LAST_30_DAYS)
    val weightInterval: StateFlow<WeightTimeInterval> = _weightInterval.asStateFlow()

    private val _weightCustomFrom = MutableStateFlow(windowStart(LocalDate.now(clock), 30))
    private val _weightCustomTo = MutableStateFlow(LocalDate.now(clock))

    private val _consistencyInterval = MutableStateFlow(ConsistencyInterval.DAYS_30)
    val consistencyInterval: StateFlow<ConsistencyInterval> = _consistencyInterval.asStateFlow()

    private val _macroInterval = MutableStateFlow(MacroInterval.DAYS_30)
    val macroInterval: StateFlow<MacroInterval> = _macroInterval.asStateFlow()

    /**
     * The day as of the last time the screen was shown. A new day works every window out again, so
     * Stats left open past midnight does not keep yesterday's bar "in progress"; the same day
     * changes nothing, and nothing is asked for again.
     */
    private val _shownDay = MutableStateFlow(LocalDate.now(clock))

    /** Saving the Averages switch, and its message if that fails. */
    val writes = SafeWrites(viewModelScope)

    private val _choicesRestored = MutableStateFlow(false)

    /**
     * True once the view and ranges Stats was last left on are back ([restoreChoices]). Until then
     * the screen shows nothing and nothing is asked for, so it never flashes the defaults first.
     */
    val choicesRestored: StateFlow<Boolean> = _choicesRestored.asStateFlow()

    /** A choice made before the remembered ones were read: they then do not overwrite it. */
    private var choseBeforeRestore = false

    /**
     * The Logged days / Finished days switch as saved; "Logged days" when the store has not answered
     * within [STATS_CHOICES_WAIT_MS], so a store that never answers leaves no spinner for good.
     */
    private val statsFinishedDaysOnly: Flow<Boolean> = preferencesRepository.observeStatsFinishedDaysOnly()
        .defaultAfter(STATS_CHOICES_WAIT_MS, false)
        .distinctUntilChanged()

    /** The days marked "Done logging" on Home; none when the store has not answered within [STATS_CHOICES_WAIT_MS]. */
    private val markedFinishedDays: Flow<Set<LocalDate>> = preferencesRepository.observeFinishedDays()
        .defaultAfter(STATS_CHOICES_WAIT_MS, emptySet())
        .distinctUntilChanged()

    /**
     * How many times the data behind the figures has changed (a diary, weight or goals change, a
     * restored backup). Each figure carries the count it was asked for at, and figures kept from an
     * older count show as reloading, dimmed, until the new ones arrive (audit of 8d2c60b, item 1).
     */
    private val dataGeneration: Flow<Long> = getStatisticsUseCase.observeDataGeneration().distinctUntilChanged()

    init {
        restoreChoices()
    }

    /**
     * Puts back the view and the three ranges Stats was last left on, read once. A name the app no
     * longer knows, an unreadable file, or a custom weight range (its dates are not kept) gives the
     * default ([restoredStatsChoices]).
     */
    private fun restoreChoices() {
        viewModelScope.launch {
            try {
                // A read that never comes back opens Stats on the defaults, never on a blank screen
                val saved = try {
                    withTimeoutOrNull(STATS_CHOICES_WAIT_MS) { preferencesRepository.getStatsChoices() } ?: emptyMap()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyMap()
                }
                if (!choseBeforeRestore) {
                    val restored = restoredStatsChoices(saved)
                    _selectedTab.value = restored.view
                    _weightInterval.value = restored.weightInterval
                    _consistencyInterval.value = restored.consistencyInterval
                    _macroInterval.value = restored.macroInterval
                }
            } finally {
                _choicesRestored.value = true
            }
        }
    }

    /** Remembers [value] for [choice], quietly: a view choice that is not kept is no reason for a message. */
    private fun keepChoice(choice: StatsChoice, value: String) {
        if (!_choicesRestored.value) choseBeforeRestore = true
        viewModelScope.launch {
            try {
                preferencesRepository.setStatsChoice(choice, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Stats opens on the default next time; nothing else depends on it
            }
        }
    }

    /**
     * The ranges and the switch as chosen, worked out to days: what the figures are asked for, once
     * the remembered choices are back. The chosen view is not part of this, so switching views
     * neither restarts the queries nor waits for them.
     */
    private val requested: SharedFlow<StatsParams> = _choicesRestored.filter { it }.take(1).flatMapLatest { combine(
        combine(_weightInterval, _weightCustomFrom, _weightCustomTo) { wInt, wFrom, wTo -> Triple(wInt, wFrom, wTo) },
        combine(_consistencyInterval, _macroInterval) { cInt, mInt -> cInt to mInt },
        statsFinishedDaysOnly,
        _shownDay,
        dataGeneration
    ) { (wInt, wFrom, wTo), (cInt, mInt), finishedOnly, _, generation ->
        // One day for every window, read from the clock each time they are worked out
        val today = LocalDate.now(clock)
        val (weightFrom, weightTo) = wInt.dateRange(today, wFrom, wTo)
        // "30 Days" is today and the 29 before it, not 31 days (BUG-033)
        val cFrom = cInt.startDate(today)
        // Averages cover the days that have ended, so a half-eaten today does not pull them
        // down every morning
        val lastEndedDay = today.minusDays(1)
        val mFrom = windowStart(lastEndedDay, mInt.days)

        StatsParams(wInt, weightFrom, weightTo, cInt, cFrom, today, mInt, mFrom, lastEndedDay, finishedOnly, today, generation)
    } }.distinctUntilChanged().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    /** The goal weight and the unit: the only preferences the Weight view reads, so no other one works it out again. */
    private val weightPreferences: Flow<WeightPreferences> = preferencesRepository.observePreferences()
        .map { WeightPreferences(it.unitSystem, it.targetWeightKg) }
        .distinctUntilChanged()

    /**
     * The Weight view's figures, apart from the others: worked out again only when its range or the
     * day changes, or the weigh-ins, the goal weight or the unit; never for another view's chip, the
     * finished-days switch or new consistency or averages figures; and off the main thread. Every
     * weigh-in is read under one key whatever the range ([WEIGHT_HISTORY_END]), and the trend runs
     * over all of them before [weightSummary] cuts them to the range, as on the Weight screen. The
     * read is asked for on each new range, so it always gets the cache's live figures.
     */
    private val loadedWeight: StateFlow<LoadedWeight?> = requested
        .map { it.weight }
        .distinctUntilChanged()
        .flatMapLatest { w ->
            combine(
                getStatisticsUseCase.observeWeightStatistics(WEIGHT_HISTORY_START, WEIGHT_HISTORY_END),
                weightPreferences
            ) { history, prefs ->
                LoadedWeight(w, prefs, weightSummary(history.entries, prefs.targetWeightKg, w.today, w.from, w.to))
            }.onLane(calculationDispatcher)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * The figures behind the Consistency and Averages views, with the request they answer: null
     * only until the first arrive. Kept while the screen is away: coming back after the 5 seconds
     * the figures are kept up to date shows them (dimmed if another request is on its way), never
     * the first-load look in their place.
     */
    private val loaded: StateFlow<LoadedStats?> = requested
        .map { it.figures }
        .distinctUntilChanged()
        .flatMapLatest { f ->
            combine(getStatisticsUseCase.observeNutritionConsistency(f.cFrom, f.cTo), macroAverages(f)) { consistency, averages ->
                LoadedStats(f, consistency, averages)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** The first diary entry with calories: the days before it are drawn as such, not as missed. */
    private val firstLogDate: Flow<LocalDate?> = getStatisticsUseCase.observeFirstLogDate().distinctUntilChanged()

    /** [firstLogDate] once read, null before: the heatmap draws no day as before the first log until it knows. */
    private val knownFirstLog: Flow<FirstLog?> = firstLogDate.map<LocalDate?, FirstLog?> { FirstLog(it) }.onStart { emit(null) }

    /**
     * The figures with the chosen view and chips: a view change shows at once, over the figures
     * already loaded, and a range chip lights on the tap while the figures of the old range stay
     * until the new ones arrive ([shownStats]).
     */
    val uiState: StateFlow<StatisticsUiState> = combine(
        requested,
        loaded,
        loadedWeight,
        _selectedTab,
        // Joined here, not into the figures: marking a day done neither reloads them nor changes
        // what is saved; nor does the first log's day, which is not part of the saved figures. The
        // data's count as it is now, so figures of an older count dim at once
        combine(markedFinishedDays, knownFirstLog, dataGeneration) { days, first, generation ->
            JoinedState(days, first, generation)
        }
    ) { p, figures, weight, tab, joined ->
        shownStats(p, figures, weight, tab, joined.generation).copy(
            finishedDays = joined.finishedDays,
            firstLogDate = joined.firstLog?.date,
            firstLogKnown = joined.firstLog != null
        )
    }
        // Kept while away, as stateIn would; a data change meanwhile dims the kept figures from the first frame back
        .stateKeptWhileAway(
            scope = viewModelScope,
            stopTimeoutMs = 5000,
            initialValue = firstState(),
            generation = dataGeneration,
            markStale = { it.withKeptFiguresReloading() }
        )

    /** What [uiState] joins to the figures without reloading them; [firstLog] null until it is read. */
    private class JoinedState(val finishedDays: Set<LocalDate>, val firstLog: FirstLog?, val generation: Long)

    /** The first diary entry with calories as read: [date] null when nothing with calories was ever logged. */
    private class FirstLog(val date: LocalDate?)

    /** The state before any figure has arrived, dated by the clock this ViewModel was given. */
    private fun firstState(): StatisticsUiState {
        val today = LocalDate.now(clock)
        return StatisticsUiState(
            isLoading = true,
            weightFromDate = windowStart(today, 30),
            weightToDate = today,
            weightSummary = WeightSummary(today = today),
            today = today
        )
    }

    /** The Consistency and Averages figures and the request they answer. */
    private class LoadedStats(val params: FiguresParams, val consistency: ConsistencyStatistics, val averages: MacroAveragesStatistics)

    /** The weight summary, the preferences it was worked out with and the range it answers. */
    private class LoadedWeight(val params: WeightParams, val preferences: WeightPreferences, val summary: WeightSummary)

    private data class WeightPreferences(val unitSystem: UnitSystem, val targetWeightKg: Double?)

    /**
     * What the screen shows for the request [p]: the last [figures] and [weight] (each view's
     * first-load look until it has its own), the chips as [p] chose them, and which views' figures
     * answer another request than [p].
     */
    private fun shownStats(p: StatsParams, figures: LoadedStats?, weight: LoadedWeight?, tab: Int, generation: Long): StatisticsUiState {
        val first = firstState()
        val w = weight?.params
        val f = figures?.params
        return StatisticsUiState(
            selectedTab = tab,
            weightInterval = w?.wInt ?: first.weightInterval,
            weightFromDate = w?.from ?: first.weightFromDate,
            weightToDate = w?.to ?: first.weightToDate,
            unitSystem = weight?.preferences?.unitSystem ?: first.unitSystem,
            targetWeightKg = weight?.preferences?.targetWeightKg,
            weightSummary = weight?.summary ?: first.weightSummary,
            weightLoaded = weight != null,
            consistencyInterval = f?.cInt ?: first.consistencyInterval,
            consistencyStats = figures?.consistency,
            macroInterval = f?.mInt ?: first.macroInterval,
            macroStats = figures?.averages,
            finishedDaysOnly = f?.finishedOnly ?: first.finishedDaysOnly,
            isLoading = figures == null,
            today = f?.today ?: first.today,
            chosenWeightInterval = p.wInt,
            chosenConsistencyInterval = p.cInt,
            chosenMacroInterval = p.mInt,
            chosenFinishedDaysOnly = p.finishedOnly,
            // Of another range or switch, or of the data as it was before a change since
            weightReloading = w != null && (w.range != p.weight.range || w.generation != generation),
            consistencyReloading = f != null && (f.consistencyRange != p.figures.consistencyRange || f.generation != generation),
            macroReloading = f != null && (f.macroRange != p.figures.macroRange || f.generation != generation)
        )
    }

    /** What the Weight view's figures are worked out for, and the data's count they were asked for at. */
    private data class WeightParams(val wInt: WeightTimeInterval, val from: LocalDate, val to: LocalDate, val today: LocalDate, val generation: Long) {
        val range get() = listOf(wInt, from, to, today)
    }

    /** What the Consistency and Averages figures are worked out for. */
    private data class FiguresParams(
        val cInt: ConsistencyInterval,
        val cFrom: LocalDate,
        val cTo: LocalDate,
        val mInt: MacroInterval,
        val mFrom: LocalDate,
        val mTo: LocalDate,
        val finishedOnly: Boolean,
        val today: LocalDate,
        val generation: Long
    ) {
        val consistencyRange get() = listOf(cInt, cFrom, cTo)
        val macroRange get() = listOf(mInt, mFrom, mTo, finishedOnly)
    }

    private data class StatsParams(
        val wInt: WeightTimeInterval,
        val weightFrom: LocalDate,
        val weightTo: LocalDate,
        val cInt: ConsistencyInterval,
        val cFrom: LocalDate,
        val cTo: LocalDate,
        val mInt: MacroInterval,
        val mFrom: LocalDate,
        val mTo: LocalDate,
        val finishedOnly: Boolean,
        val today: LocalDate,
        val generation: Long
    ) {
        val weight get() = WeightParams(wInt, weightFrom, weightTo, today, generation)
        val figures get() = FiguresParams(cInt, cFrom, cTo, mInt, mFrom, mTo, finishedOnly, today, generation)
    }

    /**
     * The averages for [p]: over every logged day, or over the finished ones only. A day marked
     * or unmarked outside the range (today, say) does not work them out again.
     */
    private fun macroAverages(p: FiguresParams): Flow<MacroAveragesStatistics> =
        if (!p.finishedOnly) {
            getStatisticsUseCase.observeMacroAverages(p.mFrom, p.mTo)
        } else {
            finishedDaysIn(p.mFrom, p.mTo).flatMapLatest { days -> getStatisticsUseCase.observeFinishedDayAverages(p.mFrom, p.mTo, days) }
        }

    /** The finished days from [from] to [to]; a mark outside them does not change this. */
    private fun finishedDaysIn(from: LocalDate, to: LocalDate): Flow<Set<LocalDate>> =
        markedFinishedDays
            .map { days -> days.filterTo(HashSet()) { !it.isBefore(from) && !it.isAfter(to) } }
            .distinctUntilChanged()

    private val _rankInterval = MutableStateFlow(RankHistoryInterval.DAYS_30)

    /**
     * The Rank History tab. Building the rank replays the whole diary, so it runs only while the
     * tab collects this. Shown again after midnight ([refreshDay]), its ranges count back from the
     * new day, as the other views do (audit BUG-010).
     */
    val rankHistory: StateFlow<RankHistoryUiState> = combine(
        getRankProfileUseCase?.invoke() ?: flowOf<RankProfile?>(null),
        _rankInterval,
        _shownDay
    ) { profile, interval, _ ->
        if (profile == null) {
            RankHistoryUiState(interval = interval, isLoading = false, currentYear = LocalDate.now(clock).year)
        } else {
            rankHistoryState(profile, interval, LocalDate.now(clock))
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = RankHistoryUiState(currentYear = LocalDate.now(clock).year)
    )

    fun onSelectRankInterval(interval: RankHistoryInterval) {
        _rankInterval.value = interval
    }

    fun onSelectTab(index: Int) {
        _selectedTab.value = index
        StatisticsViews.getOrNull(index)?.let { keepChoice(StatsChoice.VIEW, it) }
    }

    /** The screen is shown again: past midnight, every view moves to the new day. */
    fun refreshDay() {
        _shownDay.value = LocalDate.now(clock)
    }

    fun onSelectWeightInterval(interval: WeightTimeInterval) {
        _weightInterval.value = interval
        // A custom range's dates are not kept, so it is not remembered either
        if (interval != WeightTimeInterval.CUSTOM) keepChoice(StatsChoice.WEIGHT_RANGE, interval.name)
    }

    fun onSetWeightCustomRange(from: LocalDate, to: LocalDate) {
        _weightCustomFrom.value = from
        _weightCustomTo.value = to
        _weightInterval.value = WeightTimeInterval.CUSTOM
    }

    fun onSelectConsistencyInterval(interval: ConsistencyInterval) {
        _consistencyInterval.value = interval
        keepChoice(StatsChoice.CONSISTENCY_RANGE, interval.name)
    }

    fun onSelectMacroInterval(interval: MacroInterval) {
        _macroInterval.value = interval
        keepChoice(StatsChoice.AVERAGES_RANGE, interval.name)
    }

    /**
     * The Patterns view: the 28 days up to yesterday, every logged day or the finished ones as the
     * Averages switch says. Worked out only while the view collects this; shown again after
     * midnight ([refreshDay]), the 28 days end on the new yesterday (audit BUG-010).
     */
    val patterns: StateFlow<PatternsUiState> = run {
        val chosen = statsFinishedDaysOnly
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), replay = 1)
        // The last weekday strip shown: kept while a new report's strip is on its way, so it never
        // blinks out and back when the window is read again (audit of 8d2c60b, item 5)
        var lastWeekdays: List<WeekdayCalories> = emptyList()
        val loadedPatterns: Flow<KeptPatterns?> = combine(chosen, _shownDay, dataGeneration) { finishedOnly, _, generation ->
            // The day read from the clock each time, as for every other view
            Triple(finishedOnly, LocalDate.now(clock).minusDays(1), generation)
        }.distinctUntilChanged().flatMapLatest { (finishedOnly, to, generation) ->
            val from = windowStart(to, PatternsConfig.WINDOW_DAYS)
            val countedDays: Flow<Set<LocalDate>?> = if (finishedOnly) finishedDaysIn(from, to) else flowOf(null)
            countedDays.flatMapLatest { days ->
                // The weekday strip: the same window's day totals and targets, the same days counted.
                // It joins the report when it comes; the report never waits for it, nor stops for it.
                // Null while it is on its way; none when the window cannot be read
                val window: Flow<List<WeekdayCalories>?> = getStatisticsUseCase.observeNutritionConsistency(from, to)
                    .map<ConsistencyStatistics, List<WeekdayCalories>?> { weekdayCalorieAverages(it.allCells, days) }
                    .onStart { emit(null) }
                    .catch { emit(emptyList()) }
                combine(getStatisticsUseCase.observePatterns(from, to, days), window) { report, weekdays ->
                    val strip = weekdays ?: lastWeekdays
                    lastWeekdays = strip
                    KeptPatterns(
                        generation,
                        PatternsUiState(
                            finishedDaysOnly = finishedOnly,
                            report = report,
                            isLoading = false,
                            weekdays = strip
                        )
                    )
                }
            }
        }
            // Kept while the view is away, as Stats' other figures are: coming back shows them, not the first-load look
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
        // The switch lights as set; the report of the other setting, or of the data before a change,
        // stays, dimmed, until the new one arrives
        combine(chosen, loadedPatterns, dataGeneration) { finishedOnly, shown, generation ->
            (shown?.state ?: PatternsUiState()).copy(
                chosenFinishedDaysOnly = finishedOnly,
                isReloading = shown != null && (shown.state.finishedDaysOnly != finishedOnly || shown.generation != generation)
            )
        }
    }
        .stateKeptWhileAway(
            scope = viewModelScope,
            stopTimeoutMs = 5000,
            initialValue = PatternsUiState(),
            generation = dataGeneration,
            markStale = { if (it.isLoading) it else it.copy(isReloading = true) }
        )

    /** A Patterns report with the data's count it was asked for at. */
    private class KeptPatterns(val generation: Long, val state: PatternsUiState)

    /**
     * The sections under the Averages view's macro split (AveragesSections.kt), over the Averages
     * view's own range and switch. Read only while
     * the Averages view collects this; the figures of another range or switch, or of the data
     * before a change, stay dimmed until the new ones arrive, as the averages above them do.
     */
    val averagesSections: StateFlow<AveragesSectionsUiState> = run {
        if (averagesSectionUseCases == null) return@run MutableStateFlow(AveragesSectionsUiState()).asStateFlow()
        val chosen: Flow<AveragesSectionsRequest> = requested
            .map { p -> AveragesSectionsRequest(p.mInt, p.mFrom, p.mTo, p.finishedOnly, p.generation) }
            .distinctUntilChanged()
        val loaded: Flow<AveragesSections?> = averagesSectionsFlow(chosen, ::finishedDaysIn, averagesSectionUseCases, calculationDispatcher)
            // Kept while the view is away, as Stats' other figures are
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
        val water = preferencesRepository.observePreferences()
            .map { (it.unitSystem == UnitSystem.IMPERIAL) to it.dailyWaterGoalMl }
            .distinctUntilChanged()
        combine(chosen, loaded, dataGeneration, water) { request, sections, generation, (imperial, goalMl) ->
            averagesSectionsState(request, sections, generation, imperial, goalMl)
        }
            .stateKeptWhileAway(
                scope = viewModelScope,
                stopTimeoutMs = 5000,
                initialValue = AveragesSectionsUiState(),
                generation = dataGeneration,
                markStale = { if (it.sections == null) it else it.copy(isReloading = true) }
            )
    }

    /** Saves the Logged days / Finished days switch of Averages and Patterns: true counts finished days only. */
    fun onSetFinishedDaysOnly(finishedOnly: Boolean) {
        writes.launch { preferencesRepository.setStatsFinishedDaysOnly(finishedOnly) }
    }
}

/** The six views in the dock's switch, in the app's order (design.txt C8). */
internal val StatisticsViews = listOf("Calendar", "Weight", "Consistency", "Averages", "Patterns", "Rank history")

/** The view and ranges Stats opens on. */
internal data class RestoredStatsChoices(
    val view: Int = 0,
    val weightInterval: WeightTimeInterval = WeightTimeInterval.LAST_30_DAYS,
    val consistencyInterval: ConsistencyInterval = ConsistencyInterval.DAYS_30,
    val macroInterval: MacroInterval = MacroInterval.DAYS_30
)

/**
 * The view and ranges for [saved], the names Stats was last left on. A view stored by its name in
 * [StatisticsViews]; a range by its enum name. A name the app no longer knows gives that choice's
 * default, and so does a custom weight range, whose dates are not kept.
 */
internal fun restoredStatsChoices(saved: Map<StatsChoice, String>): RestoredStatsChoices {
    val defaults = RestoredStatsChoices()
    return RestoredStatsChoices(
        view = saved[StatsChoice.VIEW]?.let { StatisticsViews.indexOf(it) }?.takeIf { it >= 0 } ?: defaults.view,
        weightInterval = WeightTimeInterval.entries.firstOrNull { it.name == saved[StatsChoice.WEIGHT_RANGE] }
            ?.takeIf { it != WeightTimeInterval.CUSTOM } ?: defaults.weightInterval,
        consistencyInterval = ConsistencyInterval.entries.firstOrNull { it.name == saved[StatsChoice.CONSISTENCY_RANGE] }
            ?: defaults.consistencyInterval,
        macroInterval = MacroInterval.entries.firstOrNull { it.name == saved[StatsChoice.AVERAGES_RANGE] } ?: defaults.macroInterval
    )
}

@Composable
fun StatisticsScreen(
    viewModel: StatisticsViewModel,
    calendarViewModel: CalendarViewModel = koinViewModel(),
    onDateClick: (LocalDate) -> Unit = {},
    modifier: Modifier = Modifier,
    /** An empty view's "Log food": the food search for the meal of the time of day, today. */
    onLogFood: () -> Unit = {},
    /** The Weight view's empty "Log weight": the Weight screen with its log dialog open. */
    onLogWeight: () -> Unit = {},
    /** "Go to Home" under an empty view counting finished days only: today's Home, where days are marked done. */
    onGoHome: () -> Unit = {},
    /** A most logged food's row: that food's detail page, as Search opens it. */
    onOpenFood: (Long) -> Unit = {}
) {
    // Collected only while visible, so coming back after midnight reads the new day (BUG-033)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val calendarUiState by calendarViewModel.uiState.collectAsStateWithLifecycle()
    // The month as tapped, ahead of its days
    val chosenMonth by calendarViewModel.displayedYearMonth.collectAsStateWithLifecycle()
    val reducedMotion = rememberReducedMotion()

    // Until the view and ranges Stats was left on are back, nothing shows: not the defaults first
    val choicesRestored by viewModel.choicesRestored.collectAsStateWithLifecycle()
    // The view as chosen, set before the restored flag: the remembered view is the first one drawn,
    // never Calendar first and then a fade to it
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()

    // The views sit in the dock's switch; the chosen one stays in the ViewModel
    if (choicesRestored) {
        DeclareDockViews(
            items = StatisticsViews,
            selectedIndex = selectedTab,
            onSelect = { viewModel.onSelectTab(it) }
        )
    }

    // A kept Stats screen opened in a new month shows that month
    LifecycleResumeEffect(calendarViewModel) {
        calendarViewModel.onShown()
        onPauseOrDispose { }
    }

    // Shown again after midnight: yesterday's bar is no longer "in progress", and every range ends today
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDay()
        onPauseOrDispose { }
    }

    // Each view scrolls on its own, under the header and behind the dock, and ends clear of the dock.
    // Switching views cross-fades; each view shows its own figures loading in one look (StatsLoading.kt)
    // The empty states' buttons, kept the same object while the callbacks behind them change
    val logFood by rememberUpdatedState(onLogFood)
    val logWeight by rememberUpdatedState(onLogWeight)
    val goHome by rememberUpdatedState(onGoHome)
    val openFood by rememberUpdatedState(onOpenFood)
    val actions = remember {
        StatsActions(onLogFood = { logFood() }, onLogWeight = { logWeight() }, onGoHome = { goHome() }, onOpenFood = { openFood(it) })
    }
    Box(modifier = modifier.fillMaxSize()) {
        if (choicesRestored) CompositionLocalProvider(LocalStatsActions provides actions) {
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = statsViewTransition(reducedMotion),
            modifier = Modifier.fillMaxSize(),
            label = "statsView"
        ) { tab ->
            when (tab) {
                0 -> FoodLoggingCalendar(
                    uiState = calendarUiState,
                    onPreviousMonth = { calendarViewModel.onPreviousMonth() },
                    onNextMonth = { calendarViewModel.onNextMonth() },
                    onDateClick = onDateClick,
                    chosenMonth = chosenMonth
                )
                1 -> WeightStatsTab(uiState = uiState, viewModel = viewModel)
                2 -> NutritionConsistencyTab(uiState = uiState, viewModel = viewModel, onDateClick = onDateClick)
                3 -> MacroAveragesTab(uiState = uiState, viewModel = viewModel)
                4 -> PatternsTabRoute(viewModel = viewModel)
                5 -> RankHistoryTabRoute(viewModel = viewModel)
            }
        }
        }
    }

    WriteFailedDialog(viewModel.writes)
}

/**
 * One statistics view: its range chips in a row that scrolls sideways to the screen edges, then
 * its sections at the 16 dp side margin. It reports its scroll to the header and leaves room at
 * the end so the last section clears the dock. While [reloading], the sections (not the chips)
 * dim until the new figures arrive ([statsReloading]).
 */
@Composable
internal fun StatsPage(
    chips: @Composable RowScope.() -> Unit,
    reloading: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val scrollState = rememberScrollState()
    ReportContentScrolled(scrollState.rememberIsScrolled())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        Spacer(modifier = Modifier.height(AppSpacing.sm))
        MbChipRow(
            modifier = Modifier.selectableGroup(),
            contentPadding = PaddingValues(horizontal = AppSpacing.screenMargin),
            content = chips
        )
        Spacer(modifier = Modifier.height(AppSpacing.sectionGap))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statsReloading(reloading)
                .padding(horizontal = AppSpacing.screenMargin),
            content = content
        )
        Spacer(modifier = Modifier.height(LocalDockInset.current + 16.dp))
    }
}

/** A section heading: 17 sp, sentence case. */
@Composable
internal fun StatsSectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = AppTypography.Header2,
        color = AppColors.TextPrimary,
        modifier = modifier.semantics { heading() }
    )
}

/** The note under a section heading or a chart: 12.5 sp light, text secondary. */
internal val StatsNoteStyle = AppTypography.Body2.copy(fontSize = 12.5.sp, lineHeight = 18.sp)

/** A panel holding only a short message, such as an empty or loading state. */
@Composable
internal fun StatsMessagePanel(text: String, modifier: Modifier = Modifier) {
    MbPanel(modifier = modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp)
        )
    }
}

/**
 * Weight: the range chips, the From / To dates of the range (tapping one sets a custom range), the
 * Trend / Change / Pace tiles with the goal under them and the chart, or its empty state: the
 * same tiles and chart as the Weight screen's.
 */
@Composable
private fun WeightStatsTab(
    uiState: StatisticsUiState,
    viewModel: StatisticsViewModel
) {
    val isImperial = uiState.unitSystem == UnitSystem.IMPERIAL
    // true while picking the From date, false for the To date
    var pickingFromDate by remember { mutableStateOf<Boolean?>(null) }

    val summary = uiState.weightSummary
    // The weigh-in picked on the chart, by its day; another range clears it, a rotation keeps it
    var pickedWeighIn by rememberSaveable(uiState.weightFromDate, uiState.weightToDate) { mutableStateOf<Long?>(null) }

    StatsPage(
        chips = {
            WeightTimeInterval.entries.forEach { interval ->
                MbChip(
                    text = weightIntervalChipLabel(interval),
                    selected = uiState.chosenWeightInterval == interval,
                    onClick = { viewModel.onSelectWeightInterval(interval) }
                )
            }
        },
        reloading = uiState.weightReloading
    ) {
        // The Weight view's figures come on their own: it waits for them, not for the others
        if (!uiState.weightLoaded) {
            StatsFirstLoad()
            return@StatsPage
        }
        StatsSectionHeading(text = "Weight graph")
        Spacer(modifier = Modifier.height(10.dp))

        // From / To dates of the range
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            // Dated by the ViewModel's day, not the phone's clock (audit BUG-014): the day the weight
            // figures were worked out on, not the other views' day
            StatsDateButton(
                text = "From ${AppDates.day(uiState.weightFromDate, uiState.weightSummary.today)}",
                highlighted = uiState.chosenWeightInterval == WeightTimeInterval.CUSTOM,
                onClick = { pickingFromDate = true },
                modifier = Modifier.weight(1f)
            )
            StatsDateButton(
                text = "To ${AppDates.day(uiState.weightToDate, uiState.weightSummary.today)}",
                highlighted = uiState.chosenWeightInterval == WeightTimeInterval.CUSTOM,
                onClick = { pickingFromDate = false },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Trend / Change / Pace, and the goal and the projected day under them
        WeightSummaryTiles(summary = summary, isImperial = isImperial, modifier = Modifier.fillMaxWidth())

        Spacer(modifier = Modifier.height(12.dp))

        // The chart or its empty state; one weigh-in is a chart of a single dot. The view shows only
        // once its own figures are in (above), so the panel needs no loading look of its own and
        // never says "no weigh-ins" before it knows
        MbPanel(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)
        ) {
            if (weightGraphPanel(loaded = true, summary.trend.size) == WeightGraphPanel.GRAPH) {
                WeightTrendChart(
                    summary = summary,
                    isImperial = isImperial,
                    pickedDay = pickedWeighIn?.let(LocalDate::ofEpochDay),
                    onPickDay = { pickedWeighIn = it?.toEpochDay() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    namesYears = weightChartNamesYears(uiState.weightInterval, summary.trend, summary.today)
                )
            } else {
                // No weigh-in in the range: the way to add one
                MbEmptyState(
                    icon = Ph.Scales.light,
                    title = WEIGHT_EMPTY_TITLE,
                    text = WEIGHT_EMPTY_TEXT,
                    actionText = STATS_LOG_WEIGHT,
                    onAction = LocalStatsActions.current.onLogWeight,
                    actionIcon = Ph.Plus.regular
                )
            }
        }
    }

    pickingFromDate?.let { pickingFrom ->
        MbDatePickerDialog(
            initialDate = if (pickingFrom) uiState.weightFromDate else uiState.weightToDate,
            onDateSelected = { picked ->
                if (pickingFrom) {
                    viewModel.onSetWeightCustomRange(picked, uiState.weightToDate)
                } else {
                    viewModel.onSetWeightCustomRange(uiState.weightFromDate, picked)
                }
            },
            onDismiss = { pickingFromDate = null }
        )
    }
}

/**
 * A From / To date of the weight range: a rounded field-like button with a calendar icon, its
 * border lit while the range is a custom one ([highlighted]), as on the Weight screen. A date too
 * long for its half of the row (a large font, a narrow phone) ends in an ellipsis (audit BUG-014).
 */
@Composable
private fun StatsDateButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, highlighted: Boolean = false) {
    val shape = AppShapes.InputBox
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .mbClickable(pressedScale = 0.97f, onClick = onClick)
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
            style = AppTypography.Body2.copy(fontSize = 13.5.sp),
            color = AppColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** The heatmap's cell size for a range: bigger cells when there are fewer weeks to show. */
internal fun heatmapCellSize(interval: ConsistencyInterval): Dp = when (interval) {
    ConsistencyInterval.DAYS_30 -> 24.dp
    ConsistencyInterval.DAYS_90 -> 16.dp
    ConsistencyInterval.MONTHS_6, ConsistencyInterval.YEAR_1 -> 12.dp
}

/**
 * Consistency: the range chips, then the score, the calories per day as bars (a bar a week over the
 * longer ranges), the weekday-row heatmap (it scrolls sideways and opens on the newest weeks) and
 * the legend naming the colours both use. Tapping a day opens its details in a sheet.
 */
@Composable
private fun NutritionConsistencyTab(
    uiState: StatisticsUiState,
    viewModel: StatisticsViewModel,
    onDateClick: (LocalDate) -> Unit
) {
    val stats = uiState.consistencyStats
    var selectedCellForDialog by remember { mutableStateOf<HeatmapCellData?>(null) }
    // The calories bar picked on the chart, by its first day; another range clears it
    var pickedCalorieBar by rememberSaveable(uiState.consistencyInterval) { mutableStateOf<Long?>(null) }

    StatsPage(
        chips = {
            ConsistencyInterval.entries.forEach { interval ->
                MbChip(
                    text = interval.label,
                    selected = uiState.chosenConsistencyInterval == interval,
                    onClick = { viewModel.onSelectConsistencyInterval(interval) }
                )
            }
        },
        reloading = uiState.consistencyReloading
    ) {
        if (uiState.isLoading) {
            StatsFirstLoad()
            return@StatsPage
        }
        StatsSectionHeading(text = "Days logged")
        Spacer(modifier = Modifier.height(10.dp))

        // No day of the range logged: the way to start, not a grid with nothing in it
        if (consistencyIsEmpty(stats)) {
            MbEmptyState(
                icon = Ph.CalendarCheck.light,
                title = CONSISTENCY_EMPTY_TITLE,
                text = CONSISTENCY_EMPTY_TEXT,
                actionText = STATS_LOG_FOOD,
                onAction = LocalStatsActions.current.onLogFood,
                actionIcon = Ph.Plus.regular
            )
            return@StatsPage
        }

        MbPanel(modifier = Modifier.fillMaxWidth()) {
            // The score first: the share of days with food logged, then the count behind it
            val score = stats?.consistencyScorePercentage ?: 0
            val loggedCount = stats?.loggedDaysCount ?: 0
            val totalEligible = stats?.totalEligibleDays ?: 0
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "$score%",
                    style = AppTypography.BigStat,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.alignByBaseline()
                )
                Text(
                    text = "$loggedCount of $totalEligible ${if (totalEligible == 1) "day" else "days"}",
                    style = AppTypography.HeroUnit,
                    modifier = Modifier
                        .alignByBaseline()
                        .padding(start = 8.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))

            // The calories behind the colours, in the same colours; nothing when no day is logged
            if (stats != null) {
                CaloriesChartSection(
                    cells = stats.allCells,
                    interval = uiState.consistencyInterval,
                    today = uiState.today,
                    pickedStart = pickedCalorieBar?.let(LocalDate::ofEpochDay),
                    onPick = { pickedCalorieBar = it?.toEpochDay() },
                    modifier = Modifier.padding(bottom = 14.dp)
                )
            }

            ConsistencyHeatmap(
                stats = stats,
                today = uiState.today,
                firstLog = uiState.firstLogDate,
                firstLogKnown = uiState.firstLogKnown,
                finishedDays = uiState.finishedDays,
                cellSize = heatmapCellSize(uiState.consistencyInterval),
                onCellClick = { selectedCellForDialog = it }
            )

            Spacer(modifier = Modifier.height(14.dp))

            // The five colours by name, as the Calendar view names them: the days' colours. The bars
            // take the same hues, brighter, so they need no legend of their own
            CalendarLegend()
            // What "on target" means, by the rule the colours follow
            Text(
                text = onTargetRuleText(),
                style = AppTypography.Caption,
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(top = 10.dp)
            )
            Text(
                text = CONSISTENCY_BARS_NOTE,
                style = AppTypography.Caption,
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }

    selectedCellForDialog?.let { cell ->
        ConsistencyDaySheet(
            cell = cell,
            today = uiState.today,
            firstLog = uiState.firstLogDate,
            firstLogKnown = uiState.firstLogKnown,
            onOpenDay = { onDateClick(cell.date) },
            onDismiss = { selectedCellForDialog = null }
        )
    }
}

/** The heatmap's weekday rows. */
private const val HEATMAP_DAYS = 7

/** How long a touch must stay down before it shows as a press: Android's tap timeout. */
private val TAP_TIMEOUT_MS = android.view.ViewConfiguration.getTapTimeout().toLong()

/** The space between heatmap cells: more around the bigger cells. */
internal fun heatmapGap(cellSize: Dp): Dp = if (cellSize >= 20.dp) 5.dp else 3.dp

/**
 * The week column and weekday row under a point of the heatmap picture, or null outside the grid.
 * A tap in the gap between two cells goes to the nearer one.
 */
internal fun heatmapSlotAt(x: Float, y: Float, cellPx: Float, gapPx: Float, weekCount: Int): Pair<Int, Int>? {
    if (x < 0f || y < 0f) return null
    val pitch = cellPx + gapPx
    // How many cells along the point is, each cell owning the half gap on either side of it.
    // Whole cells are counted down, as a grid index is, so this is truncation on purpose
    val cellsAcross = (x + gapPx / 2f) / pitch
    val cellsDown = (y + gapPx / 2f) / pitch
    val week = cellsAcross.toInt()
    val day = cellsDown.toInt()
    return if (week < weekCount && day < HEATMAP_DAYS) week to day else null
}

/** How a heatmap day is drawn. */
internal enum class HeatmapCellLook {
    /** Counted: its category's colour, the "Missed" fill for a day with nothing logged. */
    FILLED,

    /** Still to come, or today with nothing logged yet: an outline. */
    TO_COME,

    /**
     * Before the first diary entry with calories: not counted, so neither the "Missed" fill nor the
     * outline of a day to come, but a faint dashed outline of its own, named in the legend.
     */
    BEFORE_FIRST_LOG
}

/**
 * How [cell] is drawn on [today], with [firstLog] the day of the first diary entry with calories
 * (null before any): a day still to come, a counted one, a past day before [firstLog], or today
 * with nothing logged yet. The saved figures keep no flag of their own for a day before the first
 * log, so it is told from [firstLog], loaded with them, not guessed from a day being uncounted.
 * Until [firstLog] has been read ([firstLogKnown] false) no day has that look: null then means
 * "not known yet", and an uncounted past day is drawn as a plain outline.
 */
internal fun heatmapCellLook(cell: HeatmapCellData, today: LocalDate, firstLog: LocalDate?, firstLogKnown: Boolean = true): HeatmapCellLook = when {
    cell.isFuture -> HeatmapCellLook.TO_COME
    cell.isEligible -> HeatmapCellLook.FILLED
    firstLogKnown && cell.date.isBefore(today) && (firstLog == null || cell.date.isBefore(firstLog)) -> HeatmapCellLook.BEFORE_FIRST_LOG
    else -> HeatmapCellLook.TO_COME
}

/**
 * [calories] as a whole percent of [goal], rounded toward the day's colour at the edges of "on
 * target" (over 85% and up to 105%): a day on target never reads 85% or 106%, and a day over never
 * reads 105%, as plain rounding had 85.3% read "85%" in green and 105.4% "105%" in the over colour.
 * Worked out from the calories and the goal, not from the saved whole percent. 0 without a goal.
 */
internal fun heatmapPercentOfTarget(calories: Double, goal: Double): Int {
    if (goal <= 0.0) return 0
    val rounded = (calories / goal * 100.0).roundToInt()
    val lowest = (CalendarPerformanceConfig.OPTIMAL_MIN_RATIO * 100.0).roundToInt()
    val highest = (CalendarPerformanceConfig.OPTIMAL_MAX_RATIO * 100.0).roundToInt()
    return when (CalendarPerformanceConfig.evaluatePerformance(calories, goal)) {
        CalendarPerformanceConfig.PerformanceCategory.UNDER_BUDGET -> minOf(rounded, lowest)
        CalendarPerformanceConfig.PerformanceCategory.OPTIMAL_TARGET -> rounded.coerceIn(lowest + 1, highest)
        CalendarPerformanceConfig.PerformanceCategory.MODERATE_OVER,
        CalendarPerformanceConfig.PerformanceCategory.HIGH_OVER_TARGET -> maxOf(rounded, highest + 1)
        CalendarPerformanceConfig.PerformanceCategory.EMPTY_MISSED -> rounded
    }
}

/** The day sheet's line for a day before the first day with calories. */
internal const val BEFORE_FIRST_LOG_TEXT = "Before your first logged day, so not counted."

/**
 * The "Done logging" mark's colour on a heatmap day: the ink of the day's number on its fill, so it
 * shows on the bright "on target" green as on the dark fills; on an unfilled day, the secondary text.
 */
internal fun heatmapDoneMarkColor(cell: HeatmapCellData, look: HeatmapCellLook): Color =
    if (look == HeatmapCellLook.FILLED) CalendarPerformanceConfig.getTextColorForCategory(cell.category) else AppColors.TextSecondary

/** The mark's radius on a cell [cellPx] across: a tenth of it, and never under [minRadius]. */
internal fun heatmapDoneMarkRadius(cellPx: Float, minRadius: Float): Float = maxOf(cellPx * 0.1f, minRadius)

/**
 * What a screen reader says for a heatmap day on [today]: as [heatmapCellLabel], or that the day is
 * before the first entry and not counted; then whether it was marked done.
 */
internal fun heatmapCellLabel(
    cell: HeatmapCellData,
    today: LocalDate,
    firstLog: LocalDate?,
    finished: Boolean = false,
    firstLogKnown: Boolean = true
): String {
    // Its date by the ViewModel's day, not the phone's clock: a day in another year names its year
    val label = if (heatmapCellLook(cell, today, firstLog, firstLogKnown) == HeatmapCellLook.BEFORE_FIRST_LOG) {
        "${AppDates.fullWeekdayAndDay(cell.date, today)}: before your first logged day, not counted"
    } else {
        heatmapCellStatusLabel(cell, today)
    }
    return if (finished) "$label, marked done" else label
}

/** A heatmap day's date, named as on [today], then what was logged. */
private fun heatmapCellStatusLabel(cell: HeatmapCellData, today: LocalDate): String {
    val status = when {
        cell.isFuture -> "still to come"
        // Today, nothing logged yet: not counted as a missed day (BUG-032)
        cell.caloriesLogged <= 0.0 && !cell.isEligible -> "nothing logged yet"
        cell.caloriesLogged <= 0.0 -> "no food logged"
        else -> "${wholeNumber(cell.caloriesLogged)} kcal, ${heatmapPercentOfTarget(cell.caloriesLogged, cell.dailyGoalCalories)}% of target"
    }
    return "${AppDates.fullWeekdayAndDay(cell.date, today)}: $status"
}

/**
 * The days as weekday rows (Sun to Sat) and week columns, scrolling sideways. The cells are drawn
 * as one picture: a year is 371 cells, and drawing them is far cheaper than laying out a box for
 * each. Tapping a day opens it; the day shrinks a little while pressed, as a button does. While an
 * accessibility service (TalkBack, Switch Access) is on, each day is also a labelled spot it can
 * reach and open.
 */
@Composable
private fun ConsistencyHeatmap(
    stats: ConsistencyStatistics?,
    today: LocalDate,
    firstLog: LocalDate?,
    finishedDays: Set<LocalDate>,
    cellSize: Dp,
    onCellClick: (HeatmapCellData) -> Unit,
    /** False until the first log's day has been read: no day is drawn as before it meanwhile. */
    firstLogKnown: Boolean = true
) {
    val daysOfWeekLabels = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    val gap = heatmapGap(cellSize)
    val corner = if (cellSize >= 20.dp) 5.dp else 3.dp
    val weeks = stats?.weeks.orEmpty()
    val accessibilityOn = rememberAccessibilityOn()
    val openCell by rememberUpdatedState(onCellClick)
    val scope = rememberCoroutineScope()
    // The day being pressed and its scale; read only while drawing, so a press redraws the picture alone
    var pressedSlot by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val pressScale = remember { Animatable(1f) }
    // Whole pixels, as laid-out boxes have, so the cells line up with the weekday labels and the spots
    val density = LocalDensity.current
    val cellPx = with(density) { cellSize.roundToPx() }
    val gapPx = with(density) { gap.roundToPx() }

    // Opens scrolled to the newest weeks, where today is, and again when the range changes or the
    // phone turns: a scroll position past the end settles on the end once the weeks are measured.
    // Not saved, so it is never restored to a place measured for another width
    val scrollState = remember(weeks.size, cellSize) { ScrollState(initial = Int.MAX_VALUE) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        // Day of week column: outside the scroll, so the rows stay named however far the weeks scroll
        Column(
            verticalArrangement = Arrangement.spacedBy(gap),
            modifier = Modifier.padding(end = 6.dp)
        ) {
            daysOfWeekLabels.forEach { label ->
                Box(
                    modifier = Modifier.size(width = 28.dp, height = cellSize),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = label,
                        style = AppTypography.Caption.copy(fontSize = 10.sp, lineHeight = 12.sp),
                        color = AppColors.TextMuted,
                        maxLines = 1
                    )
                }
            }
        }

        if (weeks.isEmpty()) return@Row
        // Week columns, each followed by a gap; they scroll sideways in the room beside the labels
        Box(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scrollState)
        ) {
            Canvas(
                modifier = Modifier
                    .size(
                        width = with(density) { ((cellPx + gapPx) * weeks.size).toDp() },
                        height = with(density) { (cellPx * HEATMAP_DAYS + gapPx * (HEATMAP_DAYS - 1)).toDp() }
                    )
                    .pointerInput(weeks, cellPx, gapPx) {
                        fun slotAt(offset: Offset) = heatmapSlotAt(offset.x, offset.y, cellPx.toFloat(), gapPx.toFloat(), weeks.size)
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val slot = slotAt(down.position) ?: return@awaitEachGesture
                            val cell = weeks[slot.first].cells.getOrNull(slot.second) ?: return@awaitEachGesture
                            // As a button in a scrolling list does, the press shows only once the touch
                            // is not the start of a scroll. A lift before then is still a tap
                            val quickLift = withTimeoutOrNull(TAP_TIMEOUT_MS) { listOf(waitForUpOrCancellation()) }
                            val up = if (quickLift != null) {
                                quickLift.first()
                            } else {
                                pressedSlot = slot
                                scope.launch { pressScale.animateTo(0.9f, tween(MbMotion.PressMs, easing = MbMotion.Ease)) }
                                waitForUpOrCancellation().also {
                                    scope.launch { pressScale.animateTo(1f, tween(MbMotion.PressMs, easing = MbMotion.Ease)) }
                                }
                            }
                            // Opened only when lifted on the day pressed, as each day's own button was
                            if (up != null && slotAt(up.position) == slot) {
                                up.consume()
                                openCell(cell)
                            }
                        }
                    }
            ) {
                val cell = cellPx.toFloat()
                val pitch = (cellPx + gapPx).toFloat()
                val radius = CornerRadius(corner.toPx())
                // A border's width is rounded up to whole pixels
                val strokePx = ceil(1.dp.toPx())
                val beforeFirstLogDashes = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))
                val markRadius = heatmapDoneMarkRadius(cell, minRadius = 1.5.dp.toPx())
                val pressed = pressedSlot
                val factor = pressScale.value
                weeks.forEachIndexed { week, column ->
                    column.cells.forEachIndexed { day, data ->
                        if (data == null) return@forEachIndexed
                        val topLeft = Offset(week * pitch, day * pitch)
                        // An unlogged today is not a missed day yet, so it looks like one to come; a
                        // day before the first log has a faint dashed outline of its own (heatmapCellLook)
                        val look = heatmapCellLook(data, today, firstLog, firstLogKnown)
                        val drawCell: DrawScope.() -> Unit = {
                            if (look == HeatmapCellLook.TO_COME) {
                                // An outline inside the cell, as a 1 dp border is
                                drawRoundRect(
                                    color = AppColors.Divider,
                                    topLeft = topLeft + Offset(strokePx / 2f, strokePx / 2f),
                                    size = Size(cell - strokePx, cell - strokePx),
                                    cornerRadius = CornerRadius(radius.x - strokePx / 2f),
                                    style = Stroke(width = strokePx)
                                )
                            } else if (look == HeatmapCellLook.FILLED) {
                                drawRoundRect(
                                    color = CalendarPerformanceConfig.getColorForCategory(data.category),
                                    topLeft = topLeft,
                                    size = Size(cell, cell),
                                    cornerRadius = radius
                                )
                            } else {
                                // Before the first log: the outline of a day to come, dashed
                                drawRoundRect(
                                    color = AppColors.Divider,
                                    topLeft = topLeft + Offset(strokePx / 2f, strokePx / 2f),
                                    size = Size(cell - strokePx, cell - strokePx),
                                    cornerRadius = CornerRadius(radius.x - strokePx / 2f),
                                    style = Stroke(width = strokePx, pathEffect = beforeFirstLogDashes)
                                )
                            }
                            // A day marked "Done logging": a dot in its top right corner, over the colour
                            if (data.date in finishedDays) {
                                val inset = markRadius + cell * 0.12f
                                drawCircle(
                                    color = heatmapDoneMarkColor(data, look),
                                    radius = markRadius,
                                    center = topLeft + Offset(cell - inset, inset)
                                )
                            }
                        }
                        if (factor != 1f && pressed == (week to day)) {
                            scale(factor, pivot = topLeft + Offset(cell / 2f, cell / 2f)) { drawCell() }
                        } else {
                            drawCell()
                        }
                    }
                }
            }

            if (accessibilityOn) {
                // Built only while an accessibility service is on: one labelled spot per day, over the picture
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    weeks.forEach { week ->
                        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                            week.cells.forEach { cell ->
                                Box(
                                    modifier = Modifier
                                        .size(cellSize)
                                        .then(
                                            if (cell == null) {
                                                Modifier
                                            } else {
                                                Modifier.semantics {
                                                    contentDescription = heatmapCellLabel(cell, today, firstLog, finished = cell.date in finishedDays, firstLogKnown = firstLogKnown)
                                                    role = Role.Button
                                                    onClick { openCell(cell); true }
                                                }
                                            }
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A heatmap day's details, as a bottom sheet. A day up to today can be opened in the diary, as a
 * day of the Calendar view can; the sheet slides away first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConsistencyDaySheet(
    cell: HeatmapCellData,
    today: LocalDate,
    firstLog: LocalDate?,
    onOpenDay: () -> Unit,
    onDismiss: () -> Unit,
    firstLogKnown: Boolean = true
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Only the first tap opens the day: the button stays tappable while the sheet slides away
    var opening by remember { mutableStateOf(false) }

    MbSheet(
        onDismiss = onDismiss,
        title = AppDates.fullWeekdayAndDay(cell.date, today),
        sheetState = sheetState,
        footer = {
            MbButton(
                text = "Close",
                kind = MbButtonKind.Secondary,
                onClick = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
                },
                modifier = if (cell.isFuture) Modifier.weight(1f) else Modifier
            )
            if (!cell.isFuture) {
                MbButton(
                    text = "Open this day",
                    enabled = !opening,
                    onClick = {
                        if (!opening) {
                            opening = true
                            // Only once the sheet has slid away: a slide that is interrupted (Back, a
                            // drag, a rotation) opens nothing
                            scope.launch {
                                try {
                                    sheetState.hide()
                                    onDismiss()
                                    onOpenDay()
                                } finally {
                                    opening = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    ) {
        Column(
            modifier = Modifier.padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (cell.isFuture) {
                Text("Future date (not yet logged)", style = AppTypography.Body2, color = AppColors.TextSecondary)
            } else if (heatmapCellLook(cell, today, firstLog, firstLogKnown) == HeatmapCellLook.BEFORE_FIRST_LOG) {
                Text(BEFORE_FIRST_LOG_TEXT, style = AppTypography.Body2, color = AppColors.TextSecondary)
            } else if (cell.caloriesLogged <= 0.0 && !cell.isEligible) {
                // Today, nothing logged yet: not counted as a missed day (BUG-032)
                Text("Nothing logged yet today.", style = AppTypography.Body2, color = AppColors.TextSecondary)
            } else if (cell.caloriesLogged <= 0.0) {
                Text("No food logged on this day.", style = AppTypography.Body2, color = AppColors.TextSecondary)
                Text("Daily target: ${statsWholeNumber(cell.dailyGoalCalories)} kcal", style = AppTypography.Caption, color = AppColors.TextMuted)
            } else {
                Text("Calories logged: ${statsWholeNumber(cell.caloriesLogged)} kcal", style = AppTypography.Body1, color = AppColors.TextPrimary)
                Text("Daily target: ${statsWholeNumber(cell.dailyGoalCalories)} kcal", style = AppTypography.Body2, color = AppColors.TextSecondary)
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // The day's heatmap colour, as a swatch: the darker colours are too dim for text
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(CalendarPerformanceConfig.getColorForCategory(cell.category))
                    )
                    Text("${heatmapPercentOfTarget(cell.caloriesLogged, cell.dailyGoalCalories)}% of your target", style = AppTypography.Body2, color = AppColors.TextPrimary)
                }
            }
        }
    }
}

/**
 * Averages: the range chips, then the daily intake averages and the macro distribution against
 * the target, or the empty text.
 */
@Composable
private fun MacroAveragesTab(
    uiState: StatisticsUiState,
    viewModel: StatisticsViewModel
) {
    val stats = uiState.macroStats

    StatsPage(
        chips = {
            MacroInterval.entries.forEach { interval ->
                MbChip(
                    text = interval.label,
                    selected = uiState.chosenMacroInterval == interval,
                    onClick = { viewModel.onSelectMacroInterval(interval) }
                )
            }
        }
    ) {
        // Which days count: every logged day, or only those marked "Done logging" on Home
        Row(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MbChip(
                text = "Logged days",
                selected = !uiState.chosenFinishedDaysOnly,
                onClick = { viewModel.onSetFinishedDaysOnly(false) }
            )
            MbChip(
                text = "Finished days",
                selected = uiState.chosenFinishedDaysOnly,
                onClick = { viewModel.onSetFinishedDaysOnly(true) }
            )
        }
        Spacer(modifier = Modifier.height(AppSpacing.sectionGap))

        // The figures dim while the averages of another range or switch load; the switch above stays as it is
        Column(modifier = Modifier.statsReloading(uiState.macroReloading)) {
            if (uiState.isLoading) {
                StatsFirstLoad()
            } else if (stats == null || !stats.hasSufficientData) {
                // Finished days only: the sentence asks to mark days done on Home, and the button goes there
                val action = statsEmptyAction(uiState.finishedDaysOnly)
                MbEmptyState(
                    icon = Ph.ChartPieSlice.light,
                    title = AVERAGES_EMPTY_TITLE,
                    text = averagesEmptyMessage(uiState.finishedDaysOnly),
                    actionText = action.text,
                    onAction = LocalStatsActions.current.forEmptyState(action),
                    actionIcon = action.icon.regular
                )
            } else {
                val dayKind = if (uiState.finishedDaysOnly) "finished" else "logged"
                // 1. Average daily intake
                StatsSectionHeading(text = "Daily intake averages")
                Text(
                    text = "Based on ${stats.loggedDaysCount} $dayKind ${if (stats.loggedDaysCount == 1) "day" else "days"}; today counts once it ends",
                    style = StatsNoteStyle,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))

                MbPanel(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = statsWholeNumber(stats.averageCalories),
                            style = AppTypography.BigStat,
                            color = AppColors.TextPrimary,
                            modifier = Modifier.alignByBaseline()
                        )
                        Text(
                            text = "kcal / day",
                            style = AppTypography.HeroUnit,
                            modifier = Modifier
                                .alignByBaseline()
                                .padding(start = 8.dp)
                        )
                    }
                    // The average against the target of those same days
                    if (stats.targetCalories > 0.0) {
                        Text(
                            text = "Target ${statsWholeNumber(stats.targetCalories)} kcal, " +
                                averageAgainstTargetText(stats.averageCalories, stats.targetCalories),
                            // The macro labels' style, so the panel gains no text style of its own
                            style = AppTypography.Caption,
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
                    ) {
                        MacroAverageValue(
                            name = "Protein",
                            value = "${stats.averageProteinGrams.roundToInt()} g",
                            note = averageTargetGramsText(stats.targetCalories, stats.targetProteinPercent, NutritionStandardConfig.CALORIES_PER_GRAM_PROTEIN),
                            color = AppColors.MacroProtein,
                            modifier = Modifier.weight(1f)
                        )
                        MacroAverageValue(
                            name = "Carbs",
                            value = "${stats.averageCarbsGrams.roundToInt()} g",
                            note = averageTargetGramsText(stats.targetCalories, stats.targetCarbsPercent, NutritionStandardConfig.CALORIES_PER_GRAM_CARB),
                            color = AppColors.MacroCarbs,
                            modifier = Modifier.weight(1f)
                        )
                        MacroAverageValue(
                            name = "Fat",
                            value = "${stats.averageFatGrams.roundToInt()} g",
                            note = averageTargetGramsText(stats.targetCalories, stats.targetFatPercent, NutritionStandardConfig.CALORIES_PER_GRAM_FAT),
                            color = AppColors.MacroFat,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.sectionGap))

                // 2. Actual against target macro distribution
                StatsSectionHeading(text = "Macro distribution (actual vs target)")
                Spacer(modifier = Modifier.height(10.dp))

                MbPanel(modifier = Modifier.fillMaxWidth()) {
                    Text(text = "Actual consumed ratio", style = AppTypography.Body2, color = AppColors.TextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    MacroSplitBar(
                        proteinPercent = stats.actualProteinPercent,
                        carbsPercent = stats.actualCarbsPercent,
                        fatPercent = stats.actualFatPercent
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(text = "Target ratio", style = AppTypography.Body2, color = AppColors.TextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    MacroSplitBar(
                        proteinPercent = stats.targetProteinPercent,
                        carbsPercent = stats.targetCarbsPercent,
                        fatPercent = stats.targetFatPercent
                    )

                    HorizontalDivider(color = AppColors.Divider, modifier = Modifier.padding(vertical = 14.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        MacroComparisonRow(
                            name = "Protein",
                            color = AppColors.MacroProtein,
                            actualPercent = stats.actualProteinPercent,
                            targetPercent = stats.targetProteinPercent
                        )
                        MacroComparisonRow(
                            name = "Carbs",
                            color = AppColors.MacroCarbs,
                            actualPercent = stats.actualCarbsPercent,
                            targetPercent = stats.targetCarbsPercent
                        )
                        MacroComparisonRow(
                            name = "Fat",
                            color = AppColors.MacroFat,
                            actualPercent = stats.actualFatPercent,
                            targetPercent = stats.targetFatPercent
                        )
                    }
                }
            }
        }

        // 3. The sections below the macro split (AveragesSections.kt)
        AveragesSectionsRoute(viewModel = viewModel, uiState = uiState)
    }
}

/** A whole number with a thousands separator, rounded: 1999.8 reads "2,000". */
internal fun statsWholeNumber(value: Double): String = wholeNumber(value)

/** An average against its target in whole kcal: "60 under", "120 over" or "on target". */
internal fun averageAgainstTargetText(averageCalories: Double, targetCalories: Double): String {
    val difference = averageCalories.roundToInt() - targetCalories.roundToInt()
    return when {
        difference == 0 -> "on target"
        difference < 0 -> "${String.format(Locale.US, "%,d", -difference)} under"
        else -> "${String.format(Locale.US, "%,d", difference)} over"
    }
}

/**
 * "of 125 g": the grams of a macro that [targetCalories] allows at [targetPercent] of the calories,
 * or null without a target. It is the average of the counted days' own gram goals, because the
 * repository weights each day's split by its calorie goal.
 */
internal fun averageTargetGramsText(targetCalories: Double, targetPercent: Double, caloriesPerGram: Double): String? {
    if (targetCalories <= 0.0 || targetPercent <= 0.0 || caloriesPerGram <= 0.0) return null
    return "of ${(targetCalories * (targetPercent / 100.0) / caloriesPerGram).roundToInt()} g"
}

/** A macro's daily average: a colour dot and the name over the grams, then the target grams. */
@Composable
private fun MacroAverageValue(name: String, value: String, color: Color, modifier: Modifier = Modifier, note: String? = null) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(text = name, style = AppTypography.Caption, color = AppColors.TextSecondary, maxLines = 1)
        }
        Text(text = value, style = AppTypography.Header3.copy(fontSize = 16.sp), color = AppColors.TextPrimary, maxLines = 1)
        if (note != null) {
            Text(text = note, style = AppTypography.Caption, color = AppColors.TextSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun MacroSplitBar(
    proteinPercent: Double,
    carbsPercent: Double,
    fatPercent: Double
) {
    val total = (proteinPercent + carbsPercent + fatPercent).coerceAtLeast(1.0)
    val pWeight = (proteinPercent / total).toFloat()
    val cWeight = (carbsPercent / total).toFloat()
    val fWeight = (fatPercent / total).toFloat()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(CircleShape)
            .background(AppColors.BarTrack)
    ) {
        if (pWeight > 0f) {
            Box(modifier = Modifier.weight(pWeight).fillMaxSize().background(AppColors.MacroProtein))
        }
        if (cWeight > 0f) {
            Box(modifier = Modifier.weight(cWeight).fillMaxSize().background(AppColors.MacroCarbs))
        }
        if (fWeight > 0f) {
            Box(modifier = Modifier.weight(fWeight).fillMaxSize().background(AppColors.MacroFat))
        }
    }
}

@Composable
private fun MacroComparisonRow(
    name: String,
    color: Color,
    actualPercent: Double,
    targetPercent: Double
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(modifier = Modifier.width(AppSpacing.md))
            Text(text = name, style = AppTypography.Body2, color = AppColors.TextPrimary)
        }
        Text(
            text = "${String.format(Locale.US, "%.1f", actualPercent)}% (target: ${String.format(Locale.US, "%.0f", targetPercent)}%)",
            style = AppTypography.Body2.copy(fontSize = 13.sp),
            color = AppColors.TextSecondary
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Chart pieces shared by the rank, weight and calories charts (design.txt C18)
// ---------------------------------------------------------------------------------------------

/** Chart labels: 10 sp in text muted. */
internal val ChartLabelStyle = AppTypography.Caption.copy(fontSize = 10.sp, lineHeight = 12.sp, color = AppColors.TextMuted)

/** The tooltip's main line. */
internal val ChartTooltipStyle = AppTypography.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp, color = AppColors.ToastInk)

/** The toast's border, rgba(91,216,106,0.35), around a chart tooltip. */
private val ChartTooltipBorder = Color(0x595BD86A)

/** The newest point: a dot in the line colour with a 3 dp canvas-coloured outline. */
internal fun DrawScope.drawChartEndDot(center: Offset) {
    drawCircle(AppColors.Background, radius = 6.5.dp.toPx(), center = center)
    drawCircle(AppColors.ChartLine, radius = 3.5.dp.toPx(), center = center)
}

/** A tapped point: a hollow dot in the line colour. */
internal fun DrawScope.drawChartHollowDot(center: Offset) {
    drawCircle(AppColors.Background, radius = 4.dp.toPx(), center = center)
    drawCircle(AppColors.ChartLine, radius = 4.dp.toPx(), center = center, style = Stroke(width = 2.5.dp.toPx()))
}

/** The dashed vertical line through a tapped point, from [top] to [bottom]. */
internal fun DrawScope.drawChartGuide(x: Float, top: Float, bottom: Float) {
    drawLine(
        color = AppColors.ChartGrid,
        start = Offset(x, top),
        end = Offset(x, bottom),
        strokeWidth = 1.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
    )
}

/** A tooltip's box, in the toast's colours. */
internal fun DrawScope.drawChartTooltipBox(bounds: WeightGraphHelper.TooltipBounds) {
    val corner = CornerRadius(10.dp.toPx(), 10.dp.toPx())
    val topLeft = Offset(bounds.leftX, bounds.topY)
    val boxSize = Size(bounds.width, bounds.height)
    drawRoundRect(color = AppColors.ToastFill, topLeft = topLeft, size = boxSize, cornerRadius = corner)
    drawRoundRect(color = ChartTooltipBorder, topLeft = topLeft, size = boxSize, cornerRadius = corner, style = Stroke(width = 1.dp.toPx()))
}
