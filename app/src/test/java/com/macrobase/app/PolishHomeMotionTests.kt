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
import com.macrobase.app.feature.dashboard.dayFinishedMark
import com.macrobase.app.feature.dashboard.homeChangeIsCounted
import com.macrobase.app.feature.dashboard.homeCountKey
import com.macrobase.app.feature.dashboard.homeDayOnOpen
import com.macrobase.app.feature.dashboard.homeReturnsToItsDay
import com.macrobase.app.feature.dashboard.HomePage
import com.macrobase.app.feature.dashboard.homeDayFor
import com.macrobase.app.feature.dashboard.homeDayToShow
import com.macrobase.app.feature.dashboard.RowsMoving
import com.macrobase.app.feature.dashboard.RowsStill
import com.macrobase.app.feature.dashboard.rowMotionSpecs
import com.macrobase.app.core.designsystem.components.MbMotion
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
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
import org.junit.Assert.assertNull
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

    /** Home's page as it stands: [day] on screen, the first-run card decided ([card]) or not yet (null). */
    private fun page(day: HomeDay, card: Boolean? = false, rowsAnimate: Boolean = false) =
        HomePage(HomeShown(day = day, setTargetCard = card, rowsAnimate = rowsAnimate))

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
    fun theBarShowsAtOnceOnlyWhenTheDayIsOverItsTarget() {
        assertFalse(calorieBarShowsAtOnce(1500.0, 2000.0))
        assertFalse(calorieBarShowsAtOnce(2000.0, 2000.0))
        assertTrue(calorieBarShowsAtOnce(2010.0, 2000.0))
        // Food against no target is over, as the bar's colour says
        assertTrue(calorieBarShowsAtOnce(300.0, 0.0))
        assertFalse(calorieBarShowsAtOnce(0.0, 0.0))
    }

    // ---------------------------------------------------------------------------------------
    // The frames Home's page draws: one step of the page a frame
    // ---------------------------------------------------------------------------------------

    @Test
    fun aColdStartShowsTheDayAtOnceAndItsRowsAnimateOnlyOnceTheCardIsDecided() {
        val day = loaded(today, 1450.0)
        val page = page(notLoaded(today), card = null)

        // The diary answers: the day is simply there
        assertTrue(page.step(day, today, null))
        assertEquals(HomeShown(day, setTargetCard = null, rowsAnimate = false), page.shown)
        // The card is not decided yet, so the rows stay still and no further frame is asked for
        assertFalse(page.isBehind(day, today, null))
        assertFalse(page.step(day, today, null))

        // Decided, no card: nothing moves, and only now may the rows animate
        assertTrue(page.step(day, today, false))
        assertEquals(HomeShown(day, setTargetCard = false, rowsAnimate = false), page.shown)
        assertTrue(page.step(day, today, false))
        assertEquals(HomeShown(day, setTargetCard = false, rowsAnimate = true), page.shown)
        assertFalse(page.step(day, today, false))
    }

    // A new user: the card is decided a few frames after the first, and is put in above every row
    @Test
    fun theFirstRunCardComesInWithTheRowsStillSoNoRowSlidesDown() {
        val day = loaded(today, 0.0)
        val page = page(notLoaded(today), card = null)
        page.step(day, today, null)
        assertFalse(page.shown.rowsAnimate)

        assertTrue(page.step(day, today, true))
        // The frame that puts the card in, and the frame before it, have the rows' animation off
        assertEquals(HomeShown(day, setTargetCard = true, rowsAnimate = false), page.shown)
        assertTrue(page.step(day, today, true))
        assertEquals(HomeShown(day, setTargetCard = true, rowsAnimate = true), page.shown)
        assertFalse(page.step(day, today, true))
    }

    @Test
    fun aCardDecidedBeforeTheDayLoadsNeverTurnsTheRowsOnForAnEmptyDay() {
        val empty = notLoaded(today)
        val page = page(empty, card = null)

        assertTrue(page.step(empty, today, true))
        assertEquals(HomeShown(empty, setTargetCard = true, rowsAnimate = false), page.shown)
        // Not loaded: the rows stay still however long the diary takes
        assertFalse(page.step(empty, today, true))

        val day = loaded(today, 1450.0)
        assertTrue(page.step(day, today, true))
        assertEquals(HomeShown(day, setTargetCard = true, rowsAnimate = false), page.shown)
        assertTrue(page.step(day, today, true))
        assertTrue(page.shown.rowsAnimate)
    }

    // The card leaving or coming while the rows animate is handled as a day change is
    @Test
    fun theCardChangingTurnsTheRowsOffForAFrameFirst() {
        val day = loaded(today, 1450.0)
        val page = page(day, card = true, rowsAnimate = true)

        assertTrue(page.step(day, today, false))
        assertEquals(HomeShown(day, setTargetCard = true, rowsAnimate = false), page.shown)
        assertTrue(page.step(day, today, false))
        assertEquals(HomeShown(day, setTargetCard = false, rowsAnimate = false), page.shown)
        assertTrue(page.step(day, today, false))
        assertEquals(HomeShown(day, setTargetCard = false, rowsAnimate = true), page.shown)
    }

    @Test
    fun aFoodLoggedOrDeletedOnTheDayOnScreenAnimatesItsRows() {
        val after = loaded(today, 800.0)
        val page = page(loaded(today, 500.0), rowsAnimate = true)

        assertTrue(page.step(after, today, false))
        assertEquals(HomeShown(after, setTargetCard = false, rowsAnimate = true), page.shown)
        assertFalse(page.step(after, today, false))
    }

    @Test
    fun aDayChangeTurnsTheRowsOffAFrameBeforeTheDayIsSwapped() {
        val old = loaded(today, 1450.0)
        val new = loaded(yesterday, 2100.0)
        val page = page(old, rowsAnimate = true)

        assertTrue(page.step(new, yesterday, false))
        assertEquals(HomeShown(old, setTargetCard = false, rowsAnimate = false), page.shown)
        assertTrue(page.step(new, yesterday, false))
        assertEquals(HomeShown(new, setTargetCard = false, rowsAnimate = false), page.shown)
        assertTrue(page.step(new, yesterday, false))
        assertEquals(HomeShown(new, setTargetCard = false, rowsAnimate = true), page.shown)
        assertFalse(page.step(new, yesterday, false))
    }

    // The page follows the day picked whether or not the diary has answered: it never stays on the old day's foods
    @Test
    fun whileTheDiaryIsStillAnsweringThePageShowsTheNewDayEmptyAndNotTheOldDaysFoods() {
        val old = HomeDay(DailyNutritionSummary(date = today, totalCaloriesIntake = 1450.0, calorieGoal = 1800.0), loaded = true)
        val page = page(old, rowsAnimate = true)

        // Stepped to yesterday; the diary still holds today
        assertTrue(page.step(old, yesterday, false))
        assertEquals(HomeShown(old, setTargetCard = false, rowsAnimate = false), page.shown)
        assertTrue(page.step(old, yesterday, false))
        val waiting = page.shown.day
        assertEquals(yesterday, waiting.summary.date)
        assertFalse(waiting.loaded)
        assertTrue(waiting.summary.meals.isEmpty())
        assertEquals(0.0, waiting.summary.totalCaloriesIntake, 0.0)
        assertEquals(1800.0, waiting.summary.calorieGoal, 0.0)
        assertFalse(page.shown.rowsAnimate)
        // Nothing more until the diary answers, however long it takes
        assertFalse(page.step(old, yesterday, false))

        val new = loaded(yesterday, 2100.0)
        assertTrue(page.step(new, yesterday, false))
        assertEquals(HomeShown(new, setTargetCard = false, rowsAnimate = false), page.shown)
        assertTrue(page.step(new, yesterday, false))
        assertTrue(page.shown.rowsAnimate)
    }

    @Test
    fun thePageIsOnTheDayPickedWithinTwoFramesWhateverTheDiaryHolds() {
        for (current in listOf(loaded(today, 1450.0), loaded(yesterday, 2100.0), loaded(today.plusDays(4), 10.0))) {
            val page = page(loaded(today, 1450.0), rowsAnimate = true)

            page.step(current, yesterday, false)
            page.step(current, yesterday, false)

            assertEquals(yesterday, page.shown.day.summary.date)
        }
    }

    @Test
    fun steppingBackToTheDayOnScreenBeforeItWasSwappedChangesNothing() {
        val old = loaded(today, 1450.0)
        val page = page(old, rowsAnimate = true)

        assertTrue(page.step(old, yesterday, false))
        // Back to today before the swap: the same day, and its rows animate again
        assertTrue(page.step(old, today, false))
        assertEquals(HomeShown(old, setTargetCard = false, rowsAnimate = true), page.shown)
        assertFalse(page.step(old, today, false))
    }

    @Test
    fun aDayThePageIsNotOnIsNeverShown() {
        val page = page(loaded(today, 1450.0), rowsAnimate = true)

        assertFalse(page.isBehind(loaded(yesterday, 2100.0), today, false))
        assertFalse(page.step(loaded(yesterday, 2100.0), today, false))
        assertEquals(today, page.shown.day.summary.date)
    }

    @Test
    fun noStepSwapsTheDayOrTheCardWhileTheRowsAnimate() {
        val old = loaded(today, 1450.0)
        val new = loaded(yesterday, 2100.0)
        val page = page(old, card = null, rowsAnimate = false)
        // A run of everything that can happen: the card decided, a log, a day change, the card going
        val inputs = listOf(
            Triple(old, today, null), Triple(old, today, true), Triple(old, today, true),
            Triple(loaded(today, 1600.0), today, true), Triple(loaded(today, 1600.0), yesterday, true),
            Triple(new, yesterday, true), Triple(new, yesterday, true), Triple(new, yesterday, false),
            Triple(new, yesterday, false), Triple(new, yesterday, false), Triple(new, yesterday, false)
        )

        var before = page.shown
        for ((current, picked, card) in inputs) {
            page.step(current, picked, card)
            val after = page.shown
            val swapped = before.day.summary.date != after.day.summary.date || before.setTargetCard != after.setTargetCard ||
                before.day.loaded != after.day.loaded
            if (swapped) {
                assertFalse("the frame before the swap still animates: $before", before.rowsAnimate)
                assertFalse("the swap itself animates: $after", after.rowsAnimate)
            }
            before = after
        }
        assertEquals(HomeShown(new, setTargetCard = false, rowsAnimate = true), page.shown)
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
        // The next frame moves to the diary's day as a counted change, so the numbers, the bar and the rings move from the old values
        val page = page(first)
        assertTrue(homeChangeIsCounted(first, current))
        assertTrue(page.step(current, today, false))
        assertEquals(current, page.shown.day)
    }

    @Test
    fun comingBackWithNothingChangedOnlyLetsTheRowsAnimateAgain() {
        val day = loaded(today, 500.0)
        val page = page(homeDayOnOpen(day, day, today))

        assertTrue(page.step(day, today, false))
        assertEquals(HomeShown(day, setTargetCard = false, rowsAnimate = true), page.shown)
        assertFalse(page.step(day, today, false))
    }

    // Home comes back on the picture drawn last while the diary's flow, stopped meanwhile, still holds another day
    @Test
    fun thePictureDrawnLastStaysUntilTheDiaryAnswersForItsDay() {
        val lastDrawn = loaded(today, 500.0)
        val stale = loaded(yesterday, 2100.0)

        assertSame(lastDrawn, homeDayOnOpen(lastDrawn, stale, today))
        assertSame(lastDrawn, homeDayToShow(lastDrawn, stale, today))
        val fresh = loaded(today, 800.0)
        assertSame(fresh, homeDayToShow(lastDrawn, fresh, today))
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
        assertEquals(first, homeDayFor(stale, yesterday))
        // And the real day then shows at once, rows still
        val real = loaded(yesterday, 2100.0)
        assertFalse(homeChangeIsCounted(first, real))
        val page = page(first)
        assertTrue(page.step(real, yesterday, false))
        assertEquals(HomeShown(real, setTargetCard = false, rowsAnimate = false), page.shown)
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

    // The number, the bar and the rings share one key: on another day, or once a day has loaded, all three start at
    // their value; within a loaded day all three move together. The first loaded day still fills the rings from empty
    @Test
    fun theRingsTakeTheSameKeyAsTheNumberAndTheBar() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val day = home.substring(home.indexOf("private fun CaloriesOfDay("), home.indexOf("internal fun calorieOverShare("))

        assertEquals(3, Regex("""fillIn = ringsFillIn, resetKey = countKey\)""").findAll(day).count())
        assertEquals(5, Regex("""resetKey = countKey""").findAll(day).count())
        assertTrue(home.contains("SideEffect { if (day.loaded) ringsShown.value = true }"))
        val ring = source("core/designsystem/components/MbMacroRing.kt")
        assertTrue(ring.contains("resetKey: Any? = null"))
        assertTrue(ring.contains("val sweep = remember(resetKey) { Animatable(if (reducedMotion || !fillIn) progress else 0f) }"))
        assertTrue(ring.contains("LaunchedEffect(progress, reducedMotion, resetKey) {"))
    }

    // ---------------------------------------------------------------------------------------
    // The done control before the marks are read
    // ---------------------------------------------------------------------------------------

    @Test
    fun theMarkOfADayIsUnknownUntilTheMarksAreRead() {
        assertEquals(null, dayFinishedMark(today, finishedDays = null))
        assertEquals(false, dayFinishedMark(today, finishedDays = emptySet()))
        assertEquals(true, dayFinishedMark(today, finishedDays = setOf(yesterday, today)))
        assertEquals(false, dayFinishedMark(today, finishedDays = setOf(yesterday)))
    }

    @Test
    fun theDoneControlKeepsItsPlaceAndClaimsNeitherStateWhileUnknown() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val control = home.substring(home.indexOf("private fun DoneLoggingControl(")).substringBefore("\n}\n")

        assertTrue(control.contains("private fun DoneLoggingControl(finished: Boolean?, onToggle: () -> Unit, modifier: Modifier = Modifier)"))
        // One height for the three states, and an empty first branch
        assertTrue(control.contains(".heightIn(min = 48.dp),"))
        assertTrue(control.indexOf("if (finished == null) {") in 0 until control.indexOf("} else if (finished) {"))
        assertTrue(control.indexOf("if (finished == null) {") < control.indexOf("\"Day finished\""))
    }

    @Test
    fun theRowsUseTheDesignsTimings() {
        val motion = source("feature/dashboard/HomeMotion.kt")

        assertTrue(motion.contains("tween(MbMotion.LabelMs, easing = MbMotion.Ease)"))
        assertTrue(motion.contains("tween(MbMotion.SwipeMs, easing = MbMotion.Ease)"))
        assertTrue(motion.contains("tween(MbMotion.ExitMs, easing = MbMotion.Ease)"))
        assertTrue(motion.contains("internal val RowsMoving = RowMotionSpecs(fadeIn = HomeRowFadeIn, placement = HomeRowPlacement, fadeOut = HomeRowFadeOut)"))
        assertTrue(motion.contains("tween(MbMotion.RingMs, easing = MbMotion.Ease)"))
    }

    // ---------------------------------------------------------------------------------------
    // Which specs a row gets (review D1)
    // ---------------------------------------------------------------------------------------

    // Removing animateItem for the still frames reset the list's animator (no row with a node, and nothing it
    // remembered): on the next frame every row on screen faded in, on opening, rotation and a day change.
    // The node now stays on every row at all times; only its specs change
    @Test
    fun everyRowAlwaysHasItsAnimationNode() {
        val motion = source("feature/dashboard/HomeMotion.kt")
        val rowMotion = motion.substring(motion.indexOf("internal fun LazyItemScope.homeRowMotion(")).substringBefore("\n}\n")

        assertTrue(rowMotion.contains("Modifier.animateItem(fadeInSpec = specs.fadeIn, placementSpec = specs.placement, fadeOutSpec = specs.fadeOut)"))
        assertFalse(rowMotion.contains("if (animate)"))
        // Never all three null, which would add no node at all: the placement's type has no null
        assertTrue(motion.contains("    val placement: FiniteAnimationSpec<IntOffset>,\n"))
    }

    @Test
    fun stillRowsNeitherFadeInNorFadeOutAndJumpToTheirPlace() {
        val still = rowMotionSpecs(animate = false)

        assertSame(RowsStill, still)
        assertNull(still.fadeIn)
        assertNull(still.fadeOut)
        assertEquals(snap<IntOffset>(), still.placement)
    }

    @Test
    fun movingRowsFadeInSlideAndFadeOutOnTheDesignsTimings() {
        val moving = rowMotionSpecs(animate = true)

        assertSame(RowsMoving, moving)
        assertEquals(tween<Float>(MbMotion.LabelMs, easing = MbMotion.Ease), moving.fadeIn)
        assertEquals(tween<IntOffset>(MbMotion.SwipeMs, easing = MbMotion.Ease), moving.placement)
        assertEquals(tween<Float>(MbMotion.ExitMs, easing = MbMotion.Ease), moving.fadeOut)
    }

    // A new row reads its specs in the pass it first appears in, a leaving row keeps those of its last pass:
    // the frame before the swap and the swap itself are still, and only then do the rows move again
    @Test
    fun aDayChangeIsStillOnTheFrameBeforeTheSwapAndOnTheSwapItself() {
        val old = loaded(today, 1450.0)
        val new = loaded(yesterday, 2100.0)
        val page = page(old, rowsAnimate = true)
        val frames = mutableListOf(page.shown)

        while (page.step(new, yesterday, false)) frames += page.shown

        assertEquals(listOf(today, today, yesterday, yesterday), frames.map { it.day.summary.date })
        assertEquals(listOf(RowsMoving, RowsStill, RowsStill, RowsMoving), frames.map { rowMotionSpecs(it.rowsAnimate) })
    }

    // Opening: the first frames are still (with the node), so the day that loads comes in still and nothing fades
    @Test
    fun aColdStartIsStillUntilTheDayHasLoadedAndTheCardIsDecided() {
        val day = loaded(today, 1450.0)
        val page = page(notLoaded(today), card = null)
        val frames = mutableListOf(page.shown)

        for (card in listOf(null, false, false, false)) {
            if (page.step(day, today, card)) frames += page.shown
        }

        assertEquals(listOf(RowsStill, RowsStill, RowsStill, RowsMoving), frames.map { rowMotionSpecs(it.rowsAnimate) })
        assertTrue(frames.last().day.loaded)
    }
}
