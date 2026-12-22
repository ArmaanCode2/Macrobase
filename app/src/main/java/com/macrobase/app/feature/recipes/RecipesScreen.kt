package com.macrobase.app.feature.recipes

import androidx.compose.foundation.layout.imePadding
import com.macrobase.app.core.util.hasThousandsSeparator
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.feature.detail.formatQuantityForInput
import com.macrobase.app.feature.customfoods.readFormNumber
import com.macrobase.app.feature.customfoods.FormNumber
import com.macrobase.app.domain.model.ServingUnit
import androidx.compose.foundation.layout.width
import com.macrobase.app.domain.model.servingsWithSingleUnit
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.core.designsystem.components.MbEmptyState
import com.macrobase.app.feature.detail.loggedToMessage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.BoxWithConstraints
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.core.designsystem.components.slideSheetAway
import com.macrobase.app.core.designsystem.components.LocalMbMessages
import com.macrobase.app.core.designsystem.components.MbDialogButtonRow
import com.macrobase.app.core.designsystem.components.MbDialog
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import com.macrobase.app.core.designsystem.components.WriteFailedDialog
import com.macrobase.app.core.util.SafeWrites
import com.macrobase.app.core.designsystem.components.MbDelayedProgress
import com.macrobase.app.core.navigation.LocalDockInset
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.core.designsystem.components.MealAndDayPicker
import com.macrobase.app.core.designsystem.components.MbSheet
import com.macrobase.app.core.designsystem.components.MbTextField
import com.macrobase.app.core.designsystem.components.rememberSearchFocus
import androidx.compose.ui.focus.focusRequester
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbConfirmDialog
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbRowTile
import com.macrobase.app.core.designsystem.components.MbIconCircle
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.Ph
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Dimensions
import com.macrobase.app.core.designsystem.components.FoodResultItem
import com.macrobase.app.core.designsystem.components.PrimaryButton
import com.macrobase.app.core.util.PendingDelete
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.RecipeIngredient
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.RecipeRepository
import com.macrobase.app.domain.usecase.LogFoodUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.macrobase.app.core.config.DatabaseConfig
import com.macrobase.app.feature.detail.ServingChoice
import com.macrobase.app.feature.detail.gramsTotalLabel
import com.macrobase.app.feature.detail.servingGrams
import androidx.compose.runtime.rememberCoroutineScope
import com.macrobase.app.feature.basket.basketDateLabel
import com.macrobase.app.feature.dashboard.mealForTime
import com.macrobase.app.feature.detail.QUANTITY_INPUT_ERROR
import com.macrobase.app.feature.detail.parsePositiveQuantity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.util.UUID

import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The recipe form, as typed. It lives in the screen's ViewModel and saved state, not in the
 * composition, so rotation and the app being closed keep a half-built recipe (BUG-002).
 */
data class RecipeForm(
    val name: String = "",
    val servingsProduced: String = "4",
    val ingredients: List<RecipeIngredient> = emptyList(),
    /** What the whole dish weighs once cooked, in grams; empty when it was not weighed. */
    val cookedWeight: String = ""
) {
    /** The servings as a whole number of at least 1, or null: blank, "0" and "2.5" are refused (BUG-018). */
    val servingsCount: Int?
        get() = servingsProduced.trim().toIntOrNull()?.takeIf { it > 0 }

    /** The cooked weight, nothing when it is left empty, or why it is refused. */
    internal val cookedWeightInput: FormNumber
        get() = readFormNumber(cookedWeight, largeAmount = true).let {
            if (it.value == 0.0) FormNumber(null, COOKED_WEIGHT_INPUT_ERROR) else it
        }

    val canSave: Boolean
        get() = name.isNotBlank() && servingsCount != null && ingredients.isNotEmpty() && cookedWeightInput.error == null
}

private const val COOKED_WEIGHT_INPUT_ERROR = "Enter a weight above 0, or leave it empty"

/** The amount the log sheet starts with for [serving]: 1 serving, or the grams in one. */
internal fun recipeAmountText(serving: Serving, recipe: Recipe): String =
    formatQuantityForInput(Recipe.oneServingIn(serving, recipe.gramsPerServing))

/**
 * The amount typed in the log sheet, or why it is refused. "1,200" grams would be read as 1.2, and
 * the sheet shows no calories that would give it away.
 */
internal fun recipeAmountInput(text: String, byGrams: Boolean): FormNumber {
    if (byGrams && hasThousandsSeparator(text)) return FormNumber(null, "Leave out the thousands separator")
    val amount = parsePositiveQuantity(text)
    return FormNumber(amount, if (amount == null) QUANTITY_INPUT_ERROR else null)
}

internal const val SERVINGS_INPUT_ERROR = "Enter a whole number of servings, 1 or more"

/**
 * The Add Ingredient dialog. It lives in the ViewModel, so rotation keeps a half-picked ingredient
 * (BUG-019). No [food] yet means the search step.
 */
data class IngredientPicker(
    val query: String = "",
    val results: List<Food> = emptyList(),
    val searchError: String? = null,
    val food: Food? = null,
    val serving: Serving? = null,
    val quantityText: String = "1"
) {
    val servings: List<Serving>
        get() = food?.let(::ingredientServings).orEmpty()

    val quantity: Double?
        get() = parsePositiveQuantity(quantityText)

    /** Grams of what will be added, or null when the serving has no weight. */
    val totalGrams: Double?
        get() = quantity?.let { servingGrams(serving, it) }

    /** The ingredient to add, or null until a food, a serving and a valid amount are chosen. */
    fun ingredient(): RecipeIngredient? {
        val chosen = food ?: return null
        val portion = serving ?: return null
        val amount = quantity ?: return null
        return RecipeIngredient(food = chosen, serving = portion, quantity = amount)
    }
}

/** The ingredient results' height when the dialog has room for it, and the least they are given. */
internal val IngredientResultsHeight = 220.dp
internal val IngredientResultsMinHeight = 96.dp

/**
 * How tall "Add ingredient"'s results are, in pixels, under a search field [fieldPx] tall when the
 * dialog leaves [roomPx] for the two: [fullPx] when there is room, what is left under the field
 * when there is less (the keyboard is up), and never less than [minPx]. Only at [minPx] can the
 * two be taller than [roomPx], and only then does the search step scroll as a whole.
 */
internal fun ingredientResultsHeightPx(roomPx: Int, fieldPx: Int, minPx: Int, fullPx: Int): Int =
    (roomPx - fieldPx).coerceIn(minPx, maxOf(minPx, fullPx))

/** The servings Add Ingredient offers: the food's own, and "1 g" or "1 ml" when it has neither (BUG-019). */
internal fun ingredientServings(food: Food): List<Serving> = food.servingsWithSingleUnit()

data class RecipesListUiState(
    val isLoading: Boolean = true,
    val recipes: List<Recipe> = emptyList()
)

class RecipesViewModel(
    private val recipeRepository: RecipeRepository,
    private val foodRepository: com.macrobase.app.domain.repository.FoodRepository,
    private val addFoodToBasketUseCase: com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase,
    private val commitSingleBasketItemUseCase: com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase,
    private val removeBasketItemUseCase: com.macrobase.app.domain.usecase.basket.RemoveBasketItemUseCase,
    private val savedState: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _form = MutableStateFlow(
        RecipeForm(
            name = savedState[FORM_NAME_KEY] ?: "",
            servingsProduced = savedState[FORM_SERVINGS_KEY] ?: "4",
            ingredients = savedState.get<String>(FORM_INGREDIENTS_KEY)?.let { recipeRepository.decodeIngredients(it) } ?: emptyList(),
            cookedWeight = savedState[FORM_COOKED_WEIGHT_KEY] ?: ""
        )
    )
    /** The edit screen's form; see [RecipeForm]. */
    val form: StateFlow<RecipeForm> = _form.asStateFlow()

    private val _existingRecipe = MutableStateFlow<Recipe?>(null)
    /** The stored recipe the form edits; null for a new one, and until it has loaded. */
    val existingRecipe: StateFlow<Recipe?> = _existingRecipe.asStateFlow()

    private val _editLoadFinished = MutableStateFlow(false)
    /** True once [openForEdit] has its answer: the recipe, no recipe, or a failure to read it. */
    val editLoadFinished: StateFlow<Boolean> = _editLoadFinished.asStateFlow()

    private val _editLoadFailed = MutableStateFlow(false)
    /** True when the stored recipe could not be read: its id is not known, so the form neither saves nor deletes. */
    val editLoadFailed: StateFlow<Boolean> = _editLoadFailed.asStateFlow()

    /**
     * The stored recipe [openForEdit] was asked for; 0 for a new one. Kept in the saved state, so a
     * ViewModel brought back after the app was closed knows it is an edit and refuses to write
     * until the recipe has loaded again (audit of 13 Dec, BUG-005).
     */
    private var editRecipeId: Long
        get() = savedState[EDIT_ID_KEY] ?: 0L
        set(value) {
            savedState[EDIT_ID_KEY] = value
        }

    /** True while a load runs, so a rotation does not start a second. In memory only: a ViewModel brought back loads again. */
    private var loadRunning = false

    /** Where the recipe being edited stands now ([recipeEditState]). */
    private fun editState(): RecipeEditState =
        recipeEditState(editRecipeId, _editLoadFinished.value, recipeFound = _existingRecipe.value != null, loadFailed = _editLoadFailed.value)

    fun updateForm(change: (RecipeForm) -> RecipeForm) {
        val before = _form.value
        val after = change(before)
        _form.value = after
        savedState[FORM_NAME_KEY] = after.name
        savedState[FORM_SERVINGS_KEY] = after.servingsProduced
        savedState[FORM_COOKED_WEIGHT_KEY] = after.cookedWeight
        if (after.ingredients != before.ingredients) {
            savedState[FORM_INGREDIENTS_KEY] = recipeRepository.encodeIngredients(after.ingredients)
        }
    }

    /**
     * Loads the recipe to edit, once: not again once it is in or known to be gone, nor while a load
     * runs. A load that failed is tried again ("Try again"). A form brought back after the app was
     * closed keeps what was typed; the recipe fills only a form never touched.
     */
    fun openForEdit(recipeId: Long) {
        if (recipeId <= 0L) return
        editRecipeId = recipeId
        if (_existingRecipe.value != null || loadRunning || (_editLoadFinished.value && !_editLoadFailed.value)) return
        loadRunning = true
        _editLoadFinished.value = false
        _editLoadFailed.value = false
        // A read, not a write: a failure (the database unreadable) shows in the form's own line with
        // Try again, never as the "Not saved" dialog and vibration of a failed save, and never closes
        // the app; it used to escape this coroutine (audit of 13 Dec, BUG-005)
        viewModelScope.launch {
            var answered = false
            try {
                val found = recipeRepository.getRecipeById(recipeId)
                if (found != null) {
                    _existingRecipe.value = found
                    if (!savedState.contains(FORM_NAME_KEY)) updateForm { found.toForm() }
                }
                answered = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("RecipesViewModel", "The recipe could not be read: ${e.message}", e)
            } finally {
                // The failure is known before the load is finished, so a failed load never reads as a recipe that is gone
                if (!answered) _editLoadFailed.value = true
                loadRunning = false
                // After the form is filled, so the fields are first drawn with the recipe in them
                _editLoadFinished.value = true
            }
        }
    }

    private fun Recipe.toForm() = RecipeForm(name, servingsProduced.toString(), ingredients, cookedWeightGrams?.let { formatQuantityForInput(it) } ?: "")

    /** What the edit screen shows now ([recipeEditView]); the screen draws it for its route's id from the first frame. */
    internal fun editView(recipeId: Long = editRecipeId): RecipeEditView =
        recipeEditView(recipeId, _editLoadFinished.value, recipeFound = _existingRecipe.value != null, loadFailed = _editLoadFailed.value, form = _form.value)

    /** True when leaving now would lose something the user entered. */
    fun hasUnsavedChanges(): Boolean = _form.value != (_existingRecipe.value?.toForm() ?: RecipeForm())

    val uiState: StateFlow<RecipesListUiState> = recipeRepository.observeRecipes().map { list ->
        RecipesListUiState(
            isLoading = false,
            recipes = list
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = RecipesListUiState(isLoading = true)
    )

    val recipes: StateFlow<List<Recipe>> = recipeRepository.observeRecipes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Saves and deletes, and the message of the last one that failed (BUG-022). */
    val writes = SafeWrites(viewModelScope)

    /** Set from the first Save tap; a second tap must not create the recipe twice (BUG-011). */
    private var saveInFlight = false

    fun saveRecipe(recipe: Recipe, onComplete: () -> Unit) {
        // Not before the recipe being edited has loaded, nor after it could not be read: its id is
        // not known, and the save would store a second recipe (audit of 13 Dec, BUG-005). Before
        // the one-save guard, so a refused tap does not block the next
        val state = editState()
        if (!recipeWritesAllowed(state)) return
        if (saveInFlight) return
        saveInFlight = true
        // An edit writes over the recipe it loaded, whatever id it is given; one that is gone is stored anew
        val target = recipeSaveTarget(state, _existingRecipe.value, recipe)
        // A failed save keeps the form and allows a retry, with a message (BUG-022)
        writes.launch(onSaved = onComplete, onFailed = { saveInFlight = false }) {
            if (target.id > 0) {
                recipeRepository.updateRecipe(target)
            } else {
                recipeRepository.createRecipe(target)
            }
        }
    }

    /** The recipe a delete button asked about, by row id. */
    val pendingDelete = PendingDelete<Long>()

    /** [onDeleted] runs once the recipe is gone; a delete that failed shows its message instead. */
    fun confirmDelete(onDeleted: () -> Unit = {}) {
        pendingDelete.confirm()?.let { deleteRecipe(it, onDeleted) }
    }

    fun deleteRecipe(recipeId: Long, onComplete: () -> Unit) {
        // As a save: an edit form deletes nothing before its recipe has loaded, and then only the
        // recipe it loaded (nothing when that recipe is gone). The list's ViewModel is never an edit
        val state = editState()
        if (!recipeWritesAllowed(state)) return
        val target = if (state == RecipeEditState.New) recipeId else _existingRecipe.value?.id ?: return
        writes.launch(onSaved = onComplete) { recipeRepository.deleteRecipe(target) }
    }

    private val _ingredientPicker = MutableStateFlow<IngredientPicker?>(null)
    /** The Add Ingredient dialog, or null while it is closed. */
    val ingredientPicker: StateFlow<IngredientPicker?> = _ingredientPicker.asStateFlow()

    fun openIngredientPicker() {
        _ingredientPicker.value = IngredientPicker()
    }

    private var ingredientSearch: Job? = null

    fun closeIngredientPicker() {
        ingredientSearch?.cancel()
        _ingredientPicker.value = null
    }

    /** One search at a time, once typing pauses, as Search runs; a blank query clears the list (BUG-026). */
    fun onIngredientQuery(query: String) {
        _ingredientPicker.update { it?.copy(query = query) }
        ingredientSearch?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _ingredientPicker.update { it?.copy(results = emptyList(), searchError = null) }
            return
        }
        ingredientSearch = viewModelScope.launch {
            delay(DatabaseConfig.SEARCH_DEBOUNCE_MILLIS)
            try {
                val found = foodRepository.searchFoods(trimmed, limit = 20)
                _ingredientPicker.update { it?.copy(results = found, searchError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ingredientPicker.update { it?.copy(results = emptyList(), searchError = "Failed to perform search.") }
            }
        }
    }

    fun selectIngredientFood(food: Food) {
        _ingredientPicker.update { it?.copy(food = food, serving = food.defaultServing ?: ingredientServings(food).first()) }
    }

    fun selectIngredientServing(serving: Serving) {
        _ingredientPicker.update { it?.copy(serving = serving) }
    }

    fun onIngredientQuantity(text: String) {
        _ingredientPicker.update { it?.copy(quantityText = text) }
    }

    /** Adds the picked ingredient to the form and closes the dialog. */
    fun addPickedIngredient() {
        val ingredient = _ingredientPicker.value?.ingredient() ?: return
        updateForm { it.copy(ingredients = it.ingredients + ingredient) }
        closeIngredientPicker()
    }

    /** Puts [amount] of the recipe in the basket, in one of its [Recipe.servingsToLog], and returns the basket item id. */
    private fun stageRecipe(recipe: Recipe, mealType: MealType, date: LocalDate, amount: Double, serving: Serving): String {
        // The recipe's own servings ("Serving", as in diary entries logged by earlier versions, and
        // "1 g" when it was weighed) so basket edits scale it
        val recipeFood = recipe.toFood().copy(servings = recipe.servingsToLog)
        return addFoodToBasketUseCase(
            food = recipeFood,
            serving = serving,
            quantity = amount,
            calculatedNutrition = recipeFood.nutritionFor(serving, amount),
            date = date,
            mealType = mealType
        )
    }

    /**
     * "Log to Diary": logs the recipe now. Like Food Detail's Log button it passes through the
     * basket (AGENTS.md section 5) and is committed at once (BUG-015).
     */
    fun logRecipeToDiary(
        recipe: Recipe,
        mealType: MealType,
        date: LocalDate,
        amount: Double,
        serving: Serving,
        onComplete: () -> Unit,
        onError: (String) -> Unit = {}
    ) {
        if (!amount.isFinite() || amount <= 0.0) {
            onError(com.macrobase.app.feature.detail.QUANTITY_INPUT_ERROR)
            return
        }
        viewModelScope.launch {
            val itemId = stageRecipe(recipe, mealType, date, amount, serving)
            commitSingleBasketItemUseCase(itemId)
                .onSuccess { onComplete() }
                .onFailure {
                    // Not logged: take the staged copy back out, so a retry cannot leave a duplicate behind
                    removeBasketItemUseCase(itemId)
                    onError("Couldn't log this recipe. Please try again.")
                }
        }
    }

    /** "Add to Basket": stages the recipe so it can be logged together with other foods. */
    fun addRecipeToBasket(
        recipe: Recipe,
        mealType: MealType,
        date: LocalDate,
        amount: Double,
        serving: Serving,
        onComplete: () -> Unit
    ) {
        if (!amount.isFinite() || amount <= 0.0) return
        stageRecipe(recipe, mealType, date, amount, serving)
        onComplete()
    }

    private companion object {
        const val FORM_NAME_KEY = "recipe_form_name"
        const val FORM_SERVINGS_KEY = "recipe_form_servings"
        const val FORM_COOKED_WEIGHT_KEY = "recipe_form_cooked_weight"
        const val FORM_INGREDIENTS_KEY = "recipe_form_ingredients"
        const val EDIT_ID_KEY = "recipe_edit_id"
    }
}

@Composable
fun RecipesScreen(
    viewModel: RecipesViewModel,
    onCreateClick: () -> Unit,
    onEditClick: (Long) -> Unit,
    /** A recipe was logged to this day. */
    onLogSuccess: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    /** The meal and day this screen was opened for; otherwise the meal for the time, today. */
    logMeal: MealType? = null,
    logDate: LocalDate? = null,
    /** "View" on "<recipe> added to basket": opens the basket. */
    onOpenBasket: () -> Unit = {},
    /** The recipe whose log sheet opens with this screen, or null; [onLogRecipeOpened] forgets it. */
    logRecipeId: Long? = null,
    onLogRecipeOpened: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var recipeToLog by remember { mutableStateOf<Recipe?>(null) }
    // The app's shared message pill, above the dock: "added to basket" reads as every other confirmation does
    val messages = LocalMbMessages.current
    val haptics = rememberMbHaptics()
    val listState = rememberLazyListState()
    ReportContentScrolled(listState.rememberIsScrolled())

    // Once the recipes are read; a recipe deleted meanwhile opens nothing
    LaunchedEffect(logRecipeId, uiState.isLoading) {
        if (logRecipeId != null && !uiState.isLoading) {
            recipeToLog = uiState.recipes.firstOrNull { it.id == logRecipeId }
            onLogRecipeOpened()
        }
    }

    WriteFailedDialog(viewModel.writes)
    val deleteRequest by viewModel.pendingDelete.request.collectAsState()
    deleteRequest?.let {
        MbConfirmDialog(
            title = "Delete ${it.label}?",
            text = "Its ingredient list goes with it, and this cannot be undone. Entries already in your diary stay as they are.",
            confirmText = "Delete",
            // Deleted: felt once it is gone
            onConfirm = { viewModel.confirmDelete { haptics.confirm() } },
            onDismiss = { viewModel.pendingDelete.cancel() }
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (uiState.isLoading) {
            // A spinner only if the recipes take a while, so a quick load never flashes one
            MbDelayedProgress(modifier = Modifier.fillMaxSize())
        } else if (uiState.recipes.isEmpty()) {
            MbEmptyState(
                icon = Ph.CookingPot.light,
                title = "My recipes",
                text = "Build multi-ingredient recipes with automatic per-serving nutrition calculation.",
                actionText = "Create new recipe",
                actionIcon = Ph.Plus.regular,
                onAction = onCreateClick,
                modifier = Modifier.padding(top = AppSpacing.xl)
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AppSpacing.screenMargin,
                    end = AppSpacing.screenMargin,
                    top = AppSpacing.sm,
                    bottom = LocalDockInset.current + AppSpacing.md
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "count") {
                    Text(
                        text = "Saved recipes (${uiState.recipes.size})",
                        style = AppTypography.Caption,
                        color = AppColors.TextMuted
                    )
                }
                items(uiState.recipes, key = { it.id }) { recipe ->
                    RecipeCard(
                        recipe = recipe,
                        onLogClick = { recipeToLog = recipe },
                        onEditClick = { onEditClick(recipe.id) },
                        onDeleteClick = { viewModel.pendingDelete.ask(recipe.id, recipe.name) }
                    )
                }
                item(key = "create") {
                    MbButton(
                        text = "Create recipe",
                        onClick = onCreateClick,
                        icon = Ph.Plus.regular,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    )
                }
            }
        }
    }

    // Log Recipe sheet: one action at a time, so a second tap before it closes never logs twice (BUG-011)
    recipeToLog?.let { recipe ->
        LogRecipeSheet(
            recipe = recipe,
            viewModel = viewModel,
            logMeal = logMeal,
            logDate = logDate,
            // The sheet slides away after an action and then calls this, before what follows
            onDismiss = { recipeToLog = null },
            // Logged: the message and the tick, as Food Detail's Log, then Home. The message is the
            // scaffold's, so it stays up there
            onLogged = { message, day ->
                messages.show(message)
                haptics.confirm()
                onLogSuccess(day)
            },
            // In the basket: the message with "View", and the tick, as Food Detail's "Add to basket"
            onAddedToBasket = { recipeName ->
                messages.show("$recipeName added to basket", "View", onOpenBasket)
                haptics.confirm()
            }
        )
    }
}

/**
 * The recipe's log sheet: the meal, the number of servings (or grams, for a recipe that was weighed
 * once cooked), then "Add to basket" or "Log to diary".
 * The log goes to [logDate], or to today when it has none. It stays open while logging, so a failure
 * is shown here rather than lost.
 *
 * Once an action has worked the sheet slides away, then calls [onDismiss], then [onAddedToBasket]
 * or [onLogged]: they say what follows and must not take the sheet off the screen themselves.
 * [onLogged] is given the confirmation, "Logged to Dinner" or "Logged to Dinner, yesterday", in
 * Food Detail's words ([loggedToMessage]), and the day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogRecipeSheet(
    recipe: Recipe,
    viewModel: RecipesViewModel,
    logMeal: MealType?,
    logDate: LocalDate?,
    onDismiss: () -> Unit,
    onLogged: (String, LocalDate) -> Unit,
    onAddedToBasket: (String) -> Unit
) {
    var selectedMeal by remember { mutableStateOf(logMeal ?: mealForTime(LocalTime.now())) }
    val servingsToLog = remember(recipe) { recipe.servingsToLog }
    var serving by remember { mutableStateOf(servingsToLog.first()) }
    val byGrams = serving.unit == ServingUnit.GRAMS
    var amountText by remember { mutableStateOf("1") }
    var submitted by remember { mutableStateOf(false) }
    // Set once an action has worked and the sheet is sliding away
    var closing by remember { mutableStateOf(false) }
    var logError by remember { mutableStateOf<String?>(null) }
    val amountInput = recipeAmountInput(amountText, byGrams)
    val amount = amountInput.value
    val today = LocalDate.now()
    val submittedNow by rememberUpdatedState(submitted)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        // A swipe or a tap outside does not close it while an action runs; the slide after the action does
        confirmValueChange = { value -> value != SheetValue.Hidden || !submittedNow || closing }
    )
    val scope = rememberCoroutineScope()
    // The action has worked: the sheet slides away instead of vanishing, then [then] follows. The
    // buttons stay off (submitted), so nothing acts twice while it slides
    fun slideAwayThen(then: () -> Unit) {
        closing = true
        scope.launch { slideSheetAway(hide = { sheetState.hide() }, dismiss = onDismiss, then = then) }
    }

    MbSheet(
        onDismiss = { if (!submitted) onDismiss() },
        title = "Log recipe: ${recipe.name}",
        sheetState = sheetState,
        footer = {
            MbButton(
                text = "Add to basket",
                kind = MbButtonKind.Secondary,
                enabled = !submitted && amount != null,
                onClick = {
                    val qty = amount
                    if (submitted || qty == null) return@MbButton
                    submitted = true
                    val recipeName = recipe.name
                    viewModel.addRecipeToBasket(recipe, selectedMeal, logDate ?: LocalDate.now(), qty, serving) {
                        slideAwayThen { onAddedToBasket(recipeName) }
                    }
                }
            )
            MbButton(
                text = "Log to diary",
                enabled = !submitted && amount != null,
                modifier = Modifier.weight(1f),
                onClick = {
                    val qty = amount
                    if (submitted || qty == null) return@MbButton
                    submitted = true
                    logError = null
                    // The meal and day as they are at the tap, which the log goes to and the message names
                    val meal = selectedMeal
                    val day = logDate ?: LocalDate.now()
                    viewModel.logRecipeToDiary(
                        recipe = recipe,
                        mealType = meal,
                        date = day,
                        amount = qty,
                        serving = serving,
                        // Called once the log is saved, so the write never waits for the slide. Today
                        // is read then, as Food Detail reads it once its log is saved (BUG-040)
                        onComplete = { slideAwayThen { onLogged(loggedToMessage(meal, day, LocalDate.now()), day) } },
                        onError = { message ->
                            submitted = false
                            logError = message
                        }
                    )
                }
            )
        }
    ) {
        Text(
            "Choose meal slot and amount to log:",
            style = AppTypography.Body2,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
        )
        MealAndDayPicker(
            selectedMeal = selectedMeal,
            selectedDate = logDate ?: today,
            today = today,
            onMealSelected = { selectedMeal = it },
            onDateSelected = {},
            header = "Log to ${mealLabel(selectedMeal)}, ${basketDateLabel(logDate ?: today, today)}",
            showDays = false
        )
        Spacer(modifier = Modifier.height(AppSpacing.lg))
        recipe.gramsPerServing?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                servingsToLog.forEach { choice ->
                    MbChip(
                        text = if (choice.unit == ServingUnit.GRAMS) "Grams" else "Servings",
                        selected = choice == serving,
                        onClick = {
                            if (choice != serving) {
                                serving = choice
                                amountText = recipeAmountText(choice, recipe)
                            }
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(AppSpacing.md))
        }
        MbTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = if (byGrams) "Grams" else "Number of servings",
            helpText = recipe.gramsPerServing?.let { "1 serving weighs about ${wholeNumber(it)} g" },
            errorText = amountInput.error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth()
        )
        logError?.let { error ->
            Spacer(modifier = Modifier.height(AppSpacing.xs))
            Text(error, style = AppTypography.Body2, color = AppColors.Error)
        }
    }
}

@Composable
fun RecipeCard(
    recipe: Recipe,
    onLogClick: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val perServing = recipe.nutritionPerServing

    MbPanel(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MbIconCircle(icon = Ph.CookingPot.light, size = 40.dp, iconSize = 20.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = recipe.name,
                    style = AppTypography.Header2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${recipe.servingsProduced} ${if (recipe.servingsProduced == 1) "serving" else "servings"} \u2022 " +
                        "${recipe.ingredients.size} ${if (recipe.ingredients.size == 1) "ingredient" else "ingredients"}",
                    style = AppTypography.Body2.copy(fontSize = 13.sp),
                    color = AppColors.TextSecondary
                )
            }
        }

        Text(
            text = "${wholeNumber(perServing.calories)} kcal per serving",
            style = AppTypography.Header3,
            color = AppColors.TextPrimary,
            modifier = Modifier.padding(top = 12.dp)
        )

        // Macro summary line
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            Text(text = "Protein ${String.format(Locale.US, "%.1f", perServing.proteinGrams)} g", style = AppTypography.Body2.copy(fontSize = 13.sp), color = AppColors.MacroProtein)
            Text(text = "Carbs ${String.format(Locale.US, "%.1f", perServing.carbsGrams)} g", style = AppTypography.Body2.copy(fontSize = 13.sp), color = AppColors.MacroCarbs)
            Text(text = "Fat ${String.format(Locale.US, "%.1f", perServing.fatGrams)} g", style = AppTypography.Body2.copy(fontSize = 13.sp), color = AppColors.MacroFat)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MbButton(
                text = "Log recipe",
                onClick = onLogClick,
                kind = MbButtonKind.Secondary,
                minHeight = 40.dp
            )
            Spacer(modifier = Modifier.weight(1f))
            // Named for their recipe, so a screen reader moving through the list hears which one each is for
            MbIconButton(icon = Ph.PencilSimple.light, contentDescription = "Edit ${recipe.name}", onClick = onEditClick, size = 40.dp, iconSize = 18.dp)
            Spacer(modifier = Modifier.width(8.dp))
            MbIconButton(icon = Ph.Trash.light, contentDescription = "Delete ${recipe.name}", onClick = onDeleteClick, size = 40.dp, iconSize = 18.dp)
        }
    }
}

@Composable
fun EditRecipeScreen(
    recipeId: Long = 0L,
    viewModel: RecipesViewModel,
    onSaveSuccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val form by viewModel.form.collectAsState()
    val existingRecipe by viewModel.existingRecipe.collectAsState()
    val editLoadFinished by viewModel.editLoadFinished.collectAsState()
    val editLoadFailed by viewModel.editLoadFailed.collectAsState()
    val name = form.name
    val servingsProduced = form.servingsProduced
    val ingredients = form.ingredients

    var showDiscardPrompt by remember { mutableStateOf(false) }

    LaunchedEffect(recipeId) { viewModel.openForEdit(recipeId) }
    WriteFailedDialog(viewModel.writes)

    // Where the recipe stands, from the route's id: an edit says "Edit" before its recipe has loaded,
    // waits for it, and says when it is gone or could not be read (audit of 13 Dec, BUG-005). The
    // view the ViewModel gives (editView), except that the fields of a deleted recipe, once shown,
    // stay when they are all cleared
    var keptGoneFields by rememberSaveable { mutableStateOf(false) }
    val view = recipeEditView(recipeId, editLoadFinished, recipeFound = existingRecipe != null, loadFailed = editLoadFailed, form = form, keptGoneFields = keptGoneFields)
    LaunchedEffect(view.state, view.showsFields) { if (view.state == RecipeEditState.Gone && view.showsFields) keptGoneFields = true }
    val editState = view.state
    val showsFields = view.showsFields
    val isEditing = recipeFormIsEditing(recipeId, editLoadFinished, recipeFound = existingRecipe != null)

    BackHandler(enabled = viewModel.hasUnsavedChanges()) { showDiscardPrompt = true }
    if (showDiscardPrompt) {
        val prompt = recipeLeavePrompt(showsFields)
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

    val servingsCount = form.servingsCount
    // The ViewModel decides which stored recipe a save writes over, so no id or uuid is given here
    val tempRecipe = Recipe(
        name = name,
        // An invalid count shows the live totals as for 1 serving; Save stays off until it is fixed
        servingsProduced = servingsCount ?: 1,
        ingredients = ingredients,
        savedNutritionPerServing = existingRecipe?.savedNutritionPerServing,
        cookedWeightGrams = form.cookedWeightInput.value
    )

    val totalNutr = tempRecipe.totalNutrition
    val perServingNutr = tempRecipe.nutritionPerServing

    val scrollState = rememberScrollState()
    ReportContentScrolled(scrollState.rememberIsScrolled())

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(scrollState)
            .padding(horizontal = AppSpacing.screenMargin, vertical = AppSpacing.sm)
    ) {
        Text(text = if (recipeId > 0L) "Edit recipe" else "Create recipe", style = AppTypography.Header1)
        Spacer(modifier = Modifier.height(AppSpacing.lg))

        view.line?.let { line ->
            // Read out when it appears: it says what Save does, that Update waits for the stored
            // recipe, or why there are no fields
            Text(
                text = line,
                style = AppTypography.Body2,
                color = if (view.lineIsError) AppColors.Error else AppColors.TextSecondary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            Spacer(modifier = Modifier.height(AppSpacing.lg))
        }

        if (view.offersTryAgain) {
            // The stored recipe could not be read: no fields to type into, only what happened and a
            // way to read it again. Save stays refused until it opens
            MbButton(
                text = "Try again",
                onClick = { viewModel.openForEdit(recipeId) },
                icon = Ph.ArrowCounterClockwise.regular,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (view.offersGoBack) {
            // Deleted, with nothing typed: empty fields would only offer to save a blank recipe anew
            MbButton(
                text = "Go back",
                onClick = onSaveSuccess,
                icon = Ph.ArrowLeft.regular,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (!showsFields) {
            // The stored recipe is on its way: its fields are drawn once it is here, never empty first
            MbDelayedProgress(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            )
        } else {
            MbTextField(
                value = name,
                onValueChange = { text -> viewModel.updateForm { it.copy(name = text) } },
                label = "Recipe name *",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(AppSpacing.md))

            MbTextField(
                value = servingsProduced,
                onValueChange = { text -> viewModel.updateForm { it.copy(servingsProduced = text) } },
                label = "Servings produced *",
                errorText = if (servingsCount == null) SERVINGS_INPUT_ERROR else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(AppSpacing.md))

            MbTextField(
                value = form.cookedWeight,
                onValueChange = { text -> viewModel.updateForm { it.copy(cookedWeight = text) } },
                label = "Cooked weight (optional)",
                suffix = "g",
                helpText = "Weigh the whole dish once cooked to log it by grams",
                errorText = form.cookedWeightInput.error,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(AppSpacing.lg))

            // Running Live Nutrition Card
            MbPanel(modifier = Modifier.fillMaxWidth()) {
                Text(text = "Live nutrition (per serving)", style = AppTypography.Caption, color = AppColors.TextSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                ) {
                    Text(
                        text = wholeNumber(perServingNutr.calories),
                        style = AppTypography.BigStat,
                        color = AppColors.TextPrimary,
                        modifier = Modifier.alignByBaseline()
                    )
                    Text(
                        text = "kcal",
                        style = AppTypography.HeroUnit,
                        modifier = Modifier
                            .alignByBaseline()
                            .padding(start = 8.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Protein: ${String.format(Locale.US, "%.1f", perServingNutr.proteinGrams)}g", style = AppTypography.Body2, color = AppColors.MacroProtein)
                    Text(text = "Carbs: ${String.format(Locale.US, "%.1f", perServingNutr.carbsGrams)}g", style = AppTypography.Body2, color = AppColors.MacroCarbs)
                    Text(text = "Fat: ${String.format(Locale.US, "%.1f", perServingNutr.fatGrams)}g", style = AppTypography.Body2, color = AppColors.MacroFat)
                }
            }

            Spacer(modifier = Modifier.height(AppSpacing.lg))

            // Ingredients Section Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Ingredients (${ingredients.size})", style = AppTypography.Header2)
                MbButton(
                    text = "Add ingredient",
                    onClick = { viewModel.openIngredientPicker() },
                    icon = Ph.Plus.regular,
                    minHeight = 40.dp
                )
            }

            Spacer(modifier = Modifier.height(AppSpacing.md))

            if (ingredients.isEmpty()) {
                MbPanel(modifier = Modifier.fillMaxWidth()) {
                    val emptyText = if (existingRecipe?.ingredients?.isEmpty() == true) {
                        // Recipes saved by older versions kept only their per-serving totals
                        "This recipe's ingredient list was not saved by an older version, so it shows its stored totals. Add all of its ingredients again; saving replaces those totals."
                    } else {
                        "No ingredients added yet. Tap Add ingredient above."
                    }
                    Text(text = emptyText, style = AppTypography.Body2, color = AppColors.TextSecondary)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.rowGap)) {
                    ingredients.forEachIndexed { index, ing ->
                        MbRowTile(
                            title = ing.food.name,
                            subtitle = "${String.format(Locale.US, "%.1f", ing.quantity)} \u00D7 ${ing.serving.description}",
                            icon = Ph.ForkKnife.light,
                            value = "${wholeNumber(ing.nutrition.calories)} kcal",
                            showChevron = false
                        ) {
                            MbIconButton(
                                icon = Ph.X.light,
                                contentDescription = "Remove",
                                onClick = { viewModel.updateForm { it.copy(ingredients = it.ingredients.filterIndexed { i, _ -> i != index }) } },
                                size = 40.dp,
                                iconSize = 18.dp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(AppSpacing.xl))

            // Not before an edit's recipe has loaded, nor after it could not be read (audit of 13 Dec, BUG-005)
            PrimaryButton(
                text = if (isEditing) "Update recipe" else "Save recipe",
                enabled = view.canSave,
                onClick = {
                    viewModel.saveRecipe(tempRecipe, onComplete = onSaveSuccess)
                }
            )
        }
        Spacer(modifier = Modifier.height(AppSpacing.xxl))
    }

    // Add Ingredient: the dialog's state is in the ViewModel, so rotation keeps it (BUG-019)
    val picker by viewModel.ingredientPicker.collectAsState()
    picker?.let { current ->
        // One dialog for both steps, so picking a food keeps its window and the keyboard
        MbDialog(
            onDismiss = { viewModel.closeIngredientPicker() },
            title = "Add ingredient",
            // The results are the one thing that scrolls, so the search field stays in view above them
            scrollContent = false,
            // "Add to recipe" is there only once a food is chosen; before that, Cancel alone
            buttons = {
                MbDialogButtonRow {
                    MbButton(text = "Cancel", kind = MbButtonKind.Secondary, onClick = { viewModel.closeIngredientPicker() })
                    if (current.food != null) {
                        MbButton(
                            text = "Add to recipe",
                            enabled = current.ingredient() != null,
                            onClick = { viewModel.addPickedIngredient() }
                        )
                    }
                }
            }
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val chosen = current.food
                if (chosen == null) {
                    // "Add ingredient" opens straight into the search, keyboard up
                    val ingredientFocus = rememberSearchFocus()
                    // The field and the results are laid out once, whether or not the step scrolls, so the
                    // field keeps its focus (and the keyboard stays up) when the window changes height
                    IngredientSearchStep(
                        field = {
                            MbTextField(
                                value = current.query,
                                onValueChange = { viewModel.onIngredientQuery(it) },
                                placeholder = "Search ingredient...",
                                leadingIcon = Ph.MagnifyingGlass.light,
                                modifier = Modifier.fillMaxWidth().focusRequester(ingredientFocus)
                            )
                            Spacer(modifier = Modifier.height(AppSpacing.sm))
                            current.searchError?.let { error ->
                                Text(text = error, style = AppTypography.Body2, color = AppColors.Error)
                            }
                        },
                        results = {
                            // The height IngredientSearchStep gives it: 220 dp when there is room, never under 96 dp
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(current.results) { food ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .mbClickable(pressedScale = 0.98f) { viewModel.selectIngredientFood(food) }
                                            .padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(text = food.name, style = AppTypography.Body1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(text = "${wholeNumber(food.nutrition.calories)} kcal ${food.nutritionBasisLabel}", style = AppTypography.Caption, color = AppColors.TextSecondary)
                                    }
                                    HorizontalDivider(color = AppColors.Divider)
                                }
                            }
                        }
                    )
                } else {
                    // This step has no list, so it scrolls as a whole when the screen is short
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(text = chosen.name, style = AppTypography.Header3)
                        Spacer(modifier = Modifier.height(AppSpacing.md))

                        MbTextField(
                            value = current.quantityText,
                            onValueChange = { viewModel.onIngredientQuantity(it) },
                            label = "Quantity",
                            errorText = if (current.quantity == null) QUANTITY_INPUT_ERROR else null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth()
                        )
                        // The amount in grams, so 250 typed against "100 g" reads as 25000 g (BUG-019)
                        current.totalGrams?.let { grams ->
                            Text(
                                text = gramsTotalLabel(grams),
                                style = AppTypography.Body2,
                                color = AppColors.TextSecondary,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        ServingChoice(
                            food = chosen,
                            servings = current.servings,
                            selected = current.serving,
                            onSelect = { viewModel.selectIngredientServing(it) },
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * "Add ingredient"'s search step: [field] above [results]. The results are 220 dp when the dialog
 * has room and give way to what is left under the field when it has less, so the field stays in
 * view and the list is the one thing that scrolls. They never go under 96 dp: on a window too
 * short for that (landscape, split screen, large text, the keyboard up) the step scrolls as a
 * whole instead, and the results keep that fixed height ([ingredientResultsHeightPx]). The list
 * always has a fixed height, so it is never measured inside an unbounded scroll.
 */
@Composable
private fun IngredientSearchStep(field: @Composable () -> Unit, results: @Composable () -> Unit) {
    val density = LocalDensity.current
    val minPx = with(density) { IngredientResultsMinHeight.roundToPx() }
    val fullPx = with(density) { IngredientResultsHeight.roundToPx() }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        // What the dialog leaves for the step: the window less its title and its buttons
        val roomPx = constraints.maxHeight
        Layout(
            content = {
                Column(modifier = Modifier.fillMaxWidth()) { field() }
                Box(modifier = Modifier.fillMaxWidth()) { results() }
            },
            // While the two fit there is nothing to scroll; they are taller than the room only with the results at 96 dp
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val fieldPlaceable = measurables[0].measure(Constraints(minWidth = width, maxWidth = width))
            val resultsHeight = ingredientResultsHeightPx(roomPx, fieldPlaceable.height, minPx, fullPx)
            val resultsPlaceable = measurables[1].measure(Constraints.fixed(width, resultsHeight))
            layout(width, fieldPlaceable.height + resultsPlaceable.height) {
                fieldPlaceable.placeRelative(0, 0)
                resultsPlaceable.placeRelative(0, fieldPlaceable.height)
            }
        }
    }
}
