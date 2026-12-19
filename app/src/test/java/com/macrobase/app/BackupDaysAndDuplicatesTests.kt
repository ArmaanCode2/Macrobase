package com.macrobase.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.macrobase.app.core.config.PortabilityConfig
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.portability.BackupArchiveManager
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PortabilityRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.domain.model.BackupManifestDto
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.BackupValidationResult
import com.macrobase.app.domain.model.CustomFoodBackupDto
import com.macrobase.app.domain.model.DiaryEntryBackupDto
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.RecipeBackupDto
import com.macrobase.app.domain.model.WaterLogBackupDto
import com.macrobase.app.domain.model.WeightEntryBackupDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.security.MessageDigest
import java.time.LocalDate
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private val manifest = BackupManifestDto(exportedAt = "2026-12-13T08:00:00Z", timeZone = "UTC", counts = BackupRecordCountsDto())

private fun diary(uuid: String, day: Long = 20_435L, calories: Double = 300.0, createdAt: Long = 1_000L) = DiaryEntryBackupDto(
    uuid = uuid, dateEpochDay = day, dateString = LocalDate.ofEpochDay(day.coerceIn(-365_243_219_162L, 365_241_780_471L)).toString(),
    mealType = "LUNCH", foodId = 1_896_880_878_330_341L, foodName = "Dal", userQuantity = 1.0, servingDescription = "1 bowl",
    gramWeight = 200.0, loggedCalories = calories, loggedProtein = 12.0, loggedCarbs = 30.0, loggedFat = 8.0, createdAt = createdAt
)

/**
 * Audit of 13 Dec, BUG-007: every diary, weight and water record of a backup must be on a day the
 * app can log (1900-01-01 to 2100-12-31, its date picker's years). A missing day is read from the
 * record's dateString; a backup with a record on no such day is refused whole, as a damaged one is.
 */
class BackupDayValidationTests {

    private fun archive(data: MacroBaseBackupData): ByteArray =
        ByteArrayOutputStream().also { BackupArchiveManager.createBackupArchive(data, it) }.toByteArray()

    private fun validate(bytes: ByteArray): BackupValidationResult = BackupArchiveManager.extractAndValidateBackup(ByteArrayInputStream(bytes))

    private fun unzip(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        val files = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip -> generateSequence { zip.nextEntry }.forEach { files[it.name] = zip.readBytes() } }
        return files
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.US, "%02x", it) }

    /** [bytes] with file [name] replaced by [content], and the manifest's checksum for it updated. */
    private fun withFile(bytes: ByteArray, name: String, content: String): ByteArray {
        val files = unzip(bytes)
        val oldEntry = "\"$name\":\"${sha256(files.getValue(name))}\""
        val newBytes = content.toByteArray(Charsets.UTF_8)
        val manifestText = files.getValue(PortabilityConfig.FILE_MANIFEST).toString(Charsets.UTF_8)
        check(manifestText.contains(oldEntry))
        files[PortabilityConfig.FILE_MANIFEST] = manifestText.replace(oldEntry, "\"$name\":\"${sha256(newBytes)}\"").toByteArray(Charsets.UTF_8)
        files[name] = newBytes
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> files.forEach { (n, c) -> zip.putNextEntry(ZipEntry(n)); zip.write(c); zip.closeEntry() } }
        return out.toByteArray()
    }

    /** diary.json with one record, written as an older or edited file might: [day] is the dateEpochDay field, or none. */
    private fun oneDiaryRecord(day: String?, dateString: String) = """[
  {
    "uuid": "d-1",
    ${day?.let { "\"dateEpochDay\": $it," } ?: ""}
    "dateString": "$dateString",
    "mealType": "LUNCH",
    "foodId": 1896880878330341,
    "foodName": "Dal",
    "userQuantity": 1.0,
    "servingDescription": "1 bowl",
    "gramWeight": 200.0,
    "loggedCalories": 300.0,
    "loggedProtein": 12.0,
    "loggedCarbs": 30.0,
    "loggedFat": 8.0,
    "createdAt": 1000
  }
]"""

    private fun oneDiaryEntryArchive(json: String) =
        withFile(archive(MacroBaseBackupData(manifest = manifest, diaryEntries = listOf(diary("d-1")))), PortabilityConfig.FILE_DIARY, json)

    // It used to be read as 0, 1 January 1970, and the rank was replayed from there
    @Test
    fun aMissingDayIsTakenFromTheDateString() {
        val result = validate(oneDiaryEntryArchive(oneDiaryRecord(day = null, dateString = "2025-10-05")))

        assertTrue(result.errorMessage, result.isValid)
        assertEquals(LocalDate.of(2025, 10, 5).toEpochDay(), result.backupData!!.diaryEntries.single().dateEpochDay)
    }

    @Test
    fun aMissingDayWithNoReadableDateStringRefusesTheBackup() {
        val result = validate(oneDiaryEntryArchive(oneDiaryRecord(day = null, dateString = "SECRET-not-a-date")))

        assertFalse(result.isValid)
        assertEquals(
            "This backup is damaged: diary.json record 1 has no valid date. Nothing can be restored from it.",
            result.errorMessage
        )
    }

    // Milliseconds written where a day belongs: LocalDate.ofEpochDay then failed in every later export
    @Test
    fun aDayInMillisecondsRefusesTheBackup() {
        val weight = validate(archive(MacroBaseBackupData(manifest = manifest, weightEntries = listOf(
            WeightEntryBackupDto(20_400L, "2025-11-08", 72.0, null, 1L),
            WeightEntryBackupDto(1_790_000_000_000L, "2026-09-21", 72.5, null, 2L)
        ))))
        assertFalse(weight.isValid)
        assertEquals("This backup is damaged: weight.json record 2 has no valid date. Nothing can be restored from it.", weight.errorMessage)

        val water = validate(archive(MacroBaseBackupData(manifest = manifest, waterEntries = listOf(
            WaterLogBackupDto(1_790_000_000_000L, "2026-09-21", 250.0, 1L)
        ))))
        assertFalse(water.isValid)
        assertEquals("This backup is damaged: water.json record 1 has no valid date. Nothing can be restored from it.", water.errorMessage)

        val diaryInMillis = validate(oneDiaryEntryArchive(oneDiaryRecord(day = "1790000000000", dateString = "2026-09-21")))
        assertFalse(diaryInMillis.isValid)
    }

    // A phone whose clock was reset logs on 1 January 1970: its own backup must still restore
    @Test
    fun everyDayTheAppCanLogIsAccepted() {
        val days = listOf(0L, LocalDate.of(1900, 1, 1).toEpochDay(), LocalDate.of(2100, 12, 31).toEpochDay(), 20_435L)
        val result = validate(archive(MacroBaseBackupData(manifest = manifest, diaryEntries = days.mapIndexed { i, d -> diary("d-$i", day = d) })))

        assertTrue(result.errorMessage, result.isValid)
        assertEquals(days, result.backupData!!.diaryEntries.map { it.dateEpochDay })
    }

    @Test
    fun theDayBeforeAndAfterTheAppsYearsAreRefused() {
        for (day in listOf(LocalDate.of(1899, 12, 31).toEpochDay(), LocalDate.of(2101, 1, 1).toEpochDay(), Long.MAX_VALUE)) {
            val result = validate(archive(MacroBaseBackupData(manifest = manifest, diaryEntries = listOf(diary("d-1", day = day)))))
            assertFalse("day $day", result.isValid)
        }
    }
}

/**
 * Audit of 13 Dec, BUG-007 at the database and BUG-012: a restore never writes a record on a day
 * the app cannot read back, and a backup holding one record twice (the same uuid or weight day)
 * restores it once: the one with the newest createdAt, the later in the file on a tie, as Merge
 * settles a backup record against this phone's (newer wins, a tie to the backup).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupDuplicateRecordTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val db: UserDatabase = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java)
        .allowMainThreadQueries()
        .setQueryExecutor { it.run() }
        .setTransactionExecutor { it.run() }
        .build()

    private val portability by lazy {
        val context = RuntimeEnvironment.getApplication()
        PortabilityRepositoryImpl(
            db,
            GoalsRepositoryImpl(context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "goals.preferences_pb") }),
            PreferencesRepositoryImpl(context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "prefs.preferences_pb") })
        )
    }

    @After
    fun tearDown() {
        db.close()
        scope.cancel()
    }

    private fun food(name: String, createdAt: Long) = CustomFoodBackupDto(
        uuid = "bar", name = name, brand = null, servingSize = 1.0, servingUnit = "SERVING", calories = 200.0,
        proteinGrams = 10.0, carbsGrams = 20.0, fatGrams = 8.0, fiberGrams = null, sugarGrams = null, sodiumMg = null,
        potassiumMg = null, calciumMg = null, ironMg = null, createdAt = createdAt
    )

    private fun recipe(name: String, createdAt: Long) = RecipeBackupDto(
        uuid = "dal", name = name, servingsProduced = 2, ingredientsJson = "[]", caloriesPerServing = 250.0,
        proteinPerServing = 12.0, carbsPerServing = 30.0, fatPerServing = 8.0, createdAt = createdAt
    )

    private fun backup(
        customFoods: List<CustomFoodBackupDto> = emptyList(),
        recipes: List<RecipeBackupDto> = emptyList(),
        diaryEntries: List<DiaryEntryBackupDto> = emptyList(),
        weights: List<WeightEntryBackupDto> = emptyList(),
        water: List<WaterLogBackupDto> = emptyList()
    ) = MacroBaseBackupData(manifest, diaryEntries, customFoods, recipes, weights, water)

    @Test
    fun aMergeStoresTheNewerOfTwoCustomFoodsWithOneUuidAndCountsItOnce() = runBlocking {
        val result = portability.importUserData(backup(customFoods = listOf(food("Bar, old", 1_000L), food("Bar, new", 2_000L))), ImportMode.MERGE)

        assertTrue(result.errorMessage, result.isSuccess)
        assertEquals(listOf("Bar, new"), db.customFoodDao().getAllCustomFoods().map { it.name })
        assertEquals(1, result.recordsImported)
        assertEquals(1, result.recordsSkipped)
    }

    // The file's order used to decide: the last copy replaced the first, whatever its createdAt
    @Test
    fun theNewerCopyWinsWhereverItIsInTheFile() = runBlocking {
        portability.importUserData(backup(customFoods = listOf(food("Bar, new", 2_000L), food("Bar, old", 1_000L))), ImportMode.OVERWRITE)

        assertEquals(listOf("Bar, new"), db.customFoodDao().getAllCustomFoods().map { it.name })
    }

    @Test
    fun onATieTheLaterCopyInTheFileWins() = runBlocking {
        portability.importUserData(backup(recipes = listOf(recipe("Dal one", 1_000L), recipe("Dal two", 1_000L))), ImportMode.MERGE)

        assertEquals(listOf("Dal two"), db.recipeDao().getAllRecipes().map { it.name })
    }

    @Test
    fun anOverwriteStoresOneDiaryEntryPerUuidAndCountsItOnce() = runBlocking {
        val result = portability.importUserData(
            backup(diaryEntries = listOf(diary("d-1", calories = 300.0, createdAt = 1_000L), diary("d-1", calories = 350.0, createdAt = 2_000L), diary("d-2"))),
            ImportMode.OVERWRITE
        )

        assertTrue(result.errorMessage, result.isSuccess)
        assertEquals(listOf(350.0, 300.0), db.diaryDao().getAllEntries().sortedBy { it.uuid }.map { it.loggedCalories })
        assertEquals(2, result.recordsImported)
        assertEquals(1, result.recordsSkipped)
    }

    @Test
    fun oneWeightPerDayTheNewestOne() = runBlocking {
        val result = portability.importUserData(
            backup(weights = listOf(WeightEntryBackupDto(20_400L, "2025-11-08", 72.0, null, 5_000L), WeightEntryBackupDto(20_400L, "2025-11-08", 71.0, null, 4_000L))),
            ImportMode.MERGE
        )

        assertEquals(listOf(72.0), db.weightDao().getAllWeightEntriesList().map { it.weightKg })
        assertEquals(1, result.recordsImported)
    }

    // Water logs have no key their table holds once, and logs from a file without times all get the
    // moment it was read: two logs at one day and time are both kept, never merged into one
    @Test
    fun waterLogsAtTheSameDayAndTimeAreAllKept() = runBlocking {
        val result = portability.importUserData(
            backup(water = listOf(
                WaterLogBackupDto(20_400L, "2025-11-08", 250.0, 77L),
                WaterLogBackupDto(20_400L, "2025-11-08", 300.0, 77L),
                WaterLogBackupDto(20_400L, "2025-11-08", 250.0, 78L)
            )),
            ImportMode.OVERWRITE
        )

        assertEquals(800.0, db.waterDao().getAllWaterLogsList().sumOf { it.amountMl }, 0.0)
        assertEquals(3, result.recordsImported)
        assertEquals(0, result.recordsSkipped)
    }

    // Records built in code skip the archive's checks; the restore checks the days itself, before writing
    @Test
    fun aRestoreRefusesARecordOnADayTheAppCannotReadBack() = runBlocking {
        val result = portability.importUserData(
            backup(diaryEntries = listOf(diary("d-1")), weights = listOf(WeightEntryBackupDto(1_790_000_000_000L, "x", 72.0, null, 1L))),
            ImportMode.OVERWRITE
        )

        assertFalse(result.isSuccess)
        assertTrue(db.diaryDao().getAllEntries().isEmpty())
        assertTrue(db.weightDao().getAllWeightEntriesList().isEmpty())
    }
}
