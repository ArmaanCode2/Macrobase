package com.macrobase.app.feature.statistics

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macrobase.app.core.designsystem.AppSpacing
import com.macrobase.app.core.util.onLane
import com.macrobase.app.domain.model.MealCaloriesBreakdown
import com.macrobase.app.domain.model.MostLoggedFood
import com.macrobase.app.domain.model.SecondaryNutrientHistory
import com.macrobase.app.domain.model.WaterHistory
import com.macrobase.app.domain.usecase.GetCaloriesByMealUseCase
import com.macrobase.app.domain.usecase.GetMostLoggedFoodsUseCase
import com.macrobase.app.domain.usecase.GetNutrientHistoryUseCase
import com.macrobase.app.domain.usecase.GetWaterHistoryUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** The use cases of the sections under the Averages view's macro split, as the Stats ViewModel takes them. */
class AveragesSectionUseCases(
    val caloriesByMeal: GetCaloriesByMealUseCase,
    val nutrientHistory: GetNutrientHistoryUseCase,
    val mostLoggedFoods: GetMostLoggedFoodsUseCase,
    val waterHistory: GetWaterHistoryUseCase
)

/**
 * What the sections are asked for: the Averages view's own range (ending yesterday, as its
 * averages do) and its Logged days / Finished days switch, and the data's count at the time.
 */
data class AveragesSectionsRequest(
    val interval: MacroInterval,
    val from: LocalDate,
    val to: LocalDate,
    val finishedOnly: Boolean,
    val generation: Long
) {
    /** The range and switch, without the data's count. */
    val range: List<Any> get() = listOf(interval, from, to, finishedOnly)
}

/**
 * The sections' figures for [request]. A section whose read failed is null and is left out;
 * the others still show.
 */
data class AveragesSections(
    val request: AveragesSectionsRequest,
    val meals: MealCaloriesBreakdown?,
    val nutrients: SecondaryNutrientHistory?,
    val foods: List<MostLoggedFood>?,
    val water: WaterHistory?
)

/** What the sections show. */
data class AveragesSectionsUiState(
    /** The figures last loaded; null until the first arrive. */
    val sections: AveragesSections? = null,
    /**
     * [sections] answer another range or switch than chosen, or the data as it was before a change:
     * they show dimmed until the new ones arrive, as the averages above them do.
     */
    val isReloading: Boolean = false,
    val isImperial: Boolean = false,
    /** The daily water goal from Profile, in mL; 0 without one. */
    val waterGoalMl: Double = 0.0
)

/** A section's figures, or null when they cannot be read: the section is then left out, never the others. */
private fun <T> Flow<T>.orNoneOnFailure(): Flow<T?> = map<T, T?> { it }.catch { e ->
    if (e is CancellationException) throw e
    android.util.Log.w("AveragesSections", "A Stats section could not be read: ${e.message}")
    emit(null)
}

/**
 * The sections' figures for each request: the counted days are the averages' own (every day
 * with calories, or the finished ones as [finishedDaysIn] gives them), water every calendar day.
 * Worked out on [calculationDispatcher], off the main thread (where collected when null, in tests).
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun averagesSectionsFlow(
    requests: Flow<AveragesSectionsRequest>,
    finishedDaysIn: (LocalDate, LocalDate) -> Flow<Set<LocalDate>>,
    useCases: AveragesSectionUseCases,
    calculationDispatcher: CoroutineDispatcher?
): Flow<AveragesSections> = requests.distinctUntilChanged().flatMapLatest { r ->
    val counted: Flow<Set<LocalDate>?> = if (r.finishedOnly) finishedDaysIn(r.from, r.to) else flowOf(null)
    counted.flatMapLatest { days ->
        combine(
            useCases.caloriesByMeal(r.from, r.to, days).orNoneOnFailure(),
            useCases.nutrientHistory(r.from, r.to, days).orNoneOnFailure(),
            useCases.mostLoggedFoods(r.from, r.to, days).orNoneOnFailure(),
            // Water is not tied to logged or finished days
            useCases.waterHistory.observeDailyTotals(r.from, r.to).orNoneOnFailure()
        ) { meals, nutrients, foods, water -> AveragesSections(r, meals, nutrients, foods, water) }
    }.onLane(calculationDispatcher)
}

/**
 * What the sections show for [sections], the figures last loaded, while [chosen] is the request
 * as it is now and [generation] the data's count now: dimmed when the figures answer another
 * range or switch, or a count from before a change.
 */
internal fun averagesSectionsState(
    chosen: AveragesSectionsRequest,
    sections: AveragesSections?,
    generation: Long,
    isImperial: Boolean,
    waterGoalMl: Double
): AveragesSectionsUiState = AveragesSectionsUiState(
    sections = sections,
    isReloading = sections != null && (sections.request.range != chosen.range || sections.request.generation != generation),
    isImperial = isImperial,
    waterGoalMl = waterGoalMl
)

/**
 * The sections under the Averages view's macro split, each its own composable: calories by meal,
 * other nutrients over time, most logged foods and water. The food sections count the averages'
 * days and are left out when no day counts (the empty state above already says why); water counts
 * every calendar day, so it shows even then. Nothing shows before the averages' first figures,
 * which have their own loading look, nor before the sections' own.
 */
@Composable
internal fun AveragesSectionsRoute(viewModel: StatisticsViewModel, uiState: StatisticsUiState) {
    val state by viewModel.averagesSections.collectAsStateWithLifecycle()
    if (uiState.isLoading) return
    val sections = state.sections ?: return
    val request = sections.request
    val actions = LocalStatsActions.current
    Column(modifier = Modifier.statsReloading(state.isReloading)) {
        val meals = sections.meals
        if (meals != null && meals.countedDays > 0) {
            Spacer(modifier = Modifier.height(AppSpacing.sectionGap))
            MealCaloriesSection(breakdown = meals, finishedDaysOnly = request.finishedOnly)
        }
        val nutrients = sections.nutrients
        if (nutrients != null && nutrients.days.isNotEmpty()) {
            Spacer(modifier = Modifier.height(AppSpacing.sectionGap))
            NutrientHistorySection(history = nutrients, request = request, today = uiState.today)
        }
        val foods = sections.foods
        if (!foods.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(AppSpacing.sectionGap))
            MostLoggedFoodsSection(foods = foods, onOpenFood = actions.onOpenFood)
        }
        val water = sections.water
        if (water != null) {
            Spacer(modifier = Modifier.height(AppSpacing.sectionGap))
            WaterHistorySection(
                history = water,
                request = request,
                goalMl = state.waterGoalMl,
                isImperial = state.isImperial,
                today = uiState.today
            )
        }
    }
}
