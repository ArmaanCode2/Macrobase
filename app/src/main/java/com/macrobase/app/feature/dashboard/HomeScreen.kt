package com.macrobase.app.feature.dashboard

import com.macrobase.app.domain.usecase.nutritionFilledFrom
import java.io.IOException
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.channels.Channel
import com.macrobase.app.core.designsystem.components.mbGlow
import com.macrobase.app.core.designsystem.components.MbGlow
import com.macrobase.app.core.designsystem.components.rememberMbTouchArea
import com.macrobase.app.domain.model.withTypedGrams
import com.macrobase.app.core.util.RunningDeletes
import com.macrobase.app.domain.usecase.BackupReminderUseCase
import com.macrobase.app.domain.model.BackupReminder
import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.core.designsystem.components.mbRowMotionShown
import com.macrobase.app.core.designsystem.components.LocalMbMessages
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.isTraversalGroup
import com.macrobase.app.core.designsystem.components.MbSwipeRowAction
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import com.macrobase.app.core.designsystem.components.MbSwipeAction
import com.macrobase.app.core.designsystem.components.MbSwipeRow
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.AnimatedContent
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import com.macrobase.app.core.designsystem.components.MbAnimatedNumber
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import com.macrobase.app.core.util.SafeWrites
import kotlin.math.abs
import com.macrobase.app.core.designsystem.components.rememberReducedMotion
import com.macrobase.app.core.designsystem.components.mbDockPill
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.SideEffect
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import kotlinx.coroutines.delay
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.designsystem.components.innerTopHighlight
import com.macrobase.app.core.designsystem.components.MbSheet
import com.macrobase.app.core.designsystem.components.MbSearchPill
import com.macrobase.app.core.designsystem.components.MbScanButton
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbMotion
import com.macrobase.app.core.designsystem.components.MbMacroRing
import com.macrobase.app.core.designsystem.components.MbIconCircle
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.components.MbDatePickerDialog
import com.macrobase.app.core.designsystem.components.MbBasketButton
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.AppBrushes
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Dimensions
import com.macrobase.app.core.designsystem.components.MacroProgressStrip
import com.macrobase.app.core.navigation.LocalDockInset
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Meal
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.domain.usecase.GetFoodDetailsUseCase
import com.macrobase.app.domain.usecase.MoveDiaryEntriesUseCase
import com.macrobase.app.domain.usecase.AddWaterEntryUseCase
import com.macrobase.app.domain.usecase.GetGoalsUseCase
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.core.config.NutritionStandardConfig
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.macrobase.app.core.util.DashboardDateFormatter
import com.macrobase.app.core.util.DeviceClock
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.usecase.GetWeightForDateUseCase
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import com.macrobase.app.core.config.CalendarPerformanceConfig
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt
import com.macrobase.app.core.navigation.LogContext
import com.macrobase.app.domain.model.MealConfiguration
import androidx.compose.foundation.layout.defaultMinSize

/**
 * The meal to log to at [time] on the device clock: before 11:00 Breakfast, before 16:00 Lunch,
 * otherwise Dinner. The "+" sheet starts on it.
 */
internal fun mealForTime(time: LocalTime): MealType = when {
    time.isBefore(LocalTime.of(11, 0)) -> MealType.BREAKFAST
    time.isBefore(LocalTime.of(16, 0)) -> MealType.LUNCH
    else -> MealType.DINNER
}

/** What Home shows from the profile and goals: the greeting's first name, units and macro split. */
data class HomeProfile(
    val firstName: String = "",
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val proteinPercentage: Double = 25.0,
    val carbPercentage: Double = 50.0,
    val fatPercentage: Double = 25.0
)

/** Grams of protein, carbs and fat that [calorieGoal] allows at the profile's split, as Goal works them out. */
internal fun macroTargetGrams(calorieGoal: Double, profile: HomeProfile): Triple<Double, Double, Double> {
    if (calorieGoal <= 0.0) return Triple(0.0, 0.0, 0.0)
    return Triple(
        calorieGoal * (profile.proteinPercentage / 100.0) / NutritionStandardConfig.CALORIES_PER_GRAM_PROTEIN,
        calorieGoal * (profile.carbPercentage / 100.0) / NutritionStandardConfig.CALORIES_PER_GRAM_CARB,
        calorieGoal * (profile.fatPercentage / 100.0) / NutritionStandardConfig.CALORIES_PER_GRAM_FAT
    )
}

/** The ring targets of [summary]'s day: its calorie goal at that day's own split (BUG-020). */
internal fun macroTargetGrams(summary: DailyNutritionSummary): Triple<Double, Double, Double> =
    macroTargetGrams(
        summary.calorieGoal,
        HomeProfile(proteinPercentage = summary.proteinPercentage, carbPercentage = summary.carbPercentage, fatPercentage = summary.fatPercentage)
    )

/** Copying reads the diary into the basket, so its failure is not a full disk (BUG-022). */
internal const val COPY_FAILED_MESSAGE = "Couldn't copy these foods to the basket. Please try again."

/** The water Home's quick add logs: 250 mL, or 8 fl oz with imperial units (the Water screen's first amounts). */
internal fun quickAddWaterMl(unitSystem: UnitSystem): Double =
    if (unitSystem == UnitSystem.IMPERIAL) UnitConversions.flOzToMl(8.0) else 250.0

/** A day total of a nutrient that may be unknown: "12.5g", or "-" when no entry states it. */
internal fun formatOptionalTotal(value: Double?, unit: String): String =
    value?.let { "${String.format(Locale.US, "%.1f", it)}$unit" } ?: "-"

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val getDailyDiaryUseCase: GetDailyDiaryUseCase,
    private val deleteDiaryEntryUseCase: DeleteDiaryEntryUseCase,
    private val addFoodToBasketUseCase: com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase,
    private val getFoodDetailsUseCase: GetFoodDetailsUseCase? = null,
    private val getWeightForDateUseCase: GetWeightForDateUseCase? = null,
    private val clock: Clock = DeviceClock,
    private val moveDiaryEntriesUseCase: MoveDiaryEntriesUseCase? = null,
    private val preferencesRepository: PreferencesRepository? = null,
    private val getGoalsUseCase: GetGoalsUseCase? = null,
    private val addWaterEntryUseCase: AddWaterEntryUseCase? = null,
    private val backupReminderUseCase: BackupReminderUseCase? = null,
    private val runningDeletes: RunningDeletes = RunningDeletes()
) : ViewModel() {

    private val _selectedDate = MutableStateFlow(LocalDate.now(clock))
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    private val _revealedEntryId = MutableStateFlow<Long?>(null)
    val revealedEntryId: StateFlow<Long?> = _revealedEntryId.asStateFlow()

    /**
     * The day as the diary holds it. It starts as an empty, not yet loaded today; every day the
     * diary answers with is loaded, so Home can tell the first real day from a change to it.
     */
    private val diaryDay: StateFlow<HomeDay> = _selectedDate.flatMapLatest { date ->
        getDailyDiaryUseCase(date).map { HomeDay(summary = it, loaded = true) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeDay(summary = DailyNutritionSummary(date = LocalDate.now(clock)), loaded = false)
    )

    /**
     * The entries Home leaves out of the day: the one whose delete can still be undone, and one
     * whose real delete is running or has not reached the diary's flow yet.
     */
    private val hiddenEntryIds = MutableStateFlow<Set<Long>>(emptySet())

    private val _pendingDeleteId = MutableStateFlow<Long?>(null)

    /**
     * The entry whose delete is waiting for its Undo, or null. At most one delete waits at a time;
     * a whole meal's goes by its first entry ([pendingMealDelete]).
     */
    val pendingDeleteId: StateFlow<Long?> = _pendingDeleteId.asStateFlow()

    /** The meal whose delete is waiting, with its entries; null when nothing waits or a single food does. */
    internal var pendingMealDelete: PendingMealDelete? = null
        private set

    /**
     * The day on screen: the diary's day without the entries in [hiddenEntryIds], so a food whose
     * delete is waiting is gone from its meal and from every total Home shows. The home-screen
     * widget, Stats, Rank and the calendar read the diary itself, so they change only once the
     * delete is real.
     */
    val day: StateFlow<HomeDay> = combine(diaryDay, hiddenEntryIds) { day, hidden ->
        if (hidden.isEmpty()) day else day.copy(summary = summaryWithoutEntries(day.summary, hidden))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeDay(summary = DailyNutritionSummary(date = LocalDate.now(clock)), loaded = false)
    )

    /**
     * The day Home drew last, kept while Home is away (this ViewModel outlives the screen). Coming
     * back to the same day, Home starts from this picture, so its rings stay filled and a food
     * logged in between moves the numbers from the old values to the new ones.
     */
    var lastDrawnDay: HomeDay? = null

    val selectedDateWeight: StateFlow<WeightEntry?> = _selectedDate.flatMapLatest { date ->
        getWeightForDateUseCase?.invoke(date) ?: kotlinx.coroutines.flow.flowOf(null)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    /** The greeting's first name, the unit system and today's macro split; the rings use each day's own (BUG-020). */
    val homeProfile: StateFlow<HomeProfile> = combine(
        preferencesRepository?.observePreferences() ?: flowOf(UserPreferences()),
        getGoalsUseCase?.invoke() ?: flowOf(Goal())
    ) { prefs, goal ->
        HomeProfile(
            firstName = prefs.firstName.trim(),
            unitSystem = prefs.unitSystem,
            proteinPercentage = goal.proteinPercentage,
            carbPercentage = goal.carbPercentage,
            fatPercentage = goal.fatPercentage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeProfile()
    )

    /**
     * True while Home shows its first-run card ([showsSetTargetCard]), and null until that has been
     * read, so someone who has set a target never sees the card flash. It is worked out from what
     * is already stored, the saved goals and the saved profile, and read again whenever either
     * changes, so the card leaves by itself once one is saved; no flag of its own is kept.
     *
     * It keeps following the stores while Home is away (Lazily, not WhileSubscribed): a value that
     * stopped at "show" would put the card back for a moment after a target was saved on Profile.
     */
    val showSetTargetCard: StateFlow<Boolean?> = run {
        val preferences = preferencesRepository
        val goals = getGoalsUseCase
        if (preferences == null || goals == null) {
            flowOf(false)
        } else {
            combine(preferences.observePreferences(), goals()) { _, _ ->
                showsSetTargetCard(profileSaved = preferences.hasSavedPreferences(), goalsSaved = goals.hasSaved())
            }.catch { emit(false) }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Lazily,
        initialValue = null
    )

    /** The day the backup reminder is for: today, as of the last time the app came to the front. */
    private val reminderDay = MutableStateFlow(today())

    /**
     * Home's backup reminder, and null until it has been read. It waits while the first-run card is
     * there: a new user is asked one thing at a time. Followed while Home is away, as that card is.
     */
    val backupReminder: StateFlow<BackupReminder?> = combine(
        showSetTargetCard,
        backupReminderUseCase?.invoke(reminderDay)?.catch { emit(BackupReminder.Hidden) } ?: flowOf(BackupReminder.Hidden)
    ) { setTarget, reminder ->
        when (setTarget) {
            null -> null
            true -> BackupReminder.Hidden
            false -> reminder
        }
    }.stateIn(scope = viewModelScope, started = SharingStarted.Lazily, initialValue = null)

    /** Saves, deletes and copies, and the message of the last one that failed (BUG-022). */
    val writes = SafeWrites(viewModelScope)

    /** "Not now" on the backup reminder: it stays away for a month. */
    fun dismissBackupReminder() {
        val reminder = backupReminderUseCase ?: return
        writes.launch { reminder.dismiss() }
    }

    /**
     * Logs the quick-add amount of water to the day on screen, through the same use case as the
     * Water screen. [onAdded] runs once it is saved.
     */
    fun quickAddWater(onAdded: () -> Unit = {}) {
        val addWater = addWaterEntryUseCase ?: return
        // Midnight passed with Home on screen: the water is today's, as a food added from here is
        onAppResumed()
        val date = _selectedDate.value
        val amountMl = quickAddWaterMl(homeProfile.value.unitSystem)
        writes.launch(onSaved = onAdded) { addWater(date, amountMl) }
    }

    /**
     * True while the dashboard shows the current day. It then moves to the new day when the app
     * comes back after midnight; a day the user picked stays (BUG-040).
     */
    private var followsToday = true

    /** Today by this ViewModel's clock, so the "Today" label and the rollover agree. */
    fun today(): LocalDate = LocalDate.now(clock)

    private fun showDate(date: LocalDate) {
        _revealedEntryId.value = null
        // Another day: the delete waiting on this one is made real
        if (date != _selectedDate.value) commitPendingDelete()
        _selectedDate.value = date
        followsToday = date == today()
    }

    fun onPreviousDay() {
        showDate(_selectedDate.value.minusDays(1))
    }

    fun onNextDay() {
        showDate(_selectedDate.value.plusDays(1))
    }

    fun onSelectDate(date: LocalDate) {
        showDate(date)
    }

    fun resetToToday(zoneId: ZoneId = clock.zone) {
        _revealedEntryId.value = null
        val today = LocalDate.now(clock.withZone(zoneId))
        if (today != _selectedDate.value) commitPendingDelete()
        _selectedDate.value = today
        followsToday = true
    }

    /**
     * The day for food logged from the dashboard, or null for "today when it is logged", so a
     * screen left open overnight logs to the new day (BUG-040).
     */
    fun dateForNewLog(): LocalDate? = if (followsToday) null else _selectedDate.value

    /** Where a new log from the dashboard goes: the day on screen, under [meal]. */
    fun logContext(meal: MealType = currentMeal()): LogContext = LogContext(dateForNewLog(), meal)

    /** The app is in the foreground again: a dashboard left on today moves to the new day (BUG-040). */
    fun onAppResumed() {
        val today = today()
        reminderDay.value = today
        // A day the user picked that has since become today follows the calendar from now on
        if (_selectedDate.value == today) followsToday = true
        if (followsToday && _selectedDate.value != today) {
            _revealedEntryId.value = null
            commitPendingDelete()
            _selectedDate.value = today
        }
    }

    /**
     * Every day marked "Done logging", and null until the marks have been read. Home's page reads
     * the mark of the day its list shows from here ([dayFinishedMark]), so the control never shows
     * another day's mark while a day change is on its way, and never shows "not finished" for a
     * finished day just because the store has not answered yet.
     */
    val finishedDays: StateFlow<Set<LocalDate>?> = (preferencesRepository?.observeFinishedDays() ?: flowOf(emptySet()))
        .map<Set<LocalDate>, Set<LocalDate>?> { it }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    /**
     * Marks the day on screen finished, or unmarks it if it was. A day still to come is never
     * marked. The mark only steers averages: the day still takes new foods and keeps its mark.
     */
    fun onToggleDayFinished() {
        val prefs = preferencesRepository ?: return
        val date = _selectedDate.value
        if (!canMarkDayFinished(date, today())) return
        var marked = false
        writes.launch(onSaved = { if (marked) _dayMarkedDone.tryEmit(Unit) }) {
            val finished = date in prefs.observeFinishedDays().first()
            val saved = prefs.setDayFinished(date, !finished)
            marked = saved && !finished
        }
    }

    private val _dayMarkedDone = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * One event each time a day was marked "Done logging" and the mark was saved, for Home's
     * "done" tick. Taking a mark off, a save that failed and a day shown already marked send none.
     */
    val dayMarkedDone: SharedFlow<Unit> = _dayMarkedDone.asSharedFlow()

    private val _targetReached = Channel<Unit>(Channel.CONFLATED)

    /** One event when a food takes today's calories into the on-target zone ([reachesTarget]), at most once a day. */
    val targetReached: Flow<Unit> = _targetReached.receiveAsFlow()

    /** Today's calories as Home last showed them, kept while it is away: food logged meanwhile is a change. */
    private var caloriesSeen: CaloriesSeen? = null

    /** Home shows [day]. */
    fun onDayShown(day: HomeDay) {
        val today = today()
        if (!day.loaded || day.summary.date != today) return
        val now = CaloriesSeen(today, day.summary.totalCaloriesIntake, day.summary.calorieGoal)
        val reached = reachesTarget(caloriesSeen, now, today)
        val wasOnTarget = caloriesSeen?.let { it.date == today && it.isOnTarget } == true
        caloriesSeen = now
        val prefs = preferencesRepository ?: return
        if (!now.isOnTarget || wasOnTarget) return
        viewModelScope.launch {
            // Marked on the first picture of a day already on target too: it was reached before this one was drawn
            try {
                if (prefs.markTargetReached(today) && reached) _targetReached.trySend(Unit)
            } catch (e: IOException) {
                Log.w("HomeViewModel", "The day on target could not be marked: ${e.message}")
            }
        }
    }

    fun setRevealedEntry(entryId: Long?) {
        _revealedEntryId.value = entryId
    }

    /**
     * Deletes the entry now, with no Undo. [onDeleted] runs once the entry is gone; a delete that
     * failed shows its message instead. Home's swipe row uses [deleteEntryWithUndo].
     */
    fun deleteEntry(entryId: Long, onDeleted: () -> Unit = {}) {
        _revealedEntryId.value = null
        // This very entry waiting for its Undo is deleted by this call; any other one is made real first
        if (_pendingDeleteId.value == entryId && pendingMealDelete == null) _pendingDeleteId.value = null else commitPendingDelete()
        deleteNow(entryId, onDeleted)
    }

    /**
     * Home's swipe Delete: the entry leaves the screen at once and is really deleted only when its
     * Undo can no longer be used ([commitPendingDelete]).
     *
     * It is a delayed delete, never a delete followed by a re-insert: a diary entry is an immutable
     * snapshot and new entries only come from the basket, so nothing is written while the delete
     * waits. If the app is killed in that time the entry simply stays in the diary, which is the
     * safe direction. One delete waits at a time: a second one makes the first real.
     */
    fun deleteEntryWithUndo(entryId: Long, date: LocalDate? = null) {
        _revealedEntryId.value = null
        // Already waiting for its Undo, or already being deleted (a screen reader's action and a tap
        // can both land before the row has left): the first call stands, a second does nothing
        if (entryId in hiddenEntryIds.value) return
        commitPendingDelete()
        hiddenEntryIds.update { it + entryId }
        if (date != null && date != _selectedDate.value) {
            // A row of the day just left, tapped in the moment before the page showed the new day:
            // a day change makes a delete real, so this one is real at once and no Undo is offered
            // over another day
            deleteNow(entryId)
            return
        }
        _pendingDeleteId.value = entryId
    }

    /**
     * Deletes every food of [meal] as [deleteEntryWithUndo] deletes one: the meal is empty at once,
     * and one Undo brings all of it back. [date] is the day the meal was opened on.
     */
    fun deleteMealWithUndo(meal: Meal, date: LocalDate) {
        _revealedEntryId.value = null
        val entryIds = meal.entries.map { it.id }.filterNot { it in hiddenEntryIds.value }
        if (entryIds.isEmpty()) return
        commitPendingDelete()
        hiddenEntryIds.update { it + entryIds }
        // The day changed under the open card (midnight): real at once, with no Undo over another day
        if (date != _selectedDate.value) {
            deleteNow(entryIds)
            return
        }
        pendingMealDelete = PendingMealDelete(meal.type, entryIds)
        _pendingDeleteId.value = entryIds.first()
    }

    /** Undo: the entry [entryId] comes back as it was, and with it its meal when the meal was deleted, if still waiting. */
    fun undoDelete(entryId: Long) {
        val entryIds = takePendingDelete(entryId) ?: return
        hiddenEntryIds.update { it - entryIds }
    }

    /** The entries whose delete waits under [entryId] (null: any), which then no longer waits; null when none does. */
    private fun takePendingDelete(entryId: Long?): Set<Long>? {
        val pending = _pendingDeleteId.value ?: return null
        if (entryId != null && entryId != pending) return null
        val entryIds = pendingMealDelete?.entryIds?.toSet() ?: setOf(pending)
        pendingMealDelete = null
        _pendingDeleteId.value = null
        return entryIds
    }

    /**
     * Really deletes the entry whose delete is waiting: its message left without Undo, a second
     * entry was deleted, the day changed, Home was left or the app went to the background. With
     * [entryId] it does so only when that entry is the one waiting. A delete that fails brings the
     * row back and shows the write-failed message.
     */
    fun commitPendingDelete(entryId: Long? = null) {
        takePendingDelete(entryId)?.let { deleteNow(it.toList()) }
    }

    private fun deleteNow(entryId: Long, onDeleted: () -> Unit = {}) = deleteNow(listOf(entryId), onDeleted)

    private fun deleteNow(entryIds: List<Long>, onDeleted: () -> Unit = {}) {
        runningDeletes.track(
            writes.launch(
                onSaved = {
                    onDeleted()
                    showOnceTheDiaryDroppedThem(entryIds.toSet())
                },
                onFailed = { hiddenEntryIds.update { it - entryIds.toSet() } }
            ) {
                // Started, it finishes even if this ViewModel is cleared meanwhile: the row is already gone for the user
                withContext(NonCancellable) { deleteEntries(entryIds) }
            }
        )
    }

    /** One statement for a meal, so it goes whole or not at all. */
    private suspend fun deleteEntries(entryIds: List<Long>) {
        val only = entryIds.singleOrNull()
        if (only != null) deleteDiaryEntryUseCase(only) else deleteDiaryEntryUseCase(entryIds)
    }

    /**
     * The diary's flow answers a moment after a delete returns. A hidden row shown again before
     * that would flash back, so it stays hidden until the diary's day no longer has it.
     */
    private fun showOnceTheDiaryDroppedThem(entryIds: Set<Long>) {
        if (hiddenEntryIds.value.none { it in entryIds }) return
        viewModelScope.launch {
            withTimeoutOrNull(HIDDEN_AFTER_DELETE_MS) { diaryDay.first { day -> entryIds.none { day.summary.hasEntry(it) } } }
            hiddenEntryIds.update { it - entryIds }
        }
    }

    /**
     * Home is gone for good with a delete still waiting: it is made real. Leaving Home and the
     * app going to the background already did this, so it is the last line of defence.
     * viewModelScope is cancelled by now, so the delete runs in a scope of its own; if the process
     * ends first the entry stays in the diary.
     */
    override fun onCleared() {
        val entryIds = takePendingDelete(null) ?: return
        runningDeletes.track(
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                try {
                    deleteEntries(entryIds.toList())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("HomeViewModel", "The delete left waiting could not be made: ${e.message}", e)
                }
            }
        )
    }

    /** Puts the food of [entry] in the basket, under its own day and meal. [onCopied] runs once it is in. */
    fun copyEntry(entry: DiaryEntry, onCopied: () -> Unit = {}) {
        _revealedEntryId.value = null
        writes.launch(onSaved = onCopied, failedMessage = COPY_FAILED_MESSAGE) { addToBasket(entry) }
    }

    /**
     * Puts every food of [meal] in the basket, in the meal's order, under the day and meal it was
     * logged in; the user picks where it goes and logs it from there. [onCopied] runs once every
     * food is in; an empty meal has nothing to copy.
     */
    fun copyMeal(meal: Meal, onCopied: () -> Unit = {}) {
        if (meal.entries.isEmpty()) return
        _revealedEntryId.value = null
        writes.launch(onSaved = onCopied, failedMessage = COPY_FAILED_MESSAGE) { meal.entries.forEach { addToBasket(it) } }
    }

    /** The meal to log to now, by this ViewModel's clock. */
    fun currentMeal(): MealType = mealForTime(LocalTime.now(clock))

    /** The diary of any [date], for the "+" sheet's copy from yesterday, without an entry whose delete is waiting. */
    fun summaryFor(date: LocalDate): Flow<DailyNutritionSummary> =
        getDailyDiaryUseCase(date).combine(hiddenEntryIds) { summary, hidden -> summaryWithoutEntries(summary, hidden) }

    /**
     * Puts the foods of [meal] on [date] in the basket, in the meal's order, already set to today
     * and [toMeal], so logging them never logs [date] again. Items already in the basket keep
     * their own day and meal. [onDone] runs once every food is in.
     */
    fun copyMealFrom(date: LocalDate, meal: MealType, toMeal: MealType = meal, onDone: () -> Unit = {}) {
        _revealedEntryId.value = null
        writes.launch(onSaved = onDone, failedMessage = COPY_FAILED_MESSAGE) {
            val entries = getDailyDiaryUseCase(date).first().meals.firstOrNull { it.type == meal }?.entries.orEmpty()
                // A food deleted on Home a moment ago is not copied, though its delete may still be waiting
                .filterNot { it.id in hiddenEntryIds.value }
            val today = today()
            entries.forEach { addToBasket(it, date = today, mealType = toMeal) }
        }
    }

    /**
     * Moves every food of [meal] to [mealType] on [date]; what each food logged stays as it was.
     * [onMoved] runs once the move is saved.
     */
    fun moveMeal(meal: Meal, date: LocalDate, mealType: MealType, onMoved: () -> Unit = {}) {
        val move = moveDiaryEntriesUseCase ?: return
        val entryIds = meal.entries.map { it.id }
        if (entryIds.isEmpty()) return
        _revealedEntryId.value = null
        writes.launch(onSaved = onMoved) { move(entryIds, date, mealType) }
    }

    private suspend fun addToBasket(entry: DiaryEntry, date: LocalDate = entry.date, mealType: MealType = entry.mealType) {
        val fullFood = getFoodDetailsUseCase?.invoke(entry.food.id)
            // With the typed grams Food Detail offers, so an entry logged by the gram stays one in the basket
            ?.withTypedGrams()
            ?.takeIf { it.isSameFoodAs(entry.food) && it.canScale(it.resolveLoggedServing(entry.serving)) }
            ?: entry.food
        val matchedServing = fullFood.resolveLoggedServing(entry.serving)

        addFoodToBasketUseCase(
            food = fullFood,
            serving = matchedServing,
            quantity = entry.quantity,
            // A copy is a new entry: what an older version did not record is filled in, as Food Detail's Copy does
            calculatedNutrition = nutritionFilledFrom(fullFood, entry.calculatedNutrition, matchedServing, entry.quantity),
            date = date,
            mealType = mealType
        )
    }
}

/** How long a deleted row stays hidden while the diary's flow has not answered: far longer than the flow takes. */
private const val HIDDEN_AFTER_DELETE_MS = 2_000L

/** "Today", "Yesterday" or the date, for Home's day row. */
internal fun homeDayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> DashboardDateFormatter.formatDashboardDate(date, today)
}

/** Home's "Done logging" control shows for today and past days, never for a day still to come. */
internal fun canMarkDayFinished(date: LocalDate, today: LocalDate): Boolean = !date.isAfter(today)

/** Whole calories with a thousands separator, as "2,000". */
internal fun formatKcal(value: Double): String = wholeNumber(value)

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToSearch: (MealType, Long?) -> Unit,
    onNavigateToDetail: (Long, MealType, Long, Long) -> Unit,
    onNavigateToCalendar: () -> Unit,
    onNavigateToWater: (Long) -> Unit,
    onNavigateToWeight: (Long) -> Unit,
    modifier: Modifier = Modifier,
    basketCount: Int = 0,
    onOpenSearch: () -> Unit = {},
    onScanLabel: () -> Unit = {},
    onOpenBasket: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onLogWeight: (Long) -> Unit = {},
    onOpenBackup: () -> Unit = {}
) {
    // Read before the first frame records what it draws
    val returnsToItsDay = remember { homeReturnsToItsDay(viewModel.lastDrawnDay, viewModel.selectedDate.value) }
    val shown = rememberHomeShown(viewModel)
    val day = shown.day
    val summary = day.summary
    // Two dates, never more than two frames apart. The day picked is the ViewModel's: the header
    // names it at once and every action on the page uses it. The list's day, selectedDate below, is
    // the summary's own: the rows, the totals, the done control and its mark all belong to it, so
    // they change in one step. A tap that would act on a list a frame behind is left alone or made
    // safe where it is handled.
    val pickedDate by viewModel.selectedDate.collectAsState()
    val selectedDate = summary.date
    val countKey = homeCountKey(day)
    val profile by viewModel.homeProfile.collectAsState()
    val revealedEntryId by viewModel.revealedEntryId.collectAsState()
    val finishedDays by viewModel.finishedDays.collectAsState()
    // The mark of the day the list shows; null until the marks have been read
    val dayFinished = dayFinishedMark(selectedDate, finishedDays)
    val showSetTarget = shown.setTargetCard == true
    // The list's day and the day picked for the day swipe, which waits for the one to reach the
    // other before it lets the panel go
    val listDate by rememberUpdatedState(selectedDate)
    val pickedNow by rememberUpdatedState(pickedDate)
    val haptics = rememberMbHaptics()
    val reducedMotion = rememberReducedMotion()
    // What the list's rows carry this frame; with animations removed in the system, nothing
    val rowMotion = mbRowMotionShown(shown.rows, reducedMotion)
    val scope = rememberCoroutineScope()
    // How far the calories panel has followed a sideways swipe, in pixels
    val panelPull = remember { Animatable(0f) }
    val messages = LocalMbMessages.current
    // The two small moments of a day, each for its own event: a glow around the calorie bar (none with
    // reduced motion), one vibration and one line
    val glow = remember { MbGlow() }
    // A day is marked done below its last meal, where the bar has often scrolled away: its row glows too
    val doneGlow = remember { MbGlow() }
    val stillScreen by rememberUpdatedState(reducedMotion)
    // A day marked "Done logging" is felt once its mark is saved
    LaunchedEffect(viewModel) {
        viewModel.dayMarkedDone.collect {
            haptics.confirm()
            messages.show(DAY_DONE_MESSAGE)
            if (!stillScreen) {
                launch { glow.pulse() }
                launch { doneGlow.pulse() }
            }
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.targetReached.collect {
            // Once the bar has glided to its new place
            if (!stillScreen) delay(MbMotion.RingMs.toLong())
            haptics.confirm()
            messages.show(ON_TARGET_MESSAGE)
            if (!stillScreen) launch { glow.pulse() }
        }
    }
    LaunchedEffect(viewModel, day) { viewModel.onDayShown(day) }

    // "Entry deleted" with its Undo, and what makes a waiting delete real
    HomeDeleteUndoMessage(viewModel)

    // A copy, move or delete says what it did once it is saved, with the tick, as Food Detail's
    // buttons do; a copy into the basket offers "View". The actions call this from their own "saved"
    val announce: (HomeDone) -> Unit = { done ->
        val actionLabel = homeDoneActionLabel(done)
        messages.show(homeDoneMessage(done), actionLabel, if (actionLabel != null) onOpenBasket else null)
        haptics.confirm()
    }

    var selectedMealForInfo by remember { mutableStateOf<Meal?>(null) }
    // The day of the meal whose card is open, kept from the tap: an empty meal has no entry to
    // say which day it is, and it must never be given another day's name
    var selectedMealDay by remember { mutableStateOf<LocalDate?>(null) }
    var showDailySummary by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    val visibleMeals = MealConfiguration.getVisibleMeals(summary.meals)
    val dockInset = LocalDockInset.current
    // The macro rings fill from empty when Home opens. They start where they are when a list item is
    // rebuilt as it scrolls back into view, and when Home comes back to the day it drew last
    val ringsShown = remember { mutableStateOf(returnsToItsDay) }
    val listState = rememberLazyListState()
    // A food row left open closes when the page scrolls, as it does when another row opens
    LaunchedEffect(listState, viewModel) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) viewModel.setRevealedEntry(null)
        }
    }
    val pageScrolled = remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }

    // One traversal group, so a screen reader can be sent to the pinned basket button first (StickyBasketButton)
    Box(modifier = modifier.fillMaxSize().semantics { isTraversalGroup = true }) {
        // A lazy list: only the rows on screen are built, so a full day opens as fast as an empty one
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                start = AppSpacing.screenMargin,
                end = AppSpacing.screenMargin,
                top = 10.dp,
                // Clears the bottom dock
                bottom = AppSpacing.xxl + dockInset
            )
        ) {
            // The basket button is pinned over the page (below), so the header leaves its place free
            item(key = "header", contentType = "header") {
                HomeHeader(firstName = profile.firstName, onOpenProfile = onOpenProfile, modifier = homeRowMotion(rowMotion))
            }

            // Until a target is saved: where "2,000 kcal" comes from, and the way to set one's own
            if (showSetTarget) {
                item(key = "setTarget", contentType = "setTarget") {
                    SetTargetCard(
                        calorieGoal = summary.calorieGoal,
                        onSetTarget = onOpenProfile,
                        modifier = homeRowMotion(rowMotion).padding(top = AppSpacing.sectionGap)
                    )
                }
            }

            // A month without a backup, or none at all: the way to make one
            shown.backupReminder?.takeIf { it.shows }?.let { reminder ->
                item(key = "backup", contentType = "backup") {
                    BackupCard(
                        lastBackup = reminder.lastBackup,
                        today = viewModel.today(),
                        onBackUp = onOpenBackup,
                        onNotNow = viewModel::dismissBackupReminder,
                        modifier = homeRowMotion(rowMotion).padding(top = AppSpacing.sectionGap)
                    )
                }
            }

            item(key = "calories", contentType = "calories") {
                CaloriesPanel(
                    day = day,
                    onDailySummary = { showDailySummary = true },
                    onSearch = onOpenSearch,
                    onScan = onScanLabel,
                    ringsFillIn = !ringsShown.value,
                    glow = glow,
                    modifier = homeRowMotion(rowMotion)
                        .padding(top = AppSpacing.sectionGap)
                        // A sideways swipe steps a day, as a swipe on the calendar steps a month
                        .pointerInput(viewModel, reducedMotion) {
                            val threshold = DaySwipeThreshold.toPx()
                            val pullCap = DaySwipePullCap.toPx()
                            var dragX = 0f
                            var settling: Job? = null
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    dragX = 0f
                                    settling?.cancel()
                                },
                                onDragCancel = {
                                    dragX = 0f
                                    settling = scope.launch { panelPull.animateTo(0f, DaySwipeSettle) }
                                },
                                onDragEnd = {
                                    val step = daySwipeStep(dragX, threshold)
                                    when (step) {
                                        1 -> viewModel.onNextDay()
                                        -1 -> viewModel.onPreviousDay()
                                    }
                                    // The day stepped to is felt; a swipe too short to count is not
                                    if (step != 0) haptics.tick()
                                    dragX = 0f
                                    settling = scope.launch {
                                        if (daySwipeHoldsPanel(step)) {
                                            // Held where the swipe left it until the list shows the day stepped to
                                            // (two frames at most; the limit is only a net under it)
                                            withTimeoutOrNull(DAY_SWIPE_HOLD_LIMIT_MS) {
                                                snapshotFlow { homeListIsCurrent(listDate, pickedNow) }.first { it }
                                            }
                                        }
                                        panelPull.animateTo(0f, DaySwipeSettle)
                                    }
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    dragX += dragAmount
                                    // Taken from the page once the swipe is clearly sideways
                                    if (abs(dragX) > 10f) change.consume()
                                    // The panel follows the finger a little; with animations removed it stays put
                                    if (!reducedMotion) {
                                        val pull = daySwipePull(dragX, pullCap)
                                        scope.launch { panelPull.snapTo(pull) }
                                    }
                                }
                            )
                        }
                        // Moved by its layer, after the gesture is read, so the pull redraws the panel and lays out nothing
                        .graphicsLayer { translationX = panelPull.value }
                )
                // Once the first loaded day is drawn: until then the rings still have their fill from empty to play
                SideEffect { if (day.loaded) ringsShown.value = true }
            }

            // The day on screen, between its arrows: its name opens the date picker, the arrows step a day
            item(key = "day", contentType = "day") {
                Row(
                    modifier = homeRowMotion(rowMotion)
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                        .heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MbIconButton(
                        icon = Ph.CaretLeft.light,
                        contentDescription = "Previous day",
                        onClick = {
                            viewModel.onPreviousDay()
                            haptics.tick()
                        },
                        size = 40.dp,
                        iconSize = 18.dp
                    )
                    // The day picked, named at once on a tap or a swipe (so quick taps on the carets are
                    // each answered); it comes in from the side its day is on. The list follows it
                    AnimatedContent(
                        targetState = pickedDate,
                        modifier = Modifier.weight(1f),
                        transitionSpec = {
                            daySlide(daySlideSide(HomeCountKey(initialState, loaded = true), HomeCountKey(targetState, loaded = true), reducedMotion))
                        },
                        label = "dayName"
                    ) { namedDate ->
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                text = homeDayLabel(namedDate, viewModel.today()),
                                style = AppTypography.Header1,
                                color = AppColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .mbClickable(pressedScale = 0.97f, onClickLabel = "Choose a day") { showDatePicker = true }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                    MbIconButton(
                        icon = Ph.CaretRight.light,
                        contentDescription = "Next day",
                        onClick = {
                            viewModel.onNextDay()
                            haptics.tick()
                        },
                        size = 40.dp,
                        iconSize = 18.dp
                    )
                }
            }

            // One block per visible meal, its foods listed inline: the meal's header, then each food
            visibleMeals.forEachIndexed { index, meal ->
                item(key = "meal-${meal.type}", contentType = "mealHeader") {
                    MealHeader(
                        meal = meal,
                        onAddFoodClick = { onNavigateToSearch(meal.type, viewModel.dateForNewLog()?.toEpochDay()) },
                        onInfoClick = {
                            // Nothing while the list is a frame behind the day picked: the card would
                            // open the day before's meal under the new day's name
                            if (homeListIsCurrent(selectedDate, pickedDate)) {
                                selectedMealForInfo = meal
                                selectedMealDay = selectedDate
                            }
                        },
                        modifier = homeRowMotion(rowMotion).padding(top = if (index == 0) 10.dp else 18.dp),
                        countKey = countKey
                    )
                }
                if (meal.entries.isEmpty()) {
                    item(key = "empty-${meal.type}", contentType = "emptyMeal") {
                        EmptyMealTile(
                            mealName = mealLabel(meal.type),
                            // The same search the meal's own "+" opens, for this meal and the day on screen
                            onAddFoodClick = { onNavigateToSearch(meal.type, viewModel.dateForNewLog()?.toEpochDay()) },
                            // The gap under the meal's name, as every food row has
                            modifier = homeRowMotion(rowMotion).padding(top = 8.dp)
                        )
                    }
                } else {
                    itemsIndexed(meal.entries, key = { _, entry -> "entry-${entry.id}" }, contentType = { _, _ -> "entry" }) { _, entry ->
                        DashboardFoodItemRow(
                            entry = entry,
                            isRevealed = revealedEntryId == entry.id,
                            onRevealChange = { isRevealed -> viewModel.setRevealedEntry(if (isRevealed) entry.id else null) },
                            onClick = {
                                viewModel.setRevealedEntry(null)
                                // The entry's own day: the food that was tapped is the one that opens
                                onNavigateToDetail(entry.food.id, meal.type, entry.date.toEpochDay(), entry.id)
                            },
                            onDelete = {
                                // The row is gone for the user now, so the delete is felt now; it is
                                // made real once its Undo can no longer be used
                                haptics.confirm()
                                viewModel.deleteEntryWithUndo(entry.id, entry.date)
                            },
                            onCopy = { viewModel.copyEntry(entry) { announce(HomeDone.EntryCopied) } },
                            // Every row the same: a row that becomes first while it slides keeps its height
                            modifier = homeRowMotion(rowMotion).padding(top = 8.dp)
                        )
                    }
                }
            }

            // Below the last meal: "Done logging this day", or the day's mark with an undo
            if (canMarkDayFinished(selectedDate, viewModel.today())) {
                item(key = "finished", contentType = "finished") {
                    DoneLoggingControl(
                        finished = dayFinished,
                        // The ViewModel marks the day picked. For the two frames a list can be behind
                        // it, the control still shows the day before, and a tap then marks nothing.
                        // Nor does a tap before the marks have been read
                        onToggle = { if (homeListIsCurrent(selectedDate, pickedDate) && dayFinished != null) viewModel.onToggleDayFinished() },
                        modifier = homeRowMotion(rowMotion).padding(top = 18.dp).mbGlow(doneGlow, color = AppColors.Primary, cornerRadius = 24.dp)
                    )
                }
            }

            // Water and weight: the tracker's icon, then its quick action
            item(key = "trackers", contentType = "trackers") {
                Row(
                    modifier = homeRowMotion(rowMotion)
                        .fillMaxWidth()
                        .padding(top = AppSpacing.sectionGap),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WaterQuickCard(
                        unitSystem = profile.unitSystem,
                        onOpenWater = { onNavigateToWater(pickedDate.toEpochDay()) },
                        onQuickAdd = { onAdded ->
                            // Saved: the tick, then the card's "Added"
                            viewModel.quickAddWater {
                                haptics.confirm()
                                onAdded()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    TrackerCard(
                        icon = Ph.Scales,
                        iconDescription = "Weight tracker",
                        onIconClick = { onNavigateToWeight(pickedDate.toEpochDay()) },
                        actionLabel = "Log weight",
                        onAction = { onLogWeight(pickedDate.toEpochDay()) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Where the header row centres it, and it stays there while the page scrolls
        StickyBasketButton(
            count = basketCount,
            lifted = { pageScrolled.value },
            onClick = onOpenBasket,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = AppSpacing.screenMargin)
        )
    }

    // Meal card: totals, and Copy / Move / Delete for the whole meal
    selectedMealForInfo?.let { meal ->
        MealCardDialog(
            meal = meal,
            day = selectedMealDay ?: selectedDate,
            today = viewModel.today(),
            // The sheet slides away after an action and then calls this; the actions only start their work
            onDismiss = { selectedMealForInfo = null },
            onCopy = { viewModel.copyMeal(meal) { announce(HomeDone.MealCopied(meal.type)) } },
            onMove = { date, mealType ->
                // The day the meal was on, as the card names it; today is read once the move is saved
                val fromDay = selectedMealDay ?: selectedDate
                viewModel.moveMeal(meal, date, mealType) { announce(HomeDone.MealMoved(meal.type, fromDay, mealType, date, viewModel.today())) }
            },
            // Felt now, as a food's row is, and made real once its Undo can no longer be used
            onDelete = {
                haptics.confirm()
                viewModel.deleteMealWithUndo(meal, selectedMealDay ?: selectedDate)
            }
        )
    }

    if (showDailySummary) {
        DailySummarySheet(summary = summary, onDismiss = { showDailySummary = false })
    }

    if (showDatePicker) {
        MbDatePickerDialog(
            initialDate = pickedDate,
            onDateSelected = { viewModel.onSelectDate(it) },
            onDismiss = { showDatePicker = false }
        )
    }
}

/**
 * The day's "Done logging" mark, kept quiet: an outlined chip-style button while unmarked, and a
 * check with "Day finished" and an Undo tap once marked.
 */
@Composable
private fun DoneLoggingControl(finished: Boolean?, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // One height for all three states, so nothing below moves when the marks arrive
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (finished == null) {
            // The marks have not been read yet: its place is kept, and neither state is claimed
        } else if (finished) {
            MbIcon(icon = Ph.CheckCircleFill, contentDescription = null, size = 16.dp, tint = AppColors.Accent)
            Text(
                text = "Day finished",
                style = AppTypography.Chip,
                color = AppColors.ChipOnInk,
                modifier = Modifier.padding(start = 6.dp)
            )
            Text(
                text = "Undo",
                style = AppTypography.Chip,
                color = AppColors.TextSecondary,
                modifier = Modifier
                    .mbClickable(onClickLabel = "Mark this day as not finished", onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 14.dp)
            )
        } else {
            val touch = rememberMbTouchArea()
            Row(
                modifier = Modifier
                    .then(touch.around)
                    .mbClickable(onClickLabel = "Mark this day as finished", onClick = onToggle)
                    .then(touch.drawn)
                    .heightIn(min = 40.dp)
                    .clip(AppShapes.PillButton)
                    .border(1.dp, AppColors.ChipBorder, AppShapes.PillButton)
                    .padding(horizontal = 15.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MbIcon(icon = Ph.CheckCircle.light, contentDescription = null, size = 16.dp, tint = AppColors.TextSecondary)
                Text(text = "Done logging this day", style = AppTypography.Chip, color = AppColors.TextSecondary, maxLines = 2)
            }
        }
    }
}

/** The avatar with the first name's initial, the greeting, and the basket. */
@Composable
private fun HomeHeader(firstName: String, onOpenProfile: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AvatarRing(firstName = firstName, onClick = onOpenProfile)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (firstName.isBlank()) "Hello" else "Hello, $firstName",
                style = AppTypography.Body1.copy(fontSize = 14.sp, lineHeight = 18.sp),
                color = AppColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "What are you eating today?",
                style = AppTypography.Header2.copy(lineHeight = 21.sp),
                color = AppColors.TextPrimary
            )
        }
        // The pinned basket button sits over this space (StickyBasketButton)
        Spacer(modifier = Modifier.size(Dimensions.HeaderButton))
    }
}

/** The header row's height: the avatar's. */
private val HeaderRowHeight = 48.dp

/** How far a swipe on the calories panel must go to step a day: the calendar's month swipe distance. */
private val DaySwipeThreshold = 48.dp

/** The furthest the calories panel follows the finger during that swipe. */
private val DaySwipePullCap = 32.dp

/** The panel going back to its place once the finger lifts. */
private val DaySwipeSettle = tween<Float>(MbMotion.SwipeMs, easing = MbMotion.Ease)

/** The longest the panel is held after a swipe that stepped a day, should the list never show that day. */
private const val DAY_SWIPE_HOLD_LIMIT_MS = 500L

/**
 * A sideways swipe on the calories panel, as the calendar's month swipe: 1 shows the next day
 * (swiped left), -1 the day before (swiped right), 0 when it is too short to count.
 */
internal fun daySwipeStep(dragX: Float, thresholdPx: Float): Int = when {
    dragX < -thresholdPx -> 1
    dragX > thresholdPx -> -1
    else -> 0
}

/**
 * The basket button, pinned at the top right while the page scrolls. At the top of the page it looks
 * as it always has; once the page scrolls under it, it takes the dock's floating fill and shadow, as
 * the "+" button has, so it stays clear over the cards.
 */
@Composable
private fun StickyBasketButton(count: Int, lifted: () -> Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val reducedMotion = rememberReducedMotion()
    val backing = animateFloatAsState(
        targetValue = if (lifted()) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(200, easing = MbMotion.Ease),
        label = "basketBacking"
    )
    Box(
        modifier = modifier
            .height(HeaderRowHeight)
            // Drawn after the list, so a screen reader would reach it only after the last meal: it is
            // reached first instead, with the page's header
            .semantics {
                isTraversalGroup = true
                traversalIndex = -1f
            },
        contentAlignment = Alignment.Center
    ) {
        // Faded by its layer, so the fade redraws only this circle
        Box(
            modifier = Modifier
                .size(Dimensions.HeaderButton)
                .graphicsLayer { alpha = backing.value }
                .mbDockPill()
        )
        MbBasketButton(count = count, onClick = onClick)
    }
}

/** A 48 dp gradient ring around the first name's initial; a person icon when there is no name. */
@Composable
private fun AvatarRing(firstName: String, onClick: () -> Unit) {
    val initial = firstName.firstOrNull()?.uppercaseChar()
    Box(
        modifier = Modifier
            .size(HeaderRowHeight)
            .mbClickable(pressedScale = 0.94f, onClick = onClick)
            .semantics { contentDescription = "Profile" }
            .clip(CircleShape)
            .drawBehind { rotate(110f) { drawCircle(AppBrushes.AvatarRing) } }
            .padding(2.dp)
            .clip(CircleShape)
            .background(AppColors.AvatarFill),
        contentAlignment = Alignment.Center
    ) {
        if (initial != null) {
            Text(
                text = initial.toString(),
                style = AppTypography.Header1.copy(fontSize = 19.sp),
                color = AppColors.AvatarInk,
                modifier = Modifier.clearAndSetSemantics { }
            )
        } else {
            MbIcon(icon = Ph.User.light, contentDescription = null, size = 20.dp, tint = AppColors.AvatarInk)
        }
    }
}

/**
 * The calories panel: "eaten / target kcal", the calorie bar, the three macro rings, and the search
 * bar with the scan button. The corner button opens the daily summary. When the day changes, the
 * day's own part (the totals, the bar and the rings) comes in from the side the new day is on; the
 * search bar and the corner button stay where they are.
 */
@Composable
private fun CaloriesPanel(
    day: HomeDay,
    onDailySummary: () -> Unit,
    onSearch: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
    ringsFillIn: Boolean = true,
    glow: MbGlow? = null
) {
    val reducedMotion = rememberReducedMotion()
    MbPanel(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Keyed on the summary's own date: the day slides only when the totals it shows are that day's
                AnimatedContent(
                    targetState = day,
                    transitionSpec = { daySlide(daySlideSide(homeCountKey(initialState), homeCountKey(targetState), reducedMotion)) },
                    contentKey = { it.summary.date },
                    label = "caloriesDay"
                ) { shownDay ->
                    // Only this lambda's day is read inside, so a day on its way out keeps its own numbers
                    CaloriesOfDay(day = shownDay, ringsFillIn = ringsFillIn, glow = glow)
                }
                MbSearchPill(
                    placeholder = "Search foods to log\u2026",
                    onClick = onSearch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                ) {
                    MbScanButton(onClick = onScan)
                }
            }
            MbIconButton(
                icon = Ph.ArrowUpRight.light,
                contentDescription = "Daily summary",
                onClick = onDailySummary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp),
                size = 40.dp,
                iconSize = 18.dp,
                outlined = true
            )
        }
    }
}

/** One day's part of the calories panel: "eaten / target kcal", the calorie bar and the three macro rings. */
@Composable
private fun CaloriesOfDay(day: HomeDay, ringsFillIn: Boolean, glow: MbGlow? = null) {
    val summary = day.summary
    // The day and its loaded flag, read from the same state as the totals: a new day shows at once
    val countKey = homeCountKey(day)
    val (proteinTarget, carbTarget, fatTarget) = macroTargetGrams(summary)
    // The number, the bar and the rings all take countKey: on another day, or once a day has loaded,
    // all three start at their value; within a loaded day all three move together
    Column(modifier = Modifier.fillMaxWidth()) {
        // Read as one phrase, "776 of 2,000 kcal", from the day's totals and not from the number as it counts
        Row(
            modifier = Modifier
                .padding(end = 48.dp)
                .clearAndSetSemantics { contentDescription = caloriesHeroDescription(summary.totalCaloriesIntake, summary.calorieGoal) }
        ) {
            // Counts to a new total over the rings' 700 ms (the default), so it moves together with them
            MbAnimatedNumber(
                value = summary.totalCaloriesIntake,
                style = AppTypography.Hero,
                color = AppColors.TextPrimary,
                modifier = Modifier.alignByBaseline(),
                resetKey = countKey,
                format = ::formatKcal
            )
            Text(
                text = "/ ${formatKcal(summary.calorieGoal)} kcal",
                style = AppTypography.HeroUnit,
                modifier = Modifier
                    .alignByBaseline()
                    .padding(start = 8.dp)
            )
        }
        CalorieBar(
            eaten = summary.totalCaloriesIntake,
            goal = summary.calorieGoal,
            modifier = Modifier
                .padding(top = 14.dp)
                .then(if (glow != null) Modifier.mbGlow(glow, color = AppColors.Primary, cornerRadius = 6.dp) else Modifier),
            resetKey = countKey
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MbMacroRing(label = "Protein", eatenGrams = summary.totalProteinGrams, targetGrams = proteinTarget, color = AppColors.MacroProtein, modifier = Modifier.weight(1f), fillIn = ringsFillIn, resetKey = countKey)
            MbMacroRing(label = "Carbs", eatenGrams = summary.totalCarbsGrams, targetGrams = carbTarget, color = AppColors.MacroCarbs, modifier = Modifier.weight(1f), fillIn = ringsFillIn, resetKey = countKey)
            MbMacroRing(label = "Fat", eatenGrams = summary.totalFatGrams, targetGrams = fatTarget, color = AppColors.MacroFat, modifier = Modifier.weight(1f), fillIn = ringsFillIn, resetKey = countKey)
        }
    }
}

/**
 * How far past the goal [eaten] is: 0 up to the goal, 1 at [CalendarPerformanceConfig.OVER_BUDGET_RATIO] of it,
 * where the calendar calls a day well over. With no goal, any food is over.
 */
internal fun calorieOverShare(eaten: Double, goal: Double): Float = when {
    goal <= 0.0 -> if (eaten > 0.0) 1f else 0f
    else -> ((eaten / goal - 1.0) / (CalendarPerformanceConfig.OVER_BUDGET_RATIO - 1.0)).toFloat().coerceIn(0f, 1f)
}

/** How much of the calorie bar is filled: up to the goal, and all of it past the goal or with food and no goal. */
internal fun calorieBarFill(eaten: Double, goal: Double): Float =
    if (goal > 0.0) (eaten / goal).toFloat().coerceIn(0f, 1f) else if (eaten > 0.0) 1f else 0f

/**
 * The calorie bar's gradient [over] of the way from the brand green to [AppColors.ProgressOver], through
 * [AppColors.Warning] amber at the halfway mark: a straight blend of green and red greys out in between.
 */
internal fun calorieBarStops(over: Float): List<Pair<Float, Color>> = when {
    over <= 0f -> AppBrushes.BrandGradientStops
    over >= 1f -> AppBrushes.BrandGradientStops.map { (at, _) -> at to AppColors.ProgressOver }
    over < 0.5f -> AppBrushes.BrandGradientStops.map { (at, color) -> at to lerp(color, AppColors.Warning, over * 2) }
    else -> AppBrushes.BrandGradientStops.map { (at, _) -> at to lerp(AppColors.Warning, AppColors.ProgressOver, over * 2 - 1) }
}

/**
 * The 6 dp calorie bar in the brand gradient, turning amber then red step by step past the target: 10 kcal over is a touch.
 * Its fill glides to a new value as the rings do. When [resetKey] changes (another day, or the first
 * day to load) and while the day is over its target, the fill shows at once.
 */
@Composable
private fun CalorieBar(eaten: Double, goal: Double, modifier: Modifier = Modifier, resetKey: Any? = null) {
    val stops = calorieBarStops(calorieOverShare(eaten, goal))
    val brush = remember(stops) { Brush.horizontalGradient(*stops.toTypedArray()) }
    val shape = RoundedCornerShape(6.dp)
    val fill = rememberGlidingFill(
        target = calorieBarFill(eaten, goal),
        resetKey = resetKey,
        atOnce = calorieBarShowsAtOnce(eaten, goal)
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(shape)
            .background(AppColors.BarTrack)
    ) {
        // Always there, as wide as the fill has got to: an emptied day's fill glides away too
        Box(
            modifier = Modifier
                .fractionOfWidth(fill)
                .fillMaxHeight()
                .clip(shape)
                .background(brush)
        )
    }
}

/** A meal's name, its add and info buttons, and its total. */
@Composable
private fun MealHeader(
    meal: Meal,
    onAddFoodClick: () -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier,
    countKey: Any? = null
) {
    val name = mealLabel(meal.type)
    Row(
        // No gap under it: what follows (a food row or the empty tile) brings its own 8 dp
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = name, style = AppTypography.Header2, color = AppColors.TextPrimary)
        AddToMealButton(onClick = onAddFoodClick, contentDescription = "Add food to $name")
        Spacer(modifier = Modifier.weight(1f))
        MbIconButton(
            icon = Ph.Info.light,
            contentDescription = "$name nutrition",
            onClick = onInfoClick,
            size = 40.dp,
            iconSize = 19.dp
        )
        // Counts to the meal's new total; another day's total shows at once
        MbAnimatedNumber(
            value = meal.totalCalories,
            style = AppTypography.Body1,
            color = AppColors.TextPrimary,
            resetKey = countKey,
            format = ::formatKcal
        )
        Text(text = " kcal", style = AppTypography.Caption, color = AppColors.TextMuted)
    }
}

/** The small filled "+" after a meal's name. */
@Composable
private fun AddToMealButton(onClick: () -> Unit, contentDescription: String) {
    val touch = rememberMbTouchArea()
    Box(
        modifier = Modifier
            .size(40.dp)
            .then(touch.around)
            .mbClickable(pressedScale = 0.92f, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .then(touch.drawn),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(AppBrushes.PrimaryButtonGradient)
                .innerTopHighlight(),
            contentAlignment = Alignment.Center
        ) {
            MbIcon(icon = Ph.Plus.regular, contentDescription = null, size = 14.dp, tint = AppColors.OnPrimary)
        }
    }
}

/** A meal with nothing logged: a dashed outline. A tap on it adds a food to the meal, as the "+" beside the meal's name does. */
@Composable
private fun EmptyMealTile(mealName: String, onAddFoodClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // The visible words are read, then what a tap does: "No foods logged yet. Double-tap to add food to Breakfast"
            .mbClickable(pressedScale = 0.98f, onClickLabel = "add food to $mealName", onClick = onAddFoodClick)
            .drawBehind {
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    color = Color(0x1AFFFFFF),
                    topLeft = androidx.compose.ui.geometry.Offset(stroke / 2f, stroke / 2f),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(AppShapes.RowRadius.toPx()),
                    style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                )
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = "No foods logged yet.",
            style = AppTypography.Body2.copy(fontSize = 13.5.sp),
            color = AppColors.TextSecondary
        )
    }
}

/**
 * A logged food on Home, on the shared swipe row: dragging or flicking it left uncovers Delete and
 * Copy. A tap on a row that is open closes it; a tap on one that is shut, or within its last few
 * dp of sliding shut, opens the food. A screen reader finds Copy and Delete in the row's actions.
 */
@Composable
fun DashboardFoodItemRow(
    entry: DiaryEntry,
    isRevealed: Boolean,
    onRevealChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    // "Rice, 2 bowl, 450 kcal": the row is read as this one phrase
    val description = remember(entry) { diaryEntryRowDescription(entry) }
    // What Delete and Copy do, for the buttons behind the row and for a screen reader's actions menu alike
    val delete = {
        onRevealChange(false)
        onDelete()
    }
    val copy = {
        onRevealChange(false)
        onCopy()
    }

    MbSwipeRow(
        revealed = isRevealed,
        onRevealChange = onRevealChange,
        actionsWidth = 140.dp,
        actions = {
            MbSwipeAction(text = "Delete", fill = AppColors.DangerFill, onClick = delete)
            MbSwipeAction(text = "Copy", fill = AppColors.CopyFill, onClick = copy)
        },
        modifier = modifier,
        accessibilityActions = listOf(MbSwipeRowAction("Copy", copy), MbSwipeRowAction("Delete", delete))
    ) { isOpen, close ->
        // The food: an opaque row that slides left over its actions, its right corners squared against
        // them for as long as it is off its place at all
        val rowShape = if (isMoved) AppShapes.RowOverActions else AppShapes.Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 58.dp)
                .clip(rowShape)
                .background(if (rowPressed) Color(0xFF0E140F) else AppColors.RowTile)
                .border(1.dp, AppColors.Edge, rowShape)
                .clickable(interactionSource = rowInteraction, indication = null, onClickLabel = "Edit") {
                    if (isOpen) close() else onClick()
                }
                .swipeRowActions()
                // The texts below are cleared, so this is all a screen reader says, with Copy and Delete in its actions
                .semantics { contentDescription = description }
                .padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MbIconCircle(icon = Ph.BowlFood.light, size = 34.dp, iconSize = 17.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clearAndSetSemantics { },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = entry.food.name,
                    style = AppTypography.Header3,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = remember(entry) { formatDiaryEntrySubtitle(entry) },
                    style = AppTypography.Body2.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = wholeNumber(entry.calculatedNutrition.calories),
                style = AppTypography.Body1,
                color = AppColors.TextPrimary,
                modifier = Modifier.clearAndSetSemantics { }
            )
            MbIcon(icon = Ph.CaretRight.light, contentDescription = null, size = 15.dp, tint = AppColors.TextMuted)
        }
    }
}

/** A compact tracker card: the tracker's icon, then a chip-style quick action filling the rest. */
@Composable
internal fun TrackerCard(
    icon: Ph,
    iconDescription: String,
    onIconClick: () -> Unit,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    actionDescription: String? = null,
    actionLiveRegion: Boolean = false
) {
    MbPanel(modifier = modifier, contentPadding = PaddingValues(7.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(Dimensions.IconCircleLarge)
                    .mbClickable(pressedScale = 0.92f, onClick = onIconClick)
                    .semantics { contentDescription = iconDescription }
                    .clip(CircleShape)
                    .background(AppColors.IconCircleFill)
                    .border(1.dp, AppColors.Edge2, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                MbIcon(icon = icon.light, contentDescription = null, size = 20.dp, tint = AppColors.IconCircleInk)
            }
            val touch = rememberMbTouchArea()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(touch.around)
                    .mbClickable(pressedScale = 0.95f, onClick = onAction)
                    .then(
                        if (actionDescription != null) {
                            Modifier.semantics {
                                contentDescription = actionDescription
                                // Only while it says what was just done, so going back to what a tap does is not read out
                                if (actionLiveRegion) liveRegion = LiveRegionMode.Polite
                            }
                        } else {
                            Modifier
                        }
                    )
                    .then(touch.drawn)
                    .heightIn(min = 36.dp)
                    // Half of 36 dp: a pill, and with large text a box whose corners stay off its two lines
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, Color(0x735BD86A), RoundedCornerShape(18.dp))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = actionLabel,
                    style = AppTypography.Chip.copy(fontSize = 13.sp),
                    color = Color(0xFFB9F3C0),
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
            }
        }
    }
}

/**
 * Water's card: "+250 mL" (or "+8 oz") adds that amount to the day on screen at once, and reads
 * "Added" for a moment so the tap is visible.
 */
@Composable
private fun WaterQuickCard(
    unitSystem: UnitSystem,
    onOpenWater: () -> Unit,
    onQuickAdd: (onAdded: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    var justAdded by remember { mutableStateOf(false) }
    LaunchedEffect(justAdded) {
        if (justAdded) {
            delay(1200)
            justAdded = false
        }
    }
    val amount = if (unitSystem == UnitSystem.IMPERIAL) "8 oz" else "250 mL"
    TrackerCard(
        icon = Ph.Drop,
        iconDescription = "Water tracker",
        onIconClick = onOpenWater,
        actionLabel = if (justAdded) "Added" else "+$amount",
        onAction = { onQuickAdd { justAdded = true } },
        modifier = modifier,
        // Follows the label: "Added 250 mL" is read out once, while the card says "Added"
        actionDescription = waterQuickAddDescription(amount, justAdded),
        actionLiveRegion = justAdded
    )
}

/** The day's totals, opened from the calories panel's corner button. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DailySummarySheet(summary: DailyNutritionSummary, onDismiss: () -> Unit) {
    MbSheet(onDismiss = onDismiss, title = "Daily nutrition") {
        Text(
            text = "Intake: ${formatKcal(summary.totalCaloriesIntake)} / ${formatKcal(summary.calorieGoal)} kcal",
            style = AppTypography.Header3,
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
        )
        SummaryMacroLine(label = "Protein", grams = summary.totalProteinGrams, color = AppColors.MacroProtein)
        SummaryMacroLine(label = "Carbohydrates", grams = summary.totalCarbsGrams, color = AppColors.MacroCarbs)
        SummaryMacroLine(label = "Fat", grams = summary.totalFatGrams, color = AppColors.MacroFat)
        HorizontalDivider(color = AppColors.Divider, thickness = 1.dp, modifier = Modifier.padding(vertical = 10.dp))
        Text(
            text = "Dietary fiber: ${formatOptionalTotal(summary.totalFiberGrams, "g")}",
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(vertical = 2.dp)
        )
        Text(
            text = "Total sugars: ${formatOptionalTotal(summary.totalSugarGrams, "g")}",
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(vertical = 2.dp)
        )
        Text(
            text = "Sodium: ${formatOptionalTotal(summary.totalSodiumMg, "mg")}",
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(vertical = 2.dp)
        )
        Text(
            text = "Potassium: ${formatOptionalTotal(summary.totalPotassiumMg, "mg")}",
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(vertical = 2.dp)
        )
        Text(
            text = "Calcium: ${formatOptionalTotal(summary.totalCalciumMg, "mg")}",
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(vertical = 2.dp)
        )
        Text(
            text = "Iron: ${formatOptionalTotal(summary.totalIronMg, "mg")}",
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(vertical = 2.dp)
        )
    }
}

@Composable
private fun SummaryMacroLine(label: String, grams: Double, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(AppSpacing.sm))
        Text(
            text = "$label: ${String.format(Locale.US, "%.1f", grams)}g",
            style = AppTypography.Body1,
            color = color
        )
    }
}

/** A serving description's leading amount and its unit: "2 chapati", "100 g". */
private val ServingAmount = Regex("""^(\d+(?:\.\d+)?)\s*(.*)$""")

/** "2 chapati", "1.5 bowl": the amount logged in the serving's own words. */
internal fun formatDiaryEntrySubtitle(entry: DiaryEntry): String {
    val qty = entry.quantity
    val qtyStr = if (qty % 1.0 == 0.0) qty.toInt().toString() else String.format(java.util.Locale.US, "%.1f", qty)
    val desc = entry.serving.description.trim()

    val match = ServingAmount.find(desc)
    return if (match != null) {
        val baseQty = match.groupValues[1].toDoubleOrNull() ?: 1.0
        val unit = match.groupValues[2].trim()
        if (baseQty == 1.0) {
            if (unit.isNotEmpty()) "$qtyStr $unit" else qtyStr
        } else {
            val total = baseQty * qty
            val totalStr = if (total % 1.0 == 0.0) total.toInt().toString() else String.format(java.util.Locale.US, "%.1f", total)
            if (unit.isNotEmpty()) "$totalStr $unit" else totalStr
        }
    } else {
        if (desc.isNotEmpty()) "$qtyStr $desc" else qtyStr
    }
}
