package com.macrobase.app

import kotlinx.coroutines.test.runCurrent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.macrobase.app.core.config.RankScoringConfig
import com.macrobase.app.data.repository.PreferencesRepositoryImpl
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.rank.LifestyleScore
import com.macrobase.app.domain.model.rank.Rank
import com.macrobase.app.domain.model.rank.RankProfile
import com.macrobase.app.domain.model.rank.RankSeason
import com.macrobase.app.domain.model.rank.RankTier
import com.macrobase.app.domain.model.rank.SeenRank
import com.macrobase.app.domain.model.rank.Tier
import com.macrobase.app.domain.model.rank.isRankUp
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.rank.NoticeRankUpUseCase
import com.macrobase.app.feature.dashboard.CaloriesSeen
import com.macrobase.app.feature.dashboard.HomeDay
import com.macrobase.app.feature.dashboard.HomeViewModel
import com.macrobase.app.feature.dashboard.reachesTarget
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import java.time.Duration
import java.time.LocalDate

/*
 * Phase 6 step 8: three small moments (a day done, the target hit, a new rank). Each is said once for
 * one real event: never for opening a screen, never again after a rotation or a restart.
 */

private val MOMENT_DAY: LocalDate = LocalDate.of(2026, 12, 22)

class SmallMomentRuleTests {

    private fun seen(eaten: Double, goal: Double = 2000.0, date: LocalDate = MOMENT_DAY) = CaloriesSeen(date, eaten, goal)

    @Test
    fun foodThatTakesTodayIntoTheZoneReachesTheTarget() {
        assertTrue(reachesTarget(seen(1500.0), seen(1800.0), MOMENT_DAY))
        assertTrue(reachesTarget(seen(0.0), seen(2100.0), MOMENT_DAY))
        // The calendar's own edges: over 85%, up to 105%
        assertFalse(reachesTarget(seen(1500.0), seen(1700.0), MOMENT_DAY))
        assertTrue(reachesTarget(seen(1700.0), seen(1701.0), MOMENT_DAY))
    }

    @Test
    fun nothingElseDoes() {
        // Opening the app on a day already on target is not a change
        assertFalse(reachesTarget(null, seen(1900.0), MOMENT_DAY))
        assertFalse(reachesTarget(seen(1800.0), seen(1900.0), MOMENT_DAY))
        // Past it, back into it from above, and out of it
        assertFalse(reachesTarget(seen(1500.0), seen(2500.0), MOMENT_DAY))
        assertFalse(reachesTarget(seen(2500.0), seen(2000.0), MOMENT_DAY))
        assertFalse(reachesTarget(seen(1900.0), seen(1000.0), MOMENT_DAY))
        // Another day, and yesterday
        val yesterday = MOMENT_DAY.minusDays(1)
        assertFalse(reachesTarget(seen(0.0, date = yesterday), seen(1900.0), MOMENT_DAY))
        assertFalse(reachesTarget(seen(1000.0, date = yesterday), seen(1900.0, date = yesterday), MOMENT_DAY))
        // The target moved, not the food; and no target at all
        assertFalse(reachesTarget(seen(1500.0, goal = 2000.0), seen(1500.0, goal = 1600.0), MOMENT_DAY))
        assertFalse(reachesTarget(seen(0.0, goal = 0.0), seen(500.0, goal = 0.0), MOMENT_DAY))
    }

    private val season = LocalDate.of(2026, 3, 1)
    private fun rank(index: Int, start: LocalDate? = season, rules: Int = 4) = SeenRank(index, start, rules)

    @Test
    fun aHigherTierOfTheSameSeasonAndRulesIsARankUp() {
        assertTrue(isRankUp(rank(3), rank(4)))
        assertTrue(isRankUp(rank(2), rank(7)))
        assertFalse(isRankUp(rank(4), rank(4)))
        assertFalse(isRankUp(rank(4), rank(3)))
    }

    @Test
    fun theFirstRankSeenANewSeasonAndNewRulesAreNot() {
        assertFalse(isRankUp(null, rank(5)))
        assertFalse(isRankUp(rank(0), rank(5, start = season.plusYears(1))))
        assertFalse(isRankUp(rank(0), rank(5, rules = 5)))
        assertFalse(isRankUp(rank(0, start = null), rank(1)))
    }

    @Test
    fun theSeenRankIsReadBackAsItWasKept() {
        for (seen in listOf(rank(7), rank(0, start = null))) assertEquals(seen, SeenRank.decode(seen.encode()))
        for (text in listOf("", "7", "7|x|4", "a|2026-03-01|4", "7|2026-03-01|")) assertNull(text, SeenRank.decode(text))
    }
}

/** Where the three are remembered, in the real preferences store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmallMomentStoreTests {

    @get:Rule
    val folder = TemporaryFolder()

    private val job = Job()
    private val clock = MutableTestClock(MOMENT_DAY)
    private lateinit var prefs: PreferencesRepository

    @Before
    fun setUp() {
        val file = File(folder.root, "user_prefs.preferences_pb")
        prefs = PreferencesRepositoryImpl(RuntimeEnvironment.getApplication(), PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }, clock)
    }

    @After
    fun tearDown() {
        job.cancel()
    }

    private fun profile(tier: RankTier, seasonStart: LocalDate = LocalDate.of(2026, 3, 1)) = RankProfile(
        currentRating = tier.tierGlobalIndex * 100, rankTier = tier, tierRR = 0, isProvisional = false, loggedDaysCount = 40,
        lifestyleScore = LifestyleScore.ZERO, recentHistory = emptyList(), season = RankSeason(1, seasonStart, seasonStart.plusYears(1))
    )

    private val low = RankTier(Rank.FAT_BEAR, Tier.II)
    private val high = RankTier(Rank.FAT_BEAR, Tier.III)

    @Test
    fun theTargetIsMarkedOnceADay() = runBlocking {
        assertTrue(prefs.markTargetReached(MOMENT_DAY))
        assertFalse(prefs.markTargetReached(MOMENT_DAY))
        assertTrue(prefs.markTargetReached(MOMENT_DAY.plusDays(1)))
    }

    @Test
    fun aRankUpIsNoticedOnceAndAfterARankLostAndWonAgain() = runBlocking {
        val notice = NoticeRankUpUseCase(prefs)
        assertNull("the first run", notice(profile(low)))
        assertEquals(high, notice(profile(high)))
        assertNull("a rotation, or the screen opened again", notice(profile(high)))
        assertNull(notice(profile(low)))
        assertEquals(high, notice(profile(high)))
        assertNull("a new season", notice(profile(high, seasonStart = LocalDate.of(2027, 3, 1))))
    }

    // After a restore the old rank can still be shown for a moment before the new diary's: neither is a rank up
    @Test
    fun aRestoreIsNoRankUpThatDayAndTheNextDayCountsAgain() = runBlocking {
        val notice = NoticeRankUpUseCase(prefs)
        notice(profile(low))

        prefs.settleMomentsAfterRestore()
        // Nor is a restored day that is on target one that was just reached
        assertFalse(prefs.markTargetReached(MOMENT_DAY))
        assertNull(notice(profile(low)))
        assertNull(notice(profile(high)))

        clock.advanceBy(Duration.ofDays(1))
        assertNull(notice(profile(high)))
        assertEquals(RankTier(Rank.entries[1], Tier.I), notice(profile(RankTier(Rank.entries[1], Tier.I))))
    }

    @Test
    fun noneOfItCountsAsASavedProfile() = runBlocking {
        prefs.markTargetReached(MOMENT_DAY)
        NoticeRankUpUseCase(prefs)(profile(low))
        prefs.settleMomentsAfterRestore()

        assertFalse(prefs.hasSavedPreferences())
    }
}

/** Home says the target was hit once, when the day on screen reaches it. */
@OptIn(ExperimentalCoroutinesApi::class)
class TargetMomentTests {

    private val dispatcher = StandardTestDispatcher()
    private val clock = MutableTestClock(MOMENT_DAY)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Marks : PreferencesRepository {
        var marked: LocalDate? = null
        override suspend fun getPreferences() = UserPreferences()
        override fun observePreferences() = flowOf(UserPreferences())
        override suspend fun updatePreferences(preferences: UserPreferences) {}
        override suspend fun markTargetReached(day: LocalDate): Boolean = (marked != day).also { marked = day }
    }

    private object EmptyDiary : DiaryRepository {
        override fun observeFirstLogDate() = flowOf(null)
        override suspend fun addEntries(entries: List<DiaryEntry>) {}
        override suspend fun addEntry(entry: DiaryEntry) = 0L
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

    private fun home(prefs: PreferencesRepository) = HomeViewModel(
        getDailyDiaryUseCase = GetDailyDiaryUseCase(EmptyDiary),
        deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(EmptyDiary),
        addFoodToBasketUseCase = AddFoodToBasketUseCase(InMemoryBasketRepository()),
        clock = clock,
        preferencesRepository = prefs
    )

    private fun day(eaten: Double, date: LocalDate = MOMENT_DAY, loaded: Boolean = true) =
        HomeDay(DailyNutritionSummary(date = date, totalCaloriesIntake = eaten, calorieGoal = 2000.0), loaded)

    private fun TestScope.said(vm: HomeViewModel, vararg days: HomeDay): Int {
        var said = 0
        val job = backgroundScope.launch { vm.targetReached.collect { said++ } }
        for (day in days) {
            vm.onDayShown(day)
            advanceUntilIdle()
            // The listener runs in the background scope, which advanceUntilIdle does not wait for
            runCurrent()
        }
        job.cancel()
        return said
    }

    @Test
    fun loggingIntoTheZoneSaysSoOnceThatDay() = runTest(dispatcher) {
        val vm = home(Marks())
        // Not loaded yet, then the day, then lunch; then a food is deleted and logged again
        assertEquals(1, said(vm, day(0.0, loaded = false), day(1200.0), day(1900.0), day(1900.0), day(1200.0), day(1900.0)))
    }

    @Test
    fun anAppOpenedOnADayAlreadyOnTargetSaysNothingThatDay() = runTest(dispatcher) {
        // Deleting a food and undoing it goes below the zone and back into it
        assertEquals(0, said(home(Marks()), day(1900.0), day(1200.0), day(1900.0)))
    }

    @Test
    fun aRestartedAppDoesNotSayItAgain() = runTest(dispatcher) {
        val marks = Marks()
        assertEquals(1, said(home(marks), day(1200.0), day(1900.0)))
        assertEquals(0, said(home(marks), day(1200.0), day(1900.0)))
    }

    // Home left on yesterday while lunch is logged to today: today is compared with today
    @Test
    fun anotherDayShownInBetweenChangesNothing() = runTest(dispatcher) {
        val yesterday = MOMENT_DAY.minusDays(1)
        assertEquals(0, said(home(Marks()), day(500.0, yesterday), day(1900.0, yesterday)))
        assertEquals(1, said(home(Marks()), day(1200.0), day(1900.0, yesterday), day(1900.0)))
    }
}

/** The screens: the event plays the moment, and reduced motion leaves out the glow only. */
class SmallMomentWiringTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun aDayDoneIsFeltOnceAndSaid() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val done = home.substring(home.indexOf("viewModel.dayMarkedDone.collect {")).substringBefore("\n        }\n")

        // The tap's own vibration, not a second one
        assertEquals(1, Regex("""haptics\.confirm\(\)""").findAll(done).count())
        assertTrue(done.contains("messages.show(DAY_DONE_MESSAGE)"))
        // The calorie bar, and the row that was tapped, which is on screen when the bar is not
        assertTrue(done.contains("if (!stillScreen) {\n                launch { glow.pulse() }\n                launch { doneGlow.pulse() }\n            }"))
        assertEquals(1, Regex("""\.mbGlow\(doneGlow, """).findAll(home).count())
    }

    // What starts each moment: without these lines nothing would ever be felt or read out
    @Test
    fun theScreensHandInWhatTheyShow() {
        assertTrue(source("feature/dashboard/HomeScreen.kt").contains("LaunchedEffect(viewModel, day) { viewModel.onDayShown(day) }"))
        val rank = source("feature/rank/RankScreen.kt")
        assertTrue(rank.contains("if (!uiState.isLoading) viewModel.onRankShown(profile)"))
        assertTrue(rank.contains("viewModel.rankUps.collect { tier ->"))
        assertTrue(source("core/designsystem/components/MbMessage.kt").contains("messages.notShown.collect { text -> view.announceForAccessibility(text) }"))
    }

    @Test
    fun noMomentTakesAnUndoAway() {
        for (path in listOf("feature/dashboard/HomeScreen.kt", "feature/rank/RankScreen.kt")) {
            assertFalse(path, source(path).contains("showUndo("))
        }
    }

    @Test
    fun aRestoreSettlesTheMomentsAfterTheGoalsAndTheProfile() {
        val restore = source("data/repository/PortabilityRepositoryImpl.kt")
        // Both ways to restore, outside what reports the goals and the profile as not saved
        assertEquals(2, Regex("""\n                }\n                settleMoments\(\)\n""").findAll(restore).count())
        assertEquals(1, Regex("""preferencesRepository\.settleMomentsAfterRestore\(\)""").findAll(restore).count())
        assertEquals(4, RankScoringConfig.RULES_VERSION)
    }
}
