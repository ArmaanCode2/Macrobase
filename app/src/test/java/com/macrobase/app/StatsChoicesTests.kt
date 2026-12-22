package com.macrobase.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.portability.BackupArchiveManager
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PortabilityRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.domain.model.BackupManifestDto
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.StatsChoice
import com.macrobase.app.domain.model.UserPreferencesBackupDto
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.feature.statistics.ConsistencyInterval
import com.macrobase.app.feature.statistics.MacroInterval
import com.macrobase.app.feature.statistics.RestoredStatsChoices
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.statistics.restoredStatsChoices
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * Stats opens on the view and ranges it was left on, kept in the app's own preferences file but
 * never in the profile or a backup (Phase 5, step 5.7).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatsChoicesTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val databases = mutableListOf<UserDatabase>()
    private val today = LocalDate.of(2026, 12, 12)
    private val clock = MutableTestClock(today, LocalTime.of(9, 0))
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        databases.forEach { it.close() }
        scope.cancel()
        Dispatchers.resetMain()
    }

    private object Goals : GoalsRepository {
        private val goal = Goal(dailyCalorieGoal = 2000.0, carbPercentage = 50.0, proteinPercentage = 25.0, fatPercentage = 25.0)
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<Goal> = flowOf(goal)
        override suspend fun updateGoals(goals: Goal) {}
    }

    private fun prefsRepo(name: String) = PreferencesRepositoryImpl(
        context,
        PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "$name-prefs.preferences_pb") },
        clock
    )

    private fun stats(prefs: PreferencesRepository) = StatisticsViewModel(
        GetStatisticsUseCase(StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(emptyList()), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock)),
        prefs,
        clock
    )

    /** Waits, in real time, until [prefs] holds [expected]: the saves run on the store's own thread. */
    private suspend fun awaitChoices(prefs: PreferencesRepository, expected: Map<StatsChoice, String>) {
        withTimeout(10_000) { while (prefs.getStatsChoices() != expected) delay(10) }
    }

    @Test
    fun statsOpensOnTheViewAndRangesItWasLeftOn() = runBlocking {
        val prefs = prefsRepo("reopen")
        val first = stats(prefs)
        withTimeout(10_000) { first.choicesRestored.first { it } }

        first.onSelectTab(3)
        first.onSelectWeightInterval(WeightTimeInterval.ONE_YEAR)
        first.onSelectConsistencyInterval(ConsistencyInterval.MONTHS_6)
        first.onSelectMacroInterval(MacroInterval.DAYS_7)
        awaitChoices(
            prefs,
            mapOf(
                StatsChoice.VIEW to "Averages",
                StatsChoice.WEIGHT_RANGE to "ONE_YEAR",
                StatsChoice.CONSISTENCY_RANGE to "MONTHS_6",
                StatsChoice.AVERAGES_RANGE to "DAYS_7"
            )
        )

        val again = stats(prefs)
        // The Weight view's figures arrive on their own, so both are waited for
        val shown = withTimeout(10_000) { again.uiState.first { !it.isLoading && it.weightLoaded } }

        assertTrue(again.choicesRestored.value)
        assertEquals(3, shown.selectedTab)
        assertEquals(WeightTimeInterval.ONE_YEAR, shown.chosenWeightInterval)
        assertEquals(ConsistencyInterval.MONTHS_6, shown.chosenConsistencyInterval)
        assertEquals(MacroInterval.DAYS_7, shown.chosenMacroInterval)
        // The first figures asked for are the remembered ranges', not the defaults'
        assertEquals(WeightTimeInterval.ONE_YEAR, shown.weightInterval)
        assertEquals(ConsistencyInterval.MONTHS_6, shown.consistencyInterval)
        assertEquals(MacroInterval.DAYS_7, shown.macroInterval)
    }

    @Test
    fun namesTheAppNoLongerKnowsOpenOnTheDefaults() = runBlocking {
        val prefs = prefsRepo("unknown")
        prefs.setStatsChoice(StatsChoice.VIEW, "Trends")
        prefs.setStatsChoice(StatsChoice.WEIGHT_RANGE, "LAST_2_WEEKS")
        prefs.setStatsChoice(StatsChoice.CONSISTENCY_RANGE, "")
        prefs.setStatsChoice(StatsChoice.AVERAGES_RANGE, "DAYS_365")

        val shown = withTimeout(10_000) { stats(prefs).uiState.first { !it.isLoading } }

        assertEquals(0, shown.selectedTab)
        assertEquals(WeightTimeInterval.LAST_30_DAYS, shown.chosenWeightInterval)
        assertEquals(ConsistencyInterval.DAYS_30, shown.chosenConsistencyInterval)
        assertEquals(MacroInterval.DAYS_30, shown.chosenMacroInterval)
    }

    // A custom range's dates are not kept, so the range before it is what Stats opens on
    @Test
    fun aCustomWeightRangeIsNotRemembered() = runBlocking {
        val prefs = prefsRepo("custom")
        val vm = stats(prefs)
        withTimeout(10_000) { vm.choicesRestored.first { it } }

        vm.onSelectWeightInterval(WeightTimeInterval.LAST_3_MONTHS)
        awaitChoices(prefs, mapOf(StatsChoice.WEIGHT_RANGE to "LAST_3_MONTHS"))
        vm.onSetWeightCustomRange(today.minusDays(10), today)
        vm.onSelectTab(1)
        awaitChoices(prefs, mapOf(StatsChoice.WEIGHT_RANGE to "LAST_3_MONTHS", StatsChoice.VIEW to "Weight"))

        assertEquals(WeightTimeInterval.LAST_30_DAYS, restoredStatsChoices(mapOf(StatsChoice.WEIGHT_RANGE to "CUSTOM")).weightInterval)
    }

    @Test
    fun theStoredNamesMapToTheViewAndRanges() {
        assertEquals(RestoredStatsChoices(), restoredStatsChoices(emptyMap()))
        assertEquals(
            RestoredStatsChoices(5, WeightTimeInterval.ALL_TIME, ConsistencyInterval.YEAR_1, MacroInterval.DAYS_90),
            restoredStatsChoices(
                mapOf(
                    StatsChoice.VIEW to "Rank history",
                    StatsChoice.WEIGHT_RANGE to "ALL_TIME",
                    StatsChoice.CONSISTENCY_RANGE to "YEAR_1",
                    StatsChoice.AVERAGES_RANGE to "DAYS_90"
                )
            )
        )
    }

    // The first-run card on Home asks for a profile until one is saved: Stats' choices are not one
    @Test
    fun statsChoicesAreNotASavedProfile() = runBlocking {
        val prefs = prefsRepo("not-profile")
        StatsChoice.entries.forEach { prefs.setStatsChoice(it, "x") }

        assertFalse(prefs.hasSavedPreferences())
    }

    // ----- Backups

    private fun portability(prefs: PreferencesRepositoryImpl, name: String): PortabilityRepositoryImpl {
        val db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
            .also { databases += it }
        val goals = GoalsRepositoryImpl(context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "$name-goals.preferences_pb") })
        return PortabilityRepositoryImpl(db, goals, prefs)
    }

    private val remembered = mapOf(
        StatsChoice.VIEW to "Consistency",
        StatsChoice.WEIGHT_RANGE to "ONE_YEAR",
        StatsChoice.CONSISTENCY_RANGE to "MONTHS_6",
        StatsChoice.AVERAGES_RANGE to "DAYS_7"
    )

    private suspend fun PreferencesRepository.remember() = remembered.forEach { (choice, value) -> setStatsChoice(choice, value) }

    private fun backup() = MacroBaseBackupData(
        manifest = BackupManifestDto(exportedAt = "2026-12-12T08:00:00Z", timeZone = "UTC", counts = BackupRecordCountsDto(goals = 0, preferences = 1)),
        preferences = UserPreferencesBackupDto("Asha", "Rao", "UTC", "METRIC", null, null, null, 2500.0)
    )

    @Test
    fun aBackupCarriesNoneOfStatsChoices() = runBlocking {
        val prefs = prefsRepo("export")
        prefs.remember()
        val out = ByteArrayOutputStream()
        portability(prefs, "export").writeBackupArchive(out)

        val read = BackupArchiveManager.extractAndValidateBackup(java.io.ByteArrayInputStream(out.toByteArray()))
        assertTrue(read.errorMessage, read.isValid)
        val text = read.backupData.toString()
        for (value in listOf("ONE_YEAR", "MONTHS_6", "DAYS_7", "stats_view")) {
            assertFalse(value, text.contains(value))
        }
    }

    @Test
    fun anImportLeavesStatsChoicesAsTheyWere() = runBlocking {
        for (mode in listOf(ImportMode.OVERWRITE, ImportMode.MERGE)) {
            val prefs = prefsRepo("import-$mode")
            prefs.remember()

            val result = portability(prefs, "import-$mode").importUserData(backup(), mode)

            assertTrue(result.errorMessage, result.isSuccess)
            assertEquals("$mode", remembered, prefs.getStatsChoices())
        }
    }

    // ----- The ViewModel's clock dates its first state, not the phone's

    @Test
    fun theFirstStatesAreDatedByTheViewModelsClock() = runBlocking {
        val farDay = LocalDate.of(2030, 1, 15)
        val farClock = MutableTestClock(farDay, LocalTime.of(9, 0))
        val vm = StatisticsViewModel(
            GetStatisticsUseCase(StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(emptyList()), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), farClock)),
            P2PhaseFourRankReplayTests.Prefs(),
            farClock
        )

        val first = vm.uiState.value
        assertEquals(farDay, first.today)
        assertEquals(farDay, first.weightToDate)
        assertEquals(farDay.minusDays(29), first.weightFromDate)
        assertEquals(farDay, first.weightSummary.today)
        assertEquals(2030, vm.rankHistory.value.currentYear)
        // Without the rank, the empty tab is dated by it too
        assertEquals(2030, withTimeout(10_000) { vm.rankHistory.first { !it.isLoading } }.currentYear)
    }
}
