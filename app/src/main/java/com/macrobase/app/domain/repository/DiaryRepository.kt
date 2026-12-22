package com.macrobase.app.domain.repository

import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.MealType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

data class DailyMacroAggregation(
    val date: LocalDate,
    val calories: Double,
    val proteinGrams: Double,
    val carbsGrams: Double,
    val fatGrams: Double
)

/**
 * One logged food as the rank scores it. A secondary nutrient is null when the entry did not
 * record it, and 0.0 only when the food has none (AGENTS.md 2.4).
 */
data class LoggedFoodNutrients(
    val date: LocalDate,
    /** The food the entry logged; 0 when the source has no per-food detail. */
    val foodId: Long,
    val foodName: String,
    val calories: Double,
    val proteinGrams: Double,
    val carbsGrams: Double,
    val fatGrams: Double,
    val fiberGrams: Double? = null,
    val sugarGrams: Double? = null,
    val saturatedFatGrams: Double? = null,
    val sodiumMg: Double? = null
)

/**
 * One logged food as the Stats patterns read it: its day, its meal and the nutrients they judge.
 * Sugar and sodium are null when the entry did not record them (AGENTS.md 2.4).
 */
data class LoggedMealNutrients(
    val date: LocalDate,
    val mealType: MealType,
    val calories: Double,
    val proteinGrams: Double,
    val sugarGrams: Double? = null,
    val sodiumMg: Double? = null,
    /** False for quick calories typed without macros: its 0 g of protein is unknown, not none. */
    val statesMacros: Boolean = true
)

/**
 * One day's calories and the secondary nutrients its entries stated, summed: each is null when no
 * entry of the day stated it, and 0.0 only when what was stated adds up to none (AGENTS.md 2.4).
 */
data class DailySecondaryNutrients(
    val date: LocalDate,
    val calories: Double,
    val fiberGrams: Double? = null,
    val sugarGrams: Double? = null,
    val sodiumMg: Double? = null,
    val saturatedFatGrams: Double? = null,
    val transFatGrams: Double? = null,
    val cholesterolMg: Double? = null,
    val potassiumMg: Double? = null,
    val calciumMg: Double? = null,
    val ironMg: Double? = null
)

/** One food logged on one day: how many entries logged it and their calories, as logged. */
data class DailyFoodLogs(
    val date: LocalDate,
    val foodId: Long,
    val foodName: String,
    val timesLogged: Int,
    val calories: Double
)

/**
 * Repository contract for managing user meal diary logs and calendar adherence data.
 */
interface DiaryRepository {
    suspend fun getDiaryForDate(date: LocalDate): DailyNutritionSummary
    fun observeDiaryForDate(date: LocalDate): Flow<DailyNutritionSummary>
    suspend fun getEntryById(entryId: Long): DiaryEntry?

    /** The entry [foodId] was logged with last, or null when it never was. A store without it has none. */
    suspend fun getLastEntryForFood(foodId: Long): DiaryEntry? = null
    suspend fun addEntry(entry: DiaryEntry): Long
    suspend fun addEntries(entries: List<DiaryEntry>)
    suspend fun updateEntry(entry: DiaryEntry)
    suspend fun deleteEntry(entryId: Long)

    /**
     * Deletes every entry in [entryIds], as for a whole meal. This fallback goes one entry at a
     * time; a repository that can should do it in one statement, as DiaryRepositoryImpl does.
     */
    suspend fun deleteEntries(entryIds: List<Long>) {
        entryIds.forEach { deleteEntry(it) }
    }

    /**
     * Moves every entry in [entryIds] to [mealType] on [date]. Only the day and meal change: what
     * each entry logged stays as it was (AGENTS.md section 1.4). This fallback goes one entry at
     * a time, like [deleteEntries].
     */
    suspend fun moveEntries(entryIds: List<Long>, date: LocalDate, mealType: MealType) {
        entryIds.forEach { id -> getEntryById(id)?.let { updateEntry(it.copy(date = date, mealType = mealType)) } }
    }
    suspend fun getMonthlyAdherence(year: Int, month: Int): List<CalendarDaySummary>
    fun observeMonthlyAdherence(year: Int, month: Int): Flow<List<CalendarDaySummary>>
    fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate): Flow<List<DailyMacroAggregation>>
    suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate): List<DailyMacroAggregation>

    /**
     * Every food logged from [startDate] to [endDate]. A repository without per-food detail gives
     * one row per day with the day's totals and the secondary nutrients unknown.
     */
    /**
     * Every food logged from [startDate] to [endDate], with its meal. A repository without
     * per-meal detail has none, so the patterns find nothing there.
     */
    fun observeMealNutrients(startDate: LocalDate, endDate: LocalDate): Flow<List<LoggedMealNutrients>> = flowOf(emptyList())

    /**
     * The day of the first diary entry with calories, or null when there is none: Consistency and
     * the Calendar count no day before it as missed. Every store says, with no default, as a store
     * that answered null would quietly start the count at the first logged day of each range read.
     */
    fun observeFirstLogDate(): Flow<LocalDate?>

    /** How many days have food logged. A store that cannot count answers none. */
    fun observeLoggedDayCount(): Flow<Int> = flowOf(0)

    /**
     * How many times the data behind the calendar months has changed: a month the calendar kept
     * from an older count shows as reloading until the new one arrives. A store that keeps no
     * figures answers a count that never moves.
     */
    fun observeDataGeneration(): Flow<Long> = flowOf(0L)

    /**
     * Each day from [startDate] to [endDate] with entries: its calories and secondary nutrients,
     * from the logged snapshots. A store without that detail has none.
     */
    fun observeDailySecondaryNutrients(startDate: LocalDate, endDate: LocalDate): Flow<List<DailySecondaryNutrients>> = flowOf(emptyList())

    /**
     * Each food logged on each day from [startDate] to [endDate], by its stored id and the name it
     * was logged under, with how many times and its calories. A store without that detail has none.
     */
    fun observeDailyFoodLogs(startDate: LocalDate, endDate: LocalDate): Flow<List<DailyFoodLogs>> = flowOf(emptyList())

    fun observeLoggedFoodNutrients(startDate: LocalDate, endDate: LocalDate): Flow<List<LoggedFoodNutrients>> =
        observeNutritionAggregations(startDate, endDate).map { days ->
            days.map { LoggedFoodNutrients(it.date, 0L, "", it.calories, it.proteinGrams, it.carbsGrams, it.fatGrams) }
        }
}
