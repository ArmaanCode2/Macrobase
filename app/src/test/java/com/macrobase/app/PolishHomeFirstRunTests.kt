package com.macrobase.app

import kotlinx.coroutines.withTimeoutOrNull
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.domain.usecase.GetGoalsUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.feature.dashboard.HomeViewModel
import com.macrobase.app.feature.dashboard.setTargetText
import com.macrobase.app.feature.dashboard.showsSetTargetCard
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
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
import java.io.File
import java.time.LocalDate

/**
 * Polish phase 4: a new user sees "0 / 2,000 kcal" against a target they never chose. Home says so
 * in a card until goals or a profile are saved, and the empty meal tile adds a food when tapped.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PolishHomeFirstRunTests {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val today = LocalDate.of(2026, 12, 11)
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun goalsRepo(name: String) = GoalsRepositoryImpl(
        context,
        PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "$name-goals.preferences_pb") }
    ) { today }

    private fun prefsRepo(name: String) = PreferencesRepositoryImpl(
        context,
        PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "$name-prefs.preferences_pb") }
    )

    private val emptyDiary = object : DiaryRepository {
        override fun observeFirstLogDate(): kotlinx.coroutines.flow.Flow<java.time.LocalDate?> = kotlinx.coroutines.flow.flowOf(null)
        override fun observeDiaryForDate(date: LocalDate) = flowOf(DailyNutritionSummary(date = date))
        override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
        override suspend fun addEntries(entries: List<DiaryEntry>) {}
        override suspend fun addEntry(entry: DiaryEntry) = 0L
        override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
        override suspend fun updateEntry(entry: DiaryEntry) {}
        override suspend fun deleteEntry(entryId: Long) {}
        override suspend fun getMonthlyAdherence(year: Int, month: Int) = emptyList<CalendarDaySummary>()
        override fun observeMonthlyAdherence(year: Int, month: Int) = flowOf(emptyList<CalendarDaySummary>())
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(emptyList<DailyMacroAggregation>())
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
    }

    private fun home(preferences: PreferencesRepository?, goals: GoalsRepository?) = HomeViewModel(
        getDailyDiaryUseCase = GetDailyDiaryUseCase(emptyDiary),
        deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(emptyDiary),
        addFoodToBasketUseCase = AddFoodToBasketUseCase(InMemoryBasketRepository()),
        clock = MutableTestClock(today),
        preferencesRepository = preferences,
        getGoalsUseCase = goals?.let { GetGoalsUseCase(it) }
    )

    /** Waits until Home's card is [shown], with the app's real stores answering on their own threads. */
    private fun awaitCard(vm: HomeViewModel, shown: Boolean) = runBlocking {
        withTimeout(10_000) { vm.showSetTargetCard.first { it == shown } }
    }

    /** True when Home's card never shows while it is watched for [forMs], the stores answering meanwhile. */
    private fun cardNeverShows(vm: HomeViewModel, forMs: Long): Boolean = runBlocking {
        withTimeoutOrNull(forMs) { vm.showSetTargetCard.first { it == true } } == null
    }

    // ---------------------------------------------------------------------------------------
    // The rule and the words
    // ---------------------------------------------------------------------------------------

    @Test
    fun theCardShowsOnlyWhileNeitherGoalsNorAProfileWereSaved() {
        assertTrue(showsSetTargetCard(profileSaved = false, goalsSaved = false))
        assertFalse(showsSetTargetCard(profileSaved = true, goalsSaved = false))
        assertFalse(showsSetTargetCard(profileSaved = false, goalsSaved = true))
        assertFalse(showsSetTargetCard(profileSaved = true, goalsSaved = true))
    }

    @Test
    fun theCardNamesTheTargetInUse() {
        assertEquals("MacroBase is using 2,000 kcal a day until you set your own.", setTargetText(2000.0))
        // Rounded and with a thousands separator, as every calorie figure
        assertEquals("MacroBase is using 2,000 kcal a day until you set your own.", setTargetText(1999.6))
        assertEquals("MacroBase is using 1,850 kcal a day until you set your own.", setTargetText(1850.0))
    }

    // ---------------------------------------------------------------------------------------
    // The signal: what the app already stores, on a fresh install and after a save
    // ---------------------------------------------------------------------------------------

    // Reading goals writes their history's first record, and marking a day done writes to the profile's file:
    // neither is "saved", so a fresh install still shows the card after Home, Stats and Rank have read them
    @Test
    fun aFreshInstallHasNoSavedGoalsOrProfileEvenAfterTheAppHasReadAndMarkedThings() = runBlocking {
        val goals = goalsRepo("fresh")
        val prefs = prefsRepo("fresh")

        assertEquals(2000.0, goals.getGoals().dailyCalorieGoal, 0.0)
        goals.getGoalsForDates(listOf(today.minusDays(3), today))
        goals.getGoalHistoryStart()
        prefs.observePreferences().first()
        prefs.setDayFinished(today, true)
        prefs.setStatsFinishedDaysOnly(true)
        prefs.setSeenRankRulesVersion(2)

        assertFalse(goals.hasSavedGoals())
        assertFalse(prefs.hasSavedPreferences())
        assertTrue(showsSetTargetCard(prefs.hasSavedPreferences(), goals.hasSavedGoals()))
    }

    @Test
    fun aFreshInstallShowsTheCardAndSavingGoalsTakesItAway() = runBlocking {
        val goals = goalsRepo("goals")
        val vm = home(prefsRepo("goals"), goals)
        val collector = scope.launch { vm.showSetTargetCard.collect { } }

        awaitCard(vm, shown = true)
        goals.updateGoals(Goal(dailyCalorieGoal = 1900.0))
        awaitCard(vm, shown = false)

        assertEquals(false, vm.showSetTargetCard.value)
        collector.cancel()
    }

    @Test
    fun savingAProfileTakesTheCardAwayToo() = runBlocking {
        val prefs = prefsRepo("profile")
        val vm = home(prefs, goalsRepo("profile"))
        val collector = scope.launch { vm.showSetTargetCard.collect { } }

        awaitCard(vm, shown = true)
        prefs.updatePreferences(UserPreferences(firstName = "Meera"))
        awaitCard(vm, shown = false)

        assertEquals(false, vm.showSetTargetCard.value)
        collector.cancel()
    }

    @Test
    fun aPhoneWithSavedGoalsNeverShowsTheCard() = runBlocking {
        val goals = goalsRepo("saved")
        goals.updateGoals(Goal(dailyCalorieGoal = 2400.0))
        val vm = home(prefsRepo("saved"), goals)

        // Before anything is read the card is not decided, so it cannot flash for someone who has a target
        assertNull(vm.showSetTargetCard.value)
        assertEquals(2400.0, goals.getGoals().dailyCalorieGoal, 0.0)
        assertTrue(goals.hasSavedGoals())

        assertTrue(cardNeverShows(vm, forMs = 1_000))
    }

    @Test
    fun withoutItsStoresHomeShowsNoCard() {
        val vm = home(preferences = null, goals = null)

        assertTrue(cardNeverShows(vm, forMs = 300))
    }

    // A store that cannot say (the contract's default) counts as saved: the card is never shown on a guess
    @Test
    fun storesThatCannotTellCountAsSaved() = runBlocking {
        val prefs = object : PreferencesRepository {
            override suspend fun getPreferences() = UserPreferences()
            override fun observePreferences() = flowOf(UserPreferences())
            override suspend fun updatePreferences(preferences: UserPreferences) {}
        }
        val goals = object : GoalsRepository {
            private val state = MutableStateFlow(Goal())
            override suspend fun getGoals() = state.value
            override fun observeGoals() = state
            override suspend fun updateGoals(goals: Goal) { state.value = goals }
        }
        val vm = home(prefs, goals)

        assertTrue(cardNeverShows(vm, forMs = 300))
    }

    // The user leaves Home for Profile, stays longer than the five seconds a paused flow is kept, and saves a target.
    // Back on Home the first frames must not show the card again with "... until you set your own."
    @Test
    fun aTargetSavedWhileHomeWasAwayNeverComesBackAsAStaleCard() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var goalsSaved = false
        val prefs = object : PreferencesRepository {
            override suspend fun getPreferences() = UserPreferences()
            override fun observePreferences() = MutableStateFlow(UserPreferences())
            override suspend fun updatePreferences(preferences: UserPreferences) {}
            override suspend fun hasSavedPreferences() = false
        }
        val goals = object : GoalsRepository {
            private val state = MutableStateFlow(Goal())
            override suspend fun getGoals() = state.value
            override fun observeGoals() = state
            override suspend fun updateGoals(goals: Goal) {
                goalsSaved = true
                state.value = goals
            }
            override suspend fun hasSavedGoals() = goalsSaved
        }
        val vm = home(prefs, goals)
        val onHome = backgroundScope.launch { vm.showSetTargetCard.collect { } }
        advanceUntilIdle()
        assertEquals(true, vm.showSetTargetCard.value)

        onHome.cancel()
        advanceTimeBy(60_000)
        goals.updateGoals(Goal(dailyCalorieGoal = 1800.0))
        advanceUntilIdle()

        // What a returning Home reads first is already "no card"
        assertEquals(false, vm.showSetTargetCard.value)
    }

    // ---------------------------------------------------------------------------------------
    // The screen
    // ---------------------------------------------------------------------------------------

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun theCardSitsAboveTheCaloriesPanelAndOpensTheProfileTab() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val header = home.indexOf("item(key = \"header\"")
        val card = home.indexOf("item(key = \"setTarget\"")
        val calories = home.indexOf("item(key = \"calories\"")

        assertTrue(header in 0 until card)
        assertTrue(card < calories)
        val item = home.substring(home.lastIndexOf("if (showSetTarget) {", card), calories)
        assertTrue(item.contains("calorieGoal = summary.calorieGoal,"))
        assertTrue(item.contains("onSetTarget = onOpenProfile,"))
        // In the app the callback goes to the Profile tab
        assertTrue(source("core/navigation/NavGraph.kt").contains("onOpenProfile = { navController.navigateToTopLevel(Screen.Preferences, homeViewModel) }"))
    }

    // The card keeps no flag of its own: nothing new is stored for it, and it has no dismiss to remember
    @Test
    fun theCardStoresNothingOfItsOwn() {
        val card = source("feature/dashboard/HomeFirstRun.kt")
        val home = source("feature/dashboard/HomeScreen.kt")

        for (text in listOf(card, home)) {
            assertFalse(text.contains("DataStore"))
            assertFalse(text.contains("PreferencesKey"))
            assertFalse(text.contains("rememberSaveable"))
        }
        assertFalse(card.contains("Dismiss"))
        assertFalse(card.contains("onDismiss"))
        assertTrue(home.contains("showsSetTargetCard(profileSaved = preferences.hasSavedPreferences(), goalsSaved = goals.hasSaved())"))
        // The profile's saved check still leaves out exactly the keys that are not a profile: the
        // rank notices, the finished days, the Stats switch, Stats' remembered view and ranges, and the
        // backup reminder's two days
        assertTrue(
            source("data/repository/PreferencesRepositoryImpl.kt")
                .contains("val NOT_PROFILE: Set<Preferences.Key<*>> = setOf(SEEN_RANK_RULES_VERSION, SEEN_RANK_SEASON, FINISHED_LOG_DAYS, STATS_FINISHED_DAYS_ONLY, STATS_VIEW, STATS_WEIGHT_RANGE, STATS_CONSISTENCY_RANGE, STATS_AVERAGES_RANGE, LAST_BACKUP_DAY, BACKUP_REMINDER_DISMISSED_DAY, SEEN_RANK_TIER, RANK_RESTORED_DAY, TARGET_REACHED_DAY)")
        )
    }

    @Test
    fun theEmptyMealTileOpensTheSameSearchAsTheMealsPlus() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val opensSearch = "{ onNavigateToSearch(meal.type, viewModel.dateForNewLog()?.toEpochDay()) }"
        val emptyItem = home.substring(home.indexOf("item(key = \"empty-\${meal.type}\""), home.indexOf("itemsIndexed(meal.entries"))
        val tile = home.substring(home.indexOf("private fun EmptyMealTile(")).substringBefore("\n}\n")

        assertTrue(home.contains("onAddFoodClick = $opensSearch,\n                        onInfoClick"))
        assertTrue(emptyItem.contains("onAddFoodClick = $opensSearch"))
        assertTrue(emptyItem.contains("mealName = mealLabel(meal.type),"))
        // A press state, a name for a screen reader, a full-height touch target, and the same words
        assertTrue(tile.contains(".mbClickable(pressedScale = 0.98f, onClickLabel = \"add food to \$mealName\", onClick = onAddFoodClick)"))
        // The visible words are what a screen reader reads; nothing replaces them or repeats the "+" before the tile
        assertFalse(tile.contains("contentDescription"))
        assertTrue(tile.contains(".heightIn(min = 48.dp)"))
        assertTrue(tile.contains("text = \"No foods logged yet.\","))
    }
}
