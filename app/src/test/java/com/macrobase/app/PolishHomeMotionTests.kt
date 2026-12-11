package com.macrobase.app

import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.CalendarDaySummary
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.repository.DailyMacroAggregation
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.usecase.DeleteDiaryEntryUseCase
import com.macrobase.app.domain.usecase.GetDailyDiaryUseCase
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.feature.dashboard.HomeDay
import com.macrobase.app.feature.dashboard.HomeShown
import com.macrobase.app.feature.dashboard.HomeViewModel
import com.macrobase.app.feature.dashboard.calorieBarShowsAtOnce
import com.macrobase.app.feature.dashboard.homeChangeIsCounted
import com.macrobase.app.feature.dashboard.homeCountKey
import com.macrobase.app.feature.dashboard.homeDayOnOpen
import com.macrobase.app.feature.dashboard.homeReturnsToItsDay
import com.macrobase.app.feature.dashboard.homeShownNext
import com.macrobase.app.testutil.MutableTestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Polish phase 4: Home's number, bar and rows move as its rings do. What is counted to and what
 * shows at once, the frames of a day change, and what Home draws when it comes back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PolishHomeMotionTests {

    private val testDispatcher = StandardTestDispatcher()
    private val today = LocalDate.of(2026, 12, 11)
    private val yesterday = today.minusDays(1)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun loaded(date: LocalDate, calories: Double = 0.0) =
        HomeDay(DailyNutritionSummary(date = date, totalCaloriesIntake = calories), loaded = true)

    private fun notLoaded(date: LocalDate) = HomeDay(DailyNutritionSummary(date = date), loaded = false)

    /** Every frame Home draws from [start] until nothing changes any more. */
    private fun frames(start: HomeShown, current: HomeDay, selectedDate: LocalDate): List<HomeShown> {
        val drawn = mutableListOf<HomeShown>()
        var shown = start
        repeat(10) {
            val next = homeShownNext(shown, current, selectedDate)
            if (next == shown) return drawn
            drawn += next
            shown = next
        }
        throw AssertionError("Home never settles: $drawn")
    }

    // ---------------------------------------------------------------------------------------
    // What is counted to, and what shows at once
    // ---------------------------------------------------------------------------------------

    @Test
    fun aLogOnTheDayOnScreenIsCountedTo() {
        assertTrue(homeChangeIsCounted(loaded(today, 500.0), loaded(today, 800.0)))
        assertEquals(homeCountKey(loaded(today, 500.0)), homeCountKey(loaded(today, 800.0)))
    }

    @Test
    fun theFirstDayToLoadShowsAtOnceAndNeverCountsUpFromZero() {
        assertFalse(homeChangeIsCounted(notLoaded(today), loaded(today, 1450.0)))
        assertNotEquals(homeCountKey(notLoaded(today)), homeCountKey(loaded(today, 1450.0)))
    }

    @Test
    fun anotherDayShowsAtOnceAndNeverCountsFromTheOldDaysTotal() {
        assertFalse(homeChangeIsCounted(loaded(today, 1450.0), loaded(yesterday, 2100.0)))
        assertNotEquals(homeCountKey(loaded(today, 1450.0)), homeCountKey(loaded(yesterday, 2100.0)))
    }

    @Test
    fun theKeyIsReadFromTheSameDayAsTheTotal() {
        val day = loaded(yesterday, 2100.0)

        assertEquals(day.summary.date, homeCountKey(day).date)
        assertEquals(day.loaded, homeCountKey(day).loaded)
    }

    @Test
    fun theBarShowsAtOnceOnlyWhenTheDayIsOverItsTarget() {
        assertFalse(calorieBarShowsAtOnce(1500.0, 2000.0))
        assertFalse(calorieBarShowsAtOnce(2000.0, 2000.0))
        assertTrue(calorieBarShowsAtOnce(2010.0, 2000.0))
        // Food against no target is over, as the bar's colour says
        assertTrue(calorieBarShowsAtOnce(300.0, 0.0))
        assertFalse(calorieBarShowsAtOnce(0.0, 0.0))
    }

    // ---------------------------------------------------------------------------------------
    // The frames Home draws
    // ---------------------------------------------------------------------------------------

    @Test
    fun aColdStartShowsTheDayAtOnceAndOnlyThenLetsRowsAnimate() {
        val day = loaded(today, 1450.0)

        val drawn = frames(HomeShown(notLoaded(today)), day, today)

        assertEquals(listOf(HomeShown(day, rowsAnimate = false), HomeShown(day, rowsAnimate = true)), drawn)
    }

    @Test
    fun aFoodLoggedOrDeletedOnTheDayOnScreenAnimatesItsRows() {
        val before = HomeShown(loaded(today, 500.0), rowsAnimate = true)
        val after = loaded(today, 800.0)

        assertEquals(listOf(HomeShown(after, rowsAnimate = true)), frames(before, after, today))
    }

    @Test
    fun aDayChangeTurnsTheRowsAnimationOffAFrameBeforeTheDayIsSwapped() {
        val old = loaded(today, 1450.0)
        val new = loaded(yesterday, 2100.0)

        val drawn = frames(HomeShown(old, rowsAnimate = true), new, yesterday)

        assertEquals(
            listOf(
                HomeShown(old, rowsAnimate = false),
                HomeShown(new, rowsAnimate = false),
                HomeShown(new, rowsAnimate = true)
            ),
            drawn
        )
    }

    @Test
    fun noFrameSwapsTheDayWhileItsRowsAnimate() {
        val start = HomeShown(loaded(today, 1450.0), rowsAnimate = true)
        val drawn = listOf(start) + frames(start, loaded(yesterday, 2100.0), yesterday)

        drawn.zipWithNext().forEach { (before, after) ->
            if (before.day.summary.date != after.day.summary.date) {
                assertFalse("the frame before the swap still animates", before.rowsAnimate)
                assertFalse("the swap itself animates", after.rowsAnimate)
            }
        }
    }

    @Test
    fun whileTheNewDayIsStillLoadingTheOldDayStaysWithItsRowsStill() {
        val old = loaded(today, 1450.0)

        // The day was stepped to yesterday; the diary still holds today
        val drawn = frames(HomeShown(old, rowsAnimate = true), old, yesterday)

        assertEquals(listOf(HomeShown(old, rowsAnimate = false)), drawn)
    }

    @Test
    fun steppingBackToTheDayOnScreenBeforeTheNewOneLoadedChangesNothing() {
        val old = loaded(today, 1450.0)

        val drawn = frames(HomeShown(old, rowsAnimate = false), old, today)

        assertEquals(listOf(HomeShown(old, rowsAnimate = true)), drawn)
    }

    @Test
    fun aDayTheScreenIsNotOnIsNeverShown() {
        val shown = HomeShown(loaded(today, 1450.0), rowsAnimate = true)

        assertEquals(shown, homeShownNext(shown, loaded(yesterday, 2100.0), today))
    }

    // ---------------------------------------------------------------------------------------
    // Opening Home, and coming back to it
    // ---------------------------------------------------------------------------------------

    @Test
    fun theFirstTimeHomeOpensItDrawsWhatTheDiaryHolds() {
        val current = notLoaded(today)

        assertFalse(homeReturnsToItsDay(null, today))
        assertSame(current, homeDayOnOpen(lastDrawn = null, current = current, selectedDate = today))
    }

    @Test
    fun comingBackToTheSameDayStartsFromThePictureDrawnLastSoTheChangeIsCountedIn() {
        val lastDrawn = loaded(today, 500.0)
        val current = loaded(today, 800.0)

        assertTrue(homeReturnsToItsDay(lastDrawn, today))
        val first = homeDayOnOpen(lastDrawn, current, today)
        assertSame(lastDrawn, first)
        // The next frame moves to the diary's day, as a log made on Home would
        assertEquals(listOf(HomeShown(current, rowsAnimate = true)), frames(HomeShown(first), current, today))
    }

    @Test
    fun comingBackWithNothingChangedAnimatesNothing() {
        val day = loaded(today, 500.0)

        val first = homeDayOnOpen(day, day, today)

        assertEquals(day, first)
        assertEquals(listOf(HomeShown(day, rowsAnimate = true)), frames(HomeShown(first), day, today))
    }

    @Test
    fun comingBackOnAnotherDayIsAFreshOpening() {
        val lastDrawn = loaded(today, 500.0)
        val current = loaded(yesterday, 2100.0)

        assertFalse(homeReturnsToItsDay(lastDrawn, yesterday))
        assertSame(current, homeDayOnOpen(lastDrawn, current, yesterday))
    }

    @Test
    fun aPictureFromBeforeTheDiaryLoadedIsNotComingBack() {
        assertFalse(homeReturnsToItsDay(notLoaded(today), today))
    }

    // The calendar picked another day while Home was away, and the diary's flow still holds the old one
    @Test
    fun aDayStillOnItsWayOpensEmptyAndNeverUnderAnotherDaysFoods() {
        val stale = HomeDay(DailyNutritionSummary(date = today, totalCaloriesIntake = 1450.0, calorieGoal = 1800.0), loaded = true)

        val first = homeDayOnOpen(lastDrawn = stale, current = stale, selectedDate = yesterday)

        assertEquals(yesterday, first.summary.date)
        assertFalse(first.loaded)
        assertEquals(0.0, first.summary.totalCaloriesIntake, 0.0)
        assertTrue(first.summary.meals.isEmpty())
        assertEquals(1800.0, first.summary.calorieGoal, 0.0)
        // And the real day then shows at once
        val real = loaded(yesterday, 2100.0)
        assertFalse(homeChangeIsCounted(first, real))
        assertEquals(listOf(HomeShown(real, rowsAnimate = false), HomeShown(real, rowsAnimate = true)), frames(HomeShown(first), real, yesterday))
    }

    // ---------------------------------------------------------------------------------------
    // The ViewModel's day
    // ---------------------------------------------------------------------------------------

    private class Diary : DiaryRepository {
        val days = MutableStateFlow<Map<LocalDate, DailyNutritionSummary>>(emptyMap())

        override fun observeDiaryForDate(date: LocalDate): Flow<DailyNutritionSummary> =
            flowOf(days.value[date] ?: DailyNutritionSummary(date = date))
        override suspend fun getDiaryForDate(date: LocalDate) = days.value[date] ?: DailyNutritionSummary(date = date)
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

    private fun home(diary: Diary) = HomeViewModel(
        getDailyDiaryUseCase = GetDailyDiaryUseCase(diary),
        deleteDiaryEntryUseCase = DeleteDiaryEntryUseCase(diary),
        addFoodToBasketUseCase = AddFoodToBasketUseCase(InMemoryBasketRepository()),
        clock = MutableTestClock(today)
    )

    @Test
    fun theDayStartsAsAnEmptyTodayThatHasNotLoaded() = runTest(testDispatcher) {
        val vm = home(Diary())

        assertFalse(vm.day.value.loaded)
        assertEquals(today, vm.day.value.summary.date)
        assertEquals(0.0, vm.day.value.summary.totalCaloriesIntake, 0.0)
    }

    @Test
    fun theDiarysAnswerIsLoadedAndCarriesItsOwnDate() = runTest(testDispatcher) {
        val diary = Diary()
        diary.days.value = mapOf(
            today to DailyNutritionSummary(date = today, totalCaloriesIntake = 1450.0),
            yesterday to DailyNutritionSummary(date = yesterday, totalCaloriesIntake = 2100.0)
        )
        val vm = home(diary)
        val collector = backgroundScope.launch { vm.day.collect { } }
        advanceUntilIdle()

        assertTrue(vm.day.value.loaded)
        assertEquals(1450.0, vm.day.value.summary.totalCaloriesIntake, 0.0)

        vm.onPreviousDay()
        advanceUntilIdle()

        // The date and the total arrive in one object, so a key built from it never runs ahead of the value
        assertEquals(HomeDay(DailyNutritionSummary(date = yesterday, totalCaloriesIntake = 2100.0), loaded = true), vm.day.value)
        collector.cancel()
    }

    @Test
    fun theLastPictureIsKeptForWhenHomeComesBack() {
        val vm = home(Diary())
        assertEquals(null, vm.lastDrawnDay)

        val drawn = loaded(today, 500.0)
        vm.lastDrawnDay = drawn

        assertSame(drawn, vm.lastDrawnDay)
    }

    // ---------------------------------------------------------------------------------------
    // The screen
    // ---------------------------------------------------------------------------------------

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun theHeroNumberCountsWithAKeyFromTheSameDayAsItsValue() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val panel = home.substring(home.indexOf("private fun CaloriesPanel("), home.indexOf("internal fun calorieOverShare("))

        assertTrue(panel.contains("val countKey = homeCountKey(day)"))
        assertTrue(panel.contains("value = summary.totalCaloriesIntake,"))
        assertTrue(panel.contains("resetKey = countKey,"))
        assertTrue(panel.contains("format = ::formatKcal"))
        // Never a key from the separately collected selected date, which changes a frame before the total
        assertFalse(panel.contains("selectedDate"))
    }

    @Test
    fun theBarsFillIsReadWhileLayingOutAndItsRowsKeepTheirKeys() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val bar = home.substring(home.indexOf("private fun CalorieBar(")).substringBefore("\n}\n")

        assertTrue(bar.contains("rememberGlidingFill("))
        assertTrue(bar.contains(".fractionOfWidth(fill)"))
        assertFalse(bar.contains("if (fraction > 0f)"))
        listOf(
            "item(key = \"meal-\${meal.type}\", contentType = \"mealHeader\")",
            "item(key = \"empty-\${meal.type}\", contentType = \"emptyMeal\")",
            "itemsIndexed(meal.entries, key = { _, entry -> \"entry-\${entry.id}\" }, contentType = { _, _ -> \"entry\" })",
            "item(key = \"finished\", contentType = \"finished\")",
            "item(key = \"trackers\", contentType = \"trackers\")"
        ).forEach { item -> assertTrue(item, home.contains(item)) }
        // The meal headers, the empty tile, the food rows, the done control and the trackers
        assertTrue(Regex("""homeRowMotion\(rowsAnimate\)""").findAll(home).count() >= 5)
    }

    @Test
    fun theRowsUseTheDesignsTimings() {
        val motion = source("feature/dashboard/HomeMotion.kt")

        assertTrue(motion.contains("tween(MbMotion.LabelMs, easing = MbMotion.Ease)"))
        assertTrue(motion.contains("tween(MbMotion.SwipeMs, easing = MbMotion.Ease)"))
        assertTrue(motion.contains("tween(MbMotion.ExitMs, easing = MbMotion.Ease)"))
        assertTrue(motion.contains("Modifier.animateItem(fadeInSpec = HomeRowFadeIn, placementSpec = HomeRowPlacement, fadeOutSpec = HomeRowFadeOut)"))
        assertTrue(motion.contains("tween(MbMotion.RingMs, easing = MbMotion.Ease)"))
    }
}
