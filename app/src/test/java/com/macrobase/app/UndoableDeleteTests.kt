package com.macrobase.app

import com.macrobase.app.testutil.ViewModelsInUse
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.BackupManifestDto
import java.io.File
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancel
import com.macrobase.app.core.util.RunningDeletes
import com.macrobase.app.core.util.SafeWrites
import com.macrobase.app.core.util.UndoableDelete
import com.macrobase.app.core.util.WRITE_FAILED_MESSAGE
import com.macrobase.app.domain.model.BackupValidationResult
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.ImportResult
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.WaterEntry
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.repository.PortabilityRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.repository.WaterRepository
import com.macrobase.app.domain.repository.WeightRepository
import com.macrobase.app.domain.usecase.AddWaterEntryUseCase
import com.macrobase.app.domain.usecase.AddWeightEntryUseCase
import com.macrobase.app.domain.usecase.DeleteWaterEntryUseCase
import com.macrobase.app.domain.usecase.DeleteWeightEntryUseCase
import com.macrobase.app.domain.usecase.ExportUserDataUseCase
import com.macrobase.app.domain.usecase.GetWaterEntriesUseCase
import com.macrobase.app.domain.usecase.GetWaterForDateUseCase
import com.macrobase.app.domain.usecase.GetWeightForDateUseCase
import com.macrobase.app.domain.usecase.GetWeightHistoryUseCase
import com.macrobase.app.domain.usecase.ImportUserDataUseCase
import com.macrobase.app.domain.usecase.UpdateWaterEntryUseCase
import com.macrobase.app.domain.usecase.ValidateBackupUseCase
import com.macrobase.app.feature.importexport.ImportExportViewModel
import com.macrobase.app.feature.water.WaterUiState
import com.macrobase.app.feature.water.WaterViewModel
import com.macrobase.app.feature.water.waterWithoutEntries
import com.macrobase.app.feature.weight.WeightViewModel
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/*
 * Phase 6 step 6: a deleted water log or weigh-in waits for its Undo, as a food on Home does, and an
 * export or a restore waits for the deletes that are still being written.
 */

private val TRACKED: LocalDate = LocalDate.of(2026, 12, 22)

private object TrackerPrefs : PreferencesRepository {
    override suspend fun getPreferences() = UserPreferences()
    override fun observePreferences() = flowOf(UserPreferences())
    override suspend fun updatePreferences(preferences: UserPreferences) {}
}

/** Logs as the table holds them; a delete can be held half-way or fail. */
private class WaterTable(vararg logs: WaterEntry) : WaterRepository {
    val rows = MutableStateFlow(logs.toList())
    val deleted = mutableListOf<Long>()
    var gate: CompletableDeferred<Unit>? = null
    var failing = false
    var totalAnswersAfterMs = 0L

    override suspend fun addWaterEntry(entry: WaterEntry): Long {
        rows.update { it + entry.copy(id = 100L + it.size) }
        return 0L
    }
    override suspend fun updateWaterEntry(entry: WaterEntry) {}
    override suspend fun deleteWaterEntry(entryId: Long) {
        gate?.await()
        if (failing) throw IllegalStateException("SQLITE_FULL")
        deleted += entryId
        rows.update { list -> list.filterNot { it.id == entryId } }
    }
    override fun observeWaterTotalForDate(date: LocalDate) = rows.map { list ->
        if (totalAnswersAfterMs > 0) delay(totalAnswersAfterMs)
        list.filter { it.date == date }.sumOf { it.amountMl }
    }
    override suspend fun getWaterTotalForDate(date: LocalDate) = observeWaterTotalForDate(date).first()
    override fun observeWaterEntriesForDate(date: LocalDate) = rows.map { list -> list.filter { it.date == date } }
    override suspend fun getWaterEntriesForDate(date: LocalDate) = observeWaterEntriesForDate(date).first()
    override fun observeWaterHistory(startDate: LocalDate, endDate: LocalDate) = rows
    override suspend fun getWaterHistory(startDate: LocalDate, endDate: LocalDate) = rows.value
    override fun observeFirstWaterDate(): Flow<LocalDate?> = flowOf(null)
}

/** One weigh-in a day, and saving a day again stores a new row, as the table does. */
private class WeightTable(vararg entries: WeightEntry) : WeightRepository {
    val rows = MutableStateFlow(entries.toList())
    private var lastId = 50L

    override suspend fun addWeightEntry(entry: WeightEntry): Long {
        lastId++
        rows.update { list -> list.filterNot { it.date == entry.date } + entry.copy(id = lastId) }
        return lastId
    }
    override suspend fun updateWeightEntry(entry: WeightEntry) { addWeightEntry(entry) }
    override suspend fun deleteWeightEntry(entryId: Long) { rows.update { list -> list.filterNot { it.id == entryId } } }
    override suspend fun deleteWeightEntryForDate(date: LocalDate) { rows.update { list -> list.filterNot { it.date == date } } }
    override fun observeWeightForDate(date: LocalDate) = rows.map { list -> list.firstOrNull { it.date == date } }
    override suspend fun getWeightForDate(date: LocalDate) = rows.value.firstOrNull { it.date == date }
    override fun observeWeightHistory() = rows
    override suspend fun getWeightHistory() = rows.value
    override fun observeWeightRange(startDate: LocalDate, endDate: LocalDate) = rows
    override suspend fun getWeightRange(startDate: LocalDate, endDate: LocalDate) = rows.value
}

@OptIn(ExperimentalCoroutinesApi::class)
class TrackerDeleteUndoTests {

    private val dispatcher = StandardTestDispatcher()
    private val clock = MutableTestClock(TRACKED)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun log(id: Long, ml: Double, date: LocalDate = TRACKED) = WaterEntry(id = id, date = date, amountMl = ml)
    private fun weighIn(id: Long, kg: Double, daysAgo: Long) = WeightEntry(id = id, date = TRACKED.minusDays(daysAgo), weightKg = kg)

    private fun TestScope.water(table: WaterTable): WaterViewModel {
        val vm = WaterViewModel(
            GetWaterForDateUseCase(table), GetWaterEntriesUseCase(table), AddWaterEntryUseCase(table),
            UpdateWaterEntryUseCase(table), DeleteWaterEntryUseCase(table), TrackerPrefs, clock
        )
        backgroundScope.launch { vm.uiState.collect { } }
        advanceUntilIdle()
        return vm
    }

    private fun TestScope.weight(table: WeightTable): WeightViewModel {
        val vm = WeightViewModel(
            GetWeightHistoryUseCase(table), GetWeightForDateUseCase(table), AddWeightEntryUseCase(table), DeleteWeightEntryUseCase(table), TrackerPrefs, clock
        )
        backgroundScope.launch { vm.uiState.collect { } }
        advanceUntilIdle()
        return vm
    }

    @Test
    fun aDeletedWaterLogLeavesTheListAndTheTotalAndWritesNothing() = runTest(dispatcher) {
        val table = WaterTable(log(1, 250.0), log(2, 500.0))
        val vm = water(table)

        vm.undoableDelete.request(2L)
        advanceUntilIdle()

        assertEquals(listOf(1L), vm.uiState.value.entries.map { it.id })
        assertEquals(250.0, vm.uiState.value.totalIntakeMl, 0.0)
        assertTrue(table.deleted.isEmpty())
        assertEquals(2, table.rows.value.size)
    }

    @Test
    fun undoBringsTheVeryDayBackAndNothingIsEverDeleted() = runTest(dispatcher) {
        val table = WaterTable(log(1, 250.0), log(2, 500.0))
        val vm = water(table)
        val before = vm.uiState.value

        vm.undoableDelete.request(2L)
        advanceUntilIdle()
        vm.undoableDelete.undo(2L)
        // The message then leaves, and so does the screen
        vm.undoableDelete.commit(2L)
        vm.undoableDelete.commit()
        advanceUntilIdle()

        assertEquals(before, vm.uiState.value)
        assertTrue(table.deleted.isEmpty())
    }

    // Once the log is really deleted the total and the rows answer apart, in either order
    @Test
    fun theTotalIsNeverTakenOffTwiceNorBackAtWhatItWas() {
        val totalFirst = WaterUiState(totalIntakeMl = 250.0, entries = listOf(log(1, 250.0), log(2, 500.0)))
        val rowsFirst = WaterUiState(totalIntakeMl = 750.0, entries = listOf(log(1, 250.0)))

        assertEquals(250.0, waterWithoutEntries(totalFirst, setOf(2L)).totalIntakeMl, 0.0)
        assertEquals(250.0, waterWithoutEntries(rowsFirst, setOf(2L)).totalIntakeMl, 0.0)
        assertSame(rowsFirst, waterWithoutEntries(rowsFirst, emptySet()))
    }

    // The rows answer at once and the total a second later, as two queries can
    @Test
    fun aTotalThatAnswersLateNeverShowsTheDeletedLogAgain() = runTest(dispatcher) {
        val table = WaterTable(log(1, 250.0), log(2, 500.0)).apply { totalAnswersAfterMs = 1_000L }
        val vm = water(table)
        val totals = mutableListOf<Double>()
        backgroundScope.launch { vm.uiState.collect { totals += it.totalIntakeMl } }
        vm.undoableDelete.request(2L)
        runCurrent()
        vm.undoableDelete.commit(2L)
        advanceTimeBy(5_000)
        runCurrent()

        assertEquals("$totals", listOf(750.0, 250.0), totals.distinct())
        assertEquals(250.0, totals.last(), 0.0)
        assertTrue(vm.undoableDelete.hidden.value.isEmpty())
    }

    @Test
    fun theMessageLeavingDeletesTheLogOnceAndItNeverFlashesBack() = runTest(dispatcher) {
        val table = WaterTable(log(1, 250.0), log(2, 500.0))
        val vm = water(table)
        val shown = mutableListOf<Int>()
        backgroundScope.launch { vm.uiState.collect { shown += it.entries.size } }
        vm.undoableDelete.request(2L)
        runCurrent()

        vm.undoableDelete.commit(2L)
        vm.undoableDelete.commit(2L)
        advanceUntilIdle()

        assertEquals(listOf(2L), table.deleted)
        assertEquals(1, vm.uiState.value.entries.size)
        assertTrue("$shown", shown.dropWhile { it == 2 }.all { it == 1 })
        assertTrue(vm.undoableDelete.hidden.value.isEmpty())
    }

    @Test
    fun aSecondDeleteMakesTheFirstReal() = runTest(dispatcher) {
        val table = WaterTable(log(1, 250.0), log(2, 500.0))
        val vm = water(table)

        vm.undoableDelete.request(1L)
        vm.undoableDelete.request(2L)
        // The first one's message leaving late does not touch the second
        vm.undoableDelete.commit(1L)
        advanceUntilIdle()

        assertEquals(listOf(1L), table.deleted)
        assertEquals(2L, vm.undoableDelete.waiting.value)
    }

    @Test
    fun anotherDayMakesItRealAndTheSameDayDoesNot() = runTest(dispatcher) {
        val table = WaterTable(log(1, 250.0))
        val vm = water(table)
        vm.undoableDelete.request(1L)

        vm.onSelectDate(TRACKED)
        vm.refreshDay()
        advanceUntilIdle()
        assertTrue(table.deleted.isEmpty())

        vm.onPreviousDay()
        advanceUntilIdle()
        assertEquals(listOf(1L), table.deleted)
    }

    @Test
    fun aDeleteThatFailsBringsTheLogBackAndSaysSo() = runTest(dispatcher) {
        val table = WaterTable(log(1, 250.0)).apply { failing = true }
        val vm = water(table)
        vm.undoableDelete.request(1L)
        vm.undoableDelete.commit()
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.entries.size)
        assertEquals(WRITE_FAILED_MESSAGE, vm.writes.error.value)
    }

    @Test
    fun aDeletedWeighInLeavesTheListTheDayAndTheTrend() = runTest(dispatcher) {
        val table = WeightTable(weighIn(1, 80.0, daysAgo = 2), weighIn(2, 79.0, daysAgo = 1), weighIn(3, 95.0, daysAgo = 0))
        val vm = weight(table)
        assertEquals(95.0, vm.uiState.value.metrics.currentWeightKg!!, 0.0)

        vm.undoableDelete.request(3L)
        advanceUntilIdle()

        assertEquals(listOf(80.0, 79.0), vm.uiState.value.entries.map { it.weightKg })
        assertEquals(79.0, vm.uiState.value.metrics.currentWeightKg!!, 0.0)
        assertNull(vm.uiState.value.selectedDateWeight)
        assertEquals(3, table.rows.value.size)

        vm.undoableDelete.undo(3L)
        advanceUntilIdle()
        assertEquals(95.0, vm.uiState.value.selectedDateWeight!!.weightKg, 0.0)
    }

    // The mistyped weight is deleted and the right one logged at once, for the same day
    @Test
    fun aWeightLoggedForThatDayMeanwhileIsShownAndNeverDeleted() = runTest(dispatcher) {
        val table = WeightTable(weighIn(3, 95.0, daysAgo = 0))
        val vm = weight(table)
        vm.undoableDelete.request(3L)
        advanceUntilIdle()

        // On another day it is another weigh-in, and the Undo stays
        vm.logWeight(TRACKED.minusDays(4), 81.0)
        advanceUntilIdle()
        assertEquals(3L, vm.undoableDelete.waiting.value)
        table.deleteWeightEntryForDate(TRACKED.minusDays(4))

        vm.logWeight(TRACKED, 79.5)
        advanceUntilIdle()
        assertNull("an Undo here would bring nothing back", vm.undoableDelete.waiting.value)
        assertEquals(79.5, vm.uiState.value.selectedDateWeight!!.weightKg, 0.0)
        assertEquals(listOf(79.5), vm.uiState.value.entries.map { it.weightKg })

        vm.undoableDelete.commit()
        advanceUntilIdle()
        assertEquals(listOf(79.5), table.rows.value.map { it.weightKg })
        assertEquals(79.5, vm.uiState.value.selectedDateWeight!!.weightKg, 0.0)
    }
}

/** An export and a restore read and write only once the deletes of other screens are done. */
@OptIn(ExperimentalCoroutinesApi::class)
class RunningDeletesTests {

    private val running = RunningDeletes()
    private val viewModels = ViewModelsInUse()

    @Before
    fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        viewModels.awaitWork()
        Dispatchers.resetMain()
    }

    private class Portability : PortabilityRepository {
        @Volatile
        var used = false
        override suspend fun exportAllUserData(): MacroBaseBackupData = error("not used")
        override suspend fun writeBackupArchive(outputStream: OutputStream) {
            used = true
            outputStream.write("PK".toByteArray())
        }
        private val manifest = BackupManifestDto(exportedAt = "2026-12-22T08:00:00Z", timeZone = "UTC", counts = BackupRecordCountsDto())
        override suspend fun validateBackupArchive(inputStream: InputStream) =
            BackupValidationResult(isValid = true, manifest = manifest, backupData = MacroBaseBackupData(manifest = manifest))
        override suspend fun importUserData(backupData: MacroBaseBackupData, mode: ImportMode): ImportResult {
            used = true
            return ImportResult(true, mode)
        }
    }

    private fun viewModel(repo: PortabilityRepository) =
        viewModels.keep(ImportExportViewModel(ExportUserDataUseCase(repo), ValidateBackupUseCase(repo), ImportUserDataUseCase(repo), runningDeletes = running))

    @Test
    fun anExportWaitsForADeleteThatIsStillBeingWritten() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined)
        val delete = UndoableDelete<Long>(scope, SafeWrites(scope), running) { gate.await() }
        delete.request(7L)
        // Its screen is left for Data & backup
        delete.commit()
        val repo = Portability()
        val vm = viewModel(repo)

        vm.exportBackup(outputStreamSupplier = { ByteArrayOutputStream() })
        Thread.sleep(50)
        assertFalse("the export read the data before the delete was written", repo.used)

        gate.complete(Unit)
        withTimeout(5_000) { vm.uiState.first { it.exportSuccessMessage != null } }
        assertTrue(repo.used)
    }

    @Test
    fun aRestoreWaitsForADeleteThatIsStillBeingWritten() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined)
        val delete = UndoableDelete<Long>(scope, SafeWrites(scope), running) { gate.await() }
        delete.request(7L)
        delete.commit()
        val repo = Portability()
        val vm = viewModel(repo)
        vm.validateAndPreviewBackup { java.io.ByteArrayInputStream(ByteArray(0)) }
        withTimeout(5_000) { vm.uiState.first { it.previewData != null } }

        vm.onSelectImportMode(ImportMode.MERGE)
        Thread.sleep(50)
        assertFalse("the restore wrote the data before the delete was written", repo.used)

        gate.complete(Unit)
        withTimeout(5_000) { vm.uiState.first { it.importResult != null } }
        assertTrue(repo.used)
    }

    // The app closes the screen's ViewModel with a delete still waiting: its scope is gone, the delete is not
    @Test
    fun aDeleteLeftWaitingIsMadeRealWhenItsScreenIsGone() = runBlocking {
        val deleted = mutableListOf<Long>()
        val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined)
        val delete = UndoableDelete<Long>(scope, SafeWrites(scope), running) { deleted += it }
        delete.request(7L)
        scope.cancel()

        delete.commitOnCleared()
        withTimeout(5_000) { running.await() }
        delete.commitOnCleared()

        assertEquals(listOf(7L), deleted)
    }

    // Weight's ViewModel is built by hand, so forgetting the shared one would still compile
    @Test
    fun everyScreenSharesTheSameRunningDeletes() {
        val modules = listOf(File("src/main/java/com/macrobase/app/core/di/DiModules.kt"), File("app/src/main/java/com/macrobase/app/core/di/DiModules.kt")).first { it.exists() }.readText()
        assertTrue(modules.contains("single { RunningDeletes() }"))
        assertTrue(modules.lines().single { it.contains("viewModel { WeightViewModel(") }.contains("runningDeletes = get()"))
    }

    @Test
    fun withNothingRunningNothingWaits() = runBlocking {
        withTimeout(1_000) { running.await() }
        val finished = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined).launch { }
        running.track(finished)
        withTimeout(1_000) { running.await() }
    }
}
