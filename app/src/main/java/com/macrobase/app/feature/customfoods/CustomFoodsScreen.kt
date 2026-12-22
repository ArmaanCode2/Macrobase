package com.macrobase.app.feature.customfoods

import androidx.compose.foundation.layout.imePadding
import com.macrobase.app.feature.barcode.barcodeInputError
import com.macrobase.app.domain.model.Barcode
import com.macrobase.app.core.util.ownFoodSearchWords
import com.macrobase.app.core.util.nameHoldsWords
import androidx.compose.runtime.saveable.rememberSaveable
import com.macrobase.app.core.util.wholeNumber
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.macrobase.app.core.designsystem.components.MbEmptyState
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import com.macrobase.app.core.designsystem.components.WriteFailedDialog
import com.macrobase.app.core.util.SafeWrites
import com.macrobase.app.core.designsystem.components.MbDelayedProgress
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.designsystem.components.mbSearchPillFrame
import com.macrobase.app.core.designsystem.components.MbScanButton
import com.macrobase.app.core.designsystem.components.MbFilledPlusButton
import com.macrobase.app.core.designsystem.components.MbTextField
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbConfirmDialog
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbRowTile
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.Ph
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import com.macrobase.app.core.navigation.LocalDockInset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Dimensions
import com.macrobase.app.core.designsystem.components.PrimaryButton
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.Food
import com.macrobase.app.core.util.PendingDelete
import com.macrobase.app.core.util.hasThousandsSeparator
import com.macrobase.app.core.util.parseDecimalInput
import com.macrobase.app.feature.detail.formatQuantityForInput
import kotlin.math.roundToInt
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.model.scanner.NutritionLabelDraft
import com.macrobase.app.domain.repository.FoodRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class CustomFoodsListUiState(
    val isLoading: Boolean = true,
    val allCustomFoods: List<Food> = emptyList(),
    val filteredFoods: List<Food> = emptyList(),
    val searchQuery: String = ""
)

class CustomFoodsViewModel(
    private val foodRepository: FoodRepository,
    private val savedState: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    /** The edit screen's form; see [CustomFoodForm]. */
    val form: StateFlow<CustomFoodForm> = savedState.getStateFlow(FORM_KEY, CustomFoodForm())

    private val _existingFood = MutableStateFlow<CustomFood?>(null)
    /** The stored food the form edits; null for a new one, and until it has loaded. */
    val existingFood: StateFlow<CustomFood?> = _existingFood.asStateFlow()

    private val _editLoadFinished = MutableStateFlow(false)
    /** True once [openForEdit] has its answer: the food, no food, or a failure to read it. */
    val editLoadFinished: StateFlow<Boolean> = _editLoadFinished.asStateFlow()

    private val _editLoadFailed = MutableStateFlow(false)
    /** True when the stored food could not be read: its id is not known, so the form neither saves nor deletes. */
    val editLoadFailed: StateFlow<Boolean> = _editLoadFailed.asStateFlow()

    fun updateForm(change: (CustomFoodForm) -> CustomFoodForm) {
        savedState[FORM_KEY] = change(form.value)
    }

    /**
     * The stored food [openForEdit] was asked for; 0 for a new food. Kept in the saved state, so a
     * ViewModel brought back after the app was closed knows it is an edit and refuses to write
     * until the food has loaded again.
     */
    private var editFoodId: Long
        get() = savedState[EDIT_ID_KEY] ?: 0L
        set(value) {
            savedState[EDIT_ID_KEY] = value
        }

    /** True while a load runs, so a rotation does not start a second. In memory only: a ViewModel brought back loads again. */
    private var loadRunning = false

    /** Where the food being edited stands now ([customFoodEditState]). */
    private fun editState(): CustomFoodEditState =
        customFoodEditState(editFoodId, _editLoadFinished.value, foodFound = _existingFood.value != null, loadFailed = _editLoadFailed.value)

    /**
     * Loads the food to edit, once: not again once it is in or known to be gone, nor while a load
     * runs. A load that failed is tried again. What is in the form (brought back after the app was
     * closed, or typed while the food loaded) is kept; the food fills only an empty form.
     */
    fun openForEdit(foodId: Long) {
        if (foodId <= 0L) return
        editFoodId = foodId
        if (_existingFood.value != null || loadRunning || (_editLoadFinished.value && !_editLoadFailed.value)) return
        loadRunning = true
        _editLoadFinished.value = false
        _editLoadFailed.value = false
        // A read, not a write: a failure (the database unreadable) shows in the form's own line with
        // Try again, never as the "Not saved" dialog and vibration of a failed save, and never closes
        // the app (audit of 13 Dec, BUG-005)
        viewModelScope.launch {
            var answered = false
            try {
                val found = foodRepository.getCustomFood(foodId)
                if (found != null) {
                    _existingFood.value = found
                    if (form.value == CustomFoodForm()) savedState[FORM_KEY] = CustomFoodForm.from(found)
                }
                answered = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("CustomFoodsViewModel", "The custom food could not be read: ${e.message}", e)
            } finally {
                // The failure is known before the load is finished, so a failed load never reads as a food that is gone
                if (!answered) _editLoadFailed.value = true
                loadRunning = false
                // After the form is filled, so the fields are first drawn with the food in them
                _editLoadFinished.value = true
            }
        }
    }

    /**
     * Starts a new food's form with [barcode], which no food had. Once only: asked again after a
     * rotation or when the app was closed, it does not bring back a number the user took out.
     */
    fun startWithBarcode(barcode: String) {
        if (savedState.contains(START_BARCODE_KEY)) return
        savedState[START_BARCODE_KEY] = barcode
        updateForm { it.copy(barcode = barcode) }
    }

    /** True when leaving now would lose something the user entered; the barcode the form was opened with is not. */
    fun hasUnsavedChanges(): Boolean =
        form.value != (_existingFood.value?.let { CustomFoodForm.from(it) } ?: CustomFoodForm(barcode = savedState[START_BARCODE_KEY] ?: ""))

    /**
     * True when the food being edited was found deleted and nothing is typed in the form: the
     * screen then says "This food was deleted." with Go back, never empty fields that would offer
     * to save a blank food anew ([customFoodGoneBlank]), as the recipe editor does.
     */
    internal fun isGoneWithNothingTyped(): Boolean = customFoodGoneBlank(editState(), form.value)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _scannedDraft = MutableStateFlow<NutritionLabelDraft?>(null)
    val scannedDraft: StateFlow<NutritionLabelDraft?> = _scannedDraft.asStateFlow()

    val customFoods: StateFlow<List<Food>> = foodRepository.observeCustomFoods()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val uiState: StateFlow<CustomFoodsListUiState> = combine(
        foodRepository.observeCustomFoods(),
        _searchQuery
    ) { foods, query ->
        val trimmed = query.trim().lowercase()
        val filtered = if (trimmed.isEmpty()) {
            foods
        } else {
            // As typed, or by its words whatever the accents and their order, as Search finds them
            val words = ownFoodSearchWords(trimmed)
            foods.filter {
                it.name.lowercase().contains(trimmed) || (it.brand?.lowercase()?.contains(trimmed) == true) || nameHoldsWords(it.name, words)
            }
        }
        CustomFoodsListUiState(
            isLoading = false,
            allCustomFoods = foods,
            filteredFoods = filtered,
            searchQuery = query
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CustomFoodsListUiState(isLoading = true)
    )

    /** Fills the form. The draft stays for the review banner until the form is saved or it is dismissed. */
    fun setScannedDraft(draft: NutritionLabelDraft) {
        _scannedDraft.value = draft
        updateForm { it.withDraft(draft) }
    }

    fun clearScannedDraft() {
        _scannedDraft.value = null
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun saveCustomFood(
        id: Long = 0L,
        uuid: String = UUID.randomUUID().toString(),
        name: String,
        brand: String? = null,
        servingSize: Double,
        servingUnit: ServingUnit,
        customUnitName: String? = null,
        calories: Double,
        protein: Double,
        carbs: Double,
        fat: Double,
        saturatedFat: Double? = null,
        fiber: Double? = null,
        sugar: Double? = null,
        sodium: Double? = null,
        potassium: Double? = null,
        calcium: Double? = null,
        iron: Double? = null,
        /** The digits of the product's barcode; left out, an edited food keeps the one it has. */
        barcode: String? = existingFood.value?.barcode,
        onComplete: () -> Unit
    ) {
        // Not before the food being edited has loaded, nor after it could not be read: its id is not
        // known, and the save would store a second food. Before the one-save guard, so a refused tap
        // does not block the next
        val state = editState()
        if (!customFoodWritesAllowed(state)) return
        // A second Save tap must not create the food twice (each call gets a new uuid, BUG-011)
        if (saveInFlight) return
        saveInFlight = true
        // An edit writes over the food it loaded, whatever id it is given; a food that is gone is stored anew
        val target = customFoodSaveTarget(state, _existingFood.value, id, uuid)
        // A failed save keeps the form and allows a retry, with a message (BUG-022)
        writes.launch(onSaved = onComplete, onFailed = { saveInFlight = false }) {
            val customFood = CustomFood(
                id = target.id,
                uuid = target.uuid,
                name = name.trim(),
                brand = brand?.trim()?.ifBlank { null },
                servingSize = servingSize,
                servingUnit = servingUnit,
                customUnitName = if (servingUnit == ServingUnit.CUSTOM) customUnitName?.trim()?.ifBlank { null } else null,
                nutritionPerServing = Nutrition(
                    calories = calories,
                    proteinGrams = protein,
                    carbsGrams = carbs,
                    fatGrams = fat,
                    saturatedFatGrams = saturatedFat,
                    fiberGrams = fiber,
                    sugarGrams = sugar,
                    sodiumMg = sodium,
                    potassiumMg = potassium,
                    calciumMg = calcium,
                    ironMg = iron
                ),
                barcode = barcode
            )
            lastSavedFoodId = foodRepository.saveCustomFood(customFood)
        }
    }

    private var saveInFlight = false

    /** The id of the food the last save stored, set before its [saveCustomFood] onComplete runs; 0 before any. */
    var lastSavedFoodId: Long = 0L
        private set

    /** Saves and deletes, and the message of the last one that failed (BUG-022). */
    val writes = SafeWrites(viewModelScope)

    /** The food a delete button asked about, by row id. */
    val pendingDelete = PendingDelete<Long>()

    fun confirmDelete(onComplete: () -> Unit = {}) {
        pendingDelete.confirm()?.let { deleteCustomFood(it, onComplete) }
    }

    fun deleteCustomFood(id: Long, onComplete: () -> Unit) {
        // As a save: an edit form deletes nothing before its food has loaded, and then only the food it
        // loaded, whatever id it is given (nothing when that food is gone). The list never opens a food for edit
        val state = editState()
        if (!customFoodWritesAllowed(state)) return
        val target = if (state == CustomFoodEditState.New) id else _existingFood.value?.id ?: return
        writes.launch(onSaved = onComplete) { foodRepository.deleteCustomFood(target) }
    }

    private companion object {
        const val FORM_KEY = "custom_food_form"
        const val EDIT_ID_KEY = "custom_food_edit_id"
        const val START_BARCODE_KEY = "custom_food_start_barcode"
    }
}

@Composable
fun CustomFoodsScreen(
    viewModel: CustomFoodsViewModel,
    onCreateClick: () -> Unit,
    onEditClick: (Long) -> Unit,
    onFoodClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onScanClick: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val listState = rememberLazyListState()
    ReportContentScrolled(listState.rememberIsScrolled())
    ConfirmDeleteCustomFood(viewModel)
    WriteFailedDialog(viewModel.writes)

    Column(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            ) { focusManager.clearFocus() }
    ) {
        // Search, with Create and Scan inside the bar
        CustomFoodsSearchBar(
            query = uiState.searchQuery,
            onQueryChange = { viewModel.onSearchQueryChange(it) },
            onClear = {
                viewModel.onSearchQueryChange("")
                focusManager.clearFocus()
            },
            onSearchAction = { focusManager.clearFocus() },
            onCreate = {
                focusManager.clearFocus()
                onCreateClick()
            },
            onScan = {
                focusManager.clearFocus()
                onScanClick()
            },
            modifier = Modifier.padding(horizontal = AppSpacing.screenMargin, vertical = 8.dp)
        )

        if (uiState.isLoading) {
            // A spinner only if the list takes a while, so a quick load never flashes one
            MbDelayedProgress(modifier = Modifier.fillMaxSize())
        } else if (uiState.allCustomFoods.isEmpty()) {
            MbEmptyState(
                icon = Ph.ForkKnife.light,
                title = "No custom foods",
                text = "Create and save your custom ingredients or foods to easily search and log them anytime.",
                actionText = "Create custom food",
                actionIcon = Ph.Plus.regular,
                onAction = onCreateClick,
                modifier = Modifier.padding(top = AppSpacing.xl)
            )
        } else if (uiState.filteredFoods.isEmpty()) {
            MbEmptyState(
                icon = Ph.MagnifyingGlass.light,
                title = "No matches found",
                text = "No custom foods match '${uiState.searchQuery}'.",
                modifier = Modifier.padding(top = AppSpacing.xl)
            )
        } else {
            LazyColumn(
                state = listState,
                // The search field above it opens the keyboard: the last foods scroll clear of it
                modifier = Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(
                    start = AppSpacing.screenMargin,
                    end = AppSpacing.screenMargin,
                    top = 4.dp,
                    bottom = LocalDockInset.current + AppSpacing.md
                ),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.rowGap)
            ) {
                item(key = "count") {
                    Text(
                        text = "Custom foods (${uiState.filteredFoods.size})",
                        style = AppTypography.Caption,
                        color = AppColors.TextMuted,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                items(uiState.filteredFoods, key = { it.id }) { item ->
                    CustomFoodRow(
                        food = item,
                        onClick = { onFoodClick(item.id) },
                        onEdit = { onEditClick(item.id) },
                        onDelete = { viewModel.pendingDelete.ask(item.id, item.name) }
                    )
                }
            }
        }
    }
}

/** Asks before deleting what [CustomFoodsViewModel.pendingDelete] holds; [onDeleted] runs once it is gone. */
@Composable
private fun ConfirmDeleteCustomFood(viewModel: CustomFoodsViewModel, onDeleted: () -> Unit = {}) {
    val haptics = rememberMbHaptics()
    val request by viewModel.pendingDelete.request.collectAsState()
    request?.let {
        MbConfirmDialog(
            title = "Delete ${it.label}?",
            text = "This cannot be undone. Entries already in your diary stay as they are.",
            confirmText = "Delete",
            // Deleted: felt once it is gone
            onConfirm = {
                viewModel.confirmDelete {
                    haptics.confirm()
                    onDeleted()
                }
            },
            onDismiss = { viewModel.pendingDelete.cancel() }
        )
    }
}

/**
 * C14 The custom foods search: a real input with the name-or-brand filter, its clear button, a filled
 * "+" that creates a custom food and an outlined scan button.
 */
@Composable
private fun CustomFoodsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSearchAction: () -> Unit,
    onCreate: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .mbSearchPillFrame(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MbIcon(
            icon = Ph.MagnifyingGlass.light,
            contentDescription = null,
            size = 18.dp,
            tint = AppColors.TextMuted,
            modifier = Modifier.padding(start = 10.dp)
        )
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = AppTypography.Body1.copy(color = AppColors.TextPrimary),
            cursorBrush = SolidColor(AppColors.Primary),
            keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearchAction() }),
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp)
                .semantics { contentDescription = "Search custom foods" },
            decorationBox = { innerTextField ->
                Box(modifier = Modifier.heightIn(min = 42.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search custom foods\u2026",
                            style = AppTypography.Body1.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Light),
                            color = AppColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        )
        if (query.isNotEmpty()) {
            MbIconButton(icon = Ph.X.light, contentDescription = "Clear", onClick = onClear, size = 42.dp, iconSize = 16.dp)
        }
        MbFilledPlusButton(onClick = onCreate, contentDescription = "Create custom food")
        MbScanButton(onClick = onScan, contentDescription = "Scan a label")
    }
}

@Composable
fun CustomFoodRow(
    food: Food,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    MbRowTile(
        title = food.name,
        subtitle = food.listSubtitle,
        icon = Ph.ForkKnife.light,
        value = wholeNumber(food.nutrition.calories),
        onClick = onClick,
        showChevron = false,
        modifier = modifier
    ) {
        // Named for their food, so a screen reader moving through the list hears which one each is for
        MbIconButton(icon = Ph.PencilSimple.light, contentDescription = "Edit ${food.name}", onClick = onEdit, size = 40.dp, iconSize = 18.dp)
        MbIconButton(icon = Ph.Trash.light, contentDescription = "Delete ${food.name}", onClick = onDelete, size = 40.dp, iconSize = 18.dp)
    }
}

/**
 * Whether the form edits a stored food. Opened with a food's id it is an edit form from the first
 * frame, before that food has loaded; once the answer is in, only if the food is still there
 * (a deleted one leaves a form for a new food, as before).
 */
internal fun customFoodFormIsEditing(foodId: Long, loadFinished: Boolean, foodFound: Boolean): Boolean =
    foodId > 0L && (!loadFinished || foodFound)

/**
 * Whether the form's fields are drawn. A new food's are, at once. An edit form's wait for the
 * stored food, so they never show empty and then fill; a form brought back with what was typed
 * ([formHasContent]) has nothing to wait for. Never once the stored food could not be read
 * ([loadFailed]): what was typed into an empty form then would be saved over the food when a
 * later try opens it (the food fills only an empty form). What the form already held stays in it,
 * shown again once the food opens.
 */
internal fun customFoodFormShowsFields(foodId: Long, loadFinished: Boolean, formHasContent: Boolean, loadFailed: Boolean = false): Boolean =
    foodId <= 0L || (!loadFailed && (loadFinished || formHasContent))

/** Where the food a custom food form edits stands. */
internal enum class CustomFoodEditState {
    /** A form for a new food: nothing to wait for. */
    New,
    /** An edit whose stored food is still being read. */
    Loading,
    /** An edit whose stored food is in: its id and uuid are known. */
    Found,
    /** An edit whose food is no longer stored (deleted elsewhere): saving creates it again as a new food. */
    Gone,
    /** An edit whose food could not be read: its id is not known. */
    Failed
}

/** Where the food a form opened for [foodId] stands ([CustomFoodEditState]). */
internal fun customFoodEditState(foodId: Long, loadFinished: Boolean, foodFound: Boolean, loadFailed: Boolean): CustomFoodEditState = when {
    foodId <= 0L -> CustomFoodEditState.New
    foodFound -> CustomFoodEditState.Found
    !loadFinished -> CustomFoodEditState.Loading
    loadFailed -> CustomFoodEditState.Failed
    else -> CustomFoodEditState.Gone
}

/**
 * Whether the form's Save and Delete may act: for a new food, and for an edit once its stored food
 * has loaded or is known to be gone. Never while it loads (a form brought back after the app was
 * closed shows its fields at once, [customFoodFormShowsFields], and a Save would store the edit as
 * a second food), nor after it could not be read.
 */
internal fun customFoodWritesAllowed(state: CustomFoodEditState): Boolean =
    state == CustomFoodEditState.New || state == CustomFoodEditState.Found || state == CustomFoodEditState.Gone

/** The row a save writes: its id (0 for a new row) and uuid. */
internal data class CustomFoodSaveTarget(val id: Long, val uuid: String)

/**
 * What a save writes over: for an edit, the stored food ([existing]), whatever [id] and [uuid] the
 * caller gave; for a food that is gone, a new row with a new uuid; for a new food, what was given.
 */
internal fun customFoodSaveTarget(state: CustomFoodEditState, existing: CustomFood?, id: Long, uuid: String): CustomFoodSaveTarget = when {
    state == CustomFoodEditState.Found && existing != null -> CustomFoodSaveTarget(existing.id, existing.uuid)
    state == CustomFoodEditState.Gone -> CustomFoodSaveTarget(0L, UUID.randomUUID().toString())
    else -> CustomFoodSaveTarget(id, uuid)
}

/** Said above an edit form whose food is no longer stored. */
internal const val CUSTOM_FOOD_GONE_TEXT = "This food was deleted. Saving creates it again as a new food."

/** Said in place of the fields of an edit form whose food is no longer stored, when nothing was typed. */
internal const val CUSTOM_FOOD_GONE_BLANK_TEXT = "This food was deleted."

/**
 * Whether an edit form is for a food found deleted ([CustomFoodEditState.Gone]) with nothing typed
 * in it ([form] as a new form is): there is nothing to save as a new food, so the screen shows
 * [CUSTOM_FOOD_GONE_BLANK_TEXT] and Go back in place of its empty fields.
 */
internal fun customFoodGoneBlank(state: CustomFoodEditState, form: CustomFoodForm): Boolean =
    state == CustomFoodEditState.Gone && form == CustomFoodForm()

/** The line an edit form shows in place of its fields while its food could not be read, above "Try again". */
internal const val CUSTOM_FOOD_LOAD_FAILED_LINE = "MacroBase couldn't open this food, so it can't be edited yet."

/** Said above an edit form's fields while its stored food loads, so Update and Delete are not greyed out for no reason. */
internal const val CUSTOM_FOOD_LOADING_LINE = "Loading this food\u2026"

/**
 * The line above an edit form's fields while they wait for its stored food: only when the fields
 * are shown ([showsFields]: brought back with what was typed), since otherwise the spinner says it.
 */
internal fun customFoodLoadingLine(state: CustomFoodEditState, showsFields: Boolean): String? =
    if (state == CustomFoodEditState.Loading && showsFields) CUSTOM_FOOD_LOADING_LINE else null

/** What Back asks before what was entered is thrown away. */
internal data class CustomFoodLeavePrompt(val title: String, val text: String)

/**
 * The question Back asks when the form holds something unsaved. With its fields hidden (its food
 * could not be opened) it does not speak of fields the user cannot see: "Leave without saving?",
 * with the same Discard and Keep editing buttons.
 */
internal fun customFoodLeavePrompt(showsFields: Boolean): CustomFoodLeavePrompt =
    if (showsFields) {
        CustomFoodLeavePrompt("Discard this food?", "What you entered here has not been saved.")
    } else {
        CustomFoodLeavePrompt("Leave without saving?", "What you entered earlier has not been saved.")
    }

/** The line above the form: only for an edit whose food is gone, so the Save that follows is not a surprise. */
internal fun customFoodGoneLine(state: CustomFoodEditState): String? = if (state == CustomFoodEditState.Gone) CUSTOM_FOOD_GONE_TEXT else null

/** The form's title, from the food it was opened for: an edit form says so before, and after, its food loads. */
internal fun customFoodFormTitle(foodId: Long): String = if (foodId > 0L) "Edit custom food" else "Create custom food"

/** Protein, carbohydrates and fat have no "not stated", so a blank one saves as 0 and the form says so (BUG-013). */
internal fun blankMacroHelp(text: String): String? = if (text.isBlank()) "Left blank, this saves as 0 g" else null

/** A number typed into the custom food form: its value, or why it was refused. Blank is neither. */
internal data class FormNumber(val value: Double?, val error: String?)

/**
 * Reads one number field of the custom food form. "1,5" reads as 1.5, as comma keyboards type it.
 * NaN, infinity and negative values are refused, since a stored NaN would break every later
 * backup. A [largeAmount] field refuses "2,000", which means 2000 there, rather than save 2, unless
 * the app wrote that text itself ([writtenByApp]): "4.125" from a scan is 4.125 (BUG-036).
 */
internal fun readFormNumber(text: String, largeAmount: Boolean = false, writtenByApp: Boolean = false): FormNumber {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return FormNumber(null, null)
    // A leading 0 is never a thousands group: "0.125" is an eighth
    if (largeAmount && !writtenByApp && !trimmed.startsWith("0") && hasThousandsSeparator(trimmed)) {
        return FormNumber(null, "Leave out the thousands separator")
    }
    val number = parseDecimalInput(trimmed) ?: return FormNumber(null, "Enter a number")
    if (number < 0.0) return FormNumber(null, "Cannot be negative")
    return FormNumber(number, null)
}

@Composable
fun EditCustomFoodScreen(
    foodId: Long = 0L,
    viewModel: CustomFoodsViewModel,
    onScanLabelClick: () -> Unit = {},
    onSaveSuccess: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Runs once the food is stored, with its id. Leaving without a save (Discard, Delete) is
     * [onSaveSuccess] alone, which is also what a save does unless this says otherwise.
     */
    onSaved: (Long) -> Unit = { onSaveSuccess() }
) {
    val form by viewModel.form.collectAsState()
    val existingFood by viewModel.existingFood.collectAsState()
    val scannedDraft by viewModel.scannedDraft.collectAsState()
    val editLoadFinished by viewModel.editLoadFinished.collectAsState()
    val editLoadFailed by viewModel.editLoadFailed.collectAsState()
    var showDiscardPrompt by remember { mutableStateOf(false) }

    LaunchedEffect(foodId) { viewModel.openForEdit(foodId) }
    ConfirmDeleteCustomFood(viewModel, onDeleted = onSaveSuccess)
    WriteFailedDialog(viewModel.writes)

    BackHandler(enabled = viewModel.hasUnsavedChanges()) { showDiscardPrompt = true }
    if (showDiscardPrompt) {
        val prompt = customFoodLeavePrompt(
            customFoodFormShowsFields(foodId, editLoadFinished, formHasContent = form != CustomFoodForm(), loadFailed = editLoadFailed)
        )
        MbConfirmDialog(
            title = prompt.title,
            text = prompt.text,
            confirmText = "Discard",
            dismissText = "Keep editing",
            onConfirm = {
                showDiscardPrompt = false
                onSaveSuccess()
            },
            onDismiss = { showDiscardPrompt = false }
        )
    }

    // Decided from the route's food id, so an edit form says "Edit" before its food has loaded
    val isEditing = customFoodFormIsEditing(foodId, editLoadFinished, foodFound = existingFood != null)
    val editState = customFoodEditState(foodId, editLoadFinished, foodFound = existingFood != null, loadFailed = editLoadFailed)
    val showsFields = customFoodFormShowsFields(foodId, editLoadFinished, formHasContent = form != CustomFoodForm(), loadFailed = editLoadFailed)
    val servingSizeInput = form.read(CustomFoodForm::servingSize, largeAmount = true)
    val caloriesInput = form.read(CustomFoodForm::calories, largeAmount = true)
    val proteinInput = readFormNumber(form.protein)
    val carbsInput = readFormNumber(form.carbs)
    val fatInput = readFormNumber(form.fat)
    // Saturated fat is part of total fat; more of it is a typo or a misread label
    val saturatedFatInput = readFormNumber(form.saturatedFat).let { input ->
        val value = input.value
        if (value != null && value > (fatInput.value ?: 0.0)) FormNumber(null, "More than total fat") else input
    }
    val fiberInput = readFormNumber(form.fiber)
    val sugarInput = readFormNumber(form.sugar)
    val sodiumInput = form.read(CustomFoodForm::sodium, largeAmount = true)
    val potassiumInput = form.read(CustomFoodForm::potassium, largeAmount = true)
    val calciumInput = form.read(CustomFoodForm::calcium, largeAmount = true)
    val ironInput = form.read(CustomFoodForm::iron)
    val numberInputs = listOf(
        servingSizeInput, caloriesInput, proteinInput, carbsInput, fatInput,
        saturatedFatInput, fiberInput, sugarInput, sodiumInput, potassiumInput, calciumInput, ironInput
    )
    val barcodeError = form.barcode.takeIf { it.isNotBlank() }?.let(::barcodeInputError)
    val isCustomUnitValid = form.servingUnit != ServingUnit.CUSTOM || form.customUnitName.isNotBlank()
    val isFormValid = form.name.isNotBlank() && caloriesInput.value != null && (servingSizeInput.value ?: 0.0) > 0.0 &&
        numberInputs.none { it.error != null } && isCustomUnitValid && barcodeError == null
    // An edit form brought back after the app was closed shows its fields before its food has loaded
    val writesAllowed = customFoodWritesAllowed(editState)
    // Deleted, with nothing typed: what happened and Go back, in place of empty fields
    // Decided when it is found gone: clearing a name to type it again must not take the fields away
    var keptGoneFields by rememberSaveable { mutableStateOf(false) }
    val goneBlank = !keptGoneFields && customFoodGoneBlank(editState, form)
    LaunchedEffect(editState, goneBlank) { if (editState == CustomFoodEditState.Gone && !goneBlank) keptGoneFields = true }

    val scrollState = rememberScrollState()
    ReportContentScrolled(scrollState.rememberIsScrolled())

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(scrollState)
            .padding(horizontal = AppSpacing.screenMargin, vertical = AppSpacing.sm)
    ) {
        // The title never changes under the user: a food found gone keeps "Edit", with the line below
        Text(text = customFoodFormTitle(foodId), style = AppTypography.Header1)
        Spacer(modifier = Modifier.height(AppSpacing.lg))

        if (!goneBlank) customFoodGoneLine(editState)?.let { line ->
            // Read out when it appears, as it changes what Save does
            Text(
                text = line,
                style = AppTypography.Body2,
                color = AppColors.TextSecondary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            Spacer(modifier = Modifier.height(AppSpacing.lg))
        }

        customFoodLoadingLine(editState, showsFields)?.let { line ->
            // Read out when it appears: Update and Delete wait for the stored food
            Text(
                text = line,
                style = AppTypography.Body2,
                color = AppColors.TextSecondary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            Spacer(modifier = Modifier.height(AppSpacing.lg))
        }

        if (editState == CustomFoodEditState.Failed) {
            // The stored food could not be read: no fields to type into, only what happened and a
            // way to read it again. Save and Delete stay refused until it opens
            Text(
                text = CUSTOM_FOOD_LOAD_FAILED_LINE,
                style = AppTypography.Body2,
                color = AppColors.Error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            Spacer(modifier = Modifier.height(AppSpacing.lg))
            MbButton(
                text = "Try again",
                onClick = { viewModel.openForEdit(foodId) },
                icon = Ph.ArrowCounterClockwise.regular,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (goneBlank) {
            // Deleted elsewhere, with nothing typed: empty fields would only offer to save a blank
            // food anew. Read out when it appears
            Text(
                text = CUSTOM_FOOD_GONE_BLANK_TEXT,
                style = AppTypography.Body2,
                color = AppColors.TextSecondary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            Spacer(modifier = Modifier.height(AppSpacing.lg))
            MbButton(
                text = "Go back",
                onClick = onSaveSuccess,
                icon = Ph.ArrowLeft.regular,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (!showsFields) {
            // The stored food is on its way: its fields are drawn once it is here, never empty first
            MbDelayedProgress(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            )
        } else {
            // Optional on-device scanner option (for new foods only: never put in above an edit's fields)
            if (foodId <= 0L) {
                MbButton(
                    text = "Scan nutrition label",
                    onClick = onScanLabelClick,
                    kind = MbButtonKind.Secondary,
                    icon = Ph.Scan.light,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(AppSpacing.lg))
            }

            // Detected values review banner
            val draft = scannedDraft
            if (draft != null && !isEditing) {
                MbPanel(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MbIcon(icon = Ph.Scan.light, contentDescription = null, size = 20.dp, tint = AppColors.CalorieText)
                        Spacer(modifier = Modifier.width(AppSpacing.sm))
                        Text(
                            text = "Values detected (${draft.detectedBasis.displayName})",
                            style = AppTypography.Header3,
                            color = AppColors.CalorieText,
                            modifier = Modifier.weight(1f)
                        )
                        MbIconButton(
                            icon = Ph.X.light,
                            contentDescription = "Dismiss",
                            onClick = { viewModel.clearScannedDraft() },
                            size = 36.dp,
                            iconSize = 16.dp
                        )
                    }
                    Spacer(modifier = Modifier.height(AppSpacing.xs))
                    Text(
                        text = "Values detected from nutrition label. Please review before creating.",
                        style = AppTypography.Body2,
                        color = AppColors.TextSecondary
                    )
                    if (!draft.normalizationNote.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = draft.normalizationNote!!,
                            style = AppTypography.Caption,
                            color = AppColors.Primary
                        )
                    }
                    // A value no food can have, or calories that do not match the macros (BUG-042)
                    if (draft.criticalWarnings.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        draft.criticalWarnings.forEach { warning ->
                            Text(
                                text = "\u2022 $warning",
                                style = AppTypography.Caption,
                                color = AppColors.Error
                            )
                        }
                    }
                    if (draft.warnings.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        draft.warnings.forEach { warning ->
                            Text(
                                text = "\u2022 $warning",
                                style = AppTypography.Caption,
                                color = AppColors.Warning
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(AppSpacing.md))
            }

            FormSection("Required information") {
                // The keyboard's Next walks down the form field by field; the last field has Done
                val formFocus = LocalFocusManager.current
                MbTextField(
                    value = form.name,
                    onValueChange = { text -> viewModel.updateForm { it.copy(name = text) } },
                    label = "Food name *",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.brand,
                    onValueChange = { text -> viewModel.updateForm { it.copy(brand = text) } },
                    label = "Brand or origin (optional)",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.barcode,
                    onValueChange = { text -> viewModel.updateForm { it.copy(barcode = text) } },
                    label = "Barcode (optional)",
                    helpText = "Scanning it then finds this food",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    errorText = barcodeError,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
                ) {
                    MbTextField(
                        value = form.servingSize,
                        onValueChange = { text -> viewModel.updateForm { it.copy(servingSize = text) } },
                        label = "Serving size *",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        // Down to the next field, past the unit picker beside this one
                        keyboardActions = KeyboardActions(onNext = { formFocus.moveFocus(FocusDirection.Down) }),
                        errorText = servingSizeInput.error,
                        modifier = Modifier.weight(1f)
                    )
                    ServingUnitPicker(
                        selected = form.servingUnit,
                        onSelect = { unit -> viewModel.updateForm { it.copy(servingUnit = unit) } },
                        modifier = Modifier.weight(1.5f)
                    )
                }
                if (form.servingUnit == ServingUnit.CUSTOM) {
                    MbTextField(
                        value = form.customUnitName,
                        onValueChange = { text -> viewModel.updateForm { it.copy(customUnitName = text) } },
                        label = "Custom unit name * (e.g. roti, slice, bowl, scoop)",
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                MbTextField(
                    value = form.calories,
                    onValueChange = { text -> viewModel.updateForm { it.copy(calories = text) } },
                    label = "Calories (kcal) *",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = caloriesInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            FormSection("Macronutrients (per serving)") {
                MbTextField(
                    value = form.protein,
                    onValueChange = { text -> viewModel.updateForm { it.copy(protein = text) } },
                    label = "Protein (g)",
                    helpText = blankMacroHelp(form.protein),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = proteinInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.carbs,
                    onValueChange = { text -> viewModel.updateForm { it.copy(carbs = text) } },
                    label = "Carbohydrates (g)",
                    helpText = blankMacroHelp(form.carbs),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = carbsInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.fat,
                    onValueChange = { text -> viewModel.updateForm { it.copy(fat = text) } },
                    label = "Fat (g)",
                    helpText = blankMacroHelp(form.fat),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = fatInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            FormSection("Additional nutrients (optional)") {
                Text(
                    text = "Saturated fat, fiber, sugar and sodium count toward your rank's food quality. " +
                        "A blank field counts as unknown.",
                    style = AppTypography.Body2.copy(fontSize = 13.sp),
                    color = AppColors.TextSecondary
                )
                MbTextField(
                    value = form.saturatedFat,
                    onValueChange = { text -> viewModel.updateForm { it.copy(saturatedFat = text) } },
                    label = "Saturated fat (g)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = saturatedFatInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.fiber,
                    onValueChange = { text -> viewModel.updateForm { it.copy(fiber = text) } },
                    label = "Dietary fiber (g)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = fiberInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.sugar,
                    onValueChange = { text -> viewModel.updateForm { it.copy(sugar = text) } },
                    label = "Total sugars (g)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = sugarInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.sodium,
                    onValueChange = { text -> viewModel.updateForm { it.copy(sodium = text) } },
                    label = "Sodium (mg)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = sodiumInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
                // A scanned label's minerals land here, where they can be checked (BUG-040)
                MbTextField(
                    value = form.potassium,
                    onValueChange = { text -> viewModel.updateForm { it.copy(potassium = text) } },
                    label = "Potassium (mg)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = potassiumInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.calcium,
                    onValueChange = { text -> viewModel.updateForm { it.copy(calcium = text) } },
                    label = "Calcium (mg)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    errorText = calciumInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
                MbTextField(
                    value = form.iron,
                    onValueChange = { text -> viewModel.updateForm { it.copy(iron = text) } },
                    label = "Iron (mg)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    errorText = ironInput.error,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(AppSpacing.xl))

            PrimaryButton(
                text = if (isEditing) "Update custom food" else "Save custom food",
                enabled = isFormValid && writesAllowed,
                onClick = {
                    // The ViewModel knows which stored food an edit writes over
                    viewModel.saveCustomFood(
                        name = form.name,
                        brand = form.brand,
                        servingSize = servingSizeInput.value ?: 1.0,
                        servingUnit = form.servingUnit,
                        customUnitName = if (form.servingUnit == ServingUnit.CUSTOM) form.customUnitName else null,
                        calories = caloriesInput.value ?: 0.0,
                        protein = proteinInput.value ?: 0.0,
                        carbs = carbsInput.value ?: 0.0,
                        fat = fatInput.value ?: 0.0,
                        saturatedFat = saturatedFatInput.value,
                        fiber = fiberInput.value,
                        sugar = sugarInput.value,
                        sodium = sodiumInput.value,
                        potassium = potassiumInput.value,
                        calcium = calciumInput.value,
                        iron = ironInput.value,
                        barcode = Barcode.digitsOf(form.barcode),
                        onComplete = {
                            viewModel.clearScannedDraft()
                            onSaved(viewModel.lastSavedFoodId)
                        }
                    )
                }
            )

            if (isEditing) {
                Spacer(modifier = Modifier.height(AppSpacing.md))
                MbButton(
                    text = "Delete custom food",
                    onClick = { existingFood?.let { viewModel.pendingDelete.ask(it.id, it.name) } },
                    kind = MbButtonKind.Danger,
                    enabled = writesAllowed,
                    icon = Ph.Trash.light,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(AppSpacing.xxl))
    }
}

/** A titled group of the custom food form. */
@Composable
private fun FormSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AppSpacing.lg),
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

/** The serving unit, a field that opens the list of all 14 units ("Custom..." included). */
@Composable
private fun ServingUnitPicker(selected: ServingUnit, onSelect: (ServingUnit) -> Unit, modifier: Modifier = Modifier) {
    var unitExpanded by remember { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = "Unit *", style = AppTypography.Body2.copy(fontSize = 13.sp), color = AppColors.TextSecondary)
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(AppShapes.InputBox)
                    .background(AppColors.FieldFill)
                    .border(1.dp, AppColors.FieldBorder, AppShapes.InputBox)
                    .mbClickable(pressedScale = 0.98f, onClickLabel = "Select unit") { unitExpanded = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selected.displayName,
                    style = AppTypography.Body1,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                MbIcon(icon = Ph.CaretDown.light, contentDescription = null, size = 16.dp, tint = AppColors.TextSecondary)
            }
            DropdownMenu(
                expanded = unitExpanded,
                onDismissRequest = { unitExpanded = false },
                modifier = Modifier.background(AppColors.SheetFill)
            ) {
                ServingUnit.entries.forEach { u ->
                    DropdownMenuItem(
                        text = { Text(u.displayName, style = AppTypography.Body1, color = AppColors.TextPrimary) },
                        onClick = {
                            onSelect(u)
                            unitExpanded = false
                        }
                    )
                }
            }
        }
    }
}
