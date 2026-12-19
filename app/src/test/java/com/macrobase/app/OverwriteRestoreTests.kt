package com.macrobase.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.RoomDatabase
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.portability.BackupArchiveManager
import com.macrobase.app.data.portability.BackupJsonSerializer
import com.macrobase.app.data.repository.FoodRepositoryImpl
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PortabilityRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.data.repository.basket.PersistentBasketRepository
import com.macrobase.app.domain.model.BackupManifestDto
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.CustomFoodBackupDto
import com.macrobase.app.domain.model.Food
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
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
        val preferences: PreferencesRepositoryImpl,
        val basket: PersistentBasketRepository,
        val basketFile: File,
        val portability: PortabilityRepositoryImpl
    )

    /** With [failingRecipeInsert], writing a recipe throws, so a restore fails half way and rolls back. */
    private fun phone(name: String, failingRecipeInsert: Boolean = false): Phone {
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
        // Unconfined: each change is written to the file before the call that made it returns
        val basket = PersistentBasketRepository(basketFile, CoroutineScope(Dispatchers.Unconfined))
        return Phone(db, preferences, basket, basketFile, PortabilityRepositoryImpl(db, goals, preferences, basketRepository = basket))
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

    // An older backup has no switch and replaces the finished days: the switch goes back to "Logged days"
    @Test
    fun overwriteWithAnOlderBackupTurnsTheSwitchOff() = runBlocking {
        val phone = phone("switch-old")
        phone.preferences.setStatsFinishedDaysOnly(true)

        phone.portability.importUserData(backup(profile(statsFinishedDaysOnly = null)), ImportMode.OVERWRITE)

        assertFalse(phone.preferences.observeStatsFinishedDaysOnly().first())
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
