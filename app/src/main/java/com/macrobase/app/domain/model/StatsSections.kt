package com.macrobase.app.domain.model

import com.macrobase.app.domain.repository.DailySecondaryNutrients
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
fun wholePercents(values: List<Double>): List<Int> = wholeParts(values, 100)

/**
 * [values] as whole numbers in proportion that add up to exactly [sum] (largest remainder). All 0
 * when they do not add up to more than 0.
 */
fun wholeParts(values: List<Double>, sum: Int): List<Int> {
    val total = values.sumOf { it.coerceAtLeast(0.0) }
    if (total <= 0.0) return values.map { 0 }
    val exact = values.map { it.coerceAtLeast(0.0) / total * sum }
    // Whole parts first (floor gives a whole number, so rounding it changes nothing), then one
    // each to the largest remainders until the parts add up
    val whole = exact.map { floor(it).roundToInt() }
    val missing = (sum - whole.sum()).coerceAtLeast(0)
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

    /** Each meal's average in whole kcal, adding up to the whole number the averages above show for a day. */
    val wholeCalories: List<Int> get() = wholeParts(meals.map { it.averageCalories }, averageTotal.roundToInt())
}

/** The secondary nutrients the diary stores per entry, with the unit each is stored in. */
enum class SecondaryNutrient(val unit: String) {
    FIBER("g"),
    SUGAR("g"),
    SODIUM("mg"),
    SATURATED_FAT("g"),
    TRANS_FAT("g"),
    CHOLESTEROL("mg"),
    POTASSIUM("mg"),
    CALCIUM("mg"),
    IRON("mg");

    /** This nutrient on [day]: null when no entry of the day stated it. */
    fun of(day: DailySecondaryNutrients): Double? = when (this) {
        FIBER -> day.fiberGrams
        SUGAR -> day.sugarGrams
        SODIUM -> day.sodiumMg
        SATURATED_FAT -> day.saturatedFatGrams
        TRANS_FAT -> day.transFatGrams
        CHOLESTEROL -> day.cholesterolMg
        POTASSIUM -> day.potassiumMg
        CALCIUM -> day.calciumMg
        IRON -> day.ironMg
    }
}

/**
 * A nutrient's average per counted day: over the [statedDays] of the [countedDays] on which some
 * entry stated it, or null when none did. A stated 0.0 counts as a real zero.
 */
data class NutrientAverage(val average: Double?, val statedDays: Int, val countedDays: Int) {
    /** Some counted days stated it and some did not: the average is over the ones that did. */
    val isPartial: Boolean get() = average != null && statedDays < countedDays
}

/** The secondary nutrients of a range's counted days, oldest first. */
data class SecondaryNutrientHistory(val days: List<DailySecondaryNutrients> = emptyList()) {
    /** [nutrient]'s average per counted day that stated it ([NutrientAverage]). */
    fun average(nutrient: SecondaryNutrient): NutrientAverage {
        val stated = days.mapNotNull { nutrient.of(it) }
        return NutrientAverage(stated.takeIf { it.isNotEmpty() }?.average(), stated.size, days.size)
    }
}

/** A food among the most logged: the name it was logged under, how many times, its total kcal, and whether its page can open. */
data class MostLoggedFood(
    val foodId: Long,
    val foodName: String,
    val timesLogged: Int,
    val totalCalories: Double,
    /** The food detail page can open it: the food still exists and is one the page shows (not a recipe). */
    val canOpen: Boolean
) {
    /** A recipe, logged as one food: it has no food detail page, which does not mean it is gone. */
    val isRecipe: Boolean get() = foodId >= Recipe.FOOD_ID_OFFSET && foodId < Recipe.FOOD_ID_RANGE_END

    /**
     * A custom or catalog food that is not there any more. An id under the user's ranges was logged
     * by an old version and may be a recipe's own, so nothing is said of it. Nor of the id that names
     * no food: quick calories have it, and were never one of the user's foods.
     */
    val isGone: Boolean get() = !canOpen && !isRecipe && foodId >= USER_FOOD_IDS_START && foodId !in UnlinkedFoodIds
}

/** User-owned food ids start here (AGENTS.md section 4.2); every catalog id is above them too. */
private const val USER_FOOD_IDS_START = 100_000_000L

/** One calendar day's water, every log of it added up (0 for a day with none). */
data class WaterDayTotal(val date: LocalDate, val totalMl: Double)

/**
 * Every calendar day of a range with its water, oldest first: water does not depend on logged or
 * finished days. [countedFrom] is the first day water was ever logged when that is inside the
 * range: the days before it are not in [days].
 */
data class WaterHistory(val days: List<WaterDayTotal> = emptyList(), val countedFrom: LocalDate? = null) {
    /** The average water per calendar day of the range, days with none included; 0 for no days. */
    val averageMl: Double get() = if (days.isEmpty()) 0.0 else days.sumOf { it.totalMl } / days.size

    /** The days whose water reached [goalMl]; none without a goal. */
    fun daysGoalMet(goalMl: Double): Int = days.count { waterGoalIsMet(it.totalMl, goalMl) }
}

/**
 * Whether [totalMl] of water meets the daily goal [goalMl]; never without a goal. Half a millilitre
 * under still meets it: ten 8 oz glasses add up to a hair less than 80 oz in millilitres.
 */
fun waterGoalIsMet(totalMl: Double, goalMl: Double): Boolean = goalMl > 0.0 && totalMl >= goalMl - 0.5
