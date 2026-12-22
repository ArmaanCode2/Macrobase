package com.macrobase.app.feature.water

import kotlin.math.abs
import androidx.compose.foundation.layout.heightIn
import com.macrobase.app.core.designsystem.components.rememberMbTouchArea
import kotlinx.coroutines.flow.first
import com.macrobase.app.core.designsystem.components.UndoDeleteMessage
import com.macrobase.app.core.util.UndoableDelete
import com.macrobase.app.core.util.RunningDeletes
import com.macrobase.app.domain.model.waterGoalIsMet
import androidx.compose.ui.graphics.SolidColor
import com.macrobase.app.core.designsystem.components.MbMotion
import com.macrobase.app.core.designsystem.components.MbAnimatedBar
import kotlin.math.floor
import java.util.Locale
import android.text.format.DateFormat
import androidx.compose.ui.platform.LocalContext
import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.core.designsystem.components.mbRowMotionShown
import androidx.compose.ui.unit.Dp
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.feature.dashboard.homeRowMotion
import com.macrobase.app.core.designsystem.components.rememberReducedMotion
import com.macrobase.app.core.designsystem.components.rememberMbListShown
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import com.macrobase.app.core.designsystem.components.MbDialog
import com.macrobase.app.core.designsystem.components.rememberSearchFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.KeyboardActions
import com.macrobase.app.core.util.AppDates
import com.macrobase.app.core.designsystem.components.WriteFailedDialog
import com.macrobase.app.core.util.SafeWrites
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbRowTile
import com.macrobase.app.core.designsystem.components.MbTextField
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.core.util.hasThousandsSeparator
import com.macrobase.app.core.util.TrackedDay
import com.macrobase.app.core.util.parseDecimalInput
import com.macrobase.app.feature.detail.formatQuantityForInput
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.WaterEntry
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.AddWaterEntryUseCase
import com.macrobase.app.domain.usecase.DeleteWaterEntryUseCase
import com.macrobase.app.domain.usecase.GetWaterEntriesUseCase
import com.macrobase.app.domain.usecase.GetWaterForDateUseCase
import com.macrobase.app.domain.usecase.UpdateWaterEntryUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

data class WaterUiState(
    val selectedDate: LocalDate = LocalDate.now(),
    val totalIntakeMl: Double = 0.0,
    val dailyGoalMl: Double = 2500.0,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val entries: List<WaterEntry> = emptyList(),
    val isLoading: Boolean = false,
    /** True once the day's own figures have arrived; the first state is drawn before they do. */
    val isLoaded: Boolean = false
) {
    val progressRatio: Float
        get() = if (dailyGoalMl > 0) (totalIntakeMl / dailyGoalMl).toFloat().coerceIn(0f, 1f) else 0f

    val progressPercentage: Int
        get() = if (dailyGoalMl > 0) ((totalIntakeMl / dailyGoalMl) * 100.0).roundToInt() else 0

    val remainingMl: Double
        get() = (dailyGoalMl - totalIntakeMl).coerceAtLeast(0.0)

    val isGoalReached: Boolean
        get() = waterGoalIsMet(totalIntakeMl, dailyGoalMl)
}

@OptIn(ExperimentalCoroutinesApi::class)
class WaterViewModel(
    private val getWaterForDateUseCase: GetWaterForDateUseCase,
    private val getWaterEntriesUseCase: GetWaterEntriesUseCase,
    private val addWaterEntryUseCase: AddWaterEntryUseCase,
    private val updateWaterEntryUseCase: UpdateWaterEntryUseCase,
    private val deleteWaterEntryUseCase: DeleteWaterEntryUseCase,
    private val preferencesRepository: PreferencesRepository,
    private val clock: java.time.Clock = com.macrobase.app.core.util.DeviceClock,
    runningDeletes: RunningDeletes = RunningDeletes()
) : ViewModel() {

    private val day = TrackedDay(clock)
    val selectedDate: StateFlow<LocalDate> = day.selected

    /** The day as it is stored, a log whose delete waits for its Undo included. */
    private val storedState: StateFlow<WaterUiState> = day.selected.flatMapLatest { date ->
        combine(
            getWaterForDateUseCase(date),
            getWaterEntriesUseCase(date),
            preferencesRepository.observePreferences()
        ) { totalMl, entries, prefs ->
            WaterUiState(
                selectedDate = date,
                totalIntakeMl = totalMl,
                dailyGoalMl = prefs.dailyWaterGoalMl,
                unitSystem = prefs.unitSystem,
                entries = entries,
                isLoading = false,
                isLoaded = true
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = WaterUiState()
    )

    /** Saves and deletes, and the message of the last one that failed (BUG-022). */
    val writes = SafeWrites(viewModelScope)

    /** The log whose delete waits for its Undo, by row id. */
    val undoableDelete = UndoableDelete<Long>(
        scope = viewModelScope,
        writes = writes,
        running = runningDeletes,
        awaitDropped = { id ->
            storedState.first { state ->
                state.entries.none { it.id == id } && abs(state.totalIntakeMl - state.entries.sumOf { it.amountMl }) < 0.5
            }
        },
        delete = { id -> deleteWaterEntryUseCase(id) }
    )

    val uiState: StateFlow<WaterUiState> = combine(storedState, undoableDelete.hidden, ::waterWithoutEntries).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = WaterUiState()
    )

    fun onSelectDate(date: LocalDate) = changeDay { day.select(date) }

    fun onPreviousDay() = changeDay { day.shift(-1) }

    fun onNextDay() = changeDay { day.shift(1) }

    /** The screen is shown again: left on today, it moves to the new day (BUG-006). */
    fun refreshDay() = changeDay { day.refresh() }

    /** On another day the log that waits is no longer on screen, so its delete is made real, as on Home. */
    private fun changeDay(change: () -> Unit) {
        val before = day.selected.value
        change()
        if (day.selected.value != before) undoableDelete.commit()
    }

    override fun onCleared() = undoableDelete.commitOnCleared()

    fun addWater(amountMl: Double, onSaved: () -> Unit = {}, onFailed: () -> Unit = {}) {
        if (amountMl <= 0.0) return
        refreshDay()
        val date = day.selected.value
        writes.launch(onSaved, onFailed) { addWaterEntryUseCase(date, amountMl) }
    }

    fun updateWaterEntry(entry: WaterEntry, onSaved: () -> Unit = {}) {
        if (entry.amountMl <= 0.0) return
        writes.launch(onSaved) { updateWaterEntryUseCase(entry) }
    }

    /**
     * The log being edited. Held here and not in saved state: a rotation keeps the dialog, a save
     * that ends after one still closes it, and a restarted app comes back with none open.
     */
    val entryBeingEdited = mutableStateOf<WaterEntry?>(null)

    /** Names this ViewModel's lifetime: text typed in the dialog is restored only while it lives. */
    val dialogSession: String = java.util.UUID.randomUUID().toString()
}

/**
 * [state] without the logs in [hidden]: their rows are gone and the total is what the others add up
 * to. The total is read apart from the rows, and once a log is really deleted either can answer
 * first, so while a log is hidden the total is always added up from the rows that are left: never
 * taken off twice, and never back at what it was.
 */
internal fun waterWithoutEntries(state: WaterUiState, hidden: Set<Long>): WaterUiState {
    if (hidden.isEmpty()) return state
    val left = state.entries.filterNot { it.id in hidden }
    return state.copy(entries = left, totalIntakeMl = left.sumOf { it.amountMl })
}

/**
 * The water tracker. The scaffold draws the pinned "Water" header with its back arrow, so this
 * screen starts with the date ribbon; [onNavigateBack] stays for the navigation graph.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WaterScreen(
    viewModel: WaterViewModel,
    onNavigateBack: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    // Log times as the phone shows its clock: "21:05" on a 24-hour phone, "9:05 PM" on a 12-hour one
    val context = LocalContext.current
    val is24Hour = remember { DateFormat.is24HourFormat(context) }

    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDay()
        onPauseOrDispose { }
    }

    WriteFailedDialog(viewModel.writes)
    val deleteHaptics = rememberMbHaptics()
    // A quick add is felt once it is saved, as Home's water quick add is
    val addHaptics = rememberMbHaptics()
    // "Water log deleted" with its Undo, and what makes a waiting delete real
    UndoDeleteMessage(viewModel.undoableDelete, "Water log deleted")

    // Adding a custom amount writes a new log, so its dialog is not kept across a rotation: a tap
    // after one could add the amount twice
    var showCustomAmountDialog by remember { mutableStateOf(false) }
    // The edit dialog is kept across a rotation by the ViewModel
    var entryToEdit by viewModel.entryBeingEdited

    // What the page draws: the ViewModel's state, a frame behind. One log coming or going on the
    // day on screen makes the rows fade and slide; another day, and the first one to load, are
    // swapped in one piece with the rows still
    val shown = rememberMbListShown(uiState, settled = WaterUiState::isLoaded, sameList = ::waterListIsTheSame)
    val page = shown.content
    // With animations removed in the system nothing moves: every change shows at once
    val reducedMotion = rememberReducedMotion()
    val rowMotion = mbRowMotionShown(shown.rows, reducedMotion)


    val isImperial = uiState.unitSystem == UnitSystem.IMPERIAL
    val pageIsImperial = page.unitSystem == UnitSystem.IMPERIAL

    // The hero shows the number large and the goal (with its unit) small after it; dashes until
    // the day's figures have arrived
    val hero = waterHeroText(page)

    // The three quick amounts; the chip's "+" icon stands for the "+" of "+250 mL"
    val quickAddList = if (pageIsImperial) {
        listOf(
            "8 oz" to UnitConversions.flOzToMl(8.0),
            "16 oz" to UnitConversions.flOzToMl(16.0),
            "24 oz" to UnitConversions.flOzToMl(24.0)
        )
    } else {
        listOf(
            "250 mL" to 250.0,
            "500 mL" to 500.0,
            "750 mL" to 750.0
        )
    }

    val listState = rememberLazyListState()
    ReportContentScrolled(listState.rememberIsScrolled())

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(horizontal = AppSpacing.screenMargin)
    ) {
        // 1. Date ribbon
        item(key = "ribbon", contentType = "ribbon") {
            TrackerDateRibbon(
                label = AppDates.weekdayAndDay(page.selectedDate),
                onPrevious = { viewModel.onPreviousDay() },
                onNext = { viewModel.onNextDay() },
                modifier = homeRowMotion(rowMotion)
            )
        }

        // 2. Hero: intake against the goal
        item(key = "hero", contentType = "hero") {
            MbPanel(
                modifier = homeRowMotion(rowMotion)
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .semantics(mergeDescendants = true) {},
                contentPadding = PaddingValues(18.dp)
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = hero.total,
                        style = AppTypography.BigStat,
                        color = AppColors.TextPrimary,
                        modifier = Modifier.alignByBaseline()
                    )
                    Text(
                        text = " / ${hero.goal}",
                        style = AppTypography.HeroUnit,
                        color = AppColors.TextSecondary,
                        modifier = Modifier.alignByBaseline()
                    )
                }
                Text(
                    text = hero.share,
                    style = AppTypography.Body2,
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)
                )
                // The shared bar, in the water colour: it moves with no ring, so at a tap's pace
                MbAnimatedBar(
                    fraction = page.progressRatio,
                    brush = SolidColor(AppColors.WaterCyan),
                    height = 8.dp,
                    durationMs = MbMotion.LabelMs
                )
            }
        }

        // 3. Quick add
        item(key = "quickAdd", contentType = "quickAdd") {
            TrackerSection(title = "Quick add", modifier = homeRowMotion(rowMotion)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Nothing before the first answer, which brings the user's units: until then the
                    // chips show metric amounts, and a tap would add one to an imperial user's day
                    quickAddList.forEach { (label, ml) ->
                        QuickAddChip(
                            text = label,
                            icon = Ph.Plus.light,
                            onClickLabel = "Add $label",
                            onClick = { if (waterQuickAddActs(page)) viewModel.addWater(ml, onSaved = { addHaptics.confirm() }) }
                        )
                    }
                    QuickAddChip(
                        text = "Custom",
                        icon = Ph.PencilSimple.light,
                        onClickLabel = "Add a custom amount",
                        onClick = { if (waterQuickAddActs(page)) showCustomAmountDialog = true }
                    )
                }
            }
        }

        // 4. The day's logs: one row a log, each a list item of its own, so a log added or
        // deleted fades in or out and the rows under it slide to their new place
        item(key = "logsTitle", contentType = "logsTitle") {
            // The gap to the first row is the rows' own top padding, as between rows
            TrackerSectionTitle(title = waterLogsTitle(page.entries.size, page.isLoaded), modifier = homeRowMotion(rowMotion), bottomGap = TrackerTitleGap - AppSpacing.rowGap)
        }
        val emptyText = waterLogsEmptyText(page.entries.size, page.isLoaded)
        if (emptyText != null) {
            item(key = "noLogs", contentType = "noLogs") {
                Text(
                    text = emptyText,
                    style = AppTypography.Body2,
                    color = AppColors.TextMuted,
                    modifier = homeRowMotion(rowMotion).padding(top = AppSpacing.rowGap)
                )
            }
        } else {
            itemsIndexed(page.entries, key = { _, entry -> waterLogKey(entry) }, contentType = { _, _ -> "entry" }) { _, entry ->
                val entryTime = AppDates.time(entry.loggedAt.atZone(ZoneId.systemDefault()).toLocalTime(), is24Hour)
                val entryAmountDisplay = if (pageIsImperial) {
                    "${wholeNumber(UnitConversions.mlToFlOz(entry.amountMl))} fl oz"
                } else {
                    "${wholeNumber(entry.amountMl)} mL"
                }

                MbRowTile(
                    title = entryAmountDisplay,
                    subtitle = entryTime,
                    icon = Ph.Drop.light,
                    // Every row the same: a row that becomes first while it slides keeps its height
                    modifier = homeRowMotion(rowMotion).padding(top = AppSpacing.rowGap),
                    trailing = {
                        MbIconButton(
                            icon = Ph.PencilSimple.light,
                            contentDescription = "Edit $entryAmountDisplay at $entryTime",
                            onClick = { entryToEdit = entry },
                            iconSize = 19.dp
                        )
                        MbIconButton(
                            icon = Ph.Trash.light,
                            contentDescription = "Delete $entryAmountDisplay at $entryTime",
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

    // 5. Custom Amount Dialog
    if (showCustomAmountDialog) {
        var inputAmount by remember { mutableStateOf("") }
        var errorMessage by remember { mutableStateOf<String?>(null) }
        // Set while the log saves: the dialog stays open, and a second tap must not add a second log
        var addingWater by remember { mutableStateOf(false) }
        val unitLabel = if (isImperial) "fl oz" else "mL"
        // The Add button and the keyboard's Done both add through this; one add at a time
        val addCustom: () -> Unit = add@{
            if (addingWater) return@add
            val ml = parseWaterInput(inputAmount, isImperial)
            val problem = waterInputError(inputAmount, ml, isImperial)
            if (ml == null || problem != null) {
                errorMessage = problem
                return@add
            }
            addingWater = true
            viewModel.addWater(ml, onSaved = { showCustomAmountDialog = false }, onFailed = { addingWater = false })
        }

        MbDialog(
            onDismiss = { showCustomAmountDialog = false },
            title = "Add custom water amount",
            confirmText = "Add",
            onConfirm = addCustom,
            // Off while a log saves: the dialog stays open, and a second tap must not add a second log
            confirmEnabled = !addingWater
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                // The empty field takes focus as the dialog opens, so the keyboard needs no
                // extra tap. Asked for in here, so it waits for the dialog's own window
                val addFocus = rememberSearchFocus()
                Text(
                    text = "Enter water amount in $unitLabel:",
                    style = AppTypography.Body2,
                    color = AppColors.TextSecondary
                )
                MbTextField(
                    value = inputAmount,
                    onValueChange = {
                        inputAmount = it
                        errorMessage = null
                    },
                    label = "Amount ($unitLabel)",
                    suffix = unitLabel,
                    errorText = errorMessage,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { addCustom() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(addFocus)
                )
            }
        }
    }

    // 6. Edit Entry Dialog
    entryToEdit?.let { entry ->
        val initialAmount = waterPrefillText(entry.amountMl, isImperial)
        var editInput by rememberSaveable(key = "water-edit-${viewModel.dialogSession}-${entry.id}") { mutableStateOf(initialAmount) }
        var editErrorMessage by remember { mutableStateOf<String?>(null) }
        val unitLabel = if (isImperial) "fl oz" else "mL"
        // The Save button and the keyboard's Done both save through this
        val saveEdit: () -> Unit = save@{
            // Saving the dialog unchanged keeps the exact stored amount (BUG-050)
            val ml = waterFromInput(editInput, entry.amountMl, isImperial)
            val problem = waterInputError(editInput, ml, isImperial)
            if (ml == null || problem != null) {
                editErrorMessage = problem
                return@save
            }
            viewModel.updateWaterEntry(entry.copy(amountMl = ml), onSaved = { entryToEdit = null })
        }

        MbDialog(
            onDismiss = { entryToEdit = null },
            title = "Edit water entry",
            confirmText = "Save",
            onConfirm = saveEdit
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                Text(
                    text = "Update amount in $unitLabel:",
                    style = AppTypography.Body2,
                    color = AppColors.TextSecondary
                )
                MbTextField(
                    value = editInput,
                    onValueChange = {
                        editInput = it
                        editErrorMessage = null
                    },
                    label = "Amount ($unitLabel)",
                    suffix = unitLabel,
                    errorText = editErrorMessage,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { saveEdit() }),
                    // No focus of its own: a tap places the caret in the amount it holds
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

/** A titled block of the tracker ("Quick add"), 22 dp below the one above. */
@Composable
private fun TrackerSection(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = modifier.fillMaxWidth().padding(top = AppSpacing.sectionGap)) {
        Text(
            text = title,
            style = AppTypography.Header2,
            color = AppColors.TextPrimary,
            modifier = Modifier
                .padding(bottom = 10.dp)
                .semantics { heading() }
        )
        content()
    }
}

/** The heading of the logs ("Water logs (N)"), 22 dp below the block above; its rows follow as list items. */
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

/** A chip-style button (C4 look): it acts at once, so it is a button, not a selectable chip. */
@Composable
private fun QuickAddChip(text: String, @DrawableRes icon: Int, onClickLabel: String, onClick: () -> Unit) {
    val shape = AppShapes.PillButton
    val touch = rememberMbTouchArea()
    Row(
        modifier = Modifier
            .then(touch.around)
            .mbClickable(onClickLabel = onClickLabel, onClick = onClick)
            .then(touch.drawn)
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(Color.Transparent)
            .border(1.dp, AppColors.ChipBorder, shape)
            .padding(horizontal = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MbIcon(icon = icon, contentDescription = null, size = 16.dp, tint = AppColors.ChipInk)
        Text(text = text, style = AppTypography.Chip, color = AppColors.ChipInk, maxLines = 1)
    }
}

/**
 * Whether the quick-add chips act for [state]: only once the first answer has arrived, which comes
 * with the user's preferences ([WaterUiState.isLoaded] is set only by it). Before that the chips
 * show metric amounts whatever the units, and a tap would add the metric amount to an imperial
 * user's day. They look the same meanwhile: the answer takes a frame or two, and dimmed chips
 * lighting up would be a jump.
 */
internal fun waterQuickAddActs(state: WaterUiState): Boolean = state.isLoaded

/** The space under a tracker's section title, to what follows it. */
private val TrackerTitleGap = 10.dp

/** The hero's three texts: the day's total, its goal with the unit, and the share line. */
internal data class WaterHeroText(val total: String, val goal: String, val share: String)

/**
 * What the hero shows for [state]. Until the day's figures have arrived every number is a dash:
 * the first state holds no intake and the default goal, which would read as "0 of 2500 mL".
 */
internal fun waterHeroText(state: WaterUiState): WaterHeroText {
    if (!state.isLoaded) return WaterHeroText(total = "-", goal = "-", share = "-% of your daily goal")
    val imperial = state.unitSystem == UnitSystem.IMPERIAL
    return WaterHeroText(
        total = waterAmountNumber(state.totalIntakeMl, imperial),
        goal = waterAmountText(state.dailyGoalMl, imperial),
        share = "${state.progressPercentage}% of your daily goal"
    )
}

/** A water amount's number in the user's unit, whole with a thousands separator: "1,250" mL or "42" fl oz. Stats' water uses it too. */
internal fun waterAmountNumber(ml: Double, isImperial: Boolean): String =
    if (isImperial) wholeNumber(UnitConversions.mlToFlOz(ml)) else wholeNumber(ml)

/** The water unit's short name: "fl oz" or "mL". */
internal fun waterUnit(isImperial: Boolean): String = if (isImperial) "fl oz" else "mL"

/** A water amount with its unit: "2,500 mL" or "85 fl oz". */
internal fun waterAmountText(ml: Double, isImperial: Boolean): String = "${waterAmountNumber(ml, isImperial)} ${waterUnit(isImperial)}"

/**
 * Whether [to] is still the list [from] had on screen: the same loaded day. Only then is a change
 * one log coming or going, which the rows show by fading and sliding. Another day and the first
 * day to load swap the whole list, rows still.
 */
internal fun waterListIsTheSame(from: WaterUiState, to: WaterUiState): Boolean =
    from.isLoaded && to.isLoaded && from.selectedDate == to.selectedDate

/** A log's key in the list: its row id, which an edit keeps. */
internal fun waterLogKey(entry: WaterEntry): String = "entry-${entry.id}"

/** The logs heading: with the count once the day has loaded, and without a "(0)" before that. */
internal fun waterLogsTitle(count: Int, loaded: Boolean): String = if (loaded) "Water logs ($count)" else "Water logs"

/** The line shown in place of the logs: only for a loaded day with none, never while the day is still loading. */
internal fun waterLogsEmptyText(count: Int, loaded: Boolean): String? =
    if (loaded && count == 0) "No water logged for this date. Use quick add above to log water." else null

/**
 * A water amount for an editable field. Metric shows the exact stored mL; imperial shows fl oz to
 * 2 decimals ("8.45" for 250 mL), as more digits only add noise (BUG-050).
 */
internal fun waterPrefillText(ml: Double, isImperial: Boolean): String =
    if (isImperial) {
        formatQuantityForInput(kotlin.math.round(UnitConversions.mlToFlOz(ml) * 100.0) / 100.0)
    } else {
        formatQuantityForInput(ml)
    }

/**
 * A typed water amount in mL, accepting "8,5" as well as "8.5"; null when it is not a number.
 * "1,500" mL is refused: it means 1500, and reading the comma as a decimal mark would log 1.5 mL.
 */
internal fun parseWaterInput(text: String, isImperial: Boolean): Double? =
    if (!isImperial && hasThousandsSeparator(text)) {
        null
    } else {
        parseDecimalInput(text)?.let { if (isImperial) UnitConversions.flOzToMl(it) else it }
    }

/**
 * [parseWaterInput], except that the pre-filled amount keeps the exact stored millilitres. The
 * same number typed again ("8,45" for "8.45") counts as unchanged.
 */
internal fun waterFromInput(text: String, prefillMl: Double?, isImperial: Boolean): Double? =
    if (prefillMl != null && isWaterPrefill(text, prefillMl, isImperial)) prefillMl else parseWaterInput(text, isImperial)

/** True when [text] is the pre-filled amount, left as shown or typed again. */
private fun isWaterPrefill(text: String, prefillMl: Double, isImperial: Boolean): Boolean {
    val typed = parseDecimalInput(text) ?: return false
    return typed == parseDecimalInput(waterPrefillText(prefillMl, isImperial))
}

/**
 * Why a typed water amount cannot be saved, or null when [ml] can be. The separator message only
 * explains a refused amount: an unchanged pre-fill such as "236.588" mL is kept as it is.
 */
internal fun waterInputError(text: String, ml: Double?, isImperial: Boolean): String? = when {
    ml == null && !isImperial && hasThousandsSeparator(text) -> "Leave out the thousands separator"
    ml == null || ml <= 0.0 -> "Enter a number above 0"
    ml > WATER_MAX_ML -> waterMaxText(isImperial)
    else -> null
}

/** The most water one log takes, in millilitres. */
private const val WATER_MAX_ML = 10000.0

/**
 * The limit in the user's unit: "Enter 10,000 mL or less", or "Enter 338.1 fl oz or less" (the
 * fl oz rounded down, so the amount it names is one the field takes).
 */
internal fun waterMaxText(isImperial: Boolean): String =
    if (isImperial) {
        "Enter ${String.format(Locale.US, "%.1f", floor(UnitConversions.mlToFlOz(WATER_MAX_ML) * 10.0) / 10.0)} fl oz or less"
    } else {
        "Enter ${wholeNumber(WATER_MAX_ML)} mL or less"
    }
