package com.macrobase.app

import com.macrobase.app.testutil.ViewModelsInUse
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.macrobase.app.core.config.PortabilityConfig
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.database.entity.WeightEntryEntity
import com.macrobase.app.data.portability.BackupArchiveManager
import com.macrobase.app.data.portability.BackupJsonSerializer
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PortabilityRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.domain.model.BackupManifestDto
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.BackupValidationResult
import com.macrobase.app.domain.model.CustomFoodBackupDto
import com.macrobase.app.domain.model.DiaryEntryBackupDto
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.ImportResult
import com.macrobase.app.domain.model.LeftOutBackupRecord
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.RecipeBackupDto
import com.macrobase.app.domain.model.WaterLogBackupDto
import com.macrobase.app.domain.model.WeightEntryBackupDto
import com.macrobase.app.domain.model.leftOutRecordsText
import com.macrobase.app.domain.repository.PortabilityRepository
import com.macrobase.app.domain.usecase.ExportUserDataUseCase
import com.macrobase.app.domain.usecase.ImportUserDataUseCase
import com.macrobase.app.domain.usecase.ValidateBackupUseCase
import com.macrobase.app.feature.importexport.ImportExportViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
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
import java.io.InputStream
import java.io.OutputStream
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
 * Audit of 13 Dec, BUG-007: a diary, weight or water record restores on a day from 1900-01-01 to
 * 2100-12-31 (the app's date picker's years), or on any day its dateString names too (what this
 * app's export writes for a day an earlier build stored). A missing or impossible dateEpochDay takes
 * a readable dateString's day. A record on no such day is left out and named by file and place,
 * never by content; the rest of the backup restores.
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

    // One record with no readable day used to refuse the whole backup
    @Test
    fun aRecordWithNoReadableDayIsLeftOutAndNamed() {
        val result = validate(oneDiaryEntryArchive(oneDiaryRecord(day = null, dateString = "SECRET-not-a-date")))

        assertTrue(result.errorMessage, result.isValid)
        assertTrue(result.backupData!!.diaryEntries.isEmpty())
        assertEquals(listOf(LeftOutBackupRecord(PortabilityConfig.FILE_DIARY, 1, datedOutsideRange = false)), result.backupData!!.leftOut)
        val text = leftOutRecordsText(result.backupData!!.leftOut)!!
        assertTrue(text, text.contains("diary.json record 1 (no readable date)"))
        assertFalse(text.contains("SECRET"))
    }

    // Milliseconds written where a day belongs, beside a readable dateString: the dateString's day
    @Test
    fun aDayInMillisecondsTakesItsDateStringsDay() {
        val sept21 = LocalDate.of(2026, 9, 21).toEpochDay()
        val weight = validate(archive(MacroBaseBackupData(manifest = manifest, weightEntries = listOf(
            WeightEntryBackupDto(20_400L, "2025-11-08", 72.0, null, 1L),
            WeightEntryBackupDto(1_790_000_000_000L, "2026-09-21", 72.5, null, 2L)
        ))))
        assertTrue(weight.errorMessage, weight.isValid)
        assertEquals(listOf(20_400L, sept21), weight.backupData!!.weightEntries.map { it.dateEpochDay })

        val water = validate(archive(MacroBaseBackupData(manifest = manifest, waterEntries = listOf(
            WaterLogBackupDto(1_790_000_000_000L, "2026-09-21", 250.0, 1L)
        ))))
        assertEquals(listOf(sept21), water.backupData!!.waterEntries.map { it.dateEpochDay })

        val diaryInMillis = validate(oneDiaryEntryArchive(oneDiaryRecord(day = "1790000000000", dateString = "2026-09-21")))
        assertEquals(listOf(sept21), diaryInMillis.backupData!!.diaryEntries.map { it.dateEpochDay })
        assertTrue(diaryInMillis.backupData!!.leftOut.isEmpty())
    }

    @Test
    fun aDayInMillisecondsWithoutAReadableDateStringIsLeftOut() {
        val result = validate(archive(MacroBaseBackupData(manifest = manifest, weightEntries = listOf(
            WeightEntryBackupDto(20_400L, "2025-11-08", 72.0, null, 1L),
            WeightEntryBackupDto(1_790_000_000_000L, "x", 72.5, null, 2L)
        ))))

        assertTrue(result.errorMessage, result.isValid)
        assertEquals(listOf(20_400L), result.backupData!!.weightEntries.map { it.dateEpochDay })
        assertEquals(listOf(LeftOutBackupRecord(PortabilityConfig.FILE_WEIGHT, 2, datedOutsideRange = false)), result.backupData!!.leftOut)
    }

    // A phone whose clock was reset logs on 1 January 1970: its own backup must still restore
    @Test
    fun everyDayTheAppCanLogIsAccepted() {
        val days = listOf(0L, LocalDate.of(1900, 1, 1).toEpochDay(), LocalDate.of(2100, 12, 31).toEpochDay(), 20_435L)
        val result = validate(archive(MacroBaseBackupData(manifest = manifest, diaryEntries = days.mapIndexed { i, d -> diary("d-$i", day = d) })))

        assertTrue(result.errorMessage, result.isValid)
        assertEquals(days, result.backupData!!.diaryEntries.map { it.dateEpochDay })
    }

    // The export writes a day an earlier build stored with its own dateString: such a pair restores
    @Test
    fun aDayOutsideTheAppsYearsRestoresWhenItsDateStringAgrees() {
        val days = listOf(LocalDate.of(1899, 12, 31).toEpochDay(), LocalDate.of(2101, 1, 1).toEpochDay(), LocalDate.of(2200, 6, 1).toEpochDay())
        val result = validate(archive(MacroBaseBackupData(manifest = manifest, diaryEntries = days.mapIndexed { i, d -> diary("d-$i", day = d) })))

        assertTrue(result.errorMessage, result.isValid)
        assertEquals(days, result.backupData!!.diaryEntries.map { it.dateEpochDay })
        assertTrue(result.backupData!!.leftOut.isEmpty())
    }

    // A well-formed 2101-01-01 with no dateString to back it is left out as outside the years, not "no valid date"
    @Test
    fun aDayOutsideTheAppsYearsAloneIsLeftOutAsSuch() {
        val outside = listOf(
            diary("d-1", day = LocalDate.of(2101, 1, 1).toEpochDay()).copy(dateString = ""),
            diary("d-2", day = LocalDate.of(1899, 12, 31).toEpochDay()).copy(dateString = "2026-01-01x"),
            diary("d-3", day = Long.MAX_VALUE).copy(dateString = "")
        )
        val result = validate(archive(MacroBaseBackupData(manifest = manifest, diaryEntries = outside)))

        assertTrue(result.errorMessage, result.isValid)
        assertEquals(
            listOf(
                LeftOutBackupRecord(PortabilityConfig.FILE_DIARY, 1, datedOutsideRange = true),
                LeftOutBackupRecord(PortabilityConfig.FILE_DIARY, 2, datedOutsideRange = true),
                LeftOutBackupRecord(PortabilityConfig.FILE_DIARY, 3, datedOutsideRange = false)
            ),
            result.backupData!!.leftOut
        )
        assertEquals(
            "Left out, as their day cannot be restored: diary.json record 1 (dated outside 1900 to 2100), " +
                "diary.json record 2 (dated outside 1900 to 2100), diary.json record 3 (no readable date).",
            leftOutRecordsText(result.backupData!!.leftOut)
        )
    }

    @Test
    fun manyLeftOutRecordsAreCountedPastTheFirstFive() {
        val records = (1..7).map { LeftOutBackupRecord(PortabilityConfig.FILE_WATER, it, datedOutsideRange = false) }

        val text = leftOutRecordsText(records)!!

        assertTrue(text, text.contains("water.json record 5 (no readable date)"))
        assertFalse(text, text.contains("record 6"))
        assertTrue(text, text.endsWith(", and 2 more."))
        assertEquals(null, leftOutRecordsText(emptyList()))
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

    // Records built in code skip the archive's checks; the restore checks the days itself, before
    // writing, leaves such a record out, counts it as skipped and says which it was
    @Test
    fun aRestoreLeavesOutARecordOnADayTheAppCannotReadBackAndSaysWhich() = runBlocking {
        // Merge second: then d-1 is already here, and skipped beside the weight left out
        for (mode in listOf(ImportMode.OVERWRITE, ImportMode.MERGE)) {
            val result = portability.importUserData(
                backup(diaryEntries = listOf(diary("d-1")), weights = listOf(WeightEntryBackupDto(1_790_000_000_000L, "x", 72.0, null, 1L))),
                mode
            )

            assertTrue(result.errorMessage, result.isSuccess)
            assertEquals(listOf("d-1"), db.diaryDao().getAllEntries().map { it.uuid })
            assertTrue(db.weightDao().getAllWeightEntriesList().isEmpty())
            assertTrue(result.message, result.message.contains("weight.json record 1 (no readable date)"))
            assertEquals(if (mode == ImportMode.OVERWRITE) 1 else 2, result.recordsSkipped)
        }
    }

    // The app's own path: the preview's data, already without the records left out, is what the
    // restore gets. Their note shows once, and they still count as skipped
    @Test
    fun recordsLeftOutAtValidationAreNamedOnceAndCountedByTheRestore() = runBlocking {
        val data = backup(diaryEntries = listOf(diary("d-1")), weights = listOf(WeightEntryBackupDto(1_790_000_000_000L, "x", 72.0, null, 1L)))
        val bytes = ByteArrayOutputStream().also { BackupArchiveManager.createBackupArchive(data, it) }.toByteArray()
        val read = BackupArchiveManager.extractAndValidateBackup(ByteArrayInputStream(bytes))
        assertTrue(read.errorMessage, read.isValid)
        assertEquals(1, read.backupData!!.leftOut.size)
        assertTrue(read.backupData!!.weightEntries.isEmpty())

        for (mode in listOf(ImportMode.OVERWRITE, ImportMode.MERGE)) {
            val result = portability.importUserData(read.backupData!!, mode)

            assertTrue(result.errorMessage, result.isSuccess)
            assertEquals(1, Regex("Left out").findAll(result.message).count())
            assertTrue(result.message, result.message.contains("weight.json record 1 (no readable date)"))
            assertEquals(if (mode == ImportMode.OVERWRITE) 1 else 2, result.recordsSkipped)
        }
    }

    /** customFoods.json with one record per [names] entry, all with uuid "bar"; createdAt where given. */
    private fun customFoodsJson(vararg records: Pair<String, Long?>) = records.joinToString(",\n", prefix = "[\n", postfix = "\n]") { (name, createdAt) ->
        """  {"uuid": "bar", "name": "$name", "brand": null, "servingSize": 1.0, "servingUnit": "SERVING", "calories": 200.0, "proteinGrams": 10.0, "carbsGrams": 20.0, "fatGrams": 8.0${createdAt?.let { ", \"createdAt\": $it" } ?: ""}}"""
    }

    // BUG-012: a copy without createdAt got the time it was read, so it beat every dated copy
    @Test
    fun aCopyWithoutCreatedAtIsTheOldestInTheBackup() = runBlocking {
        val foods = BackupJsonSerializer.parseCustomFoods(customFoodsJson("Bar, dated" to 1_000L, "Bar, undated" to null))

        portability.importUserData(backup(customFoods = foods), ImportMode.OVERWRITE)

        assertEquals(listOf("Bar, dated"), db.customFoodDao().getAllCustomFoods().map { it.name })
        assertEquals(1_000L, db.customFoodDao().getAllCustomFoods().single().createdAt)
    }

    @Test
    fun aMergeKeepsThisPhonesCopyOverOneWithoutCreatedAt() = runBlocking {
        portability.importUserData(backup(customFoods = listOf(food("Phone bar", 1_000L))), ImportMode.MERGE)

        val result = portability.importUserData(backup(customFoods = BackupJsonSerializer.parseCustomFoods(customFoodsJson("Backup bar" to null))), ImportMode.MERGE)

        assertEquals(listOf("Phone bar"), db.customFoodDao().getAllCustomFoods().map { it.name })
        assertEquals(1, result.recordsSkipped)
    }

    // Only the comparison takes it as the oldest: stored, it gets the time of the restore
    @Test
    fun aRecordWithoutCreatedAtIsStoredWithTheTimeOfTheRestore() = runBlocking {
        val before = System.currentTimeMillis()

        portability.importUserData(backup(customFoods = BackupJsonSerializer.parseCustomFoods(customFoodsJson("Bar" to null))), ImportMode.OVERWRITE)

        assertTrue(db.customFoodDao().getAllCustomFoods().single().createdAt >= before)
    }

    // BUG-007 for rows already stored: a day an earlier build imported failed every later export. A
    // day LocalDate can hold goes through the backup with its own dateString; one it cannot is left out
    @Test
    fun storedRowsOnDaysOnlyAnEarlierBuildCouldStoreStillGoThroughABackup() = runBlocking {
        val oldDay = LocalDate.of(1850, 1, 1).toEpochDay()
        val farDay = LocalDate.of(2200, 1, 1).toEpochDay()
        for ((uuid, day) in listOf("old" to oldDay, "far" to farDay, "millis" to 1_790_000_000_000L)) {
            db.diaryDao().insertEntries(listOf(diaryRow(uuid, day)))
        }
        db.weightDao().insertWeightEntries(listOf(WeightEntryEntity(dateEpochDay = 1_790_000_000_000L, weightKg = 70.0)))

        val out = ByteArrayOutputStream()
        val leftOut = portability.writeBackupArchiveCountingLeftOut(out)

        assertEquals(2, leftOut)
        val read = BackupArchiveManager.extractAndValidateBackup(ByteArrayInputStream(out.toByteArray()))
        assertTrue(read.errorMessage, read.isValid)
        assertEquals(listOf(oldDay, farDay), read.backupData!!.diaryEntries.map { it.dateEpochDay }.sorted())
        assertTrue(read.backupData!!.leftOut.isEmpty())

        val result = portability.importUserData(read.backupData!!, ImportMode.OVERWRITE)
        assertTrue(result.errorMessage, result.isSuccess)
        assertEquals(listOf(oldDay, farDay), db.diaryDao().getAllEntries().map { it.dateEpochDay }.sorted())
    }

    private fun diaryRow(uuid: String, day: Long) = DiaryEntryEntity(
        uuid = uuid, dateEpochDay = day, mealType = "LUNCH", foodId = 1_896_880_878_330_341L, foodName = "Dal",
        userQuantity = 1.0, servingDescription = "1 bowl", gramWeight = 200.0, loggedCalories = 300.0,
        loggedProtein = 12.0, loggedCarbs = 30.0, loggedFat = 8.0
    )
}

/**
 * Audit of 13 Dec, BUG-007, on the Data & backup screen: the preview names the records a restore
 * will leave out, and an export says how many stored records it left out.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupLeftOutMessagesTests {

    private val viewModels = ViewModelsInUse()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        viewModels.awaitWork()
        Dispatchers.resetMain()
    }

    private class Portability(
        private val leftOutAtExport: Int = 0,
        private val validation: BackupValidationResult = BackupValidationResult(isValid = false)
    ) : PortabilityRepository {
        override suspend fun exportAllUserData() = MacroBaseBackupData(manifest)
        override suspend fun writeBackupArchive(outputStream: OutputStream) {
            outputStream.write("PK".toByteArray())
        }
        override suspend fun writeBackupArchiveCountingLeftOut(outputStream: OutputStream): Int {
            writeBackupArchive(outputStream)
            return leftOutAtExport
        }
        override suspend fun validateBackupArchive(inputStream: InputStream) = validation
        override suspend fun importUserData(backupData: MacroBaseBackupData, mode: ImportMode) = ImportResult(true, mode)
    }

    private fun viewModel(repo: PortabilityRepository) =
        viewModels.keep(ImportExportViewModel(ExportUserDataUseCase(repo), ValidateBackupUseCase(repo), ImportUserDataUseCase(repo)))

    private fun ImportExportViewModel.exported(): String? = runBlocking {
        exportBackup(outputStreamSupplier = { ByteArrayOutputStream() })
        withTimeout(5_000) { uiState.first { !it.isExporting } }.exportSuccessMessage
    }

    @Test
    fun anExportSaysHowManyStoredRecordsItLeftOut() {
        assertEquals("Backup exported successfully! 2 records whose dates cannot be read were left out.", viewModel(Portability(leftOutAtExport = 2)).exported())
        assertEquals("Backup exported successfully! 1 record whose date cannot be read was left out.", viewModel(Portability(leftOutAtExport = 1)).exported())
        assertEquals("Backup exported successfully!", viewModel(Portability()).exported())
    }

    @Test
    fun thePreviewNamesTheRecordsARestoreLeavesOut() {
        val data = MacroBaseBackupData(manifest, leftOut = listOf(LeftOutBackupRecord(PortabilityConfig.FILE_WEIGHT, 2, datedOutsideRange = false)))
        val vm = viewModel(Portability(validation = BackupValidationResult(isValid = true, manifest = manifest, backupData = data)))

        vm.validateAndPreviewBackup { ByteArrayInputStream(ByteArray(0)) }
        val preview = runBlocking { withTimeout(5_000) { vm.uiState.first { !it.isValidating } } }.previewData

        assertEquals("Left out, as their day cannot be restored: weight.json record 2 (no readable date).", preview!!.leftOutText)
    }
}

