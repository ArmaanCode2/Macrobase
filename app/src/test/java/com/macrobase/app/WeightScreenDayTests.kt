package com.macrobase.app

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.repository.WeightRepository
import com.macrobase.app.domain.usecase.AddWeightEntryUseCase
import com.macrobase.app.domain.usecase.DeleteWeightEntryUseCase
import com.macrobase.app.domain.usecase.GetWeightForDateUseCase
import com.macrobase.app.domain.usecase.GetWeightHistoryUseCase
import com.macrobase.app.feature.weight.WeightTimeInterval
import com.macrobase.app.feature.weight.WeightUiState
import com.macrobase.app.feature.weight.WeightViewModel
import com.macrobase.app.feature.weight.rememberWeightLogInput
import com.macrobase.app.feature.weight.weightLogPrefillKg
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/**
 * The Weight screen's figures and its day: a step of the date ribbon reads and works out no range
 * again (the whole history and its trend are worked out apart from the day), and the day on screen
 * always comes with its own weigh-in, so the log dialog never starts from the day before's
 * (audit BUG-011).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WeightScreenDayTests {

    private val today = LocalDate.of(2026, 10, 9)
    private val clock = MutableTestClock(today, LocalTime.of(9, 0))

    /** A weigh-in a week for 10 weeks up to today. */
    private val weighIns = (63L downTo 0L step 7).map { daysAgo ->
        WeightEntry(id = 70L - daysAgo, date = today.minusDays(daysAgo), weightKg = 82.0 - (63L - daysAgo) * 0.05)
    }

    /** The weigh-ins, kept in memory and changeable, counting each time the whole history is asked for. */
    private class Weights(entries: List<WeightEntry>) : WeightRepository {
        val all = MutableStateFlow(entries)
        var historyReads = 0

        override suspend fun addWeightEntry(entry: WeightEntry): Long {
            all.value = all.value.filter { it.date != entry.date } + entry
            return entry.id
        }
        override suspend fun updateWeightEntry(entry: WeightEntry) { addWeightEntry(entry) }
        override suspend fun deleteWeightEntry(entryId: Long) { all.value = all.value.filter { it.id != entryId } }
        override suspend fun deleteWeightEntryForDate(date: LocalDate) { all.value = all.value.filter { it.date != date } }
        override fun observeWeightForDate(date: LocalDate): Flow<WeightEntry?> = all.map { list -> list.firstOrNull { it.date == date } }
        override suspend fun getWeightForDate(date: LocalDate): WeightEntry? = all.value.firstOrNull { it.date == date }
        override fun observeWeightHistory(): Flow<List<WeightEntry>> {
            historyReads++
            return all
        }
        override suspend fun getWeightHistory(): List<WeightEntry> = all.value
        override fun observeWeightRange(startDate: LocalDate, endDate: LocalDate): Flow<List<WeightEntry>> =
            all.map { list -> list.filter { !it.date.isBefore(startDate) && !it.date.isAfter(endDate) } }
        override suspend fun getWeightRange(startDate: LocalDate, endDate: LocalDate): List<WeightEntry> =
            all.value.filter { !it.date.isBefore(startDate) && !it.date.isAfter(endDate) }
    }

    private fun weightScreen(weights: WeightRepository, calculationDispatcher: kotlinx.coroutines.CoroutineDispatcher? = null) = WeightViewModel(
        GetWeightHistoryUseCase(weights),
        GetWeightForDateUseCase(weights),
        AddWeightEntryUseCase(weights),
        DeleteWeightEntryUseCase(weights),
        P2PhaseFourRankReplayTests.Prefs(),
        clock,
        calculationDispatcher = calculationDispatcher
    )

    // Just after midnight the shown day was the new one while "today" was still the range's old
    // day, as the range's figures were being worked out on the calculation lane: "Edit tomorrow".
    // Worked out on a real (test) lane here, not where collected (review of 8d2c60b, items 6, 15)
    @Test
    fun theShownDayAndTodayNeverDisagreeWhileTheRangeIsWorkedOut() = runTest {
        val lane = StandardTestDispatcher(testScheduler)
        val vm = weightScreen(Weights(weighIns), calculationDispatcher = lane)
        val seen = mutableListOf<WeightUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect { seen += it } }
        withTimeout(5_000) { vm.uiState.first { it.isLoaded } }

        clock.advanceBy(Duration.ofHours(16))
        vm.refreshDay()
        val after = withTimeout(5_000) { vm.uiState.first { it.selectedDate == today.plusDays(1) && it.toDate == today.plusDays(1) } }

        assertEquals(today.plusDays(1), after.today)
        for (state in seen.filter { it.isLoaded }) {
            assertTrue("${state.selectedDate} on ${state.today}", !state.selectedDate.isAfter(state.today))
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // Every step of the ribbon read the whole weight table again and worked the trend out on the main thread
    @Test
    fun aStepOfTheDateRibbonReadsAndWorksOutNoRangeAgain() = runTest {
        val weights = Weights(weighIns)
        val vm = weightScreen(weights)
        backgroundScope.launch { vm.uiState.collect {} }
        val loaded = withTimeout(5_000) { vm.uiState.first { it.isLoaded } }

        vm.onPreviousDay()
        val stepped = withTimeout(5_000) { vm.uiState.first { it.selectedDate == today.minusDays(1) } }
        vm.onNextDay()
        withTimeout(5_000) { vm.uiState.first { it.selectedDate == today } }

        assertEquals(1, weights.historyReads)
        assertSame(loaded.summary, stepped.summary)
        assertSame(loaded.entries, stepped.entries)
    }

    @Test
    fun aChipWithTheSameDaysWorksNothingOutAndAnotherRangeDoes() = runTest {
        val weights = Weights(weighIns)
        val vm = weightScreen(weights)
        backgroundScope.launch { vm.uiState.collect {} }
        val loaded = withTimeout(5_000) { vm.uiState.first { it.isLoaded } }

        vm.onSetCustomRange(loaded.fromDate, loaded.toDate)
        val custom = withTimeout(5_000) { vm.uiState.first { it.selectedInterval == WeightTimeInterval.CUSTOM } }
        assertSame(loaded.summary, custom.summary)
        assertEquals(1, weights.historyReads)

        // Another range works its figures out from the weigh-ins already read (review of 8d2c60b, item 4)
        vm.onSelectInterval(WeightTimeInterval.ALL_TIME)
        val allTime = withTimeout(5_000) { vm.uiState.first { it.entries.size == weighIns.size } }
        assertEquals(weighIns, allTime.entries)
        assertEquals(1, weights.historyReads)
    }

    // A weigh-in logged or deleted still reaches the figures
    @Test
    fun aNewWeighInStillReachesTheTrend() = runTest {
        val weights = Weights(weighIns)
        val vm = weightScreen(weights)
        backgroundScope.launch { vm.uiState.collect {} }
        withTimeout(5_000) { vm.uiState.first { it.isLoaded } }

        vm.onPreviousDay()
        withTimeout(5_000) { vm.uiState.first { it.selectedDate == today.minusDays(1) } }
        vm.logWeight(today.minusDays(1), 70.0)
        val after = withTimeout(5_000) { vm.uiState.first { it.selectedDateWeight?.weightKg == 70.0 } }

        assertEquals(today.minusDays(1), after.selectedDate)
        assertEquals(70.0, after.summary.trend.single { it.date == today.minusDays(1) }.weightKg, 0.0)
    }

    // Shown again after midnight, the day on screen moved on: never with the day before's weigh-in
    @Test
    fun theDayAndItsOwnWeighInAlwaysArriveTogether() = runTest {
        val vm = weightScreen(Weights(weighIns))
        val seen = mutableListOf<WeightUiState>()
        backgroundScope.launch { vm.uiState.collect { seen += it } }
        val before = withTimeout(5_000) { vm.uiState.first { it.isLoaded } }
        assertEquals(weighIns.last().weightKg, weightLogPrefillKg(before)!!, 0.0)

        clock.advanceBy(Duration.ofHours(16))
        vm.refreshDay()
        val after = withTimeout(5_000) { vm.uiState.first { it.selectedDate == today.plusDays(1) } }

        assertNull(after.selectedDateWeight)
        assertNull(weightLogPrefillKg(after))
        for (state in seen.filter { it.isLoaded }) {
            val entry = state.selectedDateWeight
            assertTrue("${state.selectedDate} with $entry", entry == null || entry.date == state.selectedDate)
        }
    }

    @Test
    fun theDialogStartsOnlyFromTheDaysOwnWeighIn() {
        val yesterdays = WeightEntry(date = today.minusDays(1), weightKg = 80.0)

        assertEquals(80.0, weightLogPrefillKg(WeightUiState(selectedDate = today.minusDays(1), selectedDateWeight = yesterdays))!!, 0.0)
        assertNull(weightLogPrefillKg(WeightUiState(selectedDate = today, selectedDateWeight = yesterdays)))
        assertNull(weightLogPrefillKg(WeightUiState(selectedDate = today)))
    }
}

/**
 * The log dialog's field frame by frame (audit BUG-011): tapped just after midnight, the dialog's
 * first frame still had the day before, with its 80.0 kg, and kept that weight in the field when
 * the next frame moved to the new day. Frames come from a clock the test owns, as in
 * [RowMotionFrameTests]; nothing here is drawn, only composed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeightLogInputFrameTests {

    private val today = LocalDate.of(2026, 10, 9)
    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + clock)
    private var timeNanos = 0L

    private var state by mutableStateOf(WeightUiState())
    private var prefill: Double? = null
    private var input: MutableState<String>? = null

    @Before
    fun setUp() {
        CoroutineScope(dispatcher + clock + job).launch { recomposer.runRecomposeAndApplyChanges() }
        scheduler.runCurrent()
    }

    @After
    fun tearDown() {
        recomposer.cancel()
        job.cancel()
        scheduler.runCurrent()
    }

    private fun open() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent(parent = recomposer) {
            val (kg, text) = rememberWeightLogInput(state, isImperial = false, session = "test")
            prefill = kg
            input = text
        }
        frame()
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
        timeNanos += 16_000_000L
        clock.sendFrame(timeNanos)
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
    }

    private fun day(date: LocalDate, kg: Double?) = WeightUiState(
        selectedDate = date,
        selectedDateWeight = kg?.let { WeightEntry(date = date, weightKg = it) },
        isLoaded = true,
        today = date
    )

    @Test
    fun theFieldStartsAgainWhenTheDayMovesOnUnderTheOpenDialog() {
        // The first frame: still yesterday, with its weigh-in
        state = day(today.minusDays(1), 80.0)
        open()
        assertEquals(80.0, prefill!!, 0.0)
        assertEquals("80", input!!.value.substringBefore('.'))

        // The next frame: today, with none
        state = day(today, null)
        frame()

        assertNull(prefill)
        assertEquals("", input!!.value)
    }

    @Test
    fun whatIsTypedStaysWhileTheDayStays() {
        state = day(today, null)
        open()
        input!!.value = "81.5"
        frame()

        // The day's weigh-in read again (a new object, the same day): the typed weight stays
        state = day(today, null).copy(unitSystem = state.unitSystem)
        frame()

        assertEquals("81.5", input!!.value)
    }
}
