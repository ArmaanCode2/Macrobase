package com.macrobase.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.RoomDatabase
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.portability.BackupArchiveManager
import com.macrobase.app.data.portability.BackupJsonSerializer
import com.macrobase.app.data.provider.FoodDataProvider
import com.macrobase.app.data.repository.FoodRepositoryImpl
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PortabilityRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.data.repository.RecipeRepositoryImpl
import com.macrobase.app.data.repository.basket.PersistentBasketRepository
import com.macrobase.app.domain.model.BackupManifestDto
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.CustomFoodBackupDto
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.FoodSource
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.RecipeBackupDto
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.UserPreferencesBackupDto
import com.macrobase.app.domain.model.basket.BasketItem
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.domain.usecase.basket.basketItemStillNamesItsFood
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * Audit of 13 Dec, BUG-003 and BUG-004: an Overwrite restore replaces everything. The basket of
 * staged foods is emptied (its food ids pointed at rows the restore replaced), and the profile is
 * the backup's, its missing height and weights included. The Stats "Finished days" switch goes
 * into the backup and comes back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OverwriteRestoreTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val databases = mutableListOf<UserDatabase>()
    private val today = LocalDate.of(2026, 12, 13)

    @After
    fun tearDown() {
        databases.forEach { it.close() }
        scope.cancel()
    }

    private class Phone(
        val db: UserDatabase,
        val goals: GoalsRepositoryImpl,
        val preferences: PreferencesRepositoryImpl,
        val basket: PersistentBasketRepository,
        val basketFile: File,
        val portability: PortabilityRepositoryImpl
    )

    /**
     * With [failingRecipeInsert], writing a recipe throws, so a restore fails half way and rolls back.
     * The basket saves on [basketScope]: Unconfined writes each change before the call returns.
     */
    private fun phone(name: String, failingRecipeInsert: Boolean = false, basketScope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)): Phone {
        val context = RuntimeEnvironment.getApplication()
        val builder = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
        if (failingRecipeInsert) {
            builder.setQueryCallback(
                RoomDatabase.QueryCallback { sql, _ ->
                    if (sql.startsWith("INSERT", ignoreCase = true) && sql.contains("`recipes`")) throw IllegalStateException("disk full")
                },
                Runnable::run
            )
        }
        val db = builder.build().also { databases += it }
        val goals = GoalsRepositoryImpl(context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "$name-goals.preferences_pb") })
        val preferences = PreferencesRepositoryImpl(
            context,
            PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "$name-prefs.preferences_pb") },
            MutableTestClock(today)
        )
        val basketFile = File(tempFolder.root, "$name-basket.json")
        val basket = PersistentBasketRepository(basketFile, basketScope)
        return Phone(db, goals, preferences, basket, basketFile, PortabilityRepositoryImpl(db, goals, preferences, basketRepository = basket))
    }

    private val manifest = BackupManifestDto(exportedAt = "2026-12-13T08:00:00Z", timeZone = "UTC", counts = BackupRecordCountsDto(goals = 0, preferences = 1))

    private fun profile(
        timeZone: String = "UTC",
        heightCm: Double? = null,
        currentWeightKg: Double? = null,
        targetWeightKg: Double? = null,
        statsFinishedDaysOnly: Boolean? = null
    ) = UserPreferencesBackupDto("Asha", "Rao", timeZone, "METRIC", heightCm, currentWeightKg, targetWeightKg, 2500.0, statsFinishedDaysOnly = statsFinishedDaysOnly)

    /** A backup from another phone: one custom food and one recipe, which get new row ids here. */
    private fun backup(preferences: UserPreferencesBackupDto = profile()) = MacroBaseBackupData(
        manifest = manifest,
        customFoods = listOf(
            CustomFoodBackupDto(
                uuid = "backup-bar", name = "Backup bar", brand = null, servingSize = 1.0, servingUnit = "SERVING",
                calories = 180.0, proteinGrams = 10.0, carbsGrams = 20.0, fatGrams = 6.0, fiberGrams = null, sugarGrams = null,
                sodiumMg = null, potassiumMg = null, calciumMg = null, ironMg = null, createdAt = 1_000L
            )
        ),
        recipes = listOf(
            RecipeBackupDto(
                uuid = "backup-dal", name = "Backup dal", servingsProduced = 2, ingredientsJson = "[]",
                caloriesPerServing = 250.0, proteinPerServing = 12.0, carbsPerServing = 30.0, fatPerServing = 8.0, createdAt = 1_000L
            )
        ),
        preferences = preferences
    )

    /** A custom food and a recipe staged on this phone before the restore, by their row ids here. */
    private fun Phone.stageTwoFoods() {
        val serving = Serving(description = "1 serving", gramWeight = 0.0, isDefault = true)
        for (food in listOf(
            Food(id = FoodRepositoryImpl.CUSTOM_FOOD_ID_OFFSET + 1, uuid = "phone-bar", name = "Phone bar", nutrition = Nutrition(200.0, 10.0, 20.0, 8.0), isUserOwned = true),
            Food(id = Recipe.FOOD_ID_OFFSET + 1, uuid = "phone-curry", name = "Phone curry", nutrition = Nutrition(400.0, 20.0, 40.0, 16.0), isUserOwned = true)
        )) {
            basket.addItem(BasketItem.create(food, serving, 1.0, food.nutrition, today, MealType.LUNCH))
        }
        assertEquals(2, basket.items.value.size)
    }

    /** The basket the app would load from its file at the next start. */
    private fun Phone.basketOnDisk() = PersistentBasketRepository(basketFile, CoroutineScope(Dispatchers.Unconfined)).items.value

    // ----- BUG-003: the basket

    @Test
    fun overwriteEmptiesTheBasketAndItsFile() = runBlocking {
        val phone = phone("overwrite")
        phone.stageTwoFoods()
        assertEquals(2, phone.basketOnDisk().size)

        val result = phone.portability.importUserData(backup(), ImportMode.OVERWRITE)

        assertTrue(result.errorMessage, result.isSuccess)
        assertTrue(phone.basket.items.value.isEmpty())
        assertTrue(phone.basketOnDisk().isEmpty())
    }

    // The basket's file is written by a saver on another thread, after the change. A process that
    // died before it ran brought the pre-restore basket back at the next start: the file is now
    // emptied before the restore returns
    @Test
    fun overwriteEmptiesTheBasketFileEvenWhenItsSaverNeverRuns() = runBlocking {
        val phone = phone("stalled")
        phone.stageTwoFoods()
        // The app after a start whose saver never gets to run
        val stalled = PersistentBasketRepository(phone.basketFile, CoroutineScope(StandardTestDispatcher()))
        assertEquals(2, stalled.items.value.size)

        val result = PortabilityRepositoryImpl(phone.db, phone.goals, phone.preferences, basketRepository = stalled)
            .importUserData(backup(), ImportMode.OVERWRITE)

        assertTrue(result.errorMessage, result.isSuccess)
        assertTrue(stalled.items.value.isEmpty())
        assertTrue(phone.basketOnDisk().isEmpty())
    }

    // As the app saves it: on the IO dispatcher. Empty at once, and still empty once the saver has run
    @Test
    fun overwriteEmptiesTheBasketFileOnTheIoDispatcher() = runBlocking {
        val phone = phone("io", basketScope = scope)
        phone.stageTwoFoods()
        withTimeout(5_000) { while (phone.basketOnDisk().size != 2) delay(10) }

        val result = phone.portability.importUserData(backup(), ImportMode.OVERWRITE)

        assertTrue(result.errorMessage, result.isSuccess)
        assertTrue(phone.basketOnDisk().isEmpty())
        delay(300)
        assertTrue(phone.basket.items.value.isEmpty())
        assertTrue(phone.basketOnDisk().isEmpty())
    }

    // The backstop: a basket from before the restore (its emptying could not be saved) names foods by
    // row ids the restored foods now hold. Nothing is logged against them
    @Test
    fun aBasketFromBeforeAnOverwriteIsLoggedAsStagedAndNeverAgainstTheFoodsThatTookItsIds() = runBlocking {
        val phone = phone("stale")
        phone.stageTwoFoods()
        val before = phone.basketFile.readBytes()
        assertTrue(phone.portability.importUserData(backup(), ImportMode.OVERWRITE).isSuccess)
        phone.basketFile.writeBytes(before)
        val reloaded = PersistentBasketRepository(phone.basketFile, CoroutineScope(Dispatchers.Unconfined))
        val foods = FoodRepositoryImpl(NoCatalog, phone.db.customFoodDao())
        val recipes = RecipeRepositoryImpl(phone.db)
        // This empty phone gave the restored bar and dal the row ids the staged foods had
        assertEquals("Backup bar", foods.getCustomFood(FoodRepositoryImpl.CUSTOM_FOOD_ID_OFFSET + 1)?.name)
        assertEquals("Backup dal", recipes.getRecipeById(1)?.name)
        val diary = LoggedEntries()

        val logged = CommitBasketUseCase(reloaded, diary, foods, recipes)().getOrThrow()

        // Logged with their own names and values, linked to neither of the foods at their old ids
        assertEquals(2, logged)
        assertEquals(setOf(FoodRepositoryImpl.UNLINKED_CUSTOM_FOOD_ID, Recipe.UNLINKED_FOOD_ID), diary.entries.map { it.food.id }.toSet())
        assertTrue(diary.entries.none { it.food.name.startsWith("Backup") })
        assertTrue(reloaded.items.value.isEmpty())
    }

    // The backstop never holds back what the app stages now: the custom food as Food Detail and
    // Search load it, a recipe as its Log to Diary builds it and a copied diary entry of the bar,
    // through both commit paths, the second after the basket file is read back
    @Test
    fun foodsTheAppStagesNowAreLoggedThroughTheBackstop() = runBlocking {
        val phone = phone("current")
        val foods = FoodRepositoryImpl(NoCatalog, phone.db.customFoodDao())
        val recipes = RecipeRepositoryImpl(phone.db)
        val barId = foods.saveCustomFood(CustomFood(uuid = "oat-bar", name = "Oat bar", servingSize = 1.0, nutritionPerServing = Nutrition(200.0, 10.0, 20.0, 8.0)))
        val opened = foods.getFoodById(barId)!!
        val searched = foods.searchFoods("oat", 10).single()
        val dalRow = recipes.createRecipe(Recipe(uuid = "dal", name = "Dal", servingsProduced = 2, ingredients = emptyList()))
        val dal = recipes.getRecipeById(dalRow)!!.toFood()
        val copied = opened.copy(uuid = "a-diary-entry", isSnapshot = true)
        val serving = Serving(description = "1 serving", gramWeight = 0.0, isDefault = true)
        val stage = AddFoodToBasketUseCase(phone.basket)
        for (food in listOf(dal, opened, searched, copied)) stage(food, serving, 1.0, food.nutrition, today, MealType.LUNCH)
        val diary = LoggedEntries()

        CommitSingleBasketItemUseCase(phone.basket, diary, foods, recipes)(phone.basket.items.value.first().id).getOrThrow()
        val reloaded = PersistentBasketRepository(phone.basketFile, CoroutineScope(Dispatchers.Unconfined))
        assertEquals(3, reloaded.items.value.size)
        val logged = CommitBasketUseCase(reloaded, diary, foods, recipes)().getOrThrow()

        assertEquals(3, logged)
        assertEquals(listOf("Dal", "Oat bar", "Oat bar", "Oat bar"), diary.entries.map { it.food.name })
        assertEquals(listOf(dal.id, barId, barId, barId), diary.entries.map { it.food.id })
        assertTrue(reloaded.items.value.isEmpty())
    }

    @Test
    // What the user put in the basket used to be thrown away at "Log", without a word, when its food
    // had since been renamed (under a copy of it) or deleted
    fun aFoodRenamedOrDeletedAfterItWasStagedIsStillLogged() = runBlocking {
        val phone = phone("changed")
        val foods = FoodRepositoryImpl(NoCatalog, phone.db.customFoodDao())
        val recipes = RecipeRepositoryImpl(phone.db)
        val bar = CustomFood(uuid = "bar", name = "Bar", servingSize = 1.0, nutritionPerServing = Nutrition(200.0, 10.0, 20.0, 8.0))
        val barId = foods.saveCustomFood(bar)
        val shakeId = foods.saveCustomFood(bar.copy(uuid = "shake", name = "Shake"))
        val soupRow = recipes.createRecipe(Recipe(uuid = "soup", name = "Soup", servingsProduced = 2, ingredients = emptyList()))
        val soup = recipes.getRecipeById(soupRow)!!
        val serving = Serving(description = "1 serving", gramWeight = 0.0, isDefault = true)
        val stage = AddFoodToBasketUseCase(phone.basket)
        val copiedBar = foods.getFoodById(barId)!!.copy(uuid = "a-diary-entry", isSnapshot = true)
        val copiedSoup = soup.toFood().copy(uuid = "another-entry", isSnapshot = true)
        for (food in listOf(copiedBar, copiedSoup, foods.getFoodById(shakeId)!!)) stage(food, serving, 1.0, food.nutrition, today, MealType.LUNCH)
        foods.saveCustomFood(bar.copy(id = barId - FoodRepositoryImpl.CUSTOM_FOOD_ID_OFFSET, name = "Protein bar"))
        recipes.updateRecipe(soup.copy(name = "Lentil soup"))
        foods.deleteCustomFood(shakeId)
        val diary = LoggedEntries()

        val logged = CommitBasketUseCase(phone.basket, diary, foods, recipes)().getOrThrow()

        assertEquals(3, logged)
        assertEquals(listOf("Bar", "Soup", "Shake"), diary.entries.map { it.food.name })
        // Linked to none: not to the food now called something else, nor to one that is gone
        assertEquals(
            listOf(FoodRepositoryImpl.UNLINKED_CUSTOM_FOOD_ID, Recipe.UNLINKED_FOOD_ID, FoodRepositoryImpl.UNLINKED_CUSTOM_FOOD_ID),
            diary.entries.map { it.food.id }
        )
        assertEquals(200.0, diary.entries.first().calculatedNutrition.calories, 0.0)
        // One at a time, from Food Detail, too
        stage(copiedBar, serving, 1.0, copiedBar.nutrition, today, MealType.LUNCH)
        CommitSingleBasketItemUseCase(phone.basket, diary, foods, recipes)(phone.basket.items.value.single().id).getOrThrow()
        assertEquals(4, diary.entries.size)
    }

    // Merge keeps every row id this phone has, so what is staged still names the right food
    @Test
    fun mergeKeepsTheBasket() = runBlocking {
        val phone = phone("merge")
        phone.stageTwoFoods()

        val result = phone.portability.importUserData(backup(), ImportMode.MERGE)

        assertTrue(result.errorMessage, result.isSuccess)
        assertEquals(2, phone.basket.items.value.size)
        assertEquals(2, phone.basketOnDisk().size)
    }

    // A restore that failed rolled the database back: its rows, and the basket's ids, are as they were
    @Test
    fun aFailedOverwriteKeepsTheBasket() = runBlocking {
        val phone = phone("failed", failingRecipeInsert = true)
        phone.stageTwoFoods()

        val result = phone.portability.importUserData(backup(), ImportMode.OVERWRITE)

        assertFalse(result.isSuccess)
        assertEquals(2, phone.basket.items.value.size)
        assertEquals(2, phone.basketOnDisk().size)
    }

    // ----- BUG-004: the profile

    @Test
    fun overwriteTakesTheBackupsMissingHeightAndWeightsAsNone() = runBlocking {
        val phone = phone("profile")
        phone.preferences.updatePreferences(UserPreferences(firstName = "Ravi", heightCm = 180.0, currentWeightKg = 80.0, targetWeightKg = 75.0))

        val result = phone.portability.importUserData(backup(profile(heightCm = null, currentWeightKg = null, targetWeightKg = null)), ImportMode.OVERWRITE)

        assertTrue(result.errorMessage, result.isSuccess)
        val restored = phone.preferences.getPreferences()
        assertEquals("Asha", restored.firstName)
        assertNull(restored.heightCm)
        assertNull(restored.currentWeightKg)
        assertNull(restored.targetWeightKg)
    }

    @Test
    fun overwriteTakesTheBackupsHeightAndWeights() = runBlocking {
        val phone = phone("values")
        phone.preferences.updatePreferences(UserPreferences(heightCm = 180.0, currentWeightKg = 80.0, targetWeightKg = 75.0))

        phone.portability.importUserData(backup(profile(heightCm = 165.0, currentWeightKg = 62.0, targetWeightKg = null)), ImportMode.OVERWRITE)

        val restored = phone.preferences.getPreferences()
        assertEquals(165.0, restored.heightCm!!, 0.0)
        assertEquals(62.0, restored.currentWeightKg!!, 0.0)
        assertNull(restored.targetWeightKg)
    }

    // Profile no longer shows the time zone, but the stored value still comes from the backup
    @Test
    fun overwriteRestoresTheStoredTimeZoneAndTheNextExportCarriesIt() = runBlocking {
        val phone = phone("zone")
        phone.preferences.updatePreferences(UserPreferences(timeZone = "Asia/Kolkata"))

        phone.portability.importUserData(backup(profile(timeZone = "America/New_York")), ImportMode.OVERWRITE)

        assertEquals("America/New_York", phone.preferences.getPreferences().timeZone)
        assertEquals("America/New_York", phone.portability.exportAllUserData().preferences!!.timeZone)
    }

    // Merge keeps a phone's saved profile, as before: the backup's missing height changes nothing
    @Test
    fun mergeKeepsTheSavedProfile() = runBlocking {
        val phone = phone("merge-profile")
        phone.preferences.updatePreferences(UserPreferences(firstName = "Ravi", heightCm = 180.0, targetWeightKg = 75.0))

        phone.portability.importUserData(backup(profile(heightCm = null, targetWeightKg = null)), ImportMode.MERGE)

        val kept = phone.preferences.getPreferences()
        assertEquals("Ravi", kept.firstName)
        assertEquals(180.0, kept.heightCm!!, 0.0)
        assertEquals(75.0, kept.targetWeightKg!!, 0.0)
    }

    // ----- BUG-004: the Stats switch

    @Test
    fun theStatsSwitchGoesIntoTheBackupAndThroughTheArchive() = runBlocking {
        val phone = phone("export")
        assertFalse(phone.portability.exportAllUserData().preferences!!.statsFinishedDaysOnly!!)
        phone.preferences.setStatsFinishedDaysOnly(true)

        val exported = phone.portability.exportAllUserData()
        assertEquals(true, exported.preferences!!.statsFinishedDaysOnly)

        val out = ByteArrayOutputStream()
        phone.portability.writeBackupArchive(out)
        val read = BackupArchiveManager.extractAndValidateBackup(ByteArrayInputStream(out.toByteArray()))
        assertTrue(read.errorMessage, read.isValid)
        assertEquals(true, read.backupData!!.preferences!!.statsFinishedDaysOnly)
    }

    // preferences.json as format 1.5.0 wrote it: no switch, which reads as not known
    @Test
    fun anOlderPreferencesFileHasNoSwitch() {
        val old = """{
  "firstName": "Asha",
  "lastName": "Rao",
  "timeZone": "UTC",
  "unitSystem": "METRIC",
  "heightCm": null,
  "currentWeightKg": null,
  "targetWeightKg": null,
  "dailyWaterGoalMl": 2500.0,
  "finishedDays": ["2026-11-10"]
}"""
        assertNull(BackupJsonSerializer.parsePreferences(old).statsFinishedDaysOnly)
        for (value in listOf(true, false)) {
            val written = BackupJsonSerializer.serializePreferences(profile(statsFinishedDaysOnly = value))
            assertEquals(value, BackupJsonSerializer.parsePreferences(written).statsFinishedDaysOnly)
        }
    }

    @Test
    fun overwriteTakesTheBackupsSwitch() = runBlocking {
        val on = phone("switch-on")
        on.portability.importUserData(backup(profile(statsFinishedDaysOnly = true)), ImportMode.OVERWRITE)
        assertTrue(on.preferences.observeStatsFinishedDaysOnly().first())

        val off = phone("switch-off")
        off.preferences.setStatsFinishedDaysOnly(true)
        off.portability.importUserData(backup(profile(statsFinishedDaysOnly = false)), ImportMode.OVERWRITE)
        assertFalse(off.preferences.observeStatsFinishedDaysOnly().first())
    }

    // A backup from before format 1.6.0 says nothing of the switch: this phone's stays as it is
    @Test
    fun overwriteWithAnOlderBackupLeavesThePhonesSwitch() = runBlocking {
        for (on in listOf(true, false)) {
            val phone = phone("switch-old-$on")
            phone.preferences.setStatsFinishedDaysOnly(on)

            phone.portability.importUserData(backup(profile(statsFinishedDaysOnly = null)), ImportMode.OVERWRITE)

            assertEquals(on, phone.preferences.observeStatsFinishedDaysOnly().first())
        }
    }

    // The switch alone is not a saved profile, so Merge fills the profile, but never over the switch
    @Test
    fun mergeNeverOverwritesASwitchThePhoneHas() = runBlocking {
        val phone = phone("merge-switch-only")
        phone.preferences.setStatsFinishedDaysOnly(true)

        phone.portability.importUserData(backup(profile(statsFinishedDaysOnly = false)), ImportMode.MERGE)

        assertEquals("Asha", phone.preferences.getPreferences().firstName)
        assertTrue(phone.preferences.observeStatsFinishedDaysOnly().first())
    }

    // Merge fills the switch only where it fills the profile: on a phone with none saved
    @Test
    fun mergeFillsTheSwitchOnlyWithTheProfile() = runBlocking {
        val fresh = phone("merge-fresh")
        fresh.portability.importUserData(backup(profile(statsFinishedDaysOnly = true)), ImportMode.MERGE)
        assertTrue(fresh.preferences.observeStatsFinishedDaysOnly().first())

        val saved = phone("merge-saved")
        saved.preferences.updatePreferences(UserPreferences(firstName = "Ravi"))
        saved.portability.importUserData(backup(profile(statsFinishedDaysOnly = true)), ImportMode.MERGE)
        assertFalse(saved.preferences.observeStatsFinishedDaysOnly().first())

        val older = phone("merge-older")
        older.preferences.setStatsFinishedDaysOnly(true)
        older.portability.importUserData(backup(profile(statsFinishedDaysOnly = null)), ImportMode.MERGE)
        assertTrue(older.preferences.observeStatsFinishedDaysOnly().first())
    }
}

/** A catalog with no foods; the backstop never asks it. */
private object NoCatalog : FoodDataProvider {
    override val providerId = "none"
    override val displayName = "none"
    override val isLocal = true
    override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
    override suspend fun getFoodById(id: Long): Food? = null
    override suspend fun getFoodByBarcode(barcode: String): Food? = null
    override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
}

/** The diary entries a commit logs. */
private class LoggedEntries : DiaryRepository {
    val entries = mutableListOf<DiaryEntry>()
    override fun observeFirstLogDate(): Flow<LocalDate?> = flowOf(null)
    override suspend fun addEntries(entries: List<DiaryEntry>) {
        this.entries += entries
    }
    override suspend fun addEntry(entry: DiaryEntry): Long {
        entries += entry
        return entries.size.toLong()
    }
    override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
    override fun observeDiaryForDate(date: LocalDate) = flowOf(DailyNutritionSummary(date = date))
    override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
    override suspend fun updateEntry(entry: DiaryEntry) {}
    override suspend fun deleteEntry(entryId: Long) {}
    override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<CalendarDaySummary>()
    override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<CalendarDaySummary>())
    override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
    override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
}

/**
 * Audit of 13 Dec, BUG-003, the backstop: a basket item names its custom food or recipe by a row
 * id, and keeps the food it was staged with. It is logged only while that id still holds the same
 * food, so a stale item is never logged against another one.
 */
class BasketStaleFoodTests {

    private val bar = Food(id = FoodRepositoryImpl.CUSTOM_FOOD_ID_OFFSET + 4, uuid = "bar-uuid", source = FoodSource.CUSTOM_USER, name = "Protein bar", isUserOwned = true, nutrition = Nutrition(200.0, 10.0, 20.0, 8.0))
    private val dal = Recipe(id = 2L, uuid = "dal-uuid", name = "Dal").toFood()
    private val rice = Food(id = 1_896_880_878_330_341L, uuid = "rice", name = "Rice", nutrition = Nutrition(130.0, 2.7, 28.0, 0.3))

    @Test
    fun aCustomFoodOrRecipeStillAtItsIdIsLogged() {
        assertTrue(basketItemStillNamesItsFood(bar, "bar-uuid", "Protein bar"))
        // Renamed since it was staged: still the same food
        assertTrue(basketItemStillNamesItsFood(dal, "dal-uuid", "Dal tadka"))
    }

    @Test
    fun anotherFoodAtItsIdOrNoneIsNotItsFood() {
        assertFalse(basketItemStillNamesItsFood(bar, "another-uuid", "Protein bar"))
        assertFalse(basketItemStillNamesItsFood(dal, "another-uuid", "Dal"))
        assertFalse(basketItemStillNamesItsFood(bar, null, null))
    }

    // A basket file written before uuids were kept: the name says whether it is the same food
    @Test
    fun withoutAUuidTheNameDecides() {
        val unnamed = bar.copy(uuid = "")
        assertTrue(basketItemStillNamesItsFood(unnamed, "bar-uuid", " protein BAR "))
        assertFalse(basketItemStillNamesItsFood(unnamed, "bar-uuid", "Granola"))
    }

    // Home's copy to the basket stages a diary entry's own snapshot, whose uuid is the entry's. A food
    // deleted since is logged from its snapshot, as copying it always did; another food at its id is not
    @Test
    fun aSnapshotIsJudgedByNameAndLoggedWhenItsFoodIsGone() {
        val snapshot = bar.copy(uuid = "diary-entry-uuid", isSnapshot = true)
        assertTrue(basketItemStillNamesItsFood(snapshot, null, null))
        assertTrue(basketItemStillNamesItsFood(snapshot, "bar-uuid", "Protein bar"))
        assertFalse(basketItemStillNamesItsFood(snapshot, "other-uuid", "Granola"))
    }

    @Test
    fun aCatalogFoodIsNeverHeldBack() {
        assertTrue(basketItemStillNamesItsFood(rice, null, null))
    }
}
