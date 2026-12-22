package com.macrobase.app.feature.quickcalories

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.core.util.DeviceClock
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.quickCaloriesFood
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.RemoveBasketItemUseCase
import com.macrobase.app.feature.customfoods.FormNumber
import com.macrobase.app.feature.customfoods.readFormNumber
import com.macrobase.app.feature.dashboard.mealForTime
import com.macrobase.app.feature.detail.FoodDetailDone
import com.macrobase.app.feature.detail.QUANTITY_INPUT_ERROR
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

/** The quick calories form, exactly as typed. */
@Parcelize
data class QuickCaloriesForm(
    val name: String = "",
    val calories: String = "",
    val protein: String = "",
    val carbs: String = "",
    val fat: String = ""
) : Parcelable {
    internal val caloriesInput: FormNumber
        get() = readFormNumber(calories, largeAmount = true).let { if (it.value == 0.0) FormNumber(null, QUANTITY_INPUT_ERROR) else it }
    internal val proteinInput: FormNumber get() = readFormNumber(protein)
    internal val carbsInput: FormNumber get() = readFormNumber(carbs)
    internal val fatInput: FormNumber get() = readFormNumber(fat)

    /** What the form logs, or null while it cannot: calories are needed, a blank macro is 0 g, and nothing else is stated. */
    internal fun nutrition(): Nutrition? {
        val kcal = caloriesInput.value ?: return null
        if (listOf(proteinInput, carbsInput, fatInput).any { it.error != null }) return null
        return Nutrition(
            calories = kcal,
            proteinGrams = proteinInput.value ?: 0.0,
            carbsGrams = carbsInput.value ?: 0.0,
            fatGrams = fatInput.value ?: 0.0
        )
    }
}

data class QuickCaloriesUiState(
    val form: QuickCaloriesForm = QuickCaloriesForm(),
    val meal: MealType = MealType.BREAKFAST,
    /** The day it logs to; null is today, whatever day that is when it is logged (BUG-040). */
    val date: LocalDate? = null,
    val isSaving: Boolean = false,
    val error: String? = null
)

/** Logs a name and calories to a meal without a food, through the basket like every other log. */
class QuickCaloriesViewModel(
    private val addFoodToBasketUseCase: AddFoodToBasketUseCase,
    private val commitSingleBasketItemUseCase: CommitSingleBasketItemUseCase,
    private val removeBasketItemUseCase: RemoveBasketItemUseCase,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val clock: Clock = DeviceClock
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        QuickCaloriesUiState(
            form = savedState[FORM_KEY] ?: QuickCaloriesForm(),
            meal = savedState.get<String>(MEAL_KEY)?.let { name -> MealType.entries.firstOrNull { it.name == name } } ?: mealForTime(LocalTime.now(clock)),
            date = savedState.get<Long>(DAY_KEY)?.let(LocalDate::ofEpochDay)
        )
    )
    val uiState: StateFlow<QuickCaloriesUiState> = _uiState.asStateFlow()

    /** Starts the form for what it was opened with, once: a rotation or a restart keeps what was typed since. */
    fun open(name: String?, meal: MealType?, date: LocalDate?) {
        if (savedState.get<Boolean>(OPENED_KEY) == true) return
        savedState[OPENED_KEY] = true
        if (!name.isNullOrBlank()) updateForm { it.copy(name = name.trim()) }
        if (meal != null) onMealSelected(meal)
        if (date != null) onDateSelected(date)
    }

    fun updateForm(change: (QuickCaloriesForm) -> QuickCaloriesForm) {
        _uiState.update { it.copy(form = change(it.form)) }
        savedState[FORM_KEY] = _uiState.value.form
    }

    fun onMealSelected(meal: MealType) {
        _uiState.update { it.copy(meal = meal) }
        savedState[MEAL_KEY] = meal.name
    }

    fun onDateSelected(date: LocalDate) {
        _uiState.update { it.copy(date = date) }
        savedState[DAY_KEY] = date.toEpochDay()
    }

    /** Logs the form once; [onLogged] runs only after it is saved, and a second tap does nothing (BUG-011). */
    fun log(onLogged: (FoodDetailDone.Logged) -> Unit) {
        val state = _uiState.value
        val nutrition = state.form.nutrition() ?: return
        if (state.isSaving) return
        _uiState.update { it.copy(isSaving = true, error = null) }

        val food = quickCaloriesFood(state.form.name, nutrition)
        val day = state.date ?: LocalDate.now(clock)
        viewModelScope.launch {
            val itemId = addFoodToBasketUseCase(food, food.servings.single(), 1.0, nutrition, day, state.meal)
            commitSingleBasketItemUseCase(itemId)
                .onSuccess { onLogged(FoodDetailDone.Logged(state.meal, day, LocalDate.now(clock))) }
                .onFailure {
                    // Not logged: the staged copy goes, so a retry cannot leave a second one behind
                    removeBasketItemUseCase(itemId)
                    _uiState.update { it.copy(isSaving = false, error = "Couldn't log these calories. Please try again.") }
                }
        }
    }

    private companion object {
        const val FORM_KEY = "quick_calories_form"
        const val MEAL_KEY = "quick_calories_meal"
        const val DAY_KEY = "quick_calories_day"
        const val OPENED_KEY = "quick_calories_opened"
    }
}
