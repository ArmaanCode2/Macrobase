package com.macrobase.app.feature.basket

import androidx.activity.compose.BackHandler
import com.macrobase.app.core.navigation.rememberBarIsShown
import com.macrobase.app.core.navigation.keyboardBarInset
import androidx.compose.foundation.layout.imePadding
import com.macrobase.app.core.navigation.pinnedBarContentSpace
import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.core.designsystem.components.MbEmptyState
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import com.macrobase.app.core.designsystem.components.MbSwipeRowAction
import com.macrobase.app.core.designsystem.components.MbSwipeAction
import com.macrobase.app.core.designsystem.components.MbSwipeRow
import androidx.compose.runtime.snapshotFlow
import com.macrobase.app.core.designsystem.components.LocalMbMessages
import com.macrobase.app.core.navigation.ReportPinnedBottomBar
import androidx.compose.ui.layout.onSizeChanged
import com.macrobase.app.core.util.AppDates
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.feature.detail.steppedQuantity
import com.macrobase.app.feature.detail.QuantityStepper
import com.macrobase.app.feature.detail.MacroTiles
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbConfirmDialog
import com.macrobase.app.core.designsystem.components.MbIconCircle
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.ColumnScope
import com.macrobase.app.core.designsystem.components.mbClickable
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbIcon
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.Ph
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.macrobase.app.feature.detail.formatQuantityForInput
import com.macrobase.app.feature.detail.parseQuantityInput
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Dimensions
import com.macrobase.app.core.designsystem.components.MealAndDayPicker
import com.macrobase.app.core.designsystem.components.PrimaryButton
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.basket.BasketItem
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** "Log 1 food" or "Log 3 foods". */
internal fun basketLogLabel(count: Int): String = if (count == 1) "Log 1 food" else "Log $count foods"

/** The one day every item of [items] is for, or null when they are for several: Home then stays on its day. */
internal fun basketSingleDay(items: List<BasketItem>): LocalDate? = items.map { it.date }.distinct().singleOrNull()

/** The confirmation once the basket is logged: "Logged 1 food to your diary" or "Logged 3 foods to your diary". */
internal fun basketLoggedMessage(count: Int): String =
    if (count == 1) "Logged 1 food to your diary" else "Logged $count foods to your diary"

/**
 * The When table's header for the basket, in sentence case: "Log to Breakfast, Today", or which
 * part is mixed when the items differ.
 */
internal fun basketWhenHeader(date: LocalDate?, mealType: MealType?, today: LocalDate): String {
    val day = date?.let { basketDateLabel(it, today) }
    val meal = mealType?.let { mealLabel(it) }
    return when {
        day != null && meal != null -> "Log to $meal, $day"
        day == null && meal == null -> "Mixed (see each item)"
        else -> "${day ?: "Mixed days"}, ${meal ?: "mixed meals"}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BasketScreen(
    viewModel: BasketViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToSearch: () -> Unit,
    /** Home, on the day the foods were logged to when they were all for one day; null leaves its day. */
    onNavigateToDashboard: (LocalDate?) -> Unit,
    onEditItem: (String, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val items by viewModel.items.collectAsState()
    val commonDate by viewModel.commonDate.collectAsState()
    val commonMealType by viewModel.commonMealType.collectAsState()
    val isMixedDateOrMeal by viewModel.isMixedDateOrMeal.collectAsState()
    val revealedItemId by viewModel.revealedItemId.collectAsState()
    val invalidQuantityIds by viewModel.invalidQuantityIds.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()
    // While the foods are being logged, Back closes this screen itself, as Food Detail's does. The save
    // goes Home when it is done, and a back swipe still under the finger then would leave the NavHost
    // showing half of each screen
    BackHandler(enabled = isSubmitting, onBack = onNavigateBack)
    val submitError by viewModel.submitError.collectAsState()
    val clearRequest by viewModel.pendingClear.request.collectAsState()
    val messages = LocalMbMessages.current
    val haptics = rememberMbHaptics()

    if (clearRequest != null) {
        MbConfirmDialog(
            title = "Clear the basket?",
            text = "Nothing in it has been logged yet, so these foods will be removed.",
            confirmText = "Clear",
            // Cleared: felt once it has happened
            onConfirm = { if (viewModel.confirmClear()) haptics.confirm() },
            onDismiss = { viewModel.pendingClear.cancel() }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
    ) {
        if (items.isEmpty()) {
            // Centred on the screen; the empty state keeps its own margins
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                // The app's one empty-state look
                MbEmptyState(
                    icon = Ph.Basket.light,
                    title = "Your basket is empty.",
                    text = null,
                    actionText = "Add food",
                    actionIcon = Ph.Plus.regular,
                    onAction = onNavigateToSearch
                )
            }
        } else {
            val scrollState = rememberScrollState()
            ReportContentScrolled(scrollState.rememberIsScrolled())
            // A row left open closes when the basket scrolls, as it does when another row opens
            LaunchedEffect(scrollState, viewModel) {
                snapshotFlow { scrollState.isScrollInProgress }.collect { scrolling ->
                    if (scrolling) viewModel.setRevealedItem(null)
                }
            }
            val today = LocalDate.now()

            var areaHeightPx by remember { mutableStateOf(0) }
            // All of it moves up with the keyboard, the action bar too
            Box(modifier = Modifier.weight(1f).imePadding().onSizeChanged { areaHeightPx = it.height }) {
                // The pinned action bar's measured height: the content leaves that much room at its end
                var actionBarHeightPx by remember { mutableStateOf(0) }
                val barIsShown = rememberBarIsShown(areaHeightPx, actionBarHeightPx)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = if (barIsShown) keyboardBarInset(with(LocalDensity.current) { actionBarHeightPx.toDp() }) else 0.dp)
                        .verticalScroll(scrollState)
                        .padding(horizontal = AppSpacing.screenMargin)
                ) {
                    // 1. Swipe left to delete hint
                    Text(
                        text = "Swipe left to delete",
                        style = AppTypography.Caption,
                        color = AppColors.TextMuted,
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
                    )

                    // 2. Pending Food Items (Bulk Inline Editors)
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.rowGap)) {
                        items.forEach { item ->
                            androidx.compose.runtime.key(item.id) {
                                BasketItemRow(
                                    item = item,
                                    isRevealed = revealedItemId == item.id,
                                    onRevealChange = { isRevealed ->
                                        viewModel.setRevealedItem(if (isRevealed) item.id else null)
                                    },
                                    onQuantityChange = { newQtyText ->
                                        viewModel.onQuantityChange(item.id, newQtyText)
                                    },
                                    onServingChange = { newServing ->
                                        viewModel.onServingChange(item.id, newServing)
                                    },
                                    onInfoClick = {
                                        onEditItem(item.id, item.food.id)
                                    },
                                    onDelete = {
                                        viewModel.removeItem(item.id)
                                        // Removed: felt once, from the button and from a screen reader's action alike
                                        haptics.confirm()
                                    },
                                    isQuantityInvalid = item.id in invalidQuantityIds,
                                    onQuantityTextReset = { viewModel.onQuantityTextReset(item.id) },
                                    whenLabel = if (isMixedDateOrMeal) basketWhenHeader(item.date, item.mealType, today) else null
                                )
                            }
                        }
                    }

                    // 3. Total calories and macros
                    val totalCalories = items.sumOf { it.calculatedNutrition.calories }
                    val totalProtein = items.sumOf { it.calculatedNutrition.proteinGrams }
                    val totalCarbs = items.sumOf { it.calculatedNutrition.carbsGrams }
                    val totalFat = items.sumOf { it.calculatedNutrition.fatGrams }

                    BasketSection("Total") {
                        Row {
                            Text(
                                text = wholeNumber(totalCalories),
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
                        MacroTiles(
                            protein = totalProtein,
                            carbs = totalCarbs,
                            fat = totalFat,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }

                    // 4. When: one meal and day for every item; "mixed" while they differ (BUG-039)
                    BasketSection("When") {
                        MealAndDayPicker(
                            selectedMeal = commonMealType,
                            selectedDate = commonDate,
                            today = today,
                            onMealSelected = { viewModel.setCommonMealType(it) },
                            onDateSelected = { viewModel.setCommonDate(it) },
                            header = basketWhenHeader(commonDate, commonMealType, today)
                        )
                    }

                    // Room for the pinned action bar, as tall as it is: an error line or a large font makes it taller
                    Spacer(modifier = Modifier.height(pinnedBarContentSpace(with(LocalDensity.current) { actionBarHeightPx.toDp() })))
                }

                // 5. Clear and "Log N foods", pinned at the bottom over a short fade. The scaffold
                // is told its height, so a message sits above it and never on its buttons
                if (barIsShown) ReportPinnedBottomBar(with(LocalDensity.current) { actionBarHeightPx.toDp() }, ridesKeyboard = true)
                if (barIsShown) Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { actionBarHeightPx = it.height }
                        .background(Brush.verticalGradient(0f to Color.Transparent, 0.18f to AppColors.Background, 1f to AppColors.Background))
                        .padding(start = AppSpacing.screenMargin, end = AppSpacing.screenMargin, top = 16.dp, bottom = 12.dp)
                ) {
                    val logBlockedMessage = if (invalidQuantityIds.isNotEmpty()) {
                        "Enter an amount above 0 for the highlighted items."
                    } else {
                        submitError
                    }
                    logBlockedMessage?.let { error ->
                        Text(
                            error,
                            style = AppTypography.Body2,
                            color = AppColors.Error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                // Read out when it appears or changes, as the line above Profile's Save is
                                .semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MbButton(text = "Clear", kind = MbButtonKind.Secondary, onClick = { viewModel.pendingClear.ask(Unit, "basket") })
                        MbButton(
                            text = basketLogLabel(items.size),
                            onClick = {
                                val day = basketSingleDay(items)
                                viewModel.submitBasket(
                                    // Logged: the message and the tick, then Home. The message is the
                                    // scaffold's, so it stays up there
                                    onSuccess = { logged ->
                                        messages.show(basketLoggedMessage(logged))
                                        haptics.confirm()
                                        onNavigateToDashboard(day)
                                    },
                                    // A failure shows above the button through submitError, and is felt
                                    onError = { haptics.reject() }
                                )
                            },
                            enabled = !isSubmitting && invalidQuantityIds.isEmpty(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

/** A titled block of the basket ("Total", "When"). */
@Composable
private fun BasketSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sectionGap)) {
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

@Composable
fun BasketItemRow(
    item: BasketItem,
    isRevealed: Boolean,
    onRevealChange: (Boolean) -> Unit,
    onQuantityChange: (String) -> Unit,
    onServingChange: (Serving) -> Unit,
    onInfoClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    isQuantityInvalid: Boolean = false,
    onQuantityTextReset: () -> Unit = {},
    /** The item's own day and meal, shown when the basket is mixed (BUG-039). */
    whenLabel: String? = null
) {
    var showServingMenu by remember { mutableStateOf(false) }
    // Exact quantity (0.25 stays "0.25"); the typed text is only replaced when the quantity
    // changes from outside this field, so partial input like "0.0" is never reset mid-typing
    var quantityInputText by remember(item.id) { mutableStateOf(formatQuantityForInput(item.quantity)) }
    // A recreated field shows the stored amount, so an error for text typed earlier no longer applies
    LaunchedEffect(item.id) { onQuantityTextReset() }
    // Another serving too: its amount can be the one stored already, over a field left empty
    LaunchedEffect(item.quantity, item.serving) {
        if (parseQuantityInput(quantityInputText) != item.quantity) {
            quantityInputText = formatQuantityForInput(item.quantity)
            onQuantityTextReset()
        }
    }

    val haptics = rememberMbHaptics()
    // What Delete does, for the button behind the row and for a screen reader's actions menu alike
    val delete = {
        onRevealChange(false)
        onDelete()
    }

    // The shared swipe row: dragging or flicking it left uncovers Delete
    MbSwipeRow(
        revealed = isRevealed,
        onRevealChange = onRevealChange,
        actionsWidth = 80.dp,
        actions = {
            MbSwipeAction(text = "Delete", fill = AppColors.DangerFill, onClick = delete)
        },
        modifier = modifier,
        accessibilityActions = listOf(MbSwipeRowAction("Delete", delete))
    ) { isOpen, close ->
        // The item: an opaque row that slides left over Delete, its right corners squared against it
        // for as long as it is off its place at all
        val rowShape = if (isMoved) AppShapes.RowOverActions else AppShapes.Row
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .background(AppColors.RowTile)
                .border(1.dp, AppColors.Edge, rowShape)
                // A tap on a row that is open or still settling closes it; on a shut one it opens the
                // item, as its info button does, so the tap a screen reader offers does something
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Edit") {
                    if (isOpen) close() else onInfoClick()
                }
                .swipeRowActions()
                .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
        ) {
            // Line 1: icon, name with "qty x serving" (and its own day and meal when mixed), calories
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MbIconCircle(icon = Ph.BowlFood.light, size = 34.dp, iconSize = 17.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.foodNameSnapshot,
                        style = AppTypography.Header3,
                        color = AppColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${formatQuantityForInput(item.quantity)} \u00D7 ${item.food.servingLabel(item.serving)}",
                        style = AppTypography.Body2.copy(fontSize = 12.5.sp),
                        color = AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // Line 3, mixed basket only: where this item will be logged
                    if (whenLabel != null) {
                        Text(text = whenLabel, style = AppTypography.Caption, color = AppColors.TextMuted)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = wholeNumber(item.calculatedNutrition.calories),
                        style = AppTypography.Body1,
                        color = AppColors.TextPrimary
                    )
                    Text(text = "kcal", style = AppTypography.Caption, color = AppColors.TextMuted)
                }
            }

            // Line 2: the amount stepper, the serving, and the item's full detail
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuantityStepper(
                    text = quantityInputText,
                    isError = isQuantityInvalid,
                    onTextChange = { newText ->
                        quantityInputText = newText
                        onQuantityChange(newText)
                    },
                    onStep = { delta ->
                        val current = parseQuantityInput(quantityInputText) ?: item.quantity
                        val stepped = steppedQuantity(current, delta)
                        // A step is felt when the amount moves, as on Food Detail; minus at 0 moves nothing
                        if (stepped != current) haptics.tick()
                        val newText = formatQuantityForInput(stepped)
                        quantityInputText = newText
                        onQuantityChange(newText)
                    }
                )

                val servingDisplay = extractUnitDescription(item.serving.description)
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(1.dp, AppColors.ChipBorder, CircleShape)
                            .mbClickable(pressedScale = 0.97f, onClickLabel = "Select serving") { showServingMenu = true }
                            .heightIn(min = 40.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = servingDisplay,
                            style = AppTypography.Chip,
                            color = AppColors.ChipInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        MbIcon(icon = Ph.CaretDown.light, contentDescription = null, size = 14.dp, tint = AppColors.TextSecondary)
                    }

                    val availableServings = if (item.food.servings.isNotEmpty()) {
                        item.food.servings
                    } else {
                        listOf(item.serving)
                    }

                    DropdownMenu(
                        expanded = showServingMenu,
                        onDismissRequest = { showServingMenu = false },
                        modifier = Modifier.background(AppColors.SheetFill)
                    ) {
                        availableServings.forEach { s ->
                            DropdownMenuItem(
                                text = { Text(item.food.servingLabel(s), color = AppColors.TextPrimary) },
                                onClick = {
                                    onServingChange(s)
                                    showServingMenu = false
                                }
                            )
                        }
                    }
                }

                // Opens the detailed item editor
                MbIconButton(
                    icon = Ph.Info.light,
                    contentDescription = "Details for ${item.foodNameSnapshot}",
                    onClick = onInfoClick,
                    size = 40.dp,
                    iconSize = 19.dp
                )
            }
        }
    }
}
/** "Today" or "Yesterday", otherwise the weekday and date. */
internal fun basketDateLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> AppDates.weekdayAndDay(date, today)
}

/**
 * The day and meal for the basket header, or for one item. A null day or meal means the items
 * differ, so that part reads "mixed" (BUG-039).
 */
internal fun basketWhenLabel(date: LocalDate?, mealType: MealType?, today: LocalDate): String {
    val day = date?.let { basketDateLabel(it, today) }
    val meal = mealType?.displayName
    return if (day == null && meal == null) "Mixed (see each item)" else "${day ?: "Mixed days"}, ${meal ?: "mixed meals"}"
}

/**
 * Unit text shown after the quantity field. "1 plate" reads as "plate"; any other leading
 * amount stays visible ("\u00D7 100 g"), so a quantity of 1 never looks like "1 g".
 */
internal fun extractUnitDescription(description: String): String {
    val trimmed = description.trim()
    val regex = Regex("""^(\d+(?:\.\d+)?)\s*(.*)$""")
    val match = regex.find(trimmed)
    return if (match != null) {
        val unit = match.groupValues[2].trim()
        when {
            unit.isBlank() -> trimmed
            match.groupValues[1].toDouble() == 1.0 -> unit
            else -> "\u00D7 $trimmed"
        }
    } else {
        trimmed
    }
}
