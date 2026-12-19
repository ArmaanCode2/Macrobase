package com.macrobase.app

import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.junit.runner.RunWith
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import com.macrobase.app.feature.statistics.rememberStatsReloadDimmed
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.BroadcastFrameClock
import androidx.activity.compose.setContent
import androidx.activity.ComponentActivity
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import com.macrobase.app.feature.statistics.StatisticsUiState
import com.macrobase.app.feature.statistics.STATS_CHOICES_WAIT_MS
import com.macrobase.app.feature.statistics.PatternsUiState
import com.macrobase.app.domain.model.StatsChoice
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.MacroAveragesStatistics
import com.macrobase.app.domain.model.PatternsReport
import com.macrobase.app.domain.model.WeightStatistics
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.StatisticsRepository
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.feature.statistics.MacroInterval
import com.macrobase.app.feature.statistics.STATS_RELOAD_DIM_ALPHA
import com.macrobase.app.feature.statistics.STATS_RELOAD_DIM_DELAY_MS
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.statistics.statsReloadAlpha
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * Stats' range chips light on the tap, every view loads in one quiet look, and the views cross-fade
 * (Phase 5, step 5.5).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsLoadingTests {

    private val today = LocalDate.of(2026, 10, 9)
    private val clock = MutableTestClock(today, LocalTime.of(9, 0))

    private object Goals : GoalsRepository {
        private val goal = Goal(dailyCalorieGoal = 2000.0, carbPercentage = 50.0, proteinPercentage = 25.0, fatPercentage = 25.0)
        override suspend fun getGoals() = goal
        override fun observeGoals(): Flow<Goal> = flowOf(goal)
        override suspend fun updateGoals(goals: Goal) {}
    }

    private val days = (1L..20L).map { DailyMacroAggregation(date = today.minusDays(it), calories = 1900.0, proteinGrams = 100.0, carbsGrams = 220.0, fatGrams = 60.0) }

    /** The figures answer at once the first time; every later weight, averages and patterns read waits for [open]. */
    private class SlowReloads(private val inner: StatisticsRepository) : StatisticsRepository by inner {
        val open = MutableStateFlow(false)
        private var weightReads = 0
        private var macroReads = 0
        private var patternReads = 0

        private fun <T> held(reads: Int, flow: () -> Flow<T>): Flow<T> =
            if (reads == 1) flow() else open.filter { it }.flatMapLatest { flow() }

        override fun observeWeightStatistics(startDate: LocalDate, endDate: LocalDate): Flow<WeightStatistics> =
            held(++weightReads) { inner.observeWeightStatistics(startDate, endDate) }

        override fun observeMacroAverages(startDate: LocalDate, endDate: LocalDate): Flow<MacroAveragesStatistics> =
            held(++macroReads) { inner.observeMacroAverages(startDate, endDate) }

        override fun observeFinishedDayAverages(startDate: LocalDate, endDate: LocalDate, finishedDays: Set<LocalDate>): Flow<MacroAveragesStatistics> =
            held(++macroReads) { inner.observeFinishedDayAverages(startDate, endDate, finishedDays) }

        override fun observePatterns(startDate: LocalDate, endDate: LocalDate, finishedDays: Set<LocalDate>?): Flow<PatternsReport> =
            held(++patternReads) { inner.observePatterns(startDate, endDate, finishedDays) }
    }

    private val repository = SlowReloads(StatisticsRepositoryImpl(P2PhaseFourRankReplayTests.Diary(days), Goals, P2PhaseFourRankReplayTests.Weights(emptyList()), clock))
    private val prefs = FinishedDaysPrefs()
    private lateinit var vm: StatisticsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // Made once Main is set, as its scope takes the dispatcher Main is then
        vm = StatisticsViewModel(GetStatisticsUseCase(repository), prefs, clock)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // The chip lit only once the new range's figures had arrived
    @Test
    fun aWeightChipLightsOnTheTapWhileTheOldFiguresStayDimmed() = runTest {
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading } }

        vm.onSelectWeightInterval(WeightTimeInterval.LAST_3_MONTHS)
        val tapped = withTimeout(5_000) { vm.uiState.first { it.chosenWeightInterval == WeightTimeInterval.LAST_3_MONTHS } }

        // The old range's figures stay, dimmed; the other views' figures are not of another range
        assertEquals(WeightTimeInterval.LAST_30_DAYS, tapped.weightInterval)
        assertSame(loaded.weightSummary, tapped.weightSummary)
        assertTrue(tapped.weightReloading)
        assertFalse(tapped.consistencyReloading)
        assertFalse(tapped.macroReloading)
        assertFalse(tapped.isLoading)

        repository.open.value = true
        val arrived = withTimeout(5_000) { vm.uiState.first { it.weightInterval == WeightTimeInterval.LAST_3_MONTHS } }
        assertFalse(arrived.weightReloading)
        assertEquals(WeightTimeInterval.LAST_3_MONTHS, arrived.chosenWeightInterval)
    }

    @Test
    fun anAveragesChipLightsOnTheTapAndOnlyTheAveragesDim() = runTest {
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading } }

        vm.onSelectMacroInterval(MacroInterval.DAYS_7)
        val tapped = withTimeout(5_000) { vm.uiState.first { it.chosenMacroInterval == MacroInterval.DAYS_7 } }

        assertEquals(MacroInterval.DAYS_30, tapped.macroInterval)
        assertSame(loaded.macroStats, tapped.macroStats)
        assertTrue(tapped.macroReloading)
        assertFalse(tapped.weightReloading)
        assertFalse(tapped.consistencyReloading)

        repository.open.value = true
        val arrived = withTimeout(5_000) { vm.uiState.first { it.macroInterval == MacroInterval.DAYS_7 } }
        assertFalse(arrived.macroReloading)
        assertEquals(7, arrived.macroStats!!.loggedDaysCount)
    }

    // The Logged days / Finished days switch lights as set, and the averages of the other setting dim
    @Test
    fun theFinishedDaysSwitchLightsAsSetWhileTheAveragesReload() = runTest {
        withTimeout(5_000) { vm.uiState.first { !it.isLoading } }

        vm.onSetFinishedDaysOnly(true)
        val switched = withTimeout(5_000) { vm.uiState.first { it.chosenFinishedDaysOnly } }

        assertFalse(switched.finishedDaysOnly)
        assertTrue(switched.macroReloading)
        assertFalse(switched.consistencyReloading)
    }

    @Test
    fun patternsKeepTheirReportDimmedWhileTheOtherSettingLoads() = runTest {
        val first = withTimeout(5_000) { vm.patterns.first { !it.isLoading } }
        assertFalse(first.isReloading)
        assertFalse(first.chosenFinishedDaysOnly)

        vm.onSetFinishedDaysOnly(true)
        val switched = withTimeout(5_000) { vm.patterns.first { it.chosenFinishedDaysOnly } }

        assertTrue(switched.isReloading)
        assertFalse(switched.finishedDaysOnly)
        assertSame(first.report, switched.report)

        repository.open.value = true
        val arrived = withTimeout(5_000) { vm.patterns.first { it.finishedDaysOnly } }
        assertFalse(arrived.isReloading)
    }

    // Until the first figures arrive the chips show, lit as chosen, over the first-load look
    @Test
    fun theFirstStateIsLoadingWithTheChipsAsChosen() {
        val first = vm.uiState.value

        assertTrue(first.isLoading)
        assertEquals(WeightTimeInterval.LAST_30_DAYS, first.chosenWeightInterval)
        assertFalse(first.weightReloading || first.consistencyReloading || first.macroReloading)
    }

    // Coming back to Stats after more than 5 seconds away showed the first-load look over figures
    // it had already shown, until they were read again
    @Test
    fun comingBackAfterTheFiguresStoppedShowsThemNotTheFirstLoadLook() = runTest {
        val watching = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        val patternsWatching = launch(UnconfinedTestDispatcher(testScheduler)) { vm.patterns.collect {} }
        val loaded = withTimeout(5_000) { vm.uiState.first { !it.isLoading } }
        val report = withTimeout(5_000) { vm.patterns.first { !it.isLoading } }
        watching.cancel()
        patternsWatching.cancel()
        // Away longer than Stats is kept up to date (5 s) and its figures after it (5 s more)
        advanceTimeBy(11_000)
        runCurrent()

        // Back: the figures are read again, and this time the read is slow
        val seen = mutableListOf<StatisticsUiState>()
        val seenPatterns = mutableListOf<PatternsUiState>()
        val back = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect { seen += it } }
        val patternsBack = launch(UnconfinedTestDispatcher(testScheduler)) { vm.patterns.collect { seenPatterns += it } }
        advanceTimeBy(1_000)
        runCurrent()

        assertTrue(seen.isNotEmpty() && seenPatterns.isNotEmpty())
        assertTrue(seen.none { it.isLoading })
        assertSame(loaded.macroStats, seen.last().macroStats)
        assertTrue(seenPatterns.none { it.isLoading })
        assertSame(report.report, seenPatterns.last().report)
        back.cancel()
        patternsBack.cancel()
    }

    // A choices read that never came back left Stats blank, its views not even in the dock
    @Test
    fun aChoicesReadThatNeverAnswersOpensOnTheDefaults() = runTest {
        val stuck = object : PreferencesRepository by P2PhaseFourRankReplayTests.Prefs() {
            override suspend fun getStatsChoices(): Map<StatsChoice, String> = awaitCancellation()
        }
        val waiting = StatisticsViewModel(GetStatisticsUseCase(repository), stuck, clock)

        advanceTimeBy(STATS_CHOICES_WAIT_MS - 1)
        runCurrent()
        assertFalse(waiting.choicesRestored.value)

        advanceTimeBy(2)
        runCurrent()
        assertTrue(waiting.choicesRestored.value)
        assertEquals(0, waiting.selectedTab.value)
        assertEquals(WeightTimeInterval.LAST_30_DAYS, waiting.uiState.value.chosenWeightInterval)
    }

    // Weekdays and meals: Patterns no longer waits on the Consistency figures for its report
    @Test
    fun patternsShowTheirReportWithoutWaitingForTheWeekdayStrip() = runTest {
        val noWindow = object : StatisticsRepository by repository {
            override fun observeNutritionConsistency(startDate: LocalDate, endDate: LocalDate) =
                kotlinx.coroutines.flow.flow<com.macrobase.app.domain.model.ConsistencyStatistics> { awaitCancellation() }
        }
        val failingWindow = object : StatisticsRepository by repository {
            override fun observeNutritionConsistency(startDate: LocalDate, endDate: LocalDate) =
                kotlinx.coroutines.flow.flow<com.macrobase.app.domain.model.ConsistencyStatistics> { throw IllegalStateException("unreadable") }
        }
        repository.open.value = true
        for (statistics in listOf(noWindow, failingWindow)) {
            val patterns = StatisticsViewModel(GetStatisticsUseCase(statistics), FinishedDaysPrefs(), clock)

            val shown = withTimeout(5_000) { patterns.patterns.first { !it.isLoading } }

            assertTrue(shown.report != null)
            assertTrue(shown.weekdays.isEmpty())
        }
    }

    // ----- One look in all six views, and the views fade

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun everyViewLoadsInTheSameLookAndNeverSaysNoDataWhileLoading() {
        val stats = source("feature/statistics/StatisticsScreen.kt")
        val patterns = source("feature/statistics/PatternsTab.kt")
        val rank = source("feature/statistics/RankHistoryTab.kt")
        val calendar = source("feature/calendar/CalendarScreen.kt")

        // Weight, Consistency and Averages; then Patterns and Rank history
        assertEquals(3, Regex("""StatsFirstLoad\(\)""").findAll(stats).count())
        assertTrue(patterns.contains("state.isLoading || report == null -> StatsFirstLoad()"))
        assertTrue(rank.contains("state.isLoading -> StatsFirstLoad()"))
        assertFalse(patterns.contains("Looking for patterns"))
        assertFalse(rank.contains("Working out your rank history"))
        // The full-screen spinner that hid the chips is gone; reloads dim the old figures
        assertFalse(stats.contains("MbDelayedProgress(modifier = Modifier.fillMaxSize())"))
        for (flag in listOf("uiState.weightReloading", "uiState.consistencyReloading", "uiState.macroReloading")) {
            assertTrue(flag, stats.contains(flag))
        }
        assertTrue(patterns.contains("reloading = state.isReloading"))
        // The Calendar keeps its grid in place and dims the old month's days
        assertTrue(calendar.contains(".statsReloading(chosenMonth != null && chosenMonth != uiState.displayedYearMonth)"))
        // The chips read the choice, not the figures
        assertFalse(stats.contains("selected = uiState.weightInterval == interval"))
        assertTrue(stats.contains("selected = uiState.chosenWeightInterval == interval"))
    }

    @Test
    fun theViewsCrossFadeAroundTheUnchangedViewLines() {
        val stats = source("feature/statistics/StatisticsScreen.kt")
        val loading = source("feature/statistics/StatsLoading.kt")

        val fade = stats.indexOf("AnimatedContent(")
        assertTrue(fade >= 0)
        // The view as the ViewModel holds it, set before Stats shows: the remembered view is the first drawn
        assertTrue(stats.contains("val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()"))
        assertTrue(stats.contains("targetState = selectedTab,"))
        assertTrue(stats.contains("selectedIndex = selectedTab,"))
        assertFalse(stats.contains("targetState = uiState.selectedTab,"))
        assertTrue(stats.contains("transitionSpec = statsViewTransition(reducedMotion),"))
        // The view shown is the one the fade is drawing, so the old view fades out as itself
        assertTrue(stats.indexOf("when (tab) {") > fade)
        assertTrue(stats.contains("4 -> PatternsTabRoute(viewModel = viewModel)"))
        assertTrue(stats.contains("5 -> RankHistoryTabRoute(viewModel = viewModel)"))
        assertTrue(loading.contains("EnterTransition.None togetherWith ExitTransition.None"))
        assertTrue(loading.contains("fadeIn(tween(MbMotion.TabEnterMs, easing = MbMotion.Ease)) togetherWith"))
        assertTrue(loading.contains("fadeOut(tween(MbMotion.ExitMs, easing = MbMotion.Ease))"))
        assertFalse(loading.contains("slideIn"))
        assertFalse(loading.contains("slideOut"))
    }
}

/**
 * The dimming of old figures frame by frame. It only checked the delay's and the opacity's values;
 * now a reload is started and ended on a clock the test owns, as in [WeightLogInputFrameTests].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatsReloadDimFrameTests {

    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + clock)
    private var timeNanos = 0L

    private var reloading by mutableStateOf(false)
    private var dimmed: Boolean? = null

    @Before
    fun setUp() {
        CoroutineScope(dispatcher + clock + job).launch { recomposer.runRecomposeAndApplyChanges() }
        scheduler.runCurrent()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent(parent = recomposer) { dimmed = rememberStatsReloadDimmed(reloading) }
        frame()
    }

    @After
    fun tearDown() {
        recomposer.cancel()
        job.cancel()
        scheduler.runCurrent()
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
        timeNanos += 16_000_000L
        clock.sendFrame(timeNanos)
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
    }

    private fun after(ms: Long) {
        scheduler.advanceTimeBy(ms)
        frame()
    }

    @Test
    fun oldFiguresDimOnlyAfterTheSpinnersDelay() {
        assertEquals(false, dimmed)

        reloading = true
        frame()
        after(STATS_RELOAD_DIM_DELAY_MS - 20)
        // A quick reload changes nothing on screen
        assertEquals(false, dimmed)
        after(40)
        assertEquals(true, dimmed)
        assertEquals(STATS_RELOAD_DIM_ALPHA, statsReloadAlpha(dimmed!!), 0f)

        // The new figures: whole again on the next frame, with no wait (the effect runs on the
        // frame that composes the change, and its state is read on the one after)
        reloading = false
        frame()
        frame()
        assertEquals(false, dimmed)
        assertEquals(1f, statsReloadAlpha(dimmed!!), 0f)

        // A reload that ends inside the delay never dims
        reloading = true
        frame()
        after(STATS_RELOAD_DIM_DELAY_MS / 2)
        reloading = false
        frame()
        after(STATS_RELOAD_DIM_DELAY_MS)
        assertEquals(false, dimmed)
    }
}
