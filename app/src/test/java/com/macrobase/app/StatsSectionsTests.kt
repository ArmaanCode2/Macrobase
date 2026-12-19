package com.macrobase.app

import com.macrobase.app.data.repository.StatisticsRepositoryImpl
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.MealGroup
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.domain.model.wholePercents
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.LoggedMealNutrients
import com.macrobase.app.domain.repository.WeightRepository
import com.macrobase.app.domain.usecase.GetCaloriesByMealUseCase
import com.macrobase.app.domain.usecase.GetStatisticsUseCase
import com.macrobase.app.domain.usecase.mealCaloriesBreakdown
import com.macrobase.app.feature.statistics.AveragesSectionUseCases
import com.macrobase.app.feature.statistics.AveragesSections
import com.macrobase.app.feature.statistics.AveragesSectionsRequest
import com.macrobase.app.feature.statistics.MacroInterval
import com.macrobase.app.feature.statistics.StatisticsViewModel
import com.macrobase.app.feature.statistics.averagesSectionsState
import com.macrobase.app.feature.statistics.mealCaloriesNote
import com.macrobase.app.feature.statistics.mealGroupLabel
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

/*
 * The four sections under the Averages view's macro split (Phase 5 group G): calories by meal,
 * other nutrients over time, most logged foods and water. Each counts the averages' days: the days
 * of the range with calories, or with the switch on only the finished ones; water every day.
 */

private val DAY1: LocalDate = LocalDate.of(2026, 11, 2)
private val DAY2: LocalDate = DAY1.plusDays(1)
private val DAY3: LocalDate = DAY1.plusDays(2)

/** One logged food as the sections read it. */
private data class Logged(
    val date: LocalDate,
    val meal: MealType = MealType.LUNCH,
    val kcal: Double = 500.0,
    val foodId: Long = 1L,
    val name: String = "Oats",
    val fiber: Double? = null,
    val sugar: Double? = null,
    val sodium: Double? = null
)

/** A diary that answers every read the averages and their sections make, from [entries]. */
private class SectionsDiary(entries: List<Logged>) : DiaryRepository {
    val entries = MutableStateFlow(entries)
    private fun inRange(from: LocalDate, to: LocalDate) =
        entries.map { list -> list.filter { !it.date.isBefore(from) && !it.date.isAfter(to) } }

    override fun observeMealNutrients(startDate: LocalDate, endDate: LocalDate): Flow<List<LoggedMealNutrients>> =
        inRange(startDate, endDate).map { list -> list.map { LoggedMealNutrients(it.date, it.meal, it.kcal, 0.0, it.sugar, it.sodium) } }

    override fun observeNutritionAggregations(startDate: LocalDate, endDate: LocalDate): Flow<List<DailyMacroAggregation>> =
        inRange(startDate, endDate).map { list ->
            list.groupBy { it.date }.map { (day, logs) -> DailyMacroAggregation(day, logs.sumOf { it.kcal }, 10.0, 10.0, 10.0) }.sortedBy { it.date }
        }

    override suspend fun getNutritionAggregations(startDate: LocalDate, endDate: LocalDate) = observeNutritionAggregations(startDate, endDate).first()
    override fun observeFirstLogDate(): Flow<LocalDate?> = flowOf(null)
    override suspend fun getDiaryForDate(date: LocalDate) = DailyNutritionSummary(date = date)
    override fun observeDiaryForDate(date: LocalDate): Flow<DailyNutritionSummary> = flowOf(DailyNutritionSummary(date = date))
    override suspend fun getEntryById(entryId: Long): DiaryEntry? = null
    override suspend fun addEntry(entry: DiaryEntry): Long = 0L
    override suspend fun addEntries(entries: List<DiaryEntry>) {}
    override suspend fun updateEntry(entry: DiaryEntry) {}
    override suspend fun deleteEntry(entryId: Long) {}
    override suspend fun getMonthlyAdherence(year: Int, month: Int): List<CalendarDaySummary> = emptyList()
    override fun observeMonthlyAdherence(year: Int, month: Int): Flow<List<CalendarDaySummary>> = flowOf(emptyList())
}

private fun meals(vararg logged: Logged) = logged.map { LoggedMealNutrients(it.date, it.meal, it.kcal, 0.0) }

/** Section 1: calories by meal. */
class CaloriesByMealTests {

    @Test
    fun anEmptyRangeListsEveryMealAtNothing() {
        val breakdown = mealCaloriesBreakdown(emptyList(), finishedDays = null)

        assertEquals(0, breakdown.countedDays)
        assertEquals(MealGroup.entries.toList(), breakdown.meals.map { it.group })
        assertTrue(breakdown.meals.all { it.averageCalories == 0.0 && it.percent == 0 })
    }

    @Test
    fun eachMealIsItsAverageACountedDayAndItsShare() {
        val breakdown = mealCaloriesBreakdown(
            meals(
                Logged(DAY1, MealType.BREAKFAST, 400.0), Logged(DAY1, MealType.DINNER, 800.0),
                Logged(DAY2, MealType.BREAKFAST, 200.0), Logged(DAY2, MealType.DINNER, 600.0)
            ),
            finishedDays = null
        )

        assertEquals(2, breakdown.countedDays)
        val byGroup = breakdown.meals.associateBy { it.group }
        assertEquals(300.0, byGroup.getValue(MealGroup.BREAKFAST).averageCalories, 1e-9)
        assertEquals(700.0, byGroup.getValue(MealGroup.DINNER).averageCalories, 1e-9)
        // A meal with no entries is listed at 0 kcal, 0%
        assertEquals(0.0, byGroup.getValue(MealGroup.LUNCH).averageCalories, 0.0)
        assertEquals(0, byGroup.getValue(MealGroup.LUNCH).percent)
        assertEquals(30, byGroup.getValue(MealGroup.BREAKFAST).percent)
        assertEquals(70, byGroup.getValue(MealGroup.DINNER).percent)
        assertEquals(1000.0, breakdown.averageTotal, 1e-9)
    }

    @Test
    fun theThreeSnacksAreOneGroup() {
        val breakdown = mealCaloriesBreakdown(
            meals(
                Logged(DAY1, MealType.AM_SNACK, 100.0), Logged(DAY1, MealType.PM_SNACK, 150.0),
                Logged(DAY1, MealType.SNACK, 250.0), Logged(DAY1, MealType.LUNCH, 500.0)
            ),
            finishedDays = null
        )

        val snacks = breakdown.meals.single { it.group == MealGroup.SNACKS }
        assertEquals(500.0, snacks.averageCalories, 1e-9)
        assertEquals(50, snacks.percent)
        assertEquals("Snacks", mealGroupLabel(MealGroup.SNACKS))
        assertEquals(listOf("Breakfast", "Lunch", "Dinner", "Snacks"), MealGroup.entries.map { mealGroupLabel(it) })
    }

    @Test
    fun aDayWithNoCaloriesDoesNotCountAndFinishedDaysCountOnlyThem() {
        val entries = meals(
            Logged(DAY1, MealType.LUNCH, 600.0),
            // Black coffee only: no calories, so not a counted day, as for the averages
            Logged(DAY2, MealType.BREAKFAST, 0.0),
            Logged(DAY3, MealType.DINNER, 900.0)
        )

        val logged = mealCaloriesBreakdown(entries, finishedDays = null)
        assertEquals(2, logged.countedDays)
        assertEquals(300.0, logged.meals.single { it.group == MealGroup.LUNCH }.averageCalories, 1e-9)

        val finished = mealCaloriesBreakdown(entries, finishedDays = setOf(DAY3, DAY2))
        assertEquals(1, finished.countedDays)
        assertEquals(0.0, finished.meals.single { it.group == MealGroup.LUNCH }.averageCalories, 0.0)
        assertEquals(900.0, finished.meals.single { it.group == MealGroup.DINNER }.averageCalories, 1e-9)
        assertEquals(100, finished.meals.single { it.group == MealGroup.DINNER }.percent)

        // Finished days marked but none with food: nothing counts
        assertEquals(0, mealCaloriesBreakdown(entries, finishedDays = emptySet()).countedDays)
    }

    @Test
    fun theSharesAlwaysAddUpToAHundred() {
        assertEquals(listOf(34, 33, 33), wholePercents(listOf(1.0, 1.0, 1.0)))
        assertEquals(listOf(0, 0, 0, 0), wholePercents(listOf(0.0, 0.0, 0.0, 0.0)))
        assertEquals(100, wholePercents(listOf(123.4, 456.7, 0.0, 78.9)).sum())
        assertEquals(listOf(100, 0), wholePercents(listOf(5.0, 0.0)))
        assertEquals("Average a day over 1 finished day", mealCaloriesNote(1, finishedDaysOnly = true))
        assertEquals("Average a day over 12 logged days", mealCaloriesNote(12, finishedDaysOnly = false))
    }

    @Test
    fun theUseCaseReadsTheRangeFromTheDiary() = runBlocking {
        val diary = SectionsDiary(listOf(Logged(DAY1, kcal = 700.0), Logged(DAY3.plusDays(5), kcal = 900.0)))

        val breakdown = GetCaloriesByMealUseCase(diary)(DAY1, DAY3, finishedDays = null).first()

        assertEquals(1, breakdown.countedDays)
        assertEquals(700.0, breakdown.averageTotal, 1e-9)
    }
}

/** The sections dim while another range's or switch's figures load, as the averages do. */
class AveragesSectionsStateTests {

    private val request = AveragesSectionsRequest(MacroInterval.DAYS_30, DAY1, DAY1.plusDays(29), finishedOnly = false, generation = 3L)
    private val sections = AveragesSections(request, null)

    @Test
    fun figuresOfAnotherRangeSwitchOrCountShowAsReloading() {
        assertFalse(averagesSectionsState(request, sections, 3L).isReloading)
        assertTrue(averagesSectionsState(request.copy(interval = MacroInterval.DAYS_7, from = DAY1.plusDays(23)), sections, 3L).isReloading)
        assertTrue(averagesSectionsState(request.copy(finishedOnly = true), sections, 3L).isReloading)
        // Data changed since: the figures stay, dimmed
        assertTrue(averagesSectionsState(request.copy(generation = 4L), sections, 4L).isReloading)
        // Nothing loaded yet: the first-load look, not dimmed figures
        assertFalse(averagesSectionsState(request, null, 3L).isReloading)
    }
}

private val SECTIONS_TODAY: LocalDate = LocalDate.of(2026, 11, 20)

private class SectionsGoals : GoalsRepository {
    private val goal = MutableStateFlow(Goal())
    override suspend fun getGoals() = goal.value
    override fun observeGoals(): Flow<Goal> = goal
    override suspend fun updateGoals(goals: Goal) { goal.value = goals }
}

private object SectionsNoWeights : WeightRepository {
    override suspend fun addWeightEntry(entry: WeightEntry) = 0L
    override suspend fun updateWeightEntry(entry: WeightEntry) {}
    override suspend fun deleteWeightEntry(entryId: Long) {}
    override suspend fun deleteWeightEntryForDate(date: LocalDate) {}
    override fun observeWeightForDate(date: LocalDate): Flow<WeightEntry?> = flowOf(null)
    override suspend fun getWeightForDate(date: LocalDate): WeightEntry? = null
    override fun observeWeightHistory(): Flow<List<WeightEntry>> = flowOf(emptyList())
    override suspend fun getWeightHistory(): List<WeightEntry> = emptyList()
    override fun observeWeightRange(startDate: LocalDate, endDate: LocalDate): Flow<List<WeightEntry>> = flowOf(emptyList())
    override suspend fun getWeightRange(startDate: LocalDate, endDate: LocalDate): List<WeightEntry> = emptyList()
}

/** The Stats ViewModel reads the sections over the Averages view's range, ending yesterday, and its switch. */
@OptIn(ExperimentalCoroutinesApi::class)
class AveragesSectionsViewModelTests {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(diary: SectionsDiary, prefs: FinishedDaysPrefs) = StatisticsViewModel(
        GetStatisticsUseCase(StatisticsRepositoryImpl(diary, SectionsGoals(), SectionsNoWeights)),
        prefs,
        MutableTestClock(SECTIONS_TODAY),
        averagesSectionUseCases = AveragesSectionUseCases(
            GetCaloriesByMealUseCase(diary)
        )
    )

    @Test
    fun theSectionsCountTheAveragesDays() = runTest {
        val yesterday = SECTIONS_TODAY.minusDays(1)
        val diary = SectionsDiary(
            listOf(
                Logged(yesterday, MealType.BREAKFAST, 400.0),
                Logged(yesterday.minusDays(1), MealType.DINNER, 800.0),
                Logged(yesterday.minusDays(2), MealType.DINNER, 600.0, foodId = 2L, name = "Rice"),
                // Today is not in the averages' range, which ends yesterday
                Logged(SECTIONS_TODAY, MealType.LUNCH, 5000.0)
            )
        )
        val prefs = FinishedDaysPrefs(days = setOf(yesterday), finishedOnly = false)
        val vm = viewModel(diary, prefs)

        val logged = withTimeout(5_000) { vm.averagesSections.first { it.sections != null && !it.isReloading } }
        val sections = logged.sections!!
        assertEquals(MacroInterval.DAYS_30, sections.request.interval)
        assertEquals(yesterday, sections.request.to)
        assertEquals(3, sections.meals!!.countedDays)
        assertEquals(600.0, sections.meals!!.averageTotal, 1e-9)

        // Finished days only: the sections count the one finished day
        prefs.finishedOnly.value = true
        val finished = withTimeout(5_000) { vm.averagesSections.first { it.sections?.request?.finishedOnly == true && !it.isReloading } }
        assertEquals(1, finished.sections!!.meals!!.countedDays)
        assertEquals(400.0, finished.sections!!.meals!!.averageTotal, 1e-9)

        // Another range, still counting the finished day only
        vm.onSelectMacroInterval(MacroInterval.DAYS_7)
        val week = withTimeout(5_000) { vm.averagesSections.first { it.sections?.request?.interval == MacroInterval.DAYS_7 && !it.isReloading } }
        assertEquals(1, week.sections!!.meals!!.countedDays)
        assertEquals(yesterday.minusDays(6), week.sections!!.request.from)
    }

    @Test
    fun withoutTheUseCasesThereAreNoSections() = runTest {
        val vm = StatisticsViewModel(
            GetStatisticsUseCase(StatisticsRepositoryImpl(SectionsDiary(emptyList()), SectionsGoals(), SectionsNoWeights)),
            FinishedDaysPrefs(),
            MutableTestClock(SECTIONS_TODAY)
        )
        assertNull(vm.averagesSections.value.sections)
    }
}

/** Where the sections sit and how they are wired. */
class AveragesSectionsSourceTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app"))
            .first { it.isDirectory }
            .resolve(path)
            .readText()
            .replace("\r\n", "\n")

    @Test
    fun theSectionsSitBelowTheMacroSplitInTheAveragesView() {
        val stats = source("feature/statistics/StatisticsScreen.kt")
        val tab = stats.substring(stats.indexOf("private fun MacroAveragesTab("))
        val split = tab.indexOf("Macro distribution (actual vs target)")
        val sections = tab.indexOf("AveragesSectionsRoute(viewModel = viewModel, uiState = uiState)")

        assertTrue(split > 0)
        assertTrue(sections > split)
        // Each section is its own composable in its own file
        listOf(
            "MealCaloriesSection.kt" to "internal fun MealCaloriesSection("
        ).forEach { (file, function) -> assertTrue(file, source("feature/statistics/$file").contains(function)) }
        assertTrue(source("core/di/DiModules.kt").contains("averagesSectionUseCases = AveragesSectionUseCases("))
    }
}
