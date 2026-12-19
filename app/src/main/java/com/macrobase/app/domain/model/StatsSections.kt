package com.macrobase.app.domain.model

import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The days Stats' Averages view counts, out of [dayCalories] (each day's calories): the days with
 * calories, and when [finishedDays] is given, only those of them marked "Done logging". The
 * averages, the calories by meal, the other nutrients and the most logged foods all count these.
 */
fun statsCountedDays(dayCalories: Map<LocalDate, Double>, finishedDays: Set<LocalDate>?): Set<LocalDate> =
    dayCalories.filterTo(LinkedHashMap()) { (day, calories) -> calories > 0.0 && (finishedDays == null || day in finishedDays) }.keys

/**
 * [values] as whole percents of their sum that add up to exactly 100 (largest remainder), so a
 * list of shares never reads 99% or 101%. All 0 when the sum is not above 0.
 */
fun wholePercents(values: List<Double>): List<Int> {
    val total = values.sumOf { it.coerceAtLeast(0.0) }
    if (total <= 0.0) return values.map { 0 }
    val exact = values.map { it.coerceAtLeast(0.0) / total * 100.0 }
    // Whole parts first (floor gives a whole number, so rounding it changes nothing), then a point
    // each to the largest remainders until the parts add up to 100
    val whole = exact.map { floor(it).roundToInt() }
    val missing = (100 - whole.sum()).coerceAtLeast(0)
    val byRemainder = exact.indices.sortedByDescending { exact[it] - whole[it] }.take(missing).toSet()
    return exact.indices.map { i -> whole[i] + if (i in byRemainder) 1 else 0 }
}

/** The four meal groups of the calories by meal section, in the app's meal order; the three snacks are one. */
enum class MealGroup(val mealTypes: Set<MealType>) {
    BREAKFAST(setOf(MealType.BREAKFAST)),
    LUNCH(setOf(MealType.LUNCH)),
    DINNER(setOf(MealType.DINNER)),
    SNACKS(setOf(MealType.AM_SNACK, MealType.PM_SNACK, MealType.SNACK));

    companion object {
        fun of(type: MealType): MealGroup = entries.first { type in it.mealTypes }
    }
}

/** One meal group's average kcal per counted day and its whole percent of their total. */
data class MealCalories(val group: MealGroup, val averageCalories: Double, val percent: Int)

/** Calories by meal over a range's counted days: every group, in order, 0 kcal and 0% when it has nothing. */
data class MealCaloriesBreakdown(val countedDays: Int, val meals: List<MealCalories>) {
    /** The average kcal per counted day of every meal together. */
    val averageTotal: Double get() = meals.sumOf { it.averageCalories }
}
