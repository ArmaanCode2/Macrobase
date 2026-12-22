package com.macrobase.app.feature.search

import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.usecase.GetUsualFoodsUseCase
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macrobase.app.core.designsystem.components.MbEmptyState
import com.macrobase.app.core.designsystem.components.MbBasketButton
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.macrobase.app.core.designsystem.components.MbDelayedProgress
import androidx.compose.ui.draw.drawBehind
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.mbSearchPillFrame
import com.macrobase.app.core.designsystem.components.rememberSearchFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.lazy.rememberLazyListState
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.Ph
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.config.DatabaseConfig
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Dimensions
import com.macrobase.app.core.designsystem.components.FoodResultItem
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.state.FoodSearchUiState
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.usecase.SearchFoodsUseCase
import com.macrobase.app.feature.dashboard.mealForTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

class SearchViewModel(
    private val searchFoodsUseCase: SearchFoodsUseCase,
    private val foodRepository: FoodRepository,
    private val clock: java.time.Clock = com.macrobase.app.core.util.DeviceClock,
    private val getUsualFoodsUseCase: GetUsualFoodsUseCase? = null
) : ViewModel() {

    // A search opened without a meal starts on the meal for the time (BUG-003)
    private val _uiState = MutableStateFlow(FoodSearchUiState(targetMealType = mealForTime(java.time.LocalTime.now(clock))))
    val uiState: StateFlow<FoodSearchUiState> = _uiState.asStateFlow()

    private var targetDate: LocalDate = LocalDate.now()
    private var searchJob: Job? = null
    private var customFoodsRead = false
    private var usualsRead = getUsualFoodsUseCase == null

    init {
        observeCustomAndRecentFoods()
    }

    fun setContext(mealType: MealType, date: LocalDate) {
        targetDate = date
        _uiState.update { it.copy(targetMealType = mealType) }
    }

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()

        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(searchResults = emptyList(), isLoading = false, errorMessage = null) }
            return
        }

        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            delay(DatabaseConfig.SEARCH_DEBOUNCE_MILLIS) // 250ms debounce per UI spec

            // A newer keystroke cancels this query, which is no failed search (BUG-024)
            try {
                val results = searchFoodsUseCase(trimmed, limit = 50)
                _uiState.update {
                    it.copy(
                        searchResults = results,
                        isLoading = false,
                        errorMessage = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        searchResults = emptyList(),
                        isLoading = false,
                        errorMessage = "Failed to perform search."
                    )
                }
            }
        }
    }

    fun onClearQuery() {
        onQueryChange("")
    }

    private fun observeCustomAndRecentFoods() {
        viewModelScope.launch {
            try {
                foodRepository.observeCustomFoods().collect { customList ->
                    _uiState.update { it.copy(customFoods = customList) }
                    customFoodsRead = true
                    showOnceRead()
                    // A custom food made from "No foods found" shows in the results it was made for (BUG-025)
                    val query = _uiState.value.searchQuery
                    if (query.isNotBlank()) onQueryChange(query)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                customFoodsRead = true
                showOnceRead()
            }
        }

        refreshUsuals()
        refreshRecents()
    }

    /** The page opens once its custom foods and usuals are both read, so the usuals never push the rest down. */
    private fun showOnceRead() {
        if (customFoodsRead && usualsRead) _uiState.update { it.copy(isInitialLoading = false) }
    }

    private var shownBefore = false

    /** Search is on screen: shown again, it reads the usual and recent foods again, as one was just logged from it. */
    fun onShown() {
        if (shownBefore) {
            refreshUsuals()
            refreshRecents()
        }
        shownBefore = true
    }

    /** Reads the foods logged most often lately. A diary that cannot be read leaves the page without them. */
    private fun refreshUsuals() {
        val getUsuals = getUsualFoodsUseCase ?: return
        viewModelScope.launch {
            try {
                val usuals = getUsuals()
                _uiState.update { it.copy(usualFoods = usuals) }
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {}
            usualsRead = true
            showOnceRead()
        }
    }

    /** Reads the foods logged most recently. */
    private fun refreshRecents() {
        viewModelScope.launch {
            try {
                val recents = foodRepository.getRecentFoods(limit = 10)
                _uiState.update { it.copy(recentFoods = recents) }
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {}
        }
    }
}

/** How long a search must still be running after the last key before its spinner shows. */
private const val SEARCH_SPINNER_DELAY_MS = 300L

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    mealType: MealType? = null,
    dateEpochDay: Long? = null,
    /** The day is null when Search was opened without one: the food then logs to today (BUG-040). */
    onFoodClick: (Long, MealType, Long?) -> Unit,
    onCreateCustomFood: () -> Unit,
    modifier: Modifier = Modifier,
    onNavigateBack: () -> Unit = {},
    /** How many foods wait in the basket, for the header's basket button. */
    basketCount: Int = 0,
    onOpenBasket: () -> Unit = {},
    /** A usual that is a recipe: Food Detail cannot show one, so it opens the recipe's own log sheet. */
    onRecipeClick: (recipeId: Long, MealType, Long?) -> Unit = { _, _, _ -> },
    /** No food was found: logs calories under the name searched for, without a food. */
    onQuickCalories: (name: String, MealType, Long?) -> Unit = { _, _, _ -> },
    /** Finds a packaged food by its barcode instead, for the meal and day this search is for. */
    onScanBarcode: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val date = if (dateEpochDay != null) LocalDate.ofEpochDay(dateEpochDay) else LocalDate.now()
    val listState = rememberLazyListState()
    val scrolled = listState.rememberIsScrolled()

    LaunchedEffect(mealType, dateEpochDay) {
        if (mealType != null) {
            viewModel.setContext(mealType, date)
        }
    }

    // Back from logging a food: it is among the recent ones now
    LifecycleResumeEffect(viewModel) {
        viewModel.onShown()
        onPauseOrDispose { }
    }

    // The keyboard is up from the start, so the lists end above it and their last rows can scroll into view
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // 1. The header: back, the search field with its clear button, then the basket
        SearchHeader(
            query = uiState.searchQuery,
            placeholder = "Search foods for ${mealLabel(uiState.targetMealType)}\u2026",
            isLoading = uiState.isLoading,
            scrolled = scrolled,
            onQueryChange = { viewModel.onQueryChange(it) },
            onClear = { viewModel.onClearQuery() },
            onBack = onNavigateBack,
            basketCount = basketCount,
            onOpenBasket = onOpenBasket,
            onScanBarcode = onScanBarcode
        )

        // 2. Results / Empty / No-Results States driven by explicit SearchContentState
        when (uiState.contentState) {
            com.macrobase.app.domain.model.state.SearchContentState.INITIAL_LOADING -> {
                // Only once it has taken a moment, so a quick open never flashes a spinner
                MbDelayedProgress(modifier = Modifier.fillMaxSize())
            }
            com.macrobase.app.domain.model.state.SearchContentState.EMPTY_QUERY_WITH_CONTENT -> {
                val sections = remember(uiState.usualFoods, uiState.customFoods, uiState.recentFoods) {
                    searchStartSections(uiState.usualFoods, uiState.customFoods, uiState.recentFoods)
                }
                if (sections.isNotEmpty()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = AppSpacing.screenMargin, end = AppSpacing.screenMargin, bottom = AppSpacing.xxl),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.rowGap)
                    ) {
                        sections.forEachIndexed { index, section ->
                            item(key = searchHeadingKey(index, section)) { SearchSectionHeading(section.title) }
                            // A food is on the page once, so its id alone is its key
                            items(section.foods, key = { "food_${it.id}" }) { item ->
                                FoodResultItem(
                                    food = item,
                                    onClick = {
                                        val recipeId = Recipe.rowIdOrNull(item.id)
                                        if (recipeId != null) {
                                            onRecipeClick(recipeId, uiState.targetMealType, dateEpochDay)
                                        } else {
                                            onFoodClick(item.id, uiState.targetMealType, dateEpochDay)
                                        }
                                    }
                                )
                            }
                        }
                    }
                } else {
                    // Intentional empty state when user has no custom foods yet
                    Column(modifier = Modifier.padding(horizontal = AppSpacing.screenMargin)) {
                        SearchSectionHeading("Custom foods")
                        MbEmptyState(
                            icon = Ph.ForkKnife.light,
                            title = "No custom foods",
                            text = "You haven't created any custom foods yet. Type above to search the offline database or create a new custom food.",
                            actionText = "Create custom food",
                            actionIcon = Ph.Plus.regular,
                            onAction = onCreateCustomFood,
                            modifier = Modifier.padding(top = AppSpacing.md)
                        )
                    }
                }
            }
            com.macrobase.app.domain.model.state.SearchContentState.SEARCHING,
            com.macrobase.app.domain.model.state.SearchContentState.SEARCH_RESULTS -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = AppSpacing.screenMargin, end = AppSpacing.screenMargin, bottom = AppSpacing.xxl),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.rowGap)
                ) {
                    item(key = "header_results") { SearchSectionHeading("Search results (${uiState.searchResults.size})") }
                    items(uiState.searchResults, key = { it.id }) { item ->
                        FoodResultItem(
                            food = item,
                            onClick = { onFoodClick(item.id, uiState.targetMealType, dateEpochDay) }
                        )
                    }
                }
            }
            com.macrobase.app.domain.model.state.SearchContentState.NO_SEARCH_RESULTS -> {
                // It scrolls: the keyboard is up, and both buttons must stay reachable above it
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    MbEmptyState(
                        icon = Ph.MagnifyingGlass.light,
                        title = "No foods found",
                        text = "We couldn't find matching items in the offline database.",
                        actionText = "Create custom food",
                        actionIcon = Ph.Plus.regular,
                        onAction = onCreateCustomFood,
                        modifier = Modifier.padding(top = AppSpacing.xl)
                    )
                    MbButton(
                        text = "Log quick calories",
                        kind = MbButtonKind.Secondary,
                        icon = Ph.Lightning.light,
                        onClick = { onQuickCalories(uiState.searchQuery.trim(), uiState.targetMealType, dateEpochDay) },
                        modifier = Modifier.padding(bottom = AppSpacing.xl)
                    )
                }
            }
            com.macrobase.app.domain.model.state.SearchContentState.ERROR -> {
                MbEmptyState(
                    icon = Ph.WarningCircle.light,
                    title = "Search error",
                    text = uiState.errorMessage ?: "Failed to perform search.",
                    actionText = "Create custom food",
                    actionIcon = Ph.Plus.regular,
                    onAction = onCreateCustomFood,
                    modifier = Modifier.padding(top = AppSpacing.xl)
                )
            }
        }
    }
}

/** A section title above a list of foods. */
@Composable
private fun SearchSectionHeading(text: String) {
    Text(
        text = text,
        style = AppTypography.Header2,
        color = AppColors.TextPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AppSpacing.lg, bottom = 2.dp)
            .semantics { heading() }
    )
}

/**
 * Search's pinned header: the back circle, then the search field as a pill with its clear button
 * and, for a search that is still running, a spinner beside it, then the basket with its count, so
 * foods added from here can be reviewed and logged without going back. It gets the header band
 * once the list scrolls under it.
 */
@Composable
private fun SearchHeader(
    query: String,
    placeholder: String,
    isLoading: Boolean,
    scrolled: Boolean,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    basketCount: Int,
    onOpenBasket: () -> Unit,
    onScanBarcode: () -> Unit
) {
    // Opened to search: the field takes focus and the keyboard opens without a second tap
    val searchFocus = rememberSearchFocus()
    // Read while drawing, so the band fades in without recomposing the search field
    val band = animateColorAsState(
        targetValue = if (scrolled) AppColors.HeaderBand else Color.Transparent,
        animationSpec = tween(200),
        label = "searchBand"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(band.value) }
            .padding(start = 10.dp, end = AppSpacing.screenMargin, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MbIconButton(
            icon = Ph.ArrowLeft.light,
            contentDescription = "Back",
            onClick = onBack,
            size = Dimensions.HeaderButton,
            outlined = true
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .mbSearchPillFrame(),
            verticalAlignment = Alignment.CenterVertically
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
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
                    .focusRequester(searchFocus)
                    .semantics { contentDescription = "Search foods" },
                decorationBox = { innerTextField ->
                    Box(modifier = Modifier.heightIn(min = 38.dp), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = placeholder,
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
            // The spinner shows only when a search is still running a moment after the last key,
            // and beside Clear, not in its place: typing never makes Clear blink away
            var slowSearch by remember { mutableStateOf(false) }
            LaunchedEffect(isLoading, query) {
                slowSearch = false
                if (isLoading) {
                    delay(SEARCH_SPINNER_DELAY_MS)
                    slowSearch = true
                }
            }
            if (slowSearch) {
                CircularProgressIndicator(
                    color = AppColors.Primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(20.dp)
                )
            }
            if (query.isNotEmpty()) {
                MbIconButton(
                    icon = Ph.X.light,
                    contentDescription = "Clear",
                    onClick = onClear,
                    size = 38.dp,
                    iconSize = 16.dp
                )
            } else {
                MbIconButton(
                    icon = Ph.Barcode.light,
                    contentDescription = "Scan barcode",
                    onClick = onScanBarcode,
                    size = 38.dp,
                    iconSize = 20.dp
                )
            }
        }
        MbBasketButton(count = basketCount, onClick = onOpenBasket)
    }
}
