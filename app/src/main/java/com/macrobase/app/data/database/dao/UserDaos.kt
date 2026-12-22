package com.macrobase.app.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.macrobase.app.data.database.entity.CustomFoodEntity
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.database.entity.RecipeEntity
import com.macrobase.app.data.database.entity.WaterLogEntity
import com.macrobase.app.data.database.entity.WeightEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryDao {
    @Query("SELECT * FROM diary_entries WHERE dateEpochDay = :epochDay ORDER BY id ASC")
    fun getEntriesForDate(epochDay: Long): Flow<List<DiaryEntryEntity>>

    @Query("SELECT * FROM diary_entries ORDER BY dateEpochDay ASC, id ASC")
    suspend fun getAllEntries(): List<DiaryEntryEntity>

    @Query("SELECT * FROM diary_entries WHERE id = :entryId LIMIT 1")
    suspend fun getEntryById(entryId: Long): DiaryEntryEntity?

    /**
     * The catalog foods logged most recently, newest first, each once with the name it was last
     * logged under (BUG-055). The user's own ids, from [userIdsStart] up to [userIdsEnd] (custom
     * foods and recipes), are left out here, so they never use up the limit. Catalog ids are
     * large hashes outside that range.
     */
    @Query(
        "SELECT foodId, foodName, MAX(createdAt) AS lastLogged FROM diary_entries " +
            "WHERE foodId > 0 AND NOT (foodId >= :userIdsStart AND foodId < :userIdsEnd) " +
            "GROUP BY foodId ORDER BY lastLogged DESC LIMIT :limit"
    )
    suspend fun getRecentCatalogFoods(userIdsStart: Long, userIdsEnd: Long, limit: Int): List<RecentFoodRef>

    /** The entry [foodId] was logged with last, on whatever day it was logged for. */
    @Query("SELECT * FROM diary_entries WHERE foodId = :foodId ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun getLastEntryForFood(foodId: Long): DiaryEntryEntity?

    @Query("SELECT * FROM diary_entries WHERE foodId > :fromExclusive AND foodId < :toExclusive")
    suspend fun getEntriesWithFoodIdBetween(fromExclusive: Long, toExclusive: Long): List<DiaryEntryEntity>

    /** Re-points an entry at its food; never touches the logged snapshot values. */
    @Query("UPDATE diary_entries SET foodId = :foodId WHERE id = :entryId")
    suspend fun updateFoodId(entryId: Long, foodId: Long)


    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: DiaryEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<DiaryEntryEntity>)

    @Update
    suspend fun updateEntry(entry: DiaryEntryEntity)

    @Query("DELETE FROM diary_entries WHERE id = :entryId")
    suspend fun deleteEntry(entryId: Long)

    @Query("DELETE FROM diary_entries WHERE id IN (:entryIds)")
    suspend fun deleteEntries(entryIds: List<Long>)

    /** Moves entries to another day and meal; never touches the logged snapshot values. */
    @Query("UPDATE diary_entries SET dateEpochDay = :dateEpochDay, mealType = :mealType WHERE id IN (:entryIds)")
    suspend fun moveEntries(entryIds: List<Long>, dateEpochDay: Long, mealType: String)

    @Query("DELETE FROM diary_entries")
    suspend fun clearAllEntries()

    @Query("SELECT dateEpochDay, SUM(loggedCalories) as totalCal FROM diary_entries WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay GROUP BY dateEpochDay")
    suspend fun getMonthlyCalorieSummaries(startEpochDay: Long, endEpochDay: Long): List<DateCalorieSummary>

    @Query("SELECT dateEpochDay, SUM(loggedCalories) as totalCal FROM diary_entries WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay GROUP BY dateEpochDay")
    fun observeMonthlyCalorieSummaries(startEpochDay: Long, endEpochDay: Long): Flow<List<DateCalorieSummary>>

    @Query("SELECT dateEpochDay, SUM(loggedCalories) as totalCal, SUM(loggedProtein) as totalProtein, SUM(loggedCarbs) as totalCarbs, SUM(loggedFat) as totalFat FROM diary_entries WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay GROUP BY dateEpochDay")
    suspend fun getDateNutritionSummaries(startEpochDay: Long, endEpochDay: Long): List<DateNutritionSummary>

    @Query("SELECT dateEpochDay, SUM(loggedCalories) as totalCal, SUM(loggedProtein) as totalProtein, SUM(loggedCarbs) as totalCarbs, SUM(loggedFat) as totalFat FROM diary_entries WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay GROUP BY dateEpochDay")
    fun observeDateNutritionSummaries(startEpochDay: Long, endEpochDay: Long): Flow<List<DateNutritionSummary>>

    // Per entry, so the rank can tell how much of a day's calories each nutrient covers
    @Query("SELECT dateEpochDay, foodId, foodName, loggedCalories, loggedProtein, loggedCarbs, loggedFat, loggedFiber, loggedSugar, loggedSaturatedFat, loggedSodium FROM diary_entries WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay")
    fun observeEntryNutrients(startEpochDay: Long, endEpochDay: Long): Flow<List<EntryNutrientRow>>

    // Per entry with its meal, for the Stats patterns; unstated sugar and sodium stay null
    @Query("SELECT dateEpochDay, mealType, foodId, loggedCalories, loggedProtein, loggedCarbs, loggedFat, loggedSugar, loggedSodium FROM diary_entries WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay")
    fun observeMealNutrients(startEpochDay: Long, endEpochDay: Long): Flow<List<MealNutrientRow>>

    // The day of the first entry with calories, or null with none: Consistency and the Calendar do not
    // count days before it as missed. Entries with no calories do not start it, as the rank and the
    // patterns start at the first day with calories
    @Query("SELECT MIN(dateEpochDay) FROM diary_entries WHERE loggedCalories > 0")
    fun observeFirstEntryEpochDay(): Flow<Long?>

    // How many days have food, for the backup reminder
    @Query("SELECT COUNT(DISTINCT dateEpochDay) FROM diary_entries")
    fun observeLoggedDayCount(): Flow<Int>

    // Each day's calories and secondary nutrients, for Stats' Averages view. SUM() over a column is
    // NULL only when every entry of the day left it NULL (not stated), and otherwise adds the stated
    // values, as addNullable does (AGENTS.md 2.4). Read from the logged snapshot columns only
    @Query(
        "SELECT dateEpochDay, SUM(loggedCalories) AS calories, SUM(loggedFiber) AS fiber, SUM(loggedSugar) AS sugar, " +
            "SUM(loggedSodium) AS sodium, SUM(loggedSaturatedFat) AS saturatedFat, SUM(loggedTransFat) AS transFat, " +
            "SUM(loggedCholesterol) AS cholesterol, SUM(loggedPotassium) AS potassium, SUM(loggedCalcium) AS calcium, " +
            "SUM(loggedIron) AS iron FROM diary_entries " +
            "WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay GROUP BY dateEpochDay"
    )
    fun observeDaySecondaryNutrients(startEpochDay: Long, endEpochDay: Long): Flow<List<DaySecondaryNutrientsRow>>

    // How many times each food was logged on each day, and its calories, for Stats' most logged
    // foods: a food is its stored id with the name it was logged under, and a recipe is one food
    @Query(
        "SELECT dateEpochDay, foodId, foodName, COUNT(*) AS timesLogged, SUM(loggedCalories) AS calories FROM diary_entries " +
            "WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay GROUP BY dateEpochDay, foodId, foodName"
    )
    fun observeDayFoodLogs(startEpochDay: Long, endEpochDay: Long): Flow<List<DayFoodLogRow>>
}

/** One day's calories and secondary nutrients, as [DiaryDao.observeDaySecondaryNutrients] sums them; null is "not stated". */
data class DaySecondaryNutrientsRow(
    val dateEpochDay: Long,
    val calories: Double,
    val fiber: Double?,
    val sugar: Double?,
    val sodium: Double?,
    val saturatedFat: Double?,
    val transFat: Double?,
    val cholesterol: Double?,
    val potassium: Double?,
    val calcium: Double?,
    val iron: Double?
)

/** One food on one day, as [DiaryDao.observeDayFoodLogs] counts it. */
data class DayFoodLogRow(
    val dateEpochDay: Long,
    val foodId: Long,
    val foodName: String,
    val timesLogged: Int,
    val calories: Double
)

data class EntryNutrientRow(
    val dateEpochDay: Long,
    val foodId: Long,
    val foodName: String,
    val loggedCalories: Double,
    val loggedProtein: Double,
    val loggedCarbs: Double,
    val loggedFat: Double,
    val loggedFiber: Double?,
    val loggedSugar: Double?,
    val loggedSaturatedFat: Double?,
    val loggedSodium: Double?
)

data class MealNutrientRow(
    val dateEpochDay: Long,
    val mealType: String,
    val foodId: Long,
    val loggedCalories: Double,
    val loggedProtein: Double,
    val loggedCarbs: Double,
    val loggedFat: Double,
    val loggedSugar: Double?,
    val loggedSodium: Double?
)

data class DateCalorieSummary(
    val dateEpochDay: Long,
    val totalCal: Double
)

data class DateNutritionSummary(
    val dateEpochDay: Long,
    val totalCal: Double,
    val totalProtein: Double,
    val totalCarbs: Double,
    val totalFat: Double
)

@Dao
interface CustomFoodDao {
    @Query("SELECT * FROM custom_foods ORDER BY name ASC")
    fun observeAllCustomFoods(): Flow<List<CustomFoodEntity>>

    @Query("SELECT * FROM custom_foods ORDER BY name ASC")
    suspend fun getAllCustomFoods(): List<CustomFoodEntity>

    /**
     * Custom foods whose name holds [query] as typed (audit of 13 Dec, BUG-001). The query is
     * escaped here, "/" first and then "%" and "_", so "100% whey" or "_" match only that text, as
     * in the catalog search. Names that start with the query come first, then shorter names, then
     * by name; the row id settles the rest, so the same search always lists the same foods.
     */
    @Query(
        """
        SELECT * FROM custom_foods
        WHERE name LIKE '%' || REPLACE(REPLACE(REPLACE(:query, '/', '//'), '%', '/%'), '_', '/_') || '%' ESCAPE '/'
        ORDER BY CASE WHEN name LIKE REPLACE(REPLACE(REPLACE(:query, '/', '//'), '%', '/%'), '_', '/_') || '%' ESCAPE '/' THEN 0 ELSE 1 END,
                 LENGTH(name), name COLLATE NOCASE, id
        LIMIT :limit
        """
    )
    suspend fun searchCustomFoods(query: String, limit: Int): List<CustomFoodEntity>

    @Query("SELECT * FROM custom_foods WHERE id = :id")
    suspend fun getCustomFoodById(id: Long): CustomFoodEntity?

    @Query("SELECT * FROM custom_foods WHERE uuid = :uuid LIMIT 1")
    suspend fun getCustomFoodByUuid(uuid: String): CustomFoodEntity?

    // The spellings of one barcode; the food saved last when two have it
    @Query("SELECT * FROM custom_foods WHERE barcode IN (:spellings) ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun getCustomFoodByBarcode(spellings: List<String>): CustomFoodEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomFood(food: CustomFoodEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomFoods(foods: List<CustomFoodEntity>)

    @Query("DELETE FROM custom_foods WHERE id = :id")
    suspend fun deleteCustomFood(id: Long)

    @Query("DELETE FROM custom_foods")
    suspend fun clearAllCustomFoods()
}

@Dao
interface RecipeDao {
    @Query("SELECT * FROM recipes ORDER BY name ASC")
    fun observeAllRecipes(): Flow<List<RecipeEntity>>

    @Query("SELECT * FROM recipes ORDER BY name ASC")
    suspend fun getAllRecipes(): List<RecipeEntity>

    @Query("SELECT * FROM recipes WHERE uuid = :uuid LIMIT 1")
    suspend fun getRecipeByUuid(uuid: String): RecipeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipe(recipe: RecipeEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipes(recipes: List<RecipeEntity>)

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipe(id: Long)

    @Query("DELETE FROM recipes")
    suspend fun clearAllRecipes()
}

@Dao
interface WeightDao {
    @Query("SELECT * FROM weight_entries ORDER BY dateEpochDay ASC")
    fun getAllWeightEntries(): Flow<List<WeightEntryEntity>>

    @Query("SELECT * FROM weight_entries ORDER BY dateEpochDay ASC")
    suspend fun getAllWeightEntriesList(): List<WeightEntryEntity>

    @Query("SELECT * FROM weight_entries WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay ORDER BY dateEpochDay ASC")
    fun getWeightEntriesBetween(startEpochDay: Long, endEpochDay: Long): Flow<List<WeightEntryEntity>>

    @Query("SELECT * FROM weight_entries WHERE dateEpochDay = :epochDay LIMIT 1")
    fun getWeightEntryForDate(epochDay: Long): Flow<WeightEntryEntity?>

    @Query("SELECT * FROM weight_entries WHERE dateEpochDay = :epochDay LIMIT 1")
    suspend fun getWeightEntrySnapshot(epochDay: Long): WeightEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeightEntry(entry: WeightEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWeightEntries(entries: List<WeightEntryEntity>)

    @Query("DELETE FROM weight_entries WHERE id = :id")
    suspend fun deleteWeightEntry(id: Long)

    @Query("DELETE FROM weight_entries WHERE dateEpochDay = :epochDay")
    suspend fun deleteWeightEntryForDate(epochDay: Long)

    @Query("DELETE FROM weight_entries")
    suspend fun clearAllWeightEntries()
}

@Dao
interface WaterDao {
    @Query("SELECT SUM(amountMl) FROM water_logs WHERE dateEpochDay = :epochDay")
    fun getWaterIntakeForDate(epochDay: Long): Flow<Double?>

    @Query("SELECT * FROM water_logs WHERE dateEpochDay = :epochDay ORDER BY timestamp ASC")
    fun getWaterEntriesForDate(epochDay: Long): Flow<List<WaterLogEntity>>

    @Query("SELECT * FROM water_logs ORDER BY dateEpochDay ASC, timestamp ASC")
    suspend fun getAllWaterLogsList(): List<WaterLogEntity>

    @Insert
    suspend fun insertWaterLog(log: WaterLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWaterLogs(logs: List<WaterLogEntity>)

    @androidx.room.Update
    suspend fun updateWaterLog(log: WaterLogEntity)

    @Query("DELETE FROM water_logs WHERE id = :id")
    suspend fun deleteWaterLog(id: Long)

    @Query("DELETE FROM water_logs")
    suspend fun clearAllWaterLogs()

    @Query("SELECT * FROM water_logs WHERE dateEpochDay BETWEEN :startEpochDay AND :endEpochDay ORDER BY dateEpochDay ASC, timestamp ASC")
    fun getWaterLogsBetween(startEpochDay: Long, endEpochDay: Long): Flow<List<WaterLogEntity>>

    /** The first day with any water logged, or null when there is none. */
    @Query("SELECT MIN(dateEpochDay) FROM water_logs WHERE amountMl > 0")
    fun observeFirstWaterDay(): Flow<Long?>
}

/** A food the diary logged recently, as [DiaryDao.getRecentCatalogFoods] returns it. */
data class RecentFoodRef(
    val foodId: Long,
    val foodName: String,
    val lastLogged: Long
)
