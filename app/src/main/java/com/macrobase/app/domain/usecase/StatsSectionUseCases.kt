package com.macrobase.app.domain.usecase

import com.macrobase.app.domain.model.MealCalories
import com.macrobase.app.domain.model.MealCaloriesBreakdown
import com.macrobase.app.domain.model.MealGroup
import com.macrobase.app.domain.model.SecondaryNutrientHistory
import com.macrobase.app.domain.model.statsCountedDays
import com.macrobase.app.domain.model.wholePercents
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.LoggedMealNutrients
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/*
 * The sections under the Averages view's macro split. Each counts the same days as the averages
 * ([statsCountedDays]): the days from the start to the end with calories, and with finished days
 * given, only those of them marked "Done logging". Every figure comes from the diary's logged
 * snapshot values, never from the food as it is now.
 */

/** Section 1: the share of calories each meal group takes, as an average per counted day. */
class GetCaloriesByMealUseCase(
    private val diaryRepository: DiaryRepository
) {
    /** Calories by meal from [startDate] to [endDate]; [finishedDays] null counts every day with calories. */
    operator fun invoke(startDate: LocalDate, endDate: LocalDate, finishedDays: Set<LocalDate>?): Flow<MealCaloriesBreakdown> =
        diaryRepository.observeMealNutrients(startDate, endDate).map { entries -> mealCaloriesBreakdown(entries, finishedDays) }
}

/**
 * Calories by meal for [entries]: each meal group's kcal over the counted days divided by how many
 * days count, and its whole percent of their total (adding up to 100). Every group is listed, in
 * order, a group with no entries at 0 kcal and 0%.
 */
fun mealCaloriesBreakdown(entries: List<LoggedMealNutrients>, finishedDays: Set<LocalDate>?): MealCaloriesBreakdown {
    val dayTotals = entries.groupBy { it.date }.mapValues { (_, day) -> day.sumOf { it.calories } }
    val counted = statsCountedDays(dayTotals, finishedDays)
    val days = counted.size
    val averages = MealGroup.entries.map { group ->
        val total = entries.filter { it.date in counted && MealGroup.of(it.mealType) == group }.sumOf { it.calories }
        if (days == 0) 0.0 else total / days
    }
    val percents = wholePercents(averages)
    return MealCaloriesBreakdown(days, MealGroup.entries.mapIndexed { i, group -> MealCalories(group, averages[i], percents[i]) })
}

/** Section 2: the secondary nutrients of every counted day, for their averages and their chart. */
class GetNutrientHistoryUseCase(
    private val diaryRepository: DiaryRepository
) {
    /** The counted days from [startDate] to [endDate] with their secondary nutrients, oldest first. */
    operator fun invoke(startDate: LocalDate, endDate: LocalDate, finishedDays: Set<LocalDate>?): Flow<SecondaryNutrientHistory> =
        diaryRepository.observeDailySecondaryNutrients(startDate, endDate).map { days ->
            val counted = statsCountedDays(days.associate { it.date to it.calories }, finishedDays)
            SecondaryNutrientHistory(days.filter { it.date in counted }.sortedBy { it.date })
        }
}
