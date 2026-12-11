package com.macrobase.app

import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.feature.dashboard.HomeCountKey
import com.macrobase.app.feature.dashboard.HomeDay
import com.macrobase.app.feature.dashboard.daySlideDistance
import com.macrobase.app.feature.dashboard.daySlideSide
import com.macrobase.app.feature.dashboard.daySwipeHoldsPanel
import com.macrobase.app.feature.dashboard.daySwipePull
import com.macrobase.app.feature.dashboard.daySwipeStep
import com.macrobase.app.feature.dashboard.homeCountKey
import com.macrobase.app.feature.dashboard.homeListIsCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Polish phase 4: Home's and the Basket's rows are the one shared swipe row, and the day swipe on
 * the calories panel is seen while the finger moves: how far the panel follows, and which side a
 * new day comes in from.
 */
class PolishHomeSwipeTests {

    private val today = LocalDate.of(2026, 12, 11)

    private fun loaded(date: LocalDate) = HomeCountKey(date, loaded = true)

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    // ---------------------------------------------------------------------------------------
    // The panel follows the finger
    // ---------------------------------------------------------------------------------------

    @Test
    fun thePanelFollowsAThirdOfTheDrag() {
        assertEquals(0f, daySwipePull(0f, capPx = 96f), 0f)
        assertEquals(10f, daySwipePull(30f, capPx = 96f), 0.0001f)
        assertEquals(-20f, daySwipePull(-60f, capPx = 96f), 0.0001f)
    }

    @Test
    fun thePanelNeverGoesPastItsCapEitherWay() {
        assertEquals(96f, daySwipePull(288f, capPx = 96f), 0.0001f)
        assertEquals(96f, daySwipePull(5_000f, capPx = 96f), 0f)
        assertEquals(-96f, daySwipePull(-5_000f, capPx = 96f), 0f)
        assertEquals(0f, daySwipePull(500f, capPx = 0f), 0f)
        assertEquals(0f, daySwipePull(500f, capPx = -4f), 0f)
    }

    // The panel moves the way the finger does, and the swipe that way is the one that counts
    @Test
    fun thePanelMovesTowardsTheSideTheSwipeStepsFrom() {
        val threshold = 48f
        // Finger to the left: the panel goes left and the next day is shown
        assertTrue(daySwipePull(-60f, capPx = 96f) < 0f)
        assertEquals(1, daySwipeStep(-60f, threshold))
        // Finger to the right: the panel goes right and the day before is shown
        assertTrue(daySwipePull(60f, capPx = 96f) > 0f)
        assertEquals(-1, daySwipeStep(60f, threshold))
    }

    // ---------------------------------------------------------------------------------------
    // The side a new day comes in from
    // ---------------------------------------------------------------------------------------

    @Test
    fun aLaterDayComesInFromTheRightAndAnEarlierOneFromTheLeft() {
        assertEquals(1, daySlideSide(loaded(today), loaded(today.plusDays(1)), reducedMotion = false))
        assertEquals(-1, daySlideSide(loaded(today), loaded(today.minusDays(1)), reducedMotion = false))
        // The date picker can jump any distance; the side is still the day's
        assertEquals(1, daySlideSide(loaded(today.minusDays(40)), loaded(today), reducedMotion = false))
        assertEquals(-1, daySlideSide(loaded(today), loaded(today.minusDays(40)), reducedMotion = false))
    }

    // The swipe to the left shows the next day, which then comes in from the right: the way the finger went
    @Test
    fun aSwipedDayComesInFromTheSideTheFingerCameFrom() {
        val step = daySwipeStep(-60f, 48f)

        assertEquals(1, daySlideSide(loaded(today), loaded(today.plusDays(step.toLong())), reducedMotion = false))
    }

    @Test
    fun theSameDayDoesNotSlide() {
        assertEquals(0, daySlideSide(loaded(today), loaded(today), reducedMotion = false))
    }

    @Test
    fun theFirstDayToLoadDoesNotSlide() {
        val notLoaded = HomeCountKey(today, loaded = false)

        assertEquals(0, daySlideSide(notLoaded, loaded(today), reducedMotion = false))
        // Opened on another day from the calendar or a widget: still the first day, so it is simply there
        assertEquals(0, daySlideSide(notLoaded, loaded(today.minusDays(3)), reducedMotion = false))
    }

    // The page shows the day picked before the diary has answered for it: that empty day slides in as any day does
    @Test
    fun aDayTheDiaryIsStillAnsweringForSlidesInToo() {
        assertEquals(-1, daySlideSide(loaded(today), HomeCountKey(today.minusDays(1), loaded = false), reducedMotion = false))
        assertEquals(1, daySlideSide(loaded(today), HomeCountKey(today.plusDays(1), loaded = false), reducedMotion = false))
        assertEquals(0, daySlideSide(loaded(today), HomeCountKey(today.plusDays(1), loaded = false), reducedMotion = true))
    }

    // ---------------------------------------------------------------------------------------
    // The panel after the finger lifts
    // ---------------------------------------------------------------------------------------

    @Test
    fun aSwipeThatSteppedADayHoldsThePanelAndOneTooShortLetsItGoAtOnce() {
        assertTrue(daySwipeHoldsPanel(daySwipeStep(-60f, 48f)))
        assertTrue(daySwipeHoldsPanel(daySwipeStep(60f, 48f)))
        assertFalse(daySwipeHoldsPanel(daySwipeStep(20f, 48f)))
        assertFalse(daySwipeHoldsPanel(0))
    }

    @Test
    fun withAnimationsRemovedNothingSlides() {
        assertEquals(0, daySlideSide(loaded(today), loaded(today.plusDays(1)), reducedMotion = true))
        assertEquals(0, daySlideSide(loaded(today), loaded(today.minusDays(1)), reducedMotion = true))
    }

    @Test
    fun theSideIsReadFromTheSummarysOwnDate() {
        val from = HomeDay(DailyNutritionSummary(date = today), loaded = true)
        val to = HomeDay(DailyNutritionSummary(date = today.plusDays(1)), loaded = true)

        assertEquals(1, daySlideSide(homeCountKey(from), homeCountKey(to), reducedMotion = false))
    }

    @Test
    fun aDaySlidesAboutASixthOfItsWidth() {
        assertEquals(180, daySlideDistance(1080))
        assertEquals(0, daySlideDistance(0))
    }

    // ---------------------------------------------------------------------------------------
    // The screens
    // ---------------------------------------------------------------------------------------

    @Test
    fun homeAndTheBasketUseTheOneSharedSwipeRow() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val basket = source("feature/basket/BasketScreen.kt")
        val homeRow = home.substring(home.indexOf("fun DashboardFoodItemRow("), home.indexOf("/** A compact tracker card"))
        val basketRow = basket.substring(basket.indexOf("fun BasketItemRow("))

        for (row in listOf(homeRow, basketRow)) {
            assertTrue(row.contains("MbSwipeRow("))
            assertTrue(row.contains("revealed = isRevealed,"))
            assertTrue(row.contains("onRevealChange = onRevealChange,"))
            assertTrue(row.contains("MbSwipeAction(text = \"Delete\", fill = AppColors.DangerFill, onClick = delete)"))
            // The rows keep their look: 16 dp corners, squared on the right for as long as the row is off its place,
            // which is not the same question as "open enough for a tap to close it"
            assertTrue(row.contains("if (isMoved) RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp) else RoundedCornerShape(16.dp)"))
            assertFalse(row.contains("if (isOpen) RoundedCornerShape"))
            assertTrue(row.contains(".border(1.dp, AppColors.Edge, rowShape)"))
            // No gesture code of their own any more
            assertFalse(row.contains("detectHorizontalDragGestures"))
            assertFalse(row.contains("Animatable("))
        }
        assertTrue(homeRow.contains("actionsWidth = 140.dp,"))
        assertTrue(homeRow.contains("MbSwipeAction(text = \"Copy\", fill = AppColors.CopyFill, onClick = copy)"))
        assertTrue(basketRow.contains("actionsWidth = 80.dp,"))
        assertFalse(basketRow.contains("\"Copy\""))
        assertFalse(basket.contains("detectHorizontalDragGestures"))
    }

    @Test
    fun aTapOnAnOpenRowClosesItInsteadOfOpeningTheFood() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val basket = source("feature/basket/BasketScreen.kt")

        assertTrue(home.contains("if (isOpen) close() else onClick()"))
        assertTrue(basket.contains("if (isOpen) close()"))
    }

    // A screen reader cannot swipe: the rows' actions are in its actions menu, and they are the buttons' own callbacks
    @Test
    fun aScreenReaderIsOfferedTheRowsActionsWithTheButtonsOwnCallbacks() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val basket = source("feature/basket/BasketScreen.kt")
        val homeRow = home.substring(home.indexOf("fun DashboardFoodItemRow("), home.indexOf("/** A compact tracker card"))
        val basketRow = basket.substring(basket.indexOf("fun BasketItemRow("))

        assertTrue(homeRow.contains("accessibilityActions = listOf(MbSwipeRowAction(\"Copy\", copy), MbSwipeRowAction(\"Delete\", delete))"))
        assertTrue(basketRow.contains("accessibilityActions = listOf(MbSwipeRowAction(\"Delete\", delete))"))
        for (row in listOf(homeRow, basketRow)) {
            // On the element that carries the row's click, which is the one a screen reader focuses
            assertTrue(Regex("""\.clickable\(interactionSource = [^\n]+\{\n\s+if \(isOpen\) close\(\)[^\n]*\n\s+\}\n\s+\.swipeRowActions\(\)""").containsMatchIn(row))
            // One definition of what Delete does, for the button and for the menu
            assertEquals(1, Regex("""onDelete\(\)""").findAll(row).count())
        }
        // On Home that is still the delete that waits for its Undo
        assertTrue(home.contains("viewModel.deleteEntryWithUndo(entry.id, entry.date)"))
    }

    @Test
    fun anOpenRowClosesWhenItsListScrolls() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val basket = source("feature/basket/BasketScreen.kt")

        assertTrue(home.contains("snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->\n            if (scrolling) viewModel.setRevealedEntry(null)"))
        assertTrue(basket.contains("snapshotFlow { scrollState.isScrollInProgress }.collect { scrolling ->\n                    if (scrolling) viewModel.setRevealedItem(null)"))
    }

    @Test
    fun theDaySwipeKeepsItsDistanceItsTickAndItsRuleForThePageScroll() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val gesture = home.substring(home.indexOf(".pointerInput(viewModel, reducedMotion) {"), home.indexOf("item(key = \"day\""))

        assertTrue(home.contains("private val DaySwipeThreshold = 48.dp"))
        assertTrue(gesture.contains("val step = daySwipeStep(dragX, threshold)"))
        assertTrue(gesture.contains("if (step != 0) haptics.tick()"))
        assertTrue(gesture.contains("if (abs(dragX) > 10f) change.consume()"))
        // The panel follows by its layer and settles back in the swipe rows' time
        assertTrue(gesture.contains("daySwipePull(dragX, pullCap)"))
        assertTrue(gesture.contains(".graphicsLayer { translationX = panelPull.value }"))
        assertTrue(gesture.contains("panelPull.animateTo(0f, DaySwipeSettle)"))
        // After a swipe that stepped a day the panel is held until the list shows that day, then let go
        val end = gesture.substring(gesture.indexOf("onDragEnd = {"), gesture.indexOf("onHorizontalDrag = {"))
        assertTrue(end.contains("if (daySwipeHoldsPanel(step)) {"))
        // Both sides of the wait are snapshot state, so stepping back before the list moved lets the panel go at once
        assertTrue(end.contains("snapshotFlow { homeListIsCurrent(listDate, pickedNow) }.first { it }"))
        assertFalse(end.contains("viewModel.selectedDate.value"))
        assertTrue(end.indexOf("snapshotFlow {") < end.indexOf("panelPull.animateTo(0f, DaySwipeSettle)"))
        assertTrue(home.contains("val listDate by rememberUpdatedState(selectedDate)"))
        assertTrue(home.contains("val pickedNow by rememberUpdatedState(pickedDate)"))
        assertTrue(home.contains("private val DaySwipePullCap = 32.dp"))
        assertTrue(home.contains("private val DaySwipeSettle = tween<Float>(MbMotion.SwipeMs, easing = MbMotion.Ease)"))
        // With animations removed the panel stays put
        assertTrue(gesture.contains("if (!reducedMotion) {"))
    }

    @Test
    fun thePanelsDaySlidesOnTheSummarysOwnDateAndTheNameOnTheDayPicked() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val panel = home.substring(home.indexOf("private fun CaloriesPanel("), home.indexOf("private fun CaloriesOfDay("))
        val dayRow = home.substring(home.indexOf("item(key = \"day\""), home.indexOf("visibleMeals.forEachIndexed"))

        assertTrue(panel.contains("targetState = day,"))
        assertTrue(panel.contains("contentKey = { it.summary.date },"))
        assertTrue(panel.contains("daySlide(daySlideSide(homeCountKey(initialState), homeCountKey(targetState), reducedMotion))"))
        // The day on its way out keeps its own numbers
        assertTrue(panel.contains("CaloriesOfDay(day = shownDay, ringsFillIn = ringsFillIn)"))
        // The day's name follows the day picked at once; the panel follows the summary, a frame or two later
        assertTrue(dayRow.contains("targetState = pickedDate,"))
        assertTrue(dayRow.contains("homeDayLabel(namedDate, viewModel.today())"))
        assertTrue(home.contains("val pickedDate by viewModel.selectedDate.collectAsState()"))
        // Both carets still step a day with a tick
        assertEquals(2, Regex("""haptics\.tick\(\)""").findAll(dayRow).count())
    }

    // Every action on the page uses the day picked in the ViewModel, the day the header names; a row uses its entry's own day
    @Test
    fun everyActionOnThePageUsesTheDayPicked() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val screen = home.substring(home.indexOf("fun HomeScreen("), home.indexOf("private fun DoneLoggingControl("))

        assertTrue(screen.contains("onOpenWater = { onNavigateToWater(pickedDate.toEpochDay()) },"))
        assertTrue(screen.contains("onIconClick = { onNavigateToWeight(pickedDate.toEpochDay()) },"))
        assertTrue(screen.contains("onAction = { onLogWeight(pickedDate.toEpochDay()) },"))
        assertTrue(screen.contains("initialDate = pickedDate,"))
        assertTrue(screen.contains("onNavigateToDetail(entry.food.id, meal.type, entry.date.toEpochDay(), entry.id)"))
        // The meal's "+" and the empty tile: the ViewModel's day for a new log (null on today, BUG-040)
        assertEquals(2, Regex("""onAddFoodClick = \{ onNavigateToSearch\(meal\.type, viewModel\.dateForNewLog\(\)\?\.toEpochDay\(\)\) \}""").findAll(screen).count())
        // The list's own day is only for what belongs to the list: no action passes it on
        assertFalse(screen.contains("selectedDate.toEpochDay()"))
        // The done control shows the mark of the day the list shows; a tap while the list is behind, or before the
        // marks have been read, marks nothing
        assertTrue(screen.contains("val dayFinished = dayFinishedMark(selectedDate, finishedDays)"))
        assertTrue(screen.contains("onToggle = { if (homeListIsCurrent(selectedDate, pickedDate) && dayFinished != null) viewModel.onToggleDayFinished() },"))
        assertFalse(screen.contains("isDayFinished"))
        assertFalse(home.contains("isDayFinished"))
    }

    // The meal's (i) is drawn for the list's day too: tapped while the list is behind it opens nothing, and
    // the card keeps the day it was opened for, so an empty meal is never given another day's name
    @Test
    fun aMealsInfoButtonFollowsTheSameRuleAndItsCardKeepsItsDay() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val info = home.substring(home.indexOf("onInfoClick = {"), home.indexOf("modifier = homeRowMotion(rowsAnimate).padding(top = if (index == 0)"))

        assertTrue(info.contains("if (homeListIsCurrent(selectedDate, pickedDate)) {"))
        assertTrue(info.indexOf("if (homeListIsCurrent(selectedDate, pickedDate)) {") < info.indexOf("selectedMealForInfo = meal"))
        assertTrue(info.contains("selectedMealDay = selectedDate"))
        assertTrue(home.contains("day = selectedMealDay ?: selectedDate,"))
        assertFalse(home.contains("meal.entries.firstOrNull()?.date ?: selectedDate"))
    }

    @Test
    fun theListIsBehindOnlyWhileItShowsAnotherDayThanTheOnePicked() {
        assertTrue(homeListIsCurrent(listDate = today, pickedDate = today))
        assertFalse(homeListIsCurrent(listDate = today, pickedDate = today.plusDays(1)))
        assertFalse(homeListIsCurrent(listDate = today, pickedDate = today.minusDays(1)))
    }

    @Test
    fun theSlideUsesTheDesignsTimings() {
        val motion = source("feature/dashboard/HomeMotion.kt")
        val slide = motion.substring(motion.indexOf("internal fun daySlide("), motion.indexOf("internal fun rememberHomeShown("))

        assertEquals(2, Regex("""tween\(MbMotion\.TabEnterMs, easing = MbMotion\.Ease\)""").findAll(slide).count())
        assertEquals(2, Regex("""tween\(MbMotion\.ExitMs, easing = MbMotion\.Ease\)""").findAll(slide).count())
        assertTrue(slide.contains("EnterTransition.None"))
        assertTrue(slide.contains("ExitTransition.None"))
        assertTrue(slide.contains("side * daySlideDistance(width)"))
    }
}
