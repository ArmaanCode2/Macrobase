package com.macrobase.app

import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.repository.WeightRepository
import com.macrobase.app.domain.usecase.CancelScheduledGoalUseCase
import com.macrobase.app.domain.usecase.GetGoalsUseCase
import com.macrobase.app.domain.usecase.GetIntakeDaysUseCase
import com.macrobase.app.domain.usecase.GetWeightHistoryUseCase
import com.macrobase.app.domain.usecase.IntakeDays
import com.macrobase.app.domain.usecase.UpdateGoalsUseCase
import com.macrobase.app.feature.preferences.MaintenanceEstimate
import com.macrobase.app.feature.preferences.PreferenceField
import com.macrobase.app.feature.preferences.PreferencesViewModel
import com.macrobase.app.feature.preferences.maintenanceEstimate
import com.macrobase.app.feature.preferences.maintenanceEstimateBasis
import com.macrobase.app.feature.preferences.maintenanceEstimateTitle
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Duration
import java.time.LocalDate

private val ESTIMATE_DAY: LocalDate = LocalDate.of(2026, 12, 22)

/** [count] days with [kcal], the last of them yesterday. */
private fun daysOf(kcal: Double, count: Int = 28): Map<LocalDate, Double> = (1L..count).associate { ESTIMATE_DAY.minusDays(it) to kcal }

/** A weigh-in every other day for four weeks, moving [kgPerWeek], with a small swing. */
private fun weighInsMoving(kgPerWeek: Double, swing: Double = 0.1, from: Double = 80.0): List<WeightEntry> =
    (28L downTo 1L step 2).mapIndexed { i, ago ->
        WeightEntry(id = i + 1L, date = ESTIMATE_DAY.minusDays(ago), weightKg = from + kgPerWeek * (28 - ago) / 7.0 + if (i % 2 == 0) swing else -swing)
    }

/** Phase 6 step 13: maintenance from what was eaten and how the weight moved. */
class MaintenanceEstimateRuleTests {

    private fun estimate(calories: Map<LocalDate, Double>, weighIns: List<WeightEntry>, finished: Set<LocalDate> = emptySet()) =
        maintenanceEstimate(IntakeDays(calories, finished), weighIns, ESTIMATE_DAY)

    private fun ready(estimate: MaintenanceEstimate) = estimate as MaintenanceEstimate.Ready

    // Half a kilogram lost a week on 2,000 kcal: the body used about 550 kcal a day more
    @Test
    fun losingWeightPutsItAboveWhatWasEaten() {
        val result = ready(estimate(daysOf(2000.0), weighInsMoving(-0.5, swing = 0.0)))

        assertEquals(2550, result.kcal)
        assertEquals(28, result.days)
        assertEquals("Your estimate: about 2,550 kcal a day", maintenanceEstimateTitle(result))
        assertEquals("From 28 logged days in the last 28 and a weight change of -0.5 kg a week. An estimate, not medical advice.", maintenanceEstimateBasis(result, isImperial = false))
    }

    @Test
    fun gainingWeightPutsItBelowWhatWasEaten() {
        assertEquals(2670, ready(estimate(daysOf(3000.0), weighInsMoving(0.3, swing = 0.0))).kcal)
    }

    @Test
    fun aSteadyWeightIsNoChangeAtAll() {
        val result = ready(estimate(daysOf(2344.0), weighInsMoving(0.03, swing = 0.0)))

        assertTrue(result.pace.isSteady)
        assertEquals(2340, result.kcal)
        assertTrue(maintenanceEstimateBasis(result, isImperial = false).contains("and a steady weight."))
    }

    @Test
    fun imperialUsersReadTheSameEstimateInPounds() {
        val result = ready(estimate(daysOf(2000.0), weighInsMoving(UnitConversions.lbsToKg(-1.0), swing = 0.0)))

        assertEquals(2500, result.kcal)
        assertTrue(maintenanceEstimateBasis(result, isImperial = true).contains("a weight change of -1.0 lb a week."))
    }

    @Test
    fun itNeedsTwentyOneDaysAndSaysHowManyAreMissing() {
        val steady = weighInsMoving(0.0, swing = 0.0)
        assertEquals(MaintenanceEstimate.NeedsDays(6, finishedOnly = false), estimate(daysOf(2000.0, count = 15), steady))
        assertEquals("Log 6 more days for your own estimate", maintenanceEstimateTitle(estimate(daysOf(2000.0, count = 15), steady)))
        assertEquals("Log 1 more day for your own estimate", maintenanceEstimateTitle(estimate(daysOf(2000.0, count = 20), steady)))
        assertEquals(21, ready(estimate(daysOf(2000.0, count = 21), steady)).days)
    }

    // Today is still being eaten, and a day from five weeks ago is not in the window
    @Test
    fun onlyTheTwentyEightDaysThatHaveEndedCount() {
        val steady = weighInsMoving(0.0, swing = 0.0)
        val others = mapOf(ESTIMATE_DAY to 300.0, ESTIMATE_DAY.minusDays(29) to 9000.0, ESTIMATE_DAY.plusDays(1) to 9000.0)
        assertEquals(2000, ready(estimate(daysOf(2000.0) + others, steady)).kcal)
        assertEquals(MaintenanceEstimate.NeedsDays(1, finishedOnly = false), estimate(daysOf(2000.0, count = 20) + others, steady))
        // A day with nothing eaten is not a logged day
        assertEquals(MaintenanceEstimate.NeedsDays(1, finishedOnly = false), estimate(daysOf(2000.0, count = 20) + (ESTIMATE_DAY.minusDays(25) to 0.0), steady))
    }

    @Test
    fun onceDaysAreMarkedDoneOnlyThoseCount() {
        val steady = weighInsMoving(0.0, swing = 0.0)
        // The last three days were left half logged
        val calories = daysOf(2400.0) + (1L..3L).associate { ESTIMATE_DAY.minusDays(it) to 400.0 }
        val finished = (4L..28L).map { ESTIMATE_DAY.minusDays(it) }.toSet()

        val result = ready(estimate(calories, steady, finished))
        assertEquals(2400, result.kcal)
        assertEquals(25, result.days)
        assertTrue(maintenanceEstimateBasis(result, isImperial = false).startsWith("From 25 finished days"))

        val few = estimate(calories, steady, finished.take(5).toSet())
        assertEquals(MaintenanceEstimate.NeedsDays(16, finishedOnly = true), few)
        assertEquals("Finish 16 more days for your own estimate", maintenanceEstimateTitle(few))
        // Marks from long ago say nothing about how these days were logged
        assertEquals(28, ready(estimate(calories, steady, setOf(ESTIMATE_DAY.minusDays(60)))).days)
    }

    @Test
    fun weighInsThatOnlySwingOrAreMissingGiveNoEstimate() {
        assertEquals(MaintenanceEstimate.UnclearWeight, estimate(daysOf(2000.0), weighInsMoving(0.1, swing = 1.5)))
        assertEquals(MaintenanceEstimate.NeedsWeighIns, estimate(daysOf(2000.0), emptyList()))
        assertEquals(MaintenanceEstimate.NeedsWeighIns, estimate(daysOf(2000.0), weighInsMoving(-0.5).take(1)))
        // Weighed only today: not one of the days that have ended
        assertEquals(MaintenanceEstimate.NeedsWeighIns, estimate(daysOf(2000.0), listOf(WeightEntry(id = 1, date = ESTIMATE_DAY, weightKg = 80.0))))
    }

    // Weight flat for these four weeks after a loss in the weeks before: set against this month's
    // food, that old loss would say some 300 kcal too much
    @Test
    fun aLossFromBeforeTheseDaysIsNotSetAgainstTheirFood() {
        fun weighIn(ago: Long, kg: Double) = WeightEntry(id = ago, date = ESTIMATE_DAY.minusDays(ago), weightKg = kg)
        val before = listOf(weighIn(51, 84.0), weighIn(44, 83.3), weighIn(37, 82.6), weighIn(30, 81.9))

        assertEquals(MaintenanceEstimate.NeedsWeighIns, estimate(daysOf(2000.0), before + weighIn(16, 81.9) + weighIn(2, 81.9)))
        assertEquals("Two equal weigh-ins are not yet a steady weight", MaintenanceEstimate.NeedsWeighIns, estimate(daysOf(2000.0), listOf(weighIn(16, 81.9), weighIn(2, 81.9))))
        assertEquals("It needs 3 weigh-ins from the last 28 days, over a week or more.", maintenanceEstimateBasis(MaintenanceEstimate.NeedsWeighIns, isImperial = false))
        // Weighed daily only since three days ago, after a loss months before: still nothing about these weeks
        val since = listOf(weighIn(70, 80.0), weighIn(63, 79.3), weighIn(56, 78.6), weighIn(3, 77.8), weighIn(2, 77.8), weighIn(1, 77.8))
        assertEquals(MaintenanceEstimate.NeedsWeighIns, estimate(daysOf(2000.0), since))
        // With three, these days speak for themselves
        assertEquals(2000, ready(estimate(daysOf(2000.0), before + weighIn(23, 81.9) + weighIn(16, 81.9) + weighIn(2, 81.9))).kcal)
    }

    @Test
    fun aResultNoOneHasIsRefused() {
        assertEquals(MaintenanceEstimate.Unlikely, estimate(daysOf(900.0), weighInsMoving(0.0, swing = 0.0)))
        assertEquals(MaintenanceEstimate.Unlikely, estimate(daysOf(5000.0), weighInsMoving(-1.5, swing = 0.0)))
        assertEquals(1000, ready(estimate(daysOf(1000.0), weighInsMoving(0.0, swing = 0.0))).kcal)
        assertEquals(6000, ready(estimate(daysOf(6000.0), weighInsMoving(0.0, swing = 0.0))).kcal)
    }
}

/** Profile: the estimate fills the field and nothing else. */
@OptIn(ExperimentalCoroutinesApi::class)
class MaintenanceEstimateProfileTests {

    private class ProfilePrefs : PreferencesRepository {
        val flow = MutableStateFlow(UserPreferences())
        override suspend fun getPreferences() = flow.value
        override fun observePreferences() = flow
        override suspend fun updatePreferences(preferences: UserPreferences) { flow.value = preferences }
    }

    private class StoredGoals : GoalsRepository {
        val flow = MutableStateFlow(Goal(dailyCalorieGoal = 1900.0, maintenanceCalories = 2200.0))
        val saved = mutableListOf<Goal>()
        var cancelled = 0
        override suspend fun cancelScheduledGoal(): Boolean { cancelled++; return true }
        override suspend fun getGoals() = flow.value
        override fun observeGoals() = flow
        override suspend fun updateGoals(goals: Goal) { saved += goals }
    }

    private class LoggedDays(private val days: Map<LocalDate, Double>) : DiaryRepository {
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
        override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = flowOf(
            days.filterKeys { it in startDate..endDate }.map { (day, kcal) -> DailyMacroAggregation(day, kcal, 0.0, 0.0, 0.0) }
        )
        override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = emptyList<DailyMacroAggregation>()
    }

    private class WeighIns(entries: List<WeightEntry>) : WeightRepository {
        val rows = MutableStateFlow(entries)
        override suspend fun addWeightEntry(entry: WeightEntry) = 0L
        override suspend fun updateWeightEntry(entry: WeightEntry) {}
        override suspend fun deleteWeightEntry(entryId: Long) {}
        override suspend fun deleteWeightEntryForDate(date: LocalDate) {}
        override fun observeWeightForDate(date: LocalDate) = rows.map { list -> list.firstOrNull { it.date == date } }
        override suspend fun getWeightForDate(date: LocalDate) = rows.value.firstOrNull { it.date == date }
        override fun observeWeightHistory() = rows
        override suspend fun getWeightHistory() = rows.value
        override fun observeWeightRange(startDate: LocalDate, endDate: LocalDate) = rows.map { list -> list.filter { it.date in startDate..endDate } }
        override suspend fun getWeightRange(startDate: LocalDate, endDate: LocalDate) = rows.value
    }

    private val dispatcher = UnconfinedTestDispatcher()
    private val clock = MutableTestClock(ESTIMATE_DAY)
    private val goals = StoredGoals()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun profile(days: Map<LocalDate, Double>, weighIns: List<WeightEntry> = weighInsMoving(-0.5, swing = 0.0)): PreferencesViewModel {
        val prefs = ProfilePrefs()
        return PreferencesViewModel(
            prefs, GetGoalsUseCase(goals), UpdateGoalsUseCase(goals), CancelScheduledGoalUseCase(goals),
            GetIntakeDaysUseCase(LoggedDays(days), prefs), GetWeightHistoryUseCase(WeighIns(weighIns)), clock
        )
    }

    @Test
    fun useThisFillsTheFieldAndSavesNothing() = runTest(dispatcher) {
        val vm = profile(daysOf(2000.0))
        backgroundScope.launch { vm.maintenanceEstimate.collect { } }
        val estimate = vm.maintenanceEstimate.value as MaintenanceEstimate.Ready
        assertEquals(2550, estimate.kcal)
        assertFalse(vm.hasPendingChanges())

        vm.useMaintenanceEstimate(estimate.kcal)

        assertEquals("2550", vm.form.value.text(PreferenceField.MAINTENANCE))
        assertTrue(vm.hasPendingChanges())
        assertTrue("only Save saves", goals.saved.isEmpty())
        // The target and the strategy are the user's own
        assertEquals("1900", vm.form.value.text(PreferenceField.CALORIES))
        assertEquals(goals.flow.value.fitnessGoal, vm.form.value.selectedGoal)

        vm.save()
        assertEquals(listOf(2550.0), goals.saved.map { it.maintenanceCalories })
        assertEquals(1900.0, goals.saved.single().dailyCalorieGoal, 0.0)
    }

    // 2,700 waits for tomorrow and the estimate is the 2,550 in force: "Save to use it" has to be true
    @Test
    fun theNumberInForceTakesTheWaitingChangeAway() = runTest(dispatcher) {
        goals.flow.value = goals.flow.value.copy(
            maintenanceCalories = 2550.0, scheduledFitnessGoal = goals.flow.value.fitnessGoal,
            scheduledMaintenanceCalories = 2700.0, scheduledEffectiveDate = ESTIMATE_DAY.plusDays(1)
        )
        val vm = profile(daysOf(2000.0))
        backgroundScope.launch { vm.maintenanceEstimate.collect { } }
        assertEquals("2700", vm.form.value.text(PreferenceField.MAINTENANCE))

        vm.useMaintenanceEstimate(2550)
        vm.save()
        assertEquals(1, goals.cancelled)
        assertEquals(2550.0, goals.saved.last().maintenanceCalories, 0.0)
    }

    @Test
    fun savingSomethingElseKeepsTheWaitingChange() = runTest(dispatcher) {
        goals.flow.value = goals.flow.value.copy(
            scheduledFitnessGoal = goals.flow.value.fitnessGoal, scheduledMaintenanceCalories = 2700.0, scheduledEffectiveDate = ESTIMATE_DAY.plusDays(1)
        )
        val vm = profile(daysOf(2000.0))
        vm.onFieldChanged(PreferenceField.CALORIES, "2000")
        vm.save()
        assertEquals(0, goals.cancelled)
    }

    // Profile left open past midnight: yesterday has ended, and the 28 days move on
    @Test
    fun aNewDayWorksItOutAgain() = runTest(dispatcher) {
        val vm = profile(daysOf(2000.0, count = 20) + (ESTIMATE_DAY to 2000.0))
        backgroundScope.launch { vm.maintenanceEstimate.collect { } }
        assertEquals(MaintenanceEstimate.NeedsDays(1, finishedOnly = false), vm.maintenanceEstimate.value)

        clock.advanceBy(Duration.ofDays(1))
        vm.refreshDay()

        assertEquals(21, (vm.maintenanceEstimate.value as MaintenanceEstimate.Ready).days)
    }

    @Test
    fun nothingIsSaidBeforeTheDiaryIsRead() {
        assertNull(profile(daysOf(2000.0)).maintenanceEstimate.value)
    }
}
