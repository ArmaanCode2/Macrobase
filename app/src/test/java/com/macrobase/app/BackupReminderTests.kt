package com.macrobase.app

import com.macrobase.app.testutil.ViewModelsInUse
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.BackupReminder
import com.macrobase.app.domain.model.BackupValidationResult
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.ImportResult
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.backupReminder
import com.macrobase.app.domain.model.lastBackupText
import com.macrobase.app.domain.repository.PortabilityRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.BackupReminderUseCase
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.ExportUserDataUseCase
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.domain.usecase.GetGoalsUseCase
import com.macrobase.app.domain.usecase.ImportUserDataUseCase
import com.macrobase.app.domain.usecase.ValidateBackupUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.feature.dashboard.HomeDay
import com.macrobase.app.feature.dashboard.HomePage
import com.macrobase.app.feature.dashboard.HomeShown
import com.macrobase.app.feature.dashboard.HomeViewModel
import com.macrobase.app.feature.dashboard.backupCardText
import com.macrobase.app.core.designsystem.components.MbRowMotion
import com.macrobase.app.feature.importexport.ImportExportViewModel
import com.macrobase.app.testutil.MutableTestClock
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
import org.junit.Assert.assertNull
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
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/*
 * Phase 6 step 5: Home reminds of a backup once a month, when there is something to lose.
 */

private val REMINDER_DAY: LocalDate = LocalDate.of(2026, 12, 22)

class BackupReminderRulesTests {

    private fun shows(last: Long? = null, dismissed: Long? = null, days: Int = 7) =
        backupReminder(REMINDER_DAY, last?.let(REMINDER_DAY::minusDays), dismissed?.let(REMINDER_DAY::minusDays), days).shows

    @Test
    fun itShowsFrom30DaysAfterTheLastBackupOrWithoutOne() {
        assertTrue(shows(last = null))
        assertFalse(shows(last = 0))
        assertFalse(shows(last = 29))
        assertTrue(shows(last = 30))
    }

    @Test
    fun aNewUserIsNotAsked() {
        assertFalse(shows(days = 6))
        assertTrue(shows(days = 7))
    }

    @Test
    fun notNowHidesItFor30Days() {
        assertFalse(shows(last = 60, dismissed = 0))
        assertFalse(shows(last = 60, dismissed = 29))
        assertTrue(shows(last = 60, dismissed = 30))
    }

    // A clock set back leaves a day still to come: it counts as today, never as long ago
    @Test
    fun aDayStillToComeCountsAsToday() {
        assertFalse(shows(last = -5))
        assertEquals("Last backup: today", lastBackupText(REMINDER_DAY.plusDays(5), REMINDER_DAY))
    }

    @Test
    fun theAgeOfTheLastBackupIsSaidInDays() {
        assertEquals("No backup yet", lastBackupText(null, REMINDER_DAY))
        assertEquals("Last backup: today", lastBackupText(REMINDER_DAY, REMINDER_DAY))
        assertEquals("Last backup: yesterday", lastBackupText(REMINDER_DAY.minusDays(1), REMINDER_DAY))
        assertEquals("Last backup: 34 days ago", lastBackupText(REMINDER_DAY.minusDays(34), REMINDER_DAY))
        assertTrue(backupCardText(null, REMINDER_DAY).startsWith("No backup yet. "))
    }

    // The card is swapped in like the first-run card: the rows give up their motion for a frame, so nothing shuffles
    @Test
    fun theCardComesAndGoesWithoutMovingTheRows() {
        val day = HomeDay(DailyNutritionSummary(date = REMINDER_DAY), loaded = true)
        val page = HomePage(HomeShown(day, setTargetCard = false, rows = MbRowMotion.Moving))
        val due = BackupReminder(shows = true)

        assertTrue(page.isBehind(day, REMINDER_DAY, false, due))
        page.step(day, REMINDER_DAY, false, due)
        assertEquals(HomeShown(day, setTargetCard = false, rows = MbRowMotion.None), page.shown)
        page.step(day, REMINDER_DAY, false, due)
        assertEquals(HomeShown(day, setTargetCard = false, rows = MbRowMotion.None, backupReminder = due), page.shown)
        page.step(day, REMINDER_DAY, false, due)
        page.step(day, REMINDER_DAY, false, due)
        assertEquals(MbRowMotion.Moving, page.shown.rows)
        assertFalse(page.isBehind(day, REMINDER_DAY, false, due))
    }
}

/** From the export to Home, through the app's own stores. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupReminderFlowTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val context get() = RuntimeEnvironment.getApplication()
    private val clock = MutableTestClock(REMINDER_DAY)
    private lateinit var db: UserDatabase
    private val viewModels = ViewModelsInUse()
    private lateinit var preferences: PreferencesRepositoryImpl
    private lateinit var goals: GoalsRepositoryImpl

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java).allowMainThreadQueries().build()
        preferences = PreferencesRepositoryImpl(
            context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "prefs.preferences_pb") }, clock
        )
        goals = GoalsRepositoryImpl(
            context, PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "goals.preferences_pb") }
        ) { REMINDER_DAY }
    }

    @After
    fun tearDown() {
        viewModels.awaitWork()
        scope.cancel()
        db.close()
        Dispatchers.resetMain()
    }

    private fun logDays(count: Int) = runBlocking {
        db.diaryDao().insertEntries(
            // Two foods a day: days are counted, not foods
            (0 until count * 2).map { i ->
                DiaryEntryEntity(
                    uuid = "e$i", dateEpochDay = REMINDER_DAY.minusDays(i / 2L).toEpochDay(), mealType = MealType.LUNCH.name, foodId = 1L,
                    foodName = "Rice", userQuantity = 1.0, servingDescription = "100 g", gramWeight = 100.0,
                    loggedCalories = 100.0, loggedProtein = 1.0, loggedCarbs = 1.0, loggedFat = 1.0
                )
            }
        )
    }

    private fun home(diary: DiaryRepositoryImpl = DiaryRepositoryImpl(db, goals)) = HomeViewModel(
        getDailyDiaryUseCase = GetDailyDiaryUseCase(diary),
        deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(diary),
        addFoodToBasketUseCase = AddFoodToBasketUseCase(InMemoryBasketRepository()),
        clock = clock,
        preferencesRepository = preferences,
        getGoalsUseCase = GetGoalsUseCase(goals),
        backupReminderUseCase = BackupReminderUseCase(preferences, diary, clock)
    )

    private fun HomeViewModel.awaitReminder(shows: Boolean) = runBlocking {
        withTimeout(10_000) { backupReminder.first { it?.shows == shows } }
    }

    @Test
    fun itWaitsForTheFirstRunCardThenShowsAndNotNowPutsItOff() = runBlocking {
        logDays(7)
        val vm = home()
        // Nothing saved yet: Home asks for a target, and only for that
        assertFalse(vm.awaitReminder(false)!!.shows)
        assertEquals(true, vm.showSetTargetCard.value)

        goals.updateGoals(Goal(dailyCalorieGoal = 1800.0))
        vm.awaitReminder(true)

        vm.dismissBackupReminder()
        vm.awaitReminder(false)
        assertEquals(REMINDER_DAY, preferences.observeBackupReminderDismissedDay().first())
    }

    // Left open overnight, Home works the reminder out for the new day when it is shown again
    @Test
    fun itShowsOnTheDayItIsDueWithoutAFoodBeingLogged() = runBlocking {
        logDays(9)
        goals.updateGoals(Goal(dailyCalorieGoal = 1800.0))
        preferences.setLastBackupDay(REMINDER_DAY.minusDays(29))
        val vm = home()
        vm.awaitReminder(false)

        clock.advanceBy(java.time.Duration.ofDays(1))
        vm.onAppResumed()
        vm.awaitReminder(true)
        Unit
    }

    @Test
    fun aFinishedExportTakesTheReminderAway() = runBlocking {
        logDays(9)
        goals.updateGoals(Goal(dailyCalorieGoal = 1800.0))
        val vm = home()
        vm.awaitReminder(true)

        val export = exportViewModel(preferences)
        export.exportBackup(outputStreamSupplier = { ByteArrayOutputStream() })
        withTimeout(10_000) { export.uiState.first { it.exportSuccessMessage != null } }

        assertEquals(REMINDER_DAY, preferences.observeLastBackupDay().first())
        assertEquals(REMINDER_DAY, vm.awaitReminder(false)!!.lastBackup)
    }

    @Test
    fun aFailedExportIsNoBackup() = runBlocking {
        val export = exportViewModel(preferences)
        export.exportBackup(outputStreamSupplier = { object : OutputStream() { override fun write(b: Int) = throw IOException("full") } })
        withTimeout(10_000) { export.uiState.first { it.exportErrorMessage != null } }

        assertNull(preferences.observeLastBackupDay().first())
    }

    // The file is written: not being able to note the day must not call it a failure
    @Test
    fun aDayThatCannotBeKeptDoesNotFailTheExport() = runBlocking {
        val failing = object : PreferencesRepository by preferences {
            override suspend fun setLastBackupDay(day: LocalDate) = throw IOException("full")
        }
        val export = exportViewModel(failing)
        export.exportBackup(outputStreamSupplier = { ByteArrayOutputStream() })

        val state = withTimeout(10_000) { export.uiState.first { !it.isExporting && (it.exportSuccessMessage != null || it.exportErrorMessage != null) } }
        assertNull(state.exportErrorMessage)
    }

    // They say something about this phone, not about the profile: a restore onto it still brings the profile
    @Test
    fun theTwoDaysAreNotASavedProfile() = runBlocking {
        preferences.setLastBackupDay(REMINDER_DAY)
        preferences.setBackupReminderDismissedDay(REMINDER_DAY)

        assertFalse(preferences.hasSavedPreferences())
    }

    private fun exportViewModel(prefs: PreferencesRepository): ImportExportViewModel {
        val repo = object : PortabilityRepository {
            override suspend fun exportAllUserData(): MacroBaseBackupData = error("not used")
            override suspend fun writeBackupArchive(outputStream: OutputStream) = outputStream.write("PK".toByteArray())
            override suspend fun validateBackupArchive(inputStream: InputStream) = BackupValidationResult(isValid = false, errorMessage = "not a backup")
            override suspend fun importUserData(backupData: MacroBaseBackupData, mode: ImportMode) = ImportResult(true, mode)
        }
        return viewModels.keep(ImportExportViewModel(ExportUserDataUseCase(repo), ValidateBackupUseCase(repo), ImportUserDataUseCase(repo), prefs, clock))
    }
}
