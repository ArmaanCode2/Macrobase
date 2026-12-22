package com.macrobase.app.feature.quickcalories

import androidx.activity.compose.BackHandler
import com.macrobase.app.core.navigation.rememberBarIsShown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.components.LocalMbMessages
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbTextField
import com.macrobase.app.core.designsystem.components.MealAndDayPicker
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.core.designsystem.components.rememberIsScrolled
import com.macrobase.app.core.designsystem.components.rememberMbHaptics
import com.macrobase.app.core.designsystem.components.rememberSearchFocus
import com.macrobase.app.core.navigation.ReportContentScrolled
import com.macrobase.app.core.navigation.ReportPinnedBottomBar
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.QUICK_CALORIES_NAME
import com.macrobase.app.feature.basket.basketDateLabel
import com.macrobase.app.feature.customfoods.blankMacroHelp
import com.macrobase.app.feature.detail.foodDetailDoneMessage
import java.time.LocalDate

/**
 * Quick calories: a meal eaten out, or a number off a menu, logged without making a food of it. Only
 * the calories are needed. Log stays above the keyboard while the fields scroll over it.
 */
@Composable
fun QuickCaloriesScreen(
    viewModel: QuickCaloriesViewModel,
    initialName: String?,
    mealType: MealType?,
    date: LocalDate?,
    /** Logged: the message is already shown, and the screen can close. */
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    // While it is being logged, Back closes this screen itself: see the Basket's
    BackHandler(enabled = uiState.isSaving, onBack = onDone)
    val form = uiState.form
    val messages = LocalMbMessages.current
    val haptics = rememberMbHaptics()
    val scrollState = rememberScrollState()
    ReportContentScrolled(scrollState.rememberIsScrolled())
    LaunchedEffect(viewModel) { viewModel.open(initialName, mealType, date) }
    // A log that failed shows its line above the button, and is felt
    LaunchedEffect(uiState.error) { if (uiState.error != null) haptics.reject() }

    var areaHeightPx by remember { mutableIntStateOf(0) }
    var barHeightPx by remember { mutableIntStateOf(0) }
    val barIsShown = rememberBarIsShown(areaHeightPx, barHeightPx)
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .onSizeChanged { areaHeightPx = it.height }
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState)
                .padding(horizontal = AppSpacing.screenMargin, vertical = AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            // Calories first, with the keyboard open: the one number this screen is for
            val caloriesFocus = rememberSearchFocus()
            MbTextField(
                value = form.calories,
                onValueChange = { text -> viewModel.updateForm { it.copy(calories = text) } },
                label = "Calories (kcal) *",
                errorText = form.caloriesInput.error,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(caloriesFocus)
            )
            MbTextField(
                value = form.name,
                onValueChange = { text -> viewModel.updateForm { it.copy(name = text) } },
                label = "Name (optional)",
                placeholder = QUICK_CALORIES_NAME,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            MacroField("Protein (g)", form.protein, form.proteinInput.error, ImeAction.Next) { text -> viewModel.updateForm { it.copy(protein = text) } }
            MacroField("Carbohydrates (g)", form.carbs, form.carbsInput.error, ImeAction.Next) { text -> viewModel.updateForm { it.copy(carbs = text) } }
            MacroField("Fat (g)", form.fat, form.fatInput.error, ImeAction.Done) { text -> viewModel.updateForm { it.copy(fat = text) } }

            val today = LocalDate.now()
            val day = uiState.date ?: today
            MealAndDayPicker(
                selectedMeal = uiState.meal,
                selectedDate = day,
                today = today,
                onMealSelected = viewModel::onMealSelected,
                onDateSelected = viewModel::onDateSelected,
                header = "Log to ${mealLabel(uiState.meal)}, ${basketDateLabel(day, today)}",
                modifier = Modifier.padding(top = AppSpacing.sm, bottom = AppSpacing.lg)
            )
        }

        if (barIsShown) ReportPinnedBottomBar(with(LocalDensity.current) { barHeightPx.toDp() }, ridesKeyboard = true)
        if (barIsShown) Column(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { barHeightPx = it.height }
                .padding(horizontal = AppSpacing.screenMargin, vertical = 12.dp)
        ) {
            uiState.error?.let { error ->
                Text(
                    text = error,
                    style = AppTypography.Body2,
                    color = AppColors.Error,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            MbButton(
                text = "Log calories",
                enabled = form.nutrition() != null && !uiState.isSaving,
                onClick = {
                    viewModel.log { done ->
                        messages.show(foodDetailDoneMessage(done))
                        haptics.confirm()
                        onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** One optional macro, which says that a blank one is saved as 0 g. */
@Composable
private fun MacroField(label: String, value: String, error: String?, imeAction: ImeAction, onChange: (String) -> Unit) {
    MbTextField(
        value = value,
        onValueChange = onChange,
        label = label,
        helpText = blankMacroHelp(value),
        errorText = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
        modifier = Modifier.fillMaxWidth()
    )
}
