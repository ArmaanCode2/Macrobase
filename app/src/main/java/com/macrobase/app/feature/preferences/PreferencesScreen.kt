package com.macrobase.app.feature.preferences

import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.time.Clock
import com.macrobase.app.domain.usecase.GetWeightHistoryUseCase
import com.macrobase.app.domain.usecase.GetIntakeDaysUseCase
import com.macrobase.app.core.util.DeviceClock
import java.time.LocalDate
import kotlinx.coroutines.flow.map
import com.macrobase.app.domain.model.lastBackupText
import com.macrobase.app.core.util.wholeNumber
import androidx.compose.foundation.layout.BoxWithConstraints
import com.macrobase.app.core.navigation.ReportPinnedBottomBar
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.config.RankScoringConfig
import com.macrobase.app.core.designsystem.AppBrushes
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Dimensions
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.components.MbChipRow
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbRowTile
import com.macrobase.app.core.designsystem.components.MbTextField
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.designsystem.components.mbSelectable
import com.macrobase.app.core.navigation.LocalDockInset
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.core.util.briefErrorText
import com.macrobase.app.core.util.formatDecimalInput
import com.macrobase.app.core.util.hasThousandsSeparator
import com.macrobase.app.core.util.parseDecimalInput
import com.macrobase.app.domain.model.FitnessGoal
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.GoalStrategyHelper
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.CancelScheduledGoalUseCase
import com.macrobase.app.domain.usecase.GetGoalsUseCase
import com.macrobase.app.domain.usecase.UpdateGoalsUseCase
import com.macrobase.app.feature.widget.WidgetPinHelper
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A numeric field of the preferences form. */
enum class PreferenceField { HEIGHT, WEIGHT, TARGET_WEIGHT, WATER, MAINTENANCE, CALORIES, CARBS, PROTEIN, FAT }

/**
 * A choice on the form that is not a number. The stored time zone is not one: Profile does not show
 * it, and a save keeps it as stored (it still goes into backups and comes back from them).
 */
enum class ProfileField { FIRST_NAME, LAST_NAME, UNIT_SYSTEM, STRATEGY }

/** A number exactly as the user typed it, and the unit system it was typed in. */
data class TypedNumber(val text: String, val unit: UnitSystem)

/**
 * The preferences form. Fields the user edited ([typed], [profileEdited]) keep exactly what was
 * typed (BUG-028/029). Every other field shows the stored value and follows it when it changes,
 * for example after a backup restore.
 */
data class PreferencesFormState(
    val isLoaded: Boolean = false,
    val firstName: String = "",
    val lastName: String = "",
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    /** What each numeric field shows. */
    val text: Map<PreferenceField, String> = emptyMap(),
    val typed: Map<PreferenceField, TypedNumber> = emptyMap(),
    val profileEdited: Set<ProfileField> = emptySet(),
    val selectedGoal: FitnessGoal = FitnessGoal.MAINTAINING,
    /** A strategy was picked by hand, so weight edits no longer change it. */
    val isManuallyOverridden: Boolean = false,
    /** The strategy follows the typed weights (after "Auto-match", or a weight edit before goals were ever saved). */
    val followsWeights: Boolean = false,
    val isSaving: Boolean = false,
    val saveError: String? = null,
    val showSavedMessage: Boolean = false,
    /** Why "Cancel this change" did nothing, shown by the strategy card. */
    val cancelMessage: String? = null
) {
    fun text(field: PreferenceField): String = text[field].orEmpty()
}

/** One field's value in metric units (null when blank), or why it cannot be saved. */
data class FieldCheck(val value: Double?, val error: String?)

/** What the form would save. */
class PreferencesCheck(private val fields: Map<PreferenceField, FieldCheck>, val goal: Goal) {
    fun value(field: PreferenceField): Double? = fields[field]?.value
    fun error(field: PreferenceField): String? = fields[field]?.error
    val isMacroSumValid: Boolean get() = goal.isValidPercentageSum
    val isValid: Boolean get() = isMacroSumValid && fields.values.all { it.error == null }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PreferencesViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val getGoalsUseCase: GetGoalsUseCase,
    private val updateGoalsUseCase: UpdateGoalsUseCase,
    private val cancelScheduledGoalUseCase: CancelScheduledGoalUseCase,
    private val getIntakeDaysUseCase: GetIntakeDaysUseCase? = null,
    private val getWeightHistoryUseCase: GetWeightHistoryUseCase? = null,
    private val clock: Clock = DeviceClock
) : ViewModel() {

    /** Live goals, for the pending-change banner. */
    val goals: StateFlow<Goal> = getGoalsUseCase()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Goal())

    /** The saved name, for the profile card; the form keeps what is being typed. */
    val savedPreferences: StateFlow<UserPreferences> = preferencesRepository.observePreferences()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    /** The day of the last backup in a one-item list, so "never" (a null) differs from "not read yet" (no item). */
    val lastBackupDay: StateFlow<List<LocalDate?>> = preferencesRepository.observeLastBackupDay().map { listOf(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val estimateDay = MutableStateFlow(LocalDate.now(clock))

    /** The screen is shown again: the estimate's 28 days end yesterday, whatever day it is now. */
    fun refreshDay() {
        estimateDay.value = LocalDate.now(clock)
    }

    /** What the user's own days say about their maintenance ([maintenanceEstimate]); null until they have been read. */
    val maintenanceEstimate: StateFlow<MaintenanceEstimate?> = estimateDay.flatMapLatest { today ->
        val intake = getIntakeDaysUseCase?.invoke(today.minusDays(MAINTENANCE_WINDOW_DAYS), today.minusDays(1)) ?: return@flatMapLatest flowOf(null)
        val weighIns = getWeightHistoryUseCase?.invoke(maintenanceWeighInsFrom(today), today) ?: return@flatMapLatest flowOf(null)
        combine(intake, weighIns) { days, history ->
            maintenanceEstimate(days, history, today)
        }
    }.catch { e ->
        // Without it Profile works as before
        android.util.Log.w("PreferencesViewModel", "The maintenance estimate could not be worked out: ${e.message}")
        emit(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** "Use this": the estimate goes into the field as if it was typed. Only Save stores it, from tomorrow. */
    fun useMaintenanceEstimate(kcal: Int) = onFieldChanged(PreferenceField.MAINTENANCE, kcal.toString())

    private val _form = MutableStateFlow(PreferencesFormState())
    val form: StateFlow<PreferencesFormState> = _form.asStateFlow()

    // The stored values the untouched fields show
    private var storedPrefs = UserPreferences()
    private var storedGoals = Goal()

    // The active maintenance the form put in when the user went back to the active strategy
    private var filledMaintenance: TypedNumber? = null

    // Nothing was ever saved, so no strategy was chosen and a weight edit may pick one
    private var goalsNeverSaved = false

    init {
        viewModelScope.launch {
            combine(preferencesRepository.observePreferences(), getGoalsUseCase()) { prefs, goals -> prefs to goals }
                .collect { (prefs, goals) ->
                    goalsNeverSaved = !getGoalsUseCase.hasSaved()
                    refresh(prefs, goals)
                }
        }
    }

    /**
     * The stored values changed: first load, a save, a restore or another screen. Untouched fields
     * follow them; edited ones keep what the user typed (BUG-029).
     */
    private fun refresh(prefs: UserPreferences, goals: Goal) {
        storedPrefs = prefs
        storedGoals = goals
        _form.update { form ->
            val edited = form.profileEdited
            render(
                form.copy(
                    isLoaded = true,
                    firstName = if (ProfileField.FIRST_NAME in edited) form.firstName else prefs.firstName,
                    lastName = if (ProfileField.LAST_NAME in edited) form.lastName else prefs.lastName,
                    unitSystem = if (ProfileField.UNIT_SYSTEM in edited) form.unitSystem else prefs.unitSystem,
                    // A change waiting for tomorrow is the user's own choice, so weight edits keep it
                    isManuallyOverridden = if (form.isLoaded) form.isManuallyOverridden else goals.scheduledFitnessGoal != null
                )
            )
        }
    }

    /** Recomputes what the numeric fields and the strategy show. */
    private fun render(form: PreferencesFormState): PreferencesFormState {
        val unit = form.unitSystem
        val withText = form.copy(
            text = PreferenceField.entries.associateWith { field ->
                form.typed[field]?.let { shownTyped(field, it, unit) } ?: storedText(field, unit)
            }
        )
        val selected = when {
            autoMatches(form, storedGoals) -> autoDetected(withText)
            ProfileField.STRATEGY in form.profileEdited -> form.selectedGoal
            // A change waiting for tomorrow is what the user last chose, so the form shows it (BUG-031)
            else -> storedGoals.scheduledFitnessGoal ?: storedGoals.fitnessGoal
        }
        return withText.copy(selectedGoal = selected)
    }

    /**
     * Whether the strategy follows the typed weights. A weight edit alone never replaces a change
     * waiting for tomorrow; only a strategy the user chose does (BUG-031). With a weight missing
     * there is nothing to match, which never means Maintaining (BUG-007).
     */
    private fun autoMatches(form: PreferencesFormState, goals: Goal): Boolean =
        form.followsWeights && (ProfileField.STRATEGY in form.profileEdited || goals.scheduledFitnessGoal == null) &&
            check(form).let { it.value(PreferenceField.WEIGHT) != null && it.value(PreferenceField.TARGET_WEIGHT) != null }

    private fun autoDetected(form: PreferencesFormState): FitnessGoal {
        val check = check(form)
        return GoalStrategyHelper.autoDetectStrategy(check.value(PreferenceField.WEIGHT), check.value(PreferenceField.TARGET_WEIGHT))
    }

    private fun storedValue(field: PreferenceField): Double? = when (field) {
        PreferenceField.HEIGHT -> storedPrefs.heightCm
        PreferenceField.WEIGHT -> storedPrefs.currentWeightKg
        PreferenceField.TARGET_WEIGHT -> storedPrefs.targetWeightKg
        PreferenceField.WATER -> storedPrefs.dailyWaterGoalMl
        PreferenceField.MAINTENANCE -> storedGoals.scheduledMaintenanceCalories ?: storedGoals.maintenanceCalories
        PreferenceField.CALORIES -> storedGoals.dailyCalorieGoal
        PreferenceField.CARBS -> storedGoals.carbPercentage
        PreferenceField.PROTEIN -> storedGoals.proteinPercentage
        PreferenceField.FAT -> storedGoals.fatPercentage
    }

    private fun storedText(field: PreferenceField, unit: UnitSystem): String =
        storedValue(field)?.let { formatForField(field, toDisplay(field, it, unit), unit) }.orEmpty()

    /**
     * A typed number shown in [unit]. In the unit it was typed in it is the exact text, so switching
     * back and forth never changes it; in the other unit it is converted from that text.
     */
    private fun shownTyped(field: PreferenceField, typed: TypedNumber, unit: UnitSystem): String {
        if (typed.unit == unit || field !in UNIT_FIELDS) return typed.text
        val metric = parseDecimalInput(typed.text)?.let { fromDisplay(field, it, typed.unit) } ?: return typed.text
        return formatForField(field, toDisplay(field, metric, unit), unit)
    }

    fun onFirstNameChanged(text: String) =
        updateForm { it.copy(firstName = text, profileEdited = it.profileEdited + ProfileField.FIRST_NAME) }

    fun onLastNameChanged(text: String) =
        updateForm { it.copy(lastName = text, profileEdited = it.profileEdited + ProfileField.LAST_NAME) }

    fun onFieldChanged(field: PreferenceField, text: String) = updateForm { form ->
        // Recording a weight never replaces a strategy in force: a wrong one goes into the goal
        // history and costs rank. The contradiction notice offers "Auto-match" instead (BUG-007)
        val weightEdit = field == PreferenceField.WEIGHT || field == PreferenceField.TARGET_WEIGHT
        render(
            form.copy(
                typed = form.typed + (field to TypedNumber(text, form.unitSystem)),
                followsWeights = form.followsWeights || (weightEdit && !form.isManuallyOverridden && goalsNeverSaved)
            )
        )
    }

    /** Edited numbers keep their typed value; the rest show their stored value in the new unit (BUG-029). */
    fun onUnitSystemChanged(unit: UnitSystem) = updateForm { form ->
        if (form.unitSystem == unit) form
        else render(form.copy(unitSystem = unit, profileEdited = form.profileEdited + ProfileField.UNIT_SYSTEM))
    }

    fun onStrategySelected(goal: FitnessGoal) = updateForm { form ->
        render(
            form.copy(
                selectedGoal = goal,
                typed = withMaintenanceFor(goal, form),
                isManuallyOverridden = true,
                followsWeights = false,
                profileEdited = form.profileEdited + ProfileField.STRATEGY
            )
        )
    }

    /** "Auto-match" is a choice too, so a save after it may drop a pending change (BUG-031). */
    fun onAutoMatchStrategy() = updateForm { form ->
        val matched = render(
            form.copy(isManuallyOverridden = false, followsWeights = true, profileEdited = form.profileEdited + ProfileField.STRATEGY)
        )
        render(matched.copy(typed = withMaintenanceFor(matched.selectedGoal, matched)))
    }

    /**
     * While a change waits for tomorrow the maintenance field shows the pending maintenance. Going
     * back to the strategy in force means going back to its maintenance too; leaving it again
     * undoes that, unless the user typed over it.
     */
    private fun withMaintenanceFor(goal: FitnessGoal, form: PreferencesFormState): Map<PreferenceField, TypedNumber> {
        val typed = form.typed[PreferenceField.MAINTENANCE]
        val pending = storedGoals.scheduledFitnessGoal != null
        return when {
            pending && goal == storedGoals.fitnessGoal && typed == null -> {
                val filled = TypedNumber(formatPlain(storedGoals.maintenanceCalories), form.unitSystem)
                filledMaintenance = filled
                form.typed + (PreferenceField.MAINTENANCE to filled)
            }
            typed != null && typed == filledMaintenance && goal != storedGoals.fitnessGoal -> {
                filledMaintenance = null
                form.typed - PreferenceField.MAINTENANCE
            }
            else -> form.typed
        }
    }

    private fun updateForm(change: (PreferencesFormState) -> PreferencesFormState) {
        _form.update { change(it).copy(showSavedMessage = false, saveError = null, cancelMessage = null) }
    }

    /** Every field's value in metric units, or its error, for [form]. */
    fun check(form: PreferencesFormState = _form.value): PreferencesCheck {
        val unit = form.unitSystem
        val fields = PreferenceField.entries.associateWith { field ->
            val typed = form.typed[field]
            if (typed != null) checkTyped(field, typed, unit) else checkStored(field, unit)
        }
        val goal = Goal(
            dailyCalorieGoal = fields.getValue(PreferenceField.CALORIES).value ?: 0.0,
            carbPercentage = fields.getValue(PreferenceField.CARBS).value ?: 0.0,
            proteinPercentage = fields.getValue(PreferenceField.PROTEIN).value ?: 0.0,
            fatPercentage = fields.getValue(PreferenceField.FAT).value ?: 0.0,
            fitnessGoal = form.selectedGoal,
            maintenanceCalories = fields.getValue(PreferenceField.MAINTENANCE).value ?: 0.0
        )
        return PreferencesCheck(fields, goal)
    }

    private fun checkStored(field: PreferenceField, unit: UnitSystem): FieldCheck {
        val value = storedValue(field)
        return FieldCheck(value, if (value == null) blankError(field, unit) else rangeError(field, value, unit))
    }

    /** Parsed in the unit it was typed in, so a unit switch never changes the value. */
    private fun checkTyped(field: PreferenceField, typed: TypedNumber, unit: UnitSystem): FieldCheck {
        val text = typed.text.trim()
        if (text.isEmpty()) return FieldCheck(null, blankError(field, unit))
        // "2,000" or "2.000" is a thousands separator, not 2: refuse it rather than save 2 kcal.
        // Fluid ounces can have decimals, so only millilitres are checked for water
        val wholeNumbers = field in SEPARATOR_FIELDS && !(field == PreferenceField.WATER && typed.unit == UnitSystem.IMPERIAL)
        if (wholeNumbers && hasThousandsSeparator(text)) {
            return FieldCheck(null, "Leave out the thousands separator")
        }
        val number = parseDecimalInput(text) ?: return FieldCheck(null, "Enter a number")
        val metric = fromDisplay(field, number, typed.unit)
        return FieldCheck(metric, rangeError(field, metric, unit))
    }

    /** Height and the two weights may be left blank; everything else is required. */
    private fun blankError(field: PreferenceField, unit: UnitSystem): String? = when (field) {
        PreferenceField.HEIGHT, PreferenceField.WEIGHT, PreferenceField.TARGET_WEIGHT -> null
        else -> rangeMessage(field, unit) ?: "Required"
    }

    private fun rangeError(field: PreferenceField, metric: Double, unit: UnitSystem): String? {
        val range = RANGES[field]
        return when {
            range != null -> if (metric < range.start || metric > range.endInclusive) rangeMessage(field, unit) else null
            field == PreferenceField.MAINTENANCE || field == PreferenceField.CALORIES ->
                if (metric > 0.0) null else "Enter an amount above 0"
            else -> if (metric >= 0.0) null else "Cannot be negative"
        }
    }

    private fun rangeMessage(field: PreferenceField, unit: UnitSystem): String? {
        val range = RANGES[field] ?: return null
        val low = formatLimit(toDisplay(field, range.start, unit))
        val high = formatLimit(toDisplay(field, range.endInclusive, unit))
        return "Enter $low to $high ${unitLabel(field, unit)}"
    }

    fun save() {
        val form = _form.value
        if (form.isSaving || !form.isLoaded) return
        val check = check(form)
        if (!check.isValid) {
            _form.update { it.copy(saveError = "Fix the highlighted fields first.") }
            return
        }
        _form.update { it.copy(isSaving = true, saveError = null, showSavedMessage = false) }
        viewModelScope.launch {
            try {
                // Fields the user did not touch keep the latest stored value, so nothing drifts
                // through a unit conversion and nothing changed elsewhere is overwritten (BUG-050).
                // Nor does a field typed back to the text shown for its stored value: "Unsaved
                // changes" does not count it, so a save must not write it (72.46 kg shows "72.5")
                val currentPrefs = preferencesRepository.getPreferences()
                val currentGoals = getGoalsUseCase().first()
                fun value(field: PreferenceField, latest: Double?): Double? =
                    if (isTypedChange(form, field)) check.value(field) else latest
                fun edited(field: ProfileField) = field in form.profileEdited
                // A strategy the user did not choose stays whatever is stored now
                val choseStrategy = edited(ProfileField.STRATEGY) || autoMatches(form, currentGoals)
                val goal = Goal(
                    dailyCalorieGoal = value(PreferenceField.CALORIES, currentGoals.dailyCalorieGoal) ?: currentGoals.dailyCalorieGoal,
                    carbPercentage = value(PreferenceField.CARBS, currentGoals.carbPercentage) ?: currentGoals.carbPercentage,
                    proteinPercentage = value(PreferenceField.PROTEIN, currentGoals.proteinPercentage) ?: currentGoals.proteinPercentage,
                    fatPercentage = value(PreferenceField.FAT, currentGoals.fatPercentage) ?: currentGoals.fatPercentage,
                    fitnessGoal = if (choseStrategy) form.selectedGoal else currentGoals.scheduledFitnessGoal ?: currentGoals.fitnessGoal,
                    maintenanceCalories = value(
                        PreferenceField.MAINTENANCE,
                        currentGoals.scheduledMaintenanceCalories ?: currentGoals.maintenanceCalories
                    ) ?: currentGoals.maintenanceCalories
                )
                // Choosing the strategy in force again, with its maintenance, while a change waits
                // for tomorrow means the user changed their mind: drop the change (BUG-031). So does
                // typing the maintenance in force, or "Use this" when the estimate is that number.
                // Only what the user picked or typed does this, never a weight edit
                val choseMaintenance = isTypedChange(form, PreferenceField.MAINTENANCE)
                if ((edited(ProfileField.STRATEGY) || choseMaintenance) && currentGoals.scheduledFitnessGoal != null &&
                    goal.fitnessGoal == currentGoals.fitnessGoal && goal.maintenanceCalories == currentGoals.maintenanceCalories
                ) {
                    cancelScheduledGoalUseCase()
                }
                // Goals first: a goal the use case rejects leaves the profile unsaved too (BUG-026)
                updateGoalsUseCase(goal).getOrThrow()
                val prefs = currentPrefs.copy(
                    firstName = if (edited(ProfileField.FIRST_NAME)) form.firstName.trim() else currentPrefs.firstName,
                    lastName = if (edited(ProfileField.LAST_NAME)) form.lastName.trim() else currentPrefs.lastName,
                    unitSystem = if (edited(ProfileField.UNIT_SYSTEM)) form.unitSystem else currentPrefs.unitSystem,
                    heightCm = value(PreferenceField.HEIGHT, currentPrefs.heightCm),
                    currentWeightKg = value(PreferenceField.WEIGHT, currentPrefs.currentWeightKg),
                    targetWeightKg = value(PreferenceField.TARGET_WEIGHT, currentPrefs.targetWeightKg),
                    dailyWaterGoalMl = value(PreferenceField.WATER, currentPrefs.dailyWaterGoalMl) ?: currentPrefs.dailyWaterGoalMl
                )
                preferencesRepository.updatePreferences(prefs)
                storedPrefs = prefs
                storedGoals = getGoalsUseCase().first()
                _form.update { now ->
                    // Saved fields now show what is stored; anything typed while saving stays edited
                    val typed = now.typed.filter { (field, typed) -> form.typed[field] != typed }
                    val profileEdited = now.profileEdited.filterTo(mutableSetOf()) { changedSince(it, now, form) }
                    val weightTyped = PreferenceField.WEIGHT in typed || PreferenceField.TARGET_WEIGHT in typed
                    if (PreferenceField.MAINTENANCE !in typed) filledMaintenance = null
                    render(
                        now.copy(
                            typed = typed,
                            profileEdited = profileEdited,
                            // Once saved, the strategy follows what is stored again
                            followsWeights = now.followsWeights && (weightTyped || ProfileField.STRATEGY in profileEdited),
                            isSaving = false,
                            showSavedMessage = true
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(isSaving = false, saveError = briefErrorText(e, "Could not save your changes.")) }
            }
        }
    }

    /**
     * True when [form] holds something that differs from what is stored, so a save would change
     * it. A field typed back to its stored value is no longer a change, though the form still
     * counts it as edited: a number is compared by its value ("72.0" is 72), a name as it would
     * be saved, and the strategy with the one the form shows when nothing was picked.
     */
    fun hasPendingChanges(form: PreferencesFormState = _form.value): Boolean {
        if (!form.isLoaded) return false
        val numberChanged = form.typed.keys.any { field -> isTypedChange(form, field) }
        val profileChanged = form.profileEdited.any { field ->
            when (field) {
                ProfileField.FIRST_NAME -> form.firstName.trim() != storedPrefs.firstName
                ProfileField.LAST_NAME -> form.lastName.trim() != storedPrefs.lastName
                ProfileField.UNIT_SYSTEM -> form.unitSystem != storedPrefs.unitSystem
                ProfileField.STRATEGY -> false
            }
        }
        // A strategy picked by hand or matched to the weights is what a save would store
        val choseStrategy = ProfileField.STRATEGY in form.profileEdited || autoMatches(form, storedGoals)
        val strategyChanged = choseStrategy && form.selectedGoal != (storedGoals.scheduledFitnessGoal ?: storedGoals.fitnessGoal)
        return numberChanged || profileChanged || strategyChanged
    }

    /**
     * Whether [field] holds a typed number that differs from the text shown for its stored value:
     * what "Unsaved changes" counts ([hasPendingChanges]) and what a save writes ([save]). A field
     * typed back to that text ("72.5" for a stored 72.46 kg) is neither, so the stored value stays.
     */
    private fun isTypedChange(form: PreferencesFormState, field: PreferenceField): Boolean {
        val typed = form.typed[field] ?: return false
        val unit = form.unitSystem
        return !sameNumberText(shownTyped(field, typed, unit), storedText(field, unit))
    }

    /** Whether two field texts are the same number, or the same text when either is not a number. */
    private fun sameNumberText(shown: String, stored: String): Boolean {
        val a = shown.trim()
        val b = stored.trim()
        if (a == b) return true
        val x = parseDecimalInput(a) ?: return false
        val y = parseDecimalInput(b) ?: return false
        return x == y
    }

    private fun changedSince(field: ProfileField, now: PreferencesFormState, saved: PreferencesFormState) = when (field) {
        ProfileField.FIRST_NAME -> now.firstName != saved.firstName
        ProfileField.LAST_NAME -> now.lastName != saved.lastName
        ProfileField.UNIT_SYSTEM -> now.unitSystem != saved.unitSystem
        ProfileField.STRATEGY -> now.selectedGoal != saved.selectedGoal
    }

    /** Keeps the current strategy by dropping the change scheduled for tomorrow (BUG-031). */
    fun cancelScheduledChange() {
        if (_form.value.isSaving) return
        viewModelScope.launch {
            try {
                val dropped = cancelScheduledGoalUseCase()
                storedGoals = getGoalsUseCase().first()
                _form.update { form ->
                    // The maintenance the form filled in goes; one the user typed stays
                    val filled = form.typed[PreferenceField.MAINTENANCE]?.takeIf { it == filledMaintenance }
                    filledMaintenance = null
                    render(
                        form.copy(
                            typed = if (filled != null) form.typed - PreferenceField.MAINTENANCE else form.typed,
                            profileEdited = form.profileEdited - ProfileField.STRATEGY,
                            isManuallyOverridden = false,
                            followsWeights = false
                        )
                    ).copy(
                        cancelMessage = if (dropped) null else "That change has already started, so there is nothing to cancel.",
                        showSavedMessage = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(cancelMessage = briefErrorText(e, "Could not cancel the change.")) }
            }
        }
    }

    companion object {
        /** Fields whose number depends on the unit system. */
        private val UNIT_FIELDS = setOf(
            PreferenceField.HEIGHT, PreferenceField.WEIGHT, PreferenceField.TARGET_WEIGHT, PreferenceField.WATER
        )

        /** Large whole numbers people may type with a thousands separator. */
        private val SEPARATOR_FIELDS = setOf(PreferenceField.MAINTENANCE, PreferenceField.CALORIES, PreferenceField.WATER)

        /** Metric limits (owner decision D5): kg, cm and mL. */
        private val RANGES = mapOf(
            PreferenceField.WEIGHT to 20.0..500.0,
            PreferenceField.TARGET_WEIGHT to 20.0..500.0,
            PreferenceField.HEIGHT to 50.0..250.0,
            PreferenceField.WATER to 250.0..10_000.0
        )

        fun unitLabel(field: PreferenceField, unit: UnitSystem): String {
            val imperial = unit == UnitSystem.IMPERIAL
            return when (field) {
                PreferenceField.WEIGHT, PreferenceField.TARGET_WEIGHT -> if (imperial) "lb" else "kg"
                PreferenceField.HEIGHT -> if (imperial) "in" else "cm"
                PreferenceField.WATER -> if (imperial) "fl oz" else "mL"
                PreferenceField.MAINTENANCE, PreferenceField.CALORIES -> "kcal"
                PreferenceField.CARBS, PreferenceField.PROTEIN, PreferenceField.FAT -> "%"
            }
        }

        /** Up to two decimals without trailing zeros: 30.4, 33.33, 2000. */
        fun formatPlain(value: Double): String =
            BigDecimal(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

        private fun toDisplay(field: PreferenceField, metric: Double, unit: UnitSystem): Double {
            if (unit != UnitSystem.IMPERIAL) return metric
            return when (field) {
                PreferenceField.WEIGHT, PreferenceField.TARGET_WEIGHT -> UnitConversions.kgToLbs(metric)
                PreferenceField.HEIGHT -> UnitConversions.cmToInches(metric)
                PreferenceField.WATER -> UnitConversions.mlToFlOz(metric)
                else -> metric
            }
        }

        private fun fromDisplay(field: PreferenceField, shown: Double, unit: UnitSystem): Double {
            if (unit != UnitSystem.IMPERIAL) return shown
            return when (field) {
                PreferenceField.WEIGHT, PreferenceField.TARGET_WEIGHT -> UnitConversions.lbsToKg(shown)
                PreferenceField.HEIGHT -> UnitConversions.inchesToCm(shown)
                PreferenceField.WATER -> UnitConversions.flOzToMl(shown)
                else -> shown
            }
        }

        /** Weight, height and fluid ounces to 0.1; millilitres, kcal and percentages as stored. */
        private fun formatForField(field: PreferenceField, value: Double, unit: UnitSystem): String = when (field) {
            PreferenceField.WEIGHT, PreferenceField.TARGET_WEIGHT, PreferenceField.HEIGHT -> formatDecimalInput(value, 1)
            PreferenceField.WATER -> if (unit == UnitSystem.IMPERIAL) formatDecimalInput(value, 1) else formatPlain(value)
            else -> formatPlain(value)
        }

        private fun formatLimit(value: Double): String =
            if (abs(value - value.roundToInt()) < 0.05) value.roundToInt().toString() else formatDecimalInput(value, 1)
    }
}

private fun formatKcal(value: Double): String = wholeNumber(value)

/** What the rank rewards for [strategy], with the zone in kcal once [maintenance] is known. */
internal fun strategyRankHint(strategy: FitnessGoal, maintenance: Double?): String {
    val (zoneRule, lossRule) = when (strategy) {
        FitnessGoal.CUTTING -> "10\u201325% below maintenance" to "Eating within 5% of maintenance, or above it, loses RR."
        FitnessGoal.BULKING -> "10\u201320% above maintenance" to "Eating within 5% of maintenance, or below it, loses RR."
        FitnessGoal.MAINTAINING -> "within 5% of maintenance" to "Eating more than 10% away from maintenance loses RR."
    }
    if (maintenance == null || maintenance <= 0.0) return "Rank calorie zone: $zoneRule. $lossRule"
    val zone = RankScoringConfig.calorieZone(strategy, maintenance)
    return "Rank calorie zone: ${formatKcal(zone.start)} \u2013 ${formatKcal(zone.endInclusive)} kcal ($zoneRule). $lossRule"
}

/** Credit this close to full counts as full: the zone's edges are shown rounded to whole kcal. */
private const val FULL_CREDIT_TOLERANCE = 0.01

/** A warning when days eaten exactly to [calorieTarget] would not get the rank's full calorie credit. */
internal fun calorieTargetWarning(strategy: FitnessGoal, maintenance: Double?, calorieTarget: Double?): String? {
    if (maintenance == null || maintenance <= 0.0 || calorieTarget == null || calorieTarget <= 0.0) return null
    val credit = RankScoringConfig.calorieCredit(strategy, calorieTarget, maintenance)
    return when {
        credit >= 1.0 - FULL_CREDIT_TOLERANCE -> null
        credit <= 0.0 -> "Your daily calorie target (${formatKcal(calorieTarget)} kcal) is not in this zone: days eaten to it lose RR."
        else -> "Your daily calorie target (${formatKcal(calorieTarget)} kcal) is at the edge of this zone: days eaten to it earn less RR."
    }
}

/**
 * A new strategy or maintenance starts tomorrow, but a new calorie target applies at once, so today
 * is still rated with [todayStrategy] and [todayMaintenance]. A warning when eating [calorieTarget]
 * today would lose RR because of that.
 */
internal fun todayStrategyWarning(
    todayStrategy: FitnessGoal,
    todayMaintenance: Double,
    newStrategy: FitnessGoal,
    newMaintenance: Double?,
    calorieTarget: Double?
): String? {
    if (calorieTarget == null || calorieTarget <= 0.0 || todayMaintenance <= 0.0) return null
    if (newStrategy == todayStrategy && (newMaintenance == null || newMaintenance == todayMaintenance)) return null
    val credit = RankScoringConfig.calorieCredit(todayStrategy, calorieTarget, todayMaintenance)
    if (credit >= 1.0 - FULL_CREDIT_TOLERANCE) return null
    val zone = RankScoringConfig.calorieZone(todayStrategy, todayMaintenance)
    return "Today is still rated as ${todayStrategy.displayName} (zone ${formatKcal(zone.start)} \u2013 " +
        "${formatKcal(zone.endInclusive)} kcal), so eating ${formatKcal(calorieTarget)} kcal today " +
        "${if (credit <= 0.0) "loses" else "earns less"} RR. The change starts tomorrow."
}

/** "Cutting \u2022 2,100 kcal a day": the profile card's line, from the saved goals. */
internal fun profileStrategyLine(goal: Goal): String =
    "${goal.fitnessGoal.displayName} \u2022 ${formatKcal(goal.dailyCalorieGoal)} kcal a day"

/**
 * The line under the next-day notice for a strategy change that waits for tomorrow: "Pending:
 * Switching to Cutting (2,400 kcal) starting tomorrow." With no maintenance stored for it, the
 * line leaves the number out rather than print "null kcal".
 */
internal fun pendingStrategyText(strategy: String, maintenanceCalories: Double?): String {
    val kcal = maintenanceCalories?.let { " (${formatKcal(it)} kcal)" }.orEmpty()
    return "Pending: Switching to $strategy$kcal starting tomorrow."
}

/** The profile card's name; "Your profile" before a name is saved. */
internal fun profileDisplayName(firstName: String, lastName: String): String =
    listOf(firstName.trim(), lastName.trim()).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { "Your profile" }

@Composable
fun PreferencesScreen(
    viewModel: PreferencesViewModel,
    onNavigateToImportExport: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenWeight: () -> Unit = {},
    onOpenWater: () -> Unit = {},
    onOpenRank: () -> Unit = {}
) {
    val goals by viewModel.goals.collectAsState()
    val savedPreferences by viewModel.savedPreferences.collectAsState()
    val lastBackupDay by viewModel.lastBackupDay.collectAsState()
    val form by viewModel.form.collectAsState()
    val check = remember(form) { viewModel.check(form) }
    val context = LocalContext.current

    val unit = form.unitSystem
    val currentKg = check.value(PreferenceField.WEIGHT)
    val targetKg = check.value(PreferenceField.TARGET_WEIGHT)
    val autoDetectedGoal = GoalStrategyHelper.autoDetectStrategy(currentKg, targetKg)
    val contradictionWarning = GoalStrategyHelper.getContradictionWarning(form.selectedGoal, currentKg, targetKg, unit)
    val previewGoal = check.goal
    // "Unsaved changes" shows only while the form differs from what is stored
    val saveNotice = profileSaveNotice(form.saveError, viewModel.hasPendingChanges(form), form.showSavedMessage)

    val scrollState = rememberScrollState()
    ReportContentScrolled(scrollState.rememberIsScrolled())

    // The Save bar is pinned outside the scrolling form: above the dock, and directly above the
    // keyboard once it reaches the bar (the dock is hidden then, and this screen's area ends at the
    // keyboard). Read from the keyboard's height as it slides, so the bar rides on it smoothly
    val density = LocalDensity.current
    val imeBottom = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val saveBarBottom = profileSaveBarBottom(imeBottom, LocalDockInset.current)
    var saveBarHeightPx by remember { mutableStateOf(0) }
    val saveBarHeight = with(density) { saveBarHeightPx.toDp() }

    // Save, its error and its confirmation: pinned over the form, or at the end of it on a short window
    val saveBar: @Composable (Boolean, Modifier) -> Unit = { pinned, barModifier ->
        ProfileSaveBar(
            notice = saveNotice,
            saveError = form.saveError,
            saveEnabled = form.isLoaded && !form.isSaving && check.isValid,
            onSave = { viewModel.save() },
            bottomInset = if (pinned) saveBarBottom else 0.dp,
            onHeightPx = { saveBarHeightPx = it },
            modifier = barModifier,
            pinned = pinned
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Pinned only while the form keeps a usable height above the bar (landscape and split screen do not)
        val savePinned = profileSaveBarPinned(areaHeight = maxHeight, saveBarBottom = saveBarBottom, saveBarHeight = saveBarHeight)
        // The scaffold is told the bar's height, so a message sits above it and never on the button.
        // Only for a pinned bar: in the form it scrolls away, and nothing is pinned
        if (savePinned) ReportPinnedBottomBar(saveBarHeight, ridesKeyboard = true)

        Column(
            modifier = Modifier
                .fillMaxSize()
                // The form's scroll area ends at the Save bar: a field the keyboard brings into
                // view stops above the bar, and nothing can be tapped through it. With Save in
                // the form, it scrolls under the dock, as the other tabs do
                .padding(bottom = if (savePinned) profileFormBottomInset(saveBarBottom, saveBarHeight) else 0.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = AppSpacing.screenMargin)
                .padding(top = AppSpacing.sm)
        ) {
            ProfileCard(
                name = profileDisplayName(savedPreferences.firstName, savedPreferences.lastName),
                initial = savedPreferences.firstName.trim().firstOrNull()?.uppercaseChar(),
                strategyLine = profileStrategyLine(goals)
            )

            // Where people go from here, above the long form: the trackers, the rank and the backup
            Column(
                modifier = Modifier.padding(top = AppSpacing.md),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.rowGap)
            ) {
                MbRowTile(
                    title = "Weight tracker",
                    subtitle = "Log your weight and see the trend",
                    icon = Ph.Scales.light,
                    onClick = onOpenWeight
                )
                MbRowTile(
                    title = "Water tracker",
                    subtitle = "Log water and see each day's total",
                    icon = Ph.Drop.light,
                    onClick = onOpenWater
                )
                MbRowTile(
                    title = "Rank",
                    subtitle = "Your rank and lifestyle score",
                    icon = Ph.Trophy.light,
                    onClick = onOpenRank
                )
                MbRowTile(
                    title = "Data & backup",
                    // How old the last backup is, once that is known
                    subtitle = if (lastBackupDay.isEmpty()) "Export and restore your data" else lastBackupText(lastBackupDay.first(), LocalDate.now()),
                    icon = Ph.Database.light,
                    onClick = onNavigateToImportExport
                )
            }

            Spacer(modifier = Modifier.height(AppSpacing.md))

            // Next-Day Evaluation Schedule notice, with the pending change and its cancel (BUG-031)
            NoticePanel(icon = Ph.Info.light, tint = AppColors.Primary) {
                Text(text = "Next-day evaluation schedule", style = AppTypography.Header3, color = AppColors.TextPrimary)
                Text(
                    text = "Note: Changing your strategy or maintenance calories takes effect starting tomorrow. Today's rating will be evaluated under your current strategy.",
                    style = NoteStyle,
                    color = AppColors.TextSecondary
                )
                if (goals.scheduledFitnessGoal != null && (goals.scheduledFitnessGoal != goals.fitnessGoal || goals.scheduledMaintenanceCalories != goals.maintenanceCalories)) {
                    Text(
                        text = pendingStrategyText(goals.scheduledFitnessGoal?.displayName.orEmpty(), goals.scheduledMaintenanceCalories),
                        style = NoteStyle,
                        color = AppColors.AccentStrong
                    )
                    InlineAction(
                        text = "Cancel this change (stay on ${goals.fitnessGoal.displayName})",
                        enabled = !form.isSaving,
                        onClick = { viewModel.cancelScheduledChange() }
                    )
                }
                form.cancelMessage?.let { message ->
                    Text(text = message, style = NoteStyle, color = AppColors.ProgressOver)
                }
            }

            ProfileSection(title = "Personal information") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FieldGap)
                ) {
                    MbTextField(
                        value = form.firstName,
                        onValueChange = viewModel::onFirstNameChanged,
                        label = "First name",
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f)
                    )
                    MbTextField(
                        value = form.lastName,
                        onValueChange = viewModel::onLastNameChanged,
                        label = "Last name",
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            ProfileSection(title = "Measurement system") {
                UnitSystemSwitch(selected = unit, onSelect = viewModel::onUnitSystemChanged)
            }

            ProfileSection(title = "Body and strategy") {
                PreferenceNumberField(
                    field = PreferenceField.HEIGHT,
                    label = "Height",
                    form = form,
                    check = check,
                    onChange = viewModel::onFieldChanged,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FieldGap)
                ) {
                    PreferenceNumberField(
                        field = PreferenceField.WEIGHT,
                        label = "Current weight",
                        form = form,
                        check = check,
                        onChange = viewModel::onFieldChanged,
                        modifier = Modifier.weight(1f)
                    )
                    PreferenceNumberField(
                        field = PreferenceField.TARGET_WEIGHT,
                        label = "Target weight",
                        form = form,
                        check = check,
                        onChange = viewModel::onFieldChanged,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(text = "Lifestyle strategy", style = FieldLabelStyle, color = AppColors.TextSecondary)
                MbChipRow {
                    listOf(FitnessGoal.BULKING, FitnessGoal.MAINTAINING, FitnessGoal.CUTTING).forEach { strategy ->
                        MbChip(
                            text = strategy.displayName,
                            selected = form.selectedGoal == strategy,
                            onClick = { viewModel.onStrategySelected(strategy) }
                        )
                    }
                }

                // The strategy contradicts the weights
                if (contradictionWarning != null) {
                    NoticePanel(icon = Ph.Warning.light, tint = AppColors.Warning, fill = AppColors.WarningSurface) {
                        Text(text = contradictionWarning, style = NoteStyle, color = AppColors.TextPrimary)
                        InlineAction(
                            text = "Auto-match to weights (${autoDetectedGoal.displayName})",
                            onClick = { viewModel.onAutoMatchStrategy() }
                        )
                    }
                }

                // The rank's calorie zone for the maintenance in the form
                val typedMaintenance = check.value(PreferenceField.MAINTENANCE)
                val typedCalories = check.value(PreferenceField.CALORIES)
                val targetWarning = listOfNotNull(
                    todayStrategyWarning(goals.fitnessGoal, goals.maintenanceCalories, form.selectedGoal, typedMaintenance, typedCalories),
                    calorieTargetWarning(form.selectedGoal, typedMaintenance, typedCalories)
                ).joinToString("\n").ifEmpty { null }
                NoticePanel(icon = Ph.Target.light, tint = AppColors.TextSecondary) {
                    Text(text = strategyRankHint(form.selectedGoal, typedMaintenance), style = NoteStyle, color = AppColors.TextSecondary)
                    if (targetWarning != null) {
                        Text(text = targetWarning, style = NoteStyle, color = AppColors.Warning)
                    }
                }
            }

            ProfileSection(title = "Calorie targets") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FieldGap)
                ) {
                    PreferenceNumberField(
                        field = PreferenceField.MAINTENANCE,
                        label = "Maintenance calories",
                        form = form,
                        check = check,
                        onChange = viewModel::onFieldChanged,
                        modifier = Modifier.weight(1f)
                    )
                    PreferenceNumberField(
                        field = PreferenceField.CALORIES,
                        label = "Daily calorie target",
                        form = form,
                        check = check,
                        onChange = viewModel::onFieldChanged,
                        modifier = Modifier.weight(1f)
                    )
                }
                val estimate by viewModel.maintenanceEstimate.collectAsState()
                LifecycleResumeEffect(viewModel) {
                    viewModel.refreshDay()
                    onPauseOrDispose { }
                }
                estimate?.let {
                    val fieldKcal = check.value(PreferenceField.MAINTENANCE)
                    MaintenanceEstimateNotice(
                        estimate = it,
                        isImperial = form.unitSystem == UnitSystem.IMPERIAL,
                        fieldKcal = fieldKcal,
                        isUnsaved = fieldKcal != (goals.scheduledMaintenanceCalories ?: goals.maintenanceCalories),
                        onUse = viewModel::useMaintenanceEstimate
                    )
                }
            }

            ProfileSection(title = "Macro split (% of calories)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FieldGap)
                ) {
                    listOf(
                        Triple(PreferenceField.CARBS, "Carbs", previewGoal.carbGrams),
                        Triple(PreferenceField.PROTEIN, "Protein", previewGoal.proteinGrams),
                        Triple(PreferenceField.FAT, "Fat", previewGoal.fatGrams)
                    ).forEach { (field, name, grams) ->
                        PreferenceNumberField(
                            field = field,
                            label = name,
                            form = form,
                            check = check,
                            onChange = viewModel::onFieldChanged,
                            helpText = "${grams.roundToInt()} g",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // The 100% check; two decimals, as validated: 33.33 three times is 99.99%, not 100% (BUG-026)
                val isValidSum = check.isMacroSumValid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    MbIcon(
                        icon = if (isValidSum) Ph.CheckCircle.light else Ph.WarningCircle.light,
                        contentDescription = null,
                        size = 20.dp,
                        tint = if (isValidSum) AppColors.CalorieText else AppColors.ProgressOver
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isValidSum) "Macro split totals 100%" else "Macro split must total exactly 100%",
                            style = AppTypography.Body1,
                            color = if (isValidSum) AppColors.CalorieText else AppColors.ProgressOver
                        )
                        Text(
                            text = "Current sum: ${PreferencesViewModel.formatPlain(previewGoal.totalPercentageExact)}% " +
                                "(Carbs ${PreferencesViewModel.formatPlain(previewGoal.carbPercentage)}%, " +
                                "Protein ${PreferencesViewModel.formatPlain(previewGoal.proteinPercentage)}%, " +
                                "Fat ${PreferencesViewModel.formatPlain(previewGoal.fatPercentage)}%)",
                            style = NoteStyle,
                            color = AppColors.TextSecondary
                        )
                    }
                }
            }

            ProfileSection(title = "Hydration target") {
                PreferenceNumberField(
                    field = PreferenceField.WATER,
                    label = "Daily water goal",
                    form = form,
                    check = check,
                    onChange = viewModel::onFieldChanged,
                    imeAction = ImeAction.Done,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // The Save button, its error and its confirmation are in the bar pinned under this form;
            // on a window too short for that they are here, where they were before the bar was pinned
            if (!savePinned) saveBar(false, Modifier)

            ProfileSection(title = "More") {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.rowGap)) {
                    // The app's pin flow; it shows its own message where pinning is not supported
                    MbRowTile(
                        title = "Home screen widget",
                        subtitle = "Track calories, macros, and remaining meals directly from your home screen.",
                        icon = Ph.SquaresFour.light,
                        subtitleMaxLines = 2,
                        onClick = { WidgetPinHelper.pinWidgetToHomeScreen(context) }
                    )
                }
            }

            // The version line the side drawer used to show
            Text(
                text = "Offline nutrition tracker v${com.macrobase.app.BuildConfig.VERSION_NAME}",
                style = AppTypography.Caption,
                color = AppColors.TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AppSpacing.xl)
            )
            // Credit the food catalog's sources ask for (assets/licenses/Food-data-sources.txt)
            Text(
                text = FOOD_DATA_CREDIT,
                style = AppTypography.Caption,
                color = AppColors.TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AppSpacing.sm)
            )
            // Clears the Save bar's fade, which lies over the end of the form; with Save in the form, the dock
            Spacer(modifier = Modifier.height(ProfileSaveBarFade))
            if (!savePinned) Spacer(modifier = Modifier.height(saveBarBottom))
        }

        // Save, pinned: reachable from every field without scrolling to the end of the form
        if (savePinned) saveBar(true, Modifier.align(Alignment.BottomCenter))
    }
}

/** The credit the food catalog's sources ask for; CoFID's Open Government Licence requires its statement. */
internal const val FOOD_DATA_CREDIT =
    "Food data: Indian Nutrient Databank (INDB); USDA FoodData Central; UK CoFID 2021, which contains " +
        "public sector information licensed under the Open Government Licence v3.0 " +
        "(nationalarchives.gov.uk/doc/open-government-licence/version/3). Branded products: Open Food Facts " +
        "contributors (openfoodfacts.org), available under the Open Database Licence " +
        "(opendatacommons.org/licenses/odbl/1-0)."

private val FieldGap = 12.dp
internal val NoteStyle = AppTypography.Body2.copy(fontSize = 12.5.sp, lineHeight = 18.sp)
private val FieldLabelStyle = AppTypography.Body2.copy(fontSize = 13.sp)

/** A form section: a sentence-case heading, then its fields. */
@Composable
private fun ProfileSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AppSpacing.sectionGap),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
    ) {
        Text(
            text = title,
            style = AppTypography.Header2,
            color = AppColors.TextPrimary,
            modifier = Modifier.semantics { heading() }
        )
        content()
    }
}

/** The card at the top: the avatar initial, the saved name, and the strategy with its daily target. */
@Composable
private fun ProfileCard(name: String, initial: Char?, strategyLine: String) {
    MbPanel(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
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
                        style = AppTypography.Header1.copy(fontSize = 22.sp),
                        color = AppColors.AvatarInk,
                        modifier = Modifier.clearAndSetSemantics { }
                    )
                } else {
                    MbIcon(icon = Ph.User.light, contentDescription = null, size = 24.dp, tint = AppColors.AvatarInk)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = name,
                    style = AppTypography.Header2,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(text = strategyLine, style = AppTypography.Body2, color = AppColors.TextSecondary)
            }
        }
    }
}

/** A rounded notice: an icon at the top left, then its lines. */
@Composable
internal fun NoticePanel(
    @DrawableRes icon: Int,
    tint: Color,
    fill: Color = AppColors.RowFill,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = AppShapes.CardSmall
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(1.dp, if (fill == AppColors.RowFill) AppColors.Edge else tint.copy(alpha = 0.35f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        MbIcon(icon = icon, contentDescription = null, size = 18.dp, tint = tint, modifier = Modifier.padding(top = 1.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

/** A text action inside a notice, at least 44 dp tall. */
@Composable
internal fun InlineAction(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = Dimensions.MinTouchTarget)
            .alpha(if (enabled) 1f else AppColors.DisabledAlpha)
            .mbClickable(enabled = enabled, role = Role.Button, pressedScale = 0.98f, onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(text = text, style = AppTypography.Body2.copy(fontSize = 13.sp), color = AppColors.Primary)
    }
}

/** The measurement system as two halves; the selected one is tinted green. */
@Composable
private fun UnitSystemSwitch(selected: UnitSystem, onSelect: (UnitSystem) -> Unit) {
    val outer = AppShapes.PillButton
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(outer)
            .background(AppColors.FieldFill)
            .border(1.dp, AppColors.FieldBorder, outer)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            Triple(UnitSystem.METRIC, "Metric", "kg, cm, mL"),
            Triple(UnitSystem.IMPERIAL, "Imperial", "lb, in, fl oz")
        ).forEach { (system, title, units) ->
            val isSelected = selected == system
            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 52.dp)
                    .mbSelectable(selected = isSelected, pressedScale = 0.98f, onClick = { onSelect(system) })
                    .clip(outer)
                    .background(if (isSelected) AppColors.ChipOnFill else Color.Transparent)
                    .border(1.dp, if (isSelected) AppColors.ChipOnBorder else Color.Transparent, outer)
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = AppTypography.Body1,
                    color = if (isSelected) AppColors.ChipOnInk else AppColors.TextPrimary
                )
                Text(
                    text = units,
                    style = AppTypography.Caption,
                    color = if (isSelected) AppColors.ChipOnInk.copy(alpha = 0.8f) else AppColors.TextMuted
                )
            }
        }
    }
}

/** A numeric field of the form: its unit inside on the right, and its error under it. */
@Composable
private fun PreferenceNumberField(
    field: PreferenceField,
    label: String,
    form: PreferencesFormState,
    check: PreferencesCheck,
    onChange: (PreferenceField, String) -> Unit,
    modifier: Modifier = Modifier,
    helpText: String? = null,
    imeAction: ImeAction = ImeAction.Next
) {
    MbTextField(
        value = form.text(field),
        onValueChange = { onChange(field, it) },
        label = label,
        suffix = PreferencesViewModel.unitLabel(field, form.unitSystem),
        helpText = helpText,
        errorText = check.error(field),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
        modifier = modifier
    )
}
