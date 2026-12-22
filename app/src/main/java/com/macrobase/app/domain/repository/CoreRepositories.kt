package com.macrobase.app.domain.repository

import com.macrobase.app.domain.model.rank.SeenRank
import com.macrobase.app.domain.model.StatsChoice
import com.macrobase.app.domain.model.ConsistencyStatistics
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.GoalBackupDto
import com.macrobase.app.domain.model.MacroAveragesStatistics
import com.macrobase.app.domain.model.PatternsReport
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.RecipeIngredient
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.WaterEntry
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.model.WeightStatistics
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * Repository contract for multi-ingredient composite recipes.
 */
interface RecipeRepository {
    suspend fun createRecipe(recipe: Recipe): Long
    suspend fun updateRecipe(recipe: Recipe)
    suspend fun deleteRecipe(recipeId: Long)
    fun observeRecipes(): Flow<List<Recipe>>
    suspend fun getRecipes(): List<Recipe>
    suspend fun getRecipeById(recipeId: Long): Recipe?

    /** [ingredients] as text and back, so a half-built recipe outlives the app being closed (BUG-002). */
    fun encodeIngredients(ingredients: List<RecipeIngredient>): String = ""
    fun decodeIngredients(text: String): List<RecipeIngredient> = emptyList()
}

/**
 * Repository contract for body weight tracking.
 */
interface WeightRepository {
    suspend fun addWeightEntry(entry: WeightEntry): Long
    suspend fun updateWeightEntry(entry: WeightEntry)
    suspend fun deleteWeightEntry(entryId: Long)
    suspend fun deleteWeightEntryForDate(date: LocalDate)
    fun observeWeightForDate(date: LocalDate): Flow<WeightEntry?>
    suspend fun getWeightForDate(date: LocalDate): WeightEntry?
    fun observeWeightHistory(): Flow<List<WeightEntry>>
    suspend fun getWeightHistory(): List<WeightEntry>
    fun observeWeightRange(startDate: LocalDate, endDate: LocalDate): Flow<List<WeightEntry>>
    suspend fun getWeightRange(startDate: LocalDate, endDate: LocalDate): List<WeightEntry>
}

/**
 * Repository contract for water hydration tracking.
 */
interface WaterRepository {
    suspend fun addWaterEntry(entry: WaterEntry): Long
    suspend fun updateWaterEntry(entry: WaterEntry)
    suspend fun deleteWaterEntry(entryId: Long)
    fun observeWaterTotalForDate(date: LocalDate): Flow<Double>
    suspend fun getWaterTotalForDate(date: LocalDate): Double
    fun observeWaterEntriesForDate(date: LocalDate): Flow<List<WaterEntry>>
    suspend fun getWaterEntriesForDate(date: LocalDate): List<WaterEntry>
    fun observeWaterHistory(startDate: LocalDate, endDate: LocalDate): Flow<List<WaterEntry>>
    suspend fun getWaterHistory(startDate: LocalDate, endDate: LocalDate): List<WaterEntry>

    /** The first day with any water logged, or null when there is none. */
    fun observeFirstWaterDate(): Flow<LocalDate?>

    fun observeWaterForDate(date: LocalDate): Flow<Double> = observeWaterTotalForDate(date)
    suspend fun getWaterForDate(date: LocalDate): Double = getWaterTotalForDate(date)
}

/**
 * Repository contract for calorie targets and macronutrient split goals.
 */
interface GoalsRepository {
    suspend fun getGoals(): Goal
    fun observeGoals(): Flow<Goal>

    /**
     * The goal as stored, or a failure when it cannot be read: never the defaults [observeGoals]
     * stands in for an unreadable file (BUG-053). For a reader that must not draw a made-up goal,
     * such as the home-screen widget (audit of 13 Dec, BUG-008). Writes nothing.
     */
    suspend fun getGoalsStrict(): Goal = observeGoals().first()
    suspend fun updateGoals(goals: Goal)
    suspend fun getGoalForDate(date: LocalDate): Goal = getGoals()

    /**
     * Drops a strategy change scheduled for tomorrow, so the current strategy stays (BUG-031).
     * Returns false when there was nothing to drop, for example because the change has started.
     * Repositories that schedule changes override this; one that never schedules has nothing to drop.
     */
    suspend fun cancelScheduledGoal(): Boolean = false

    /** [getGoalForDate] for many days at once, in the same order. */
    suspend fun getGoalsForDates(dates: List<LocalDate>): List<Goal> = dates.map { getGoalForDate(it) }

    /**
     * The first day with a saved goal. An earlier day's goal is only a guess, so the rank leaves
     * those days out. Null when every day's goal is known, as for a repository without history.
     */
    suspend fun getGoalHistoryStart(): LocalDate? = null

    /**
     * [getGoalsForDates] as a flow. It follows every change to the stored goals, including one to
     * past days' history that leaves today's goal as it is (BUG-049).
     */
    fun observeGoalsForDates(dates: List<LocalDate>): Flow<List<Goal>> = observeGoals().map { getGoalsForDates(dates) }

    /** Everything a backup needs to restore goals exactly, including the strategy history. */
    suspend fun exportGoalBackup(): GoalBackupDto = GoalBackupDto.from(getGoals())

    /**
     * Replaces this device's goals with a backup's as they were: nothing is scheduled and no
     * history is added (BUG-016). A backup older than format 1.2.0 has only the calorie and macro
     * targets; the strategy, scheduled change and history on this device then stay as they are.
     * This default only sets the targets; GoalsRepositoryImpl restores the full state.
     */
    suspend fun restoreGoalBackup(backup: GoalBackupDto) {
        val current = getGoals()
        updateGoals(
            current.copy(
                dailyCalorieGoal = backup.dailyCalorieGoal,
                carbPercentage = backup.carbPercentage,
                proteinPercentage = backup.proteinPercentage,
                fatPercentage = backup.fatPercentage
            )
        )
    }

    /**
     * For a Merge that keeps this device's goals: a backup's days keep the goals they had, from its
     * history records dated before this device's first saved day (BUG-011). This device's goal, and
     * its records from that day on, stay. A repository without history has nothing to merge.
     */
    suspend fun mergeGoalHistory(backup: GoalBackupDto) {}

    /** False on a device where goals were never saved, such as right after installing. */
    suspend fun hasSavedGoals(): Boolean = true
}

/**
 * Repository contract for user profile and unit system preferences.
 */
interface PreferencesRepository {
    suspend fun getPreferences(): UserPreferences
    fun observePreferences(): Flow<UserPreferences>
    suspend fun updatePreferences(preferences: UserPreferences)

    /** False on a device where the profile was never saved, such as right after installing. */
    suspend fun hasSavedPreferences(): Boolean = true

    /** The stored profile for a backup: fails when it cannot be read, never returns defaults. */
    suspend fun getPreferencesForBackup(): UserPreferences = getPreferences()

    /**
     * The version of the rank rules whose "rank recalculated" notice the user has dismissed, or 0.
     * Kept outside the profile, so backups do not carry it. Repositories that never show the
     * notice report every version as seen.
     */
    fun observeSeenRankRulesVersion(): Flow<Int> = flowOf(Int.MAX_VALUE)
    suspend fun setSeenRankRulesVersion(version: Int) {}

    /**
     * The start, as an epoch day, of the last rank season whose "new season" notice the user
     * dismissed, or [Long.MIN_VALUE]. Kept outside the profile like the rules notice, so a
     * restore on another phone shows it once more. Repositories that never show the notice
     * report every season as seen.
     */
    fun observeSeenRankSeason(): Flow<Long> = flowOf(Long.MAX_VALUE)
    suspend fun setSeenRankSeason(seasonStartEpochDay: Long) {}

    /**
     * Keeps [now] as the rank seen last and returns the one before it, in one step, so a rank up is
     * found once. Null when none was seen yet, and on the day of a restore ([settleMomentsAfterRestore]).
     * Kept outside the profile, so backups do not carry it.
     */
    suspend fun replaceSeenRank(now: SeenRank): SeenRank? = null

    /**
     * After a restore the rank and today's calories are another diary's, and neither was just
     * earned. The rank seen is forgotten, and for the rest of the day every rank counts as the
     * first, since the old one can still show for a moment. Today counts as on target already.
     */
    suspend fun settleMomentsAfterRestore() {}

    /** Marks that [day]'s calories reached the target. True the first time that day. */
    suspend fun markTargetReached(day: LocalDate): Boolean = false

    /**
     * The days the user marked "Done logging", so averages can leave half-logged days out. Kept
     * outside the profile like the rank notices: marking a day is not saving a profile.
     * Repositories without marks report none.
     */
    fun observeFinishedDays(): Flow<Set<LocalDate>> = flowOf(emptySet())

    /**
     * Marks [date] finished, or unmarks it when [finished] is false. A day after today cannot be
     * marked: that returns false and changes nothing.
     */
    suspend fun setDayFinished(date: LocalDate, finished: Boolean): Boolean = false

    /** The finished days for a backup: fails when they cannot be read, never reports none. */
    suspend fun getFinishedDaysForBackup(): Set<LocalDate> = observeFinishedDays().first()

    /**
     * A backup's finished days: [replace] puts them in place of this phone's (Replace), otherwise
     * they are added to them (Merge). A day after today is left out.
     */
    suspend fun restoreFinishedDays(days: Set<LocalDate>, replace: Boolean) {}

    /** True when the statistics count finished days only; false, the default, counts every logged day. */
    fun observeStatsFinishedDaysOnly(): Flow<Boolean> = flowOf(false)
    suspend fun setStatsFinishedDaysOnly(finishedOnly: Boolean) {}

    /** The Stats switch for a backup: fails when it cannot be read, never reports the default. */
    suspend fun getStatsFinishedDaysOnlyForBackup(): Boolean = observeStatsFinishedDaysOnly().first()

    /**
     * Whether the Stats switch was ever stored on this phone, set either way, so a Merge never
     * writes a backup's over it (audit of 13 Dec, BUG-004). Fails when it cannot be read.
     */
    suspend fun hasStoredStatsFinishedDaysOnly(): Boolean = false

    /**
     * Stats' view and ranges as last left, each by name; a choice never made is absent. View state:
     * not part of the profile, not in a backup, and left as it is by an import.
     */
    suspend fun getStatsChoices(): Map<StatsChoice, String> = emptyMap()
    suspend fun setStatsChoice(choice: StatsChoice, value: String) {}

    /**
     * The day a backup was last exported from this phone, or null. Kept outside the profile and out
     * of the backups themselves: it says something about this phone, not about the data.
     */
    fun observeLastBackupDay(): Flow<LocalDate?> = flowOf(null)
    suspend fun setLastBackupDay(day: LocalDate) {}

    /** The day Home's backup reminder was last put off, or null. Kept like [observeLastBackupDay]. */
    fun observeBackupReminderDismissedDay(): Flow<LocalDate?> = flowOf(null)
    suspend fun setBackupReminderDismissedDay(day: LocalDate) {}
}

/**
 * Repository contract for aggregated analytics and consistency statistics.
 */
interface StatisticsRepository {
    fun observeNutritionConsistency(startDate: LocalDate, endDate: LocalDate): Flow<ConsistencyStatistics>
    suspend fun getNutritionConsistency(startDate: LocalDate, endDate: LocalDate): ConsistencyStatistics
    fun observeMacroAverages(startDate: LocalDate, endDate: LocalDate): Flow<MacroAveragesStatistics>
    suspend fun getMacroAverages(startDate: LocalDate, endDate: LocalDate): MacroAveragesStatistics

    /**
     * [observeMacroAverages] over the days in [finishedDays] only: a logged day the user has not
     * marked finished is left out, and so is a finished day with no food.
     */
    fun observeFinishedDayAverages(startDate: LocalDate, endDate: LocalDate, finishedDays: Set<LocalDate>): Flow<MacroAveragesStatistics>

    /**
     * The patterns of the days from [startDate] to [endDate] (domain/model/Patterns.kt). With
     * [finishedDays], only those days count; null counts every day with food.
     */
    fun observePatterns(startDate: LocalDate, endDate: LocalDate, finishedDays: Set<LocalDate>?): Flow<PatternsReport>

    fun observeWeightStatistics(startDate: LocalDate, endDate: LocalDate): Flow<WeightStatistics>
    suspend fun getWeightStatistics(startDate: LocalDate, endDate: LocalDate): WeightStatistics

    /** The day of the first diary entry with calories, or null with none: the heatmap draws the days before it as such. */
    fun observeFirstLogDate(): Flow<LocalDate?>

    /**
     * How many times the data behind the figures has changed (a diary, weight or goals change, a
     * restored backup): figures a screen kept from an older count show as reloading until new ones
     * arrive. A store that keeps no figures answers a count that never moves.
     */
    fun observeDataGeneration(): Flow<Long> = flowOf(0L)
}
