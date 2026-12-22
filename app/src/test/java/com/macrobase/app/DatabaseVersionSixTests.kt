package com.macrobase.app

import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import com.macrobase.app.core.config.DatabaseConfig
import com.macrobase.app.core.config.PortabilityConfig
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.CustomFoodEntity
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.database.entity.RecipeEntity
import com.macrobase.app.data.portability.BackupArchiveManager
import com.macrobase.app.data.portability.BackupJsonSerializer
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.FoodRepositoryImpl
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PortabilityRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.data.repository.RecipeRepositoryImpl
import com.macrobase.app.data.repository.basket.BasketItemsJson
import com.macrobase.app.domain.model.BackupManifestDto
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.CustomFoodBackupDto
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.RecipeBackupDto
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.model.basket.BasketItem
import com.macrobase.app.data.provider.FoodDataProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

/** A catalog with nothing in it, for the custom foods alone. */
private object NoCatalogForSix : FoodDataProvider {
    override val providerId = "none"
    override val displayName = "none"
    override val isLocal = true
    override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
    override suspend fun getFoodById(id: Long): Food? = null
    override suspend fun getFoodByBarcode(barcode: String): Food? = null
    override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
}

/**
 * Phase 6 step 10, version 5 to 6 (backup format 1.7.0): potassium, calcium and iron on a diary
 * entry, a recipe's cooked weight, a custom food's barcode. Every old row stays, with null in the new
 * columns, and a value once stored is still there after a restore and after another change to its row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseVersionSixTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val open = mutableListOf<UserDatabase>()
    private val day = LocalDate.of(2026, 12, 20)

    @After
    fun tearDown() {
        open.forEach { it.close() }
        scope.cancel()
    }

    private val schemaDir: File =
        listOf(File("schemas"), File("app/schemas")).map { File(it, UserDatabase::class.java.name) }.first { it.isDirectory }

    /** The tables of a database as [version] made them. */
    private fun SQLiteDatabase.createTables(version: Int) {
        val schema = JSONObject(File(schemaDir, "$version.json").readText()).getJSONObject("database")
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: JSONArray()
            for (j in 0 until indices.length()) execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) execSQL(setup.getString(i))
        this.version = version
    }

    /** Every row of [table] as text, column by column, for the [columns] given. */
    private fun rows(read: (String) -> android.database.Cursor, table: String, columns: List<String>): List<List<String?>> =
        read("SELECT ${columns.joinToString { "`$it`" }} FROM $table ORDER BY id").use { c ->
            buildList { while (c.moveToNext()) add(columns.indices.map { if (c.isNull(it)) null else c.getString(it) }) }
        }

    private val tables = listOf("diary_entries", "custom_foods", "recipes", "weight_entries", "water_logs")

    // Two rows in every table, compared value by value before and after
    @Test
    fun everyRowAndValueOfVersion5IsKeptAndTheNewColumnsAreNull() = runBlocking {
        val name = "version-six.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        val before = HashMap<String, Pair<List<String>, List<List<String?>>>>()
        var highestDiaryId = 0L
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.createTables(5)
            for (i in 1..2) {
                db.execSQL(
                    "INSERT INTO diary_entries (uuid, dateEpochDay, mealType, foodId, foodName, userQuantity, servingDescription, gramWeight, " +
                        "loggedCalories, loggedProtein, loggedCarbs, loggedFat, loggedFiber, loggedSugar, loggedSodium, loggedSaturatedFat, loggedTransFat, loggedCholesterol, createdAt) " +
                        "VALUES ('d-$i', ${day.toEpochDay() - i}, 'LUNCH', ${1_896_880_878_330_341L + i}, 'Food $i', $i.5, '1 bowl', 150.25, 270.5, 5.4, 46.5, 7.2, ${if (i == 1) "NULL" else "0.0"}, 3.5, 610.0, 1.2, NULL, 0.0, ${1000 + i})"
                )
                db.execSQL(
                    "INSERT INTO custom_foods (uuid, name, brand, servingSize, servingUnit, customUnitName, calories, proteinGrams, carbsGrams, fatGrams, " +
                        "saturatedFatGrams, fiberGrams, sugarGrams, sodiumMg, potassiumMg, calciumMg, ironMg, createdAt) " +
                        "VALUES ('cf-$i', 'Bar $i', ${if (i == 1) "NULL" else "'Brand'"}, 30.0, 'GRAMS', NULL, 120.0, 24.0, 3.0, 1.5, 0.5, NULL, 1.0, 130.0, 160.0, NULL, 0.0, ${2000 + i})"
                )
                db.execSQL(
                    "INSERT INTO recipes (uuid, name, servingsProduced, ingredientsJson, caloriesPerServing, proteinPerServing, carbsPerServing, fatPerServing, createdAt) " +
                        "VALUES ('r-$i', 'Khichdi $i', ${i + 2}, '[]', 410.5, 14.0, 70.0, 8.0, ${3000 + i})"
                )
                db.execSQL("INSERT INTO weight_entries (dateEpochDay, weightKg, note, createdAt) VALUES (${day.toEpochDay() - i}, 72.4, ${if (i == 1) "NULL" else "'Morning'"}, ${4000 + i})")
                db.execSQL("INSERT INTO water_logs (dateEpochDay, amountMl, timestamp) VALUES (${day.toEpochDay() - i}, 250.0, ${5000 + i})")
            }
            // A deleted entry's id must not come back
            db.execSQL("INSERT INTO diary_entries SELECT 9, 'd-9', dateEpochDay, mealType, foodId, foodName, userQuantity, servingDescription, gramWeight, loggedCalories, loggedProtein, loggedCarbs, loggedFat, loggedFiber, loggedSugar, loggedSodium, loggedSaturatedFat, loggedTransFat, loggedCholesterol, createdAt FROM diary_entries WHERE id = 1")
            db.execSQL("DELETE FROM diary_entries WHERE id = 9")
            highestDiaryId = 9L
            for (table in tables) {
                val columns = db.rawQuery("PRAGMA table_info($table)", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }
                before[table] = columns to rows({ db.rawQuery(it, null) }, table, columns)
            }
        }

        val room = UserDatabase.create(context, name).also { open += it }
        val db = room.openHelper.writableDatabase

        assertEquals(6, db.version)
        assertEquals(6, DatabaseConfig.USER_DATABASE_VERSION)
        for (table in tables) {
            val (columns, rows) = before.getValue(table)
            assertEquals(2, rows.size)
            assertEquals(table, rows, rows({ db.query(it) }, table, columns))
        }
        for ((table, columns) in mapOf("diary_entries" to listOf("loggedPotassium", "loggedCalcium", "loggedIron"), "recipes" to listOf("cookedWeightGrams"), "custom_foods" to listOf("barcode"))) {
            assertEquals(table, List(2) { columns.map { null } }, rows({ db.query(it) }, table, columns))
        }
        assertEquals(highestDiaryId + 1, room.diaryDao().insertEntry(entry("next")))
        // The file as it was is kept, once, for what a rollback cannot cover
        assertTrue(File(File(context.filesDir, "database-backups"), "$name.v5").isFile)
    }

    private fun entry(uuid: String) = DiaryEntryEntity(
        uuid = uuid, dateEpochDay = day.toEpochDay(), mealType = "LUNCH", foodId = 1_896_880_878_330_341L, foodName = "Poha", userQuantity = 1.0,
        servingDescription = "1 plate", gramWeight = 150.0, loggedCalories = 270.0, loggedProtein = 5.0, loggedCarbs = 46.0, loggedFat = 7.0,
        loggedPotassium = 320.0, loggedCalcium = null, loggedIron = 0.0, createdAt = 1_000L
    )

    private val bar = CustomFoodEntity(
        uuid = "cf-1", name = "Oat bar", servingSize = 40.0, servingUnit = "GRAMS", calories = 160.0, proteinGrams = 4.0, carbsGrams = 24.0, fatGrams = 5.0,
        barcode = "8901234567894", createdAt = 1_000L
    )
    private val stew = RecipeEntity(
        uuid = "r-1", name = "Stew", servingsProduced = 4, ingredientsJson = "[]", caloriesPerServing = 300.0, proteinPerServing = 20.0,
        carbsPerServing = 30.0, fatPerServing = 10.0, cookedWeightGrams = 900.0, createdAt = 1_000L
    )

    private class Phone(val db: UserDatabase, val portability: PortabilityRepositoryImpl)

    private var phones = 0

    private fun phone(): Phone {
        val db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build().also { open += it }
        val n = phones++
        val goals = GoalsRepositoryImpl(context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "goals$n.preferences_pb") })
        val prefs = PreferencesRepositoryImpl(context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "prefs$n.preferences_pb") })
        return Phone(db, PortabilityRepositoryImpl(db, goals, prefs))
    }

    private suspend fun filled() = phone().apply {
        db.diaryDao().insertEntry(entry("d-1"))
        db.customFoodDao().insertCustomFood(bar)
        db.recipeDao().insertRecipe(stew)
    }

    private suspend fun Phone.archive(): MacroBaseBackupData {
        val out = ByteArrayOutputStream()
        portability.writeBackupArchive(out)
        val read = BackupArchiveManager.extractAndValidateBackup(ByteArrayInputStream(out.toByteArray()))
        assertTrue(read.errorMessage, read.isValid)
        return read.backupData!!
    }

    private suspend fun assertHoldsTheNewValues(db: UserDatabase) {
        val entry = db.diaryDao().getAllEntries().single()
        assertEquals(320.0, entry.loggedPotassium!!, 0.0)
        assertNull(entry.loggedCalcium)
        assertEquals(0.0, entry.loggedIron!!, 0.0)
        assertEquals("8901234567894", db.customFoodDao().getAllCustomFoods().single().barcode)
        assertEquals(900.0, db.recipeDao().getAllRecipes().single().cookedWeightGrams!!, 0.0)
    }

    @Test
    fun aBackupCarriesTheNewValuesInBothModes() = runBlocking {
        val backup = filled().archive()
        assertEquals("1.7.0", backup.manifest.backupVersion)
        assertEquals(6, backup.manifest.schemaVersion)

        for (mode in ImportMode.entries) {
            val other = phone()
            assertTrue(other.portability.importUserData(backup, mode).isSuccess)
            assertHoldsTheNewValues(other.db)
            // Again: the same records, so nothing changes and nothing counts as a conflict
            if (mode == ImportMode.MERGE) {
                val again = other.portability.importUserData(backup, mode)
                assertEquals(0 to 0, again.recordsImported to again.recordsUpdated)
                assertHoldsTheNewValues(other.db)
            }
        }
    }

    // A row saved again writes every column, so each must travel through the app's own models
    @Test
    fun aRestoredValueIsStillThereAfterAnotherChangeToItsRow() = runBlocking {
        val db = phone().apply { portability.importUserData(filled().archive(), ImportMode.OVERWRITE) }.db

        val goals = GoalsRepositoryImpl(context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "edit-goals.preferences_pb") })
        val diary = DiaryRepositoryImpl(db, goals)
        val logged = diary.getDiaryForDate(day).meals.flatMap { it.entries }.single()
        diary.updateEntry(logged.copy(mealType = MealType.DINNER))
        val foods = FoodRepositoryImpl(NoCatalogForSix, db.customFoodDao())
        val food = foods.getCustomFood(foods.getCustomFoods().single().id)!!
        assertEquals("8901234567894", food.toFood().barcode)
        foods.saveCustomFood(food.copy(name = "Oat bar, new"))
        val recipes = RecipeRepositoryImpl(db)
        recipes.updateRecipe(recipes.getRecipes().single().copy(name = "Beef stew"))

        assertEquals("DINNER", db.diaryDao().getAllEntries().single().mealType)
        assertEquals("Oat bar, new", db.customFoodDao().getAllCustomFoods().single().name)
        assertEquals("Beef stew", db.recipeDao().getAllRecipes().single().name)
        assertHoldsTheNewValues(db)
    }

    // The food's form does not show the barcode yet, so saving the form must not drop it
    @Test
    fun editingAFoodInItsFormKeepsItsBarcode() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            val db = filled().db
            val foods = FoodRepositoryImpl(NoCatalogForSix, db.customFoodDao())
            val vm = com.macrobase.app.feature.customfoods.CustomFoodsViewModel(foods, SavedStateHandle())
            vm.openForEdit(foods.getCustomFoods().single().id)
            vm.saveCustomFood(name = "Oat bar", servingSize = 45.0, servingUnit = ServingUnit.GRAMS, calories = 180.0, protein = 4.0, carbs = 24.0, fat = 5.0) {}

            val stored = db.customFoodDao().getAllCustomFoods().single()
            assertEquals(45.0, stored.servingSize, 0.0)
            assertEquals("8901234567894", stored.barcode)
        } finally {
            Dispatchers.resetMain()
        }
    }

    /** [food] and [recipe] as an app that wrote format [version] would: without the fields it did not know. */
    private fun olderBackup(version: String, food: CustomFoodBackupDto, recipe: RecipeBackupDto) = MacroBaseBackupData(
        manifest = BackupManifestDto(backupVersion = version, exportedAt = "2026-12-01T08:00:00Z", timeZone = "UTC", counts = BackupRecordCountsDto()),
        customFoods = listOf(food), recipes = listOf(recipe)
    )

    private val barDto = CustomFoodBackupDto(
        uuid = "cf-1", name = "Oat bar", brand = null, servingSize = 40.0, servingUnit = "GRAMS", calories = 160.0, proteinGrams = 4.0, carbsGrams = 24.0, fatGrams = 5.0,
        fiberGrams = null, sugarGrams = null, sodiumMg = null, potassiumMg = null, calciumMg = null, ironMg = null, createdAt = 1_000L
    )
    private val stewDto = RecipeBackupDto("r-1", "Stew", 4, "[]", 300.0, 20.0, 30.0, 10.0, 1_000L)

    // An older backup says nothing about a barcode or a cooked weight: it must not take this phone's away
    @Test
    fun mergingAnOlderBackupKeepsTheBarcodeAndTheCookedWeight() = runBlocking {
        val phone = filled()

        val same = phone.portability.importUserData(olderBackup("1.6.0", barDto, stewDto), ImportMode.MERGE)
        assertEquals("the same records", 0, same.recordsUpdated)
        assertHoldsTheNewValues(phone.db)

        // Its own newer change still comes in
        phone.portability.importUserData(olderBackup("1.6.0", barDto.copy(calories = 170.0, createdAt = 9_000L), stewDto.copy(name = "Stew 2", createdAt = 9_000L)), ImportMode.MERGE)
        assertEquals(170.0, phone.db.customFoodDao().getAllCustomFoods().single().calories, 0.0)
        assertEquals("Stew 2", phone.db.recipeDao().getAllRecipes().single().name)
        assertHoldsTheNewValues(phone.db)
    }

    // A 1.7.0 backup does know: a newer copy without a barcode has none
    @Test
    fun mergingANewBackupTakesItsWordForThem() = runBlocking {
        val phone = filled()
        phone.portability.importUserData(olderBackup("1.7.0", barDto.copy(createdAt = 9_000L), stewDto.copy(createdAt = 9_000L)), ImportMode.MERGE)

        assertNull(phone.db.customFoodDao().getAllCustomFoods().single().barcode)
        assertNull(phone.db.recipeDao().getAllRecipes().single().cookedWeightGrams)
    }

    @Test
    fun filesWithoutTheNewFieldsReadAsNotStated() {
        val entry = BackupJsonSerializer.parseDiaryEntries("""[{"uuid":"a","dateEpochDay":20684,"loggedCalories":100.0}]""").single()
        assertEquals(listOf(null, null, null), listOf(entry.loggedPotassium, entry.loggedCalcium, entry.loggedIron))
        assertNull(BackupJsonSerializer.parseCustomFoods("""[{"uuid":"a","name":"Bar"}]""").single().barcode)
        assertNull(BackupJsonSerializer.parseRecipes("""[{"uuid":"a","name":"Stew"}]""").single().cookedWeightGrams)
        assertEquals("1.7.0", PortabilityConfig.BACKUP_FORMAT_VERSION)
    }

    // The basket is saved between starts: what is waiting in it is logged with the minerals too
    @Test
    fun aBasketItemKeepsTheMineralsAndTheBarcode() {
        val food = com.macrobase.app.domain.model.CustomFood(
            id = 100_000_001L, uuid = "cf-1", name = "Oat bar", servingSize = 40.0, servingUnit = ServingUnit.GRAMS, barcode = "8901234567894",
            nutritionPerServing = Nutrition(calories = 160.0, proteinGrams = 4.0, carbsGrams = 24.0, fatGrams = 5.0, potassiumMg = 120.0, ironMg = 0.0)
        ).toFood()
        val item = BasketItem.create(food, food.servings.first(), 1.0, food.nutrition, day, MealType.LUNCH)

        val read = BasketItemsJson.decode(BasketItemsJson.encode(listOf(item))).single()

        assertEquals("8901234567894", read.food.barcode)
        assertEquals(120.0, read.calculatedNutrition.potassiumMg!!, 0.0)
        assertNull(read.calculatedNutrition.calciumMg)
        assertEquals(0.0, read.calculatedNutrition.ironMg!!, 0.0)
    }
}
