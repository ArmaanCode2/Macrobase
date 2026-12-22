package com.macrobase.app

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.components.MbMotion
import com.macrobase.app.core.designsystem.components.slideSheetAway
import com.macrobase.app.core.navigation.leaveAddSheet
import com.macrobase.app.feature.dashboard.MEAL_CARD_MODE_ENTER_MS
import com.macrobase.app.feature.dashboard.MEAL_CARD_MODE_EXIT_MS
import com.macrobase.app.feature.dashboard.MealCardMode
import com.macrobase.app.feature.dashboard.MealCardModeRise
import com.macrobase.app.feature.dashboard.mealCardActionCounts
import com.macrobase.app.feature.dashboard.mealCardActionWaitIsOver
import com.macrobase.app.feature.dashboard.mealCardActionWaitMs
import com.macrobase.app.feature.dashboard.mealCardModeChange
import com.macrobase.app.feature.dashboard.mealCardRisePx
import com.macrobase.app.feature.dashboard.mealCardTapCounts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Polish step 4.8: a sheet whose button has done its job slides away instead of vanishing, the
 * meal card changes between its modes in one move, the "+" sheet opens the next screen at once,
 * and the recipe's "added to basket" is the app's shared message.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PolishSheetTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText()

    /** The body of the function that starts with [signature], up to the next line that closes it. */
    private fun String.functionBody(signature: String): String {
        val start = indexOf(signature)
        assertTrue("missing: $signature", start >= 0)
        val indent = substring(lastIndexOf('\n', start) + 1, start).takeWhile { it == ' ' }
        val end = indexOf("\n$indent}", start)
        assertTrue("no end for: $signature", end > start)
        return substring(start, end)
    }

    private fun assertInOrder(text: String, vararg parts: String) {
        var from = 0
        for (part in parts) {
            val at = text.indexOf(part, from)
            assertTrue("missing or out of order: $part", at >= 0)
            from = at + part.length
        }
    }

    // ----- Sliding a sheet away after its action

    @Test
    fun aSheetSlidesAwayThenIsDismissedThenWhatFollowsRuns() = runTest {
        val steps = mutableListOf<String>()

        slideSheetAway(hide = { steps += "hide" }, dismiss = { steps += "dismiss" }, then = { steps += "then" })

        assertEquals(listOf("hide", "dismiss", "then"), steps)
    }

    // Back or a finger on the sliding sheet stops its slide: the sheet answers hide() with a cancellation.
    // The work is already done, so the sheet still goes and its message or next screen still follows, once
    @Test
    fun aSlideCutShortStillDismissesAndWhatFollowsRunsOnce() = runTest {
        val steps = mutableListOf<String>()

        val job = launch {
            slideSheetAway(
                hide = { throw CancellationException("the slide was interrupted") },
                dismiss = { steps += "dismiss" },
                then = { steps += "then" }
            )
        }
        job.join()

        assertEquals(listOf("dismiss", "then"), steps)
    }

    // The screen left while the sheet was sliding (a rotation): the sheet is let go, and nothing is shown on a screen that is gone
    @Test
    fun aScreenThatLeftDismissesTheSheetAndRunsNothingElse() = runTest {
        val steps = mutableListOf<String>()

        val job = launch {
            slideSheetAway(
                hide = {
                    steps += "hide"
                    awaitCancellation()
                },
                dismiss = { steps += "dismiss" },
                then = { steps += "then" }
            )
        }
        runCurrent()
        job.cancelAndJoin()

        assertEquals(listOf("hide", "dismiss"), steps)
    }

    // ----- The recipe log sheet

    @Test
    fun theRecipeSheetSlidesAwayOnlyAfterItsActionWorked() {
        val recipes = source("feature/recipes/RecipesScreen.kt")
        val sheet = recipes.functionBody("private fun LogRecipeSheet(")

        // The basket add and the diary log run first; the slide starts from their own "done"
        assertInOrder(sheet, "viewModel.addRecipeToBasket(", "slideAwayThen { onAddedToBasket(recipeName) }")
        assertInOrder(
            sheet,
            // The meal and day of the tap are the ones logged and the ones the message names
            "val meal = selectedMeal",
            "val day = logDate ?: LocalDate.now()",
            "viewModel.logRecipeToDiary(",
            "mealType = meal,",
            "date = day,",
            // Food Detail's words, with today read once the log is saved
            "onComplete = { slideAwayThen { onLogged(loggedToMessage(meal, day, LocalDate.now()), day) } },",
            "onError = { message ->"
        )
        // The slide is let through the guard that keeps a swipe from closing a sheet that is working
        assertTrue(sheet.contains("confirmValueChange = { value -> value != SheetValue.Hidden || !submittedNow || closing }"))
        assertTrue(sheet.contains("slideSheetAway(hide = { sheetState.hide() }, dismiss = onDismiss, then = then)"))
        // Both buttons keep their one-action guard (BUG-011)
        assertEquals(2, Regex("""if \(submitted \|\| qty == null\) return@MbButton""").findAll(sheet).count())
        assertEquals(2, Regex("""enabled = !submitted && servings != null""").findAll(sheet).count())
    }

    // Removing the sheet from the caller is what made it vanish in one frame
    @Test
    fun theRecipeScreenLeavesClosingTheSheetToTheSheet() {
        val screen = source("feature/recipes/RecipesScreen.kt").functionBody("fun RecipesScreen(")

        assertEquals(1, Regex("""recipeToLog = null""").findAll(screen).count())
        assertTrue(screen.contains("onDismiss = { recipeToLog = null },"))
        // Logged: the message and the tick, then Home, as Food Detail's Log
        assertInOrder(screen, "onLogged = { message, day ->", "messages.show(message)", "haptics.confirm()", "onLogSuccess(day)")
    }

    @Test
    fun addedToBasketIsTheSharedMessageNotASnackbar() {
        val recipes = source("feature/recipes/RecipesScreen.kt")

        assertFalse(recipes.contains("Snackbar"))
        assertTrue(recipes.contains("val messages = LocalMbMessages.current"))
        // With "View" and the tick, as Food Detail's "Add to basket"
        assertInOrder(
            recipes,
            "onAddedToBasket = { recipeName ->",
            "messages.show(\"\$recipeName added to basket\", \"View\", onOpenBasket)",
            "haptics.confirm()"
        )
    }

    // ----- The meal card

    @Test
    fun theMealCardStartsItsWorkBeforeTheSlideAndActsOnce() {
        val card = source("feature/dashboard/MealCardDialog.kt")
        val act = card.functionBody("fun actThenSlideAway(")

        assertInOrder(
            act,
            "if (closing) return",
            "if (!mealCardActionCounts(shown, target = mode, settled = modeChange.currentState)) return",
            "if (!mealCardActionWaitIsOver(modeChangedAtMs, nowMs = uptimeMs(), waitMs = actionWaitMs)) return",
            "closing = true",
            "action()",
            "slideSheetAway(hide = { sheetState.hide() }, dismiss = onDismiss)"
        )
        assertTrue(card.contains("onClick = { actThenSlideAway(shown, onCopy) },"))
        assertTrue(card.contains("onClick = { actThenSlideAway(shown) { onMove(moveToDate, moveToMeal) } },"))
        assertTrue(card.contains("onClick = { actThenSlideAway(shown, onDelete) },"))
        // The move picker and the delete check still hold against a stray swipe; only the slide after an action passes
        assertTrue(card.contains("confirmValueChange = { value -> value != SheetValue.Hidden || currentMode == MealCardMode.INFO || closing }"))
    }

    @Test
    fun homeLeavesClosingTheMealCardToTheCard() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val call = home.substring(home.indexOf("MealCardDialog("), home.indexOf("if (showDailySummary)"))

        assertEquals(1, Regex("""selectedMealForInfo = null""").findAll(call).count())
        assertTrue(call.contains("onDismiss = { selectedMealForInfo = null },"))
        // Each starts its work and says what it did once that is saved (PolishActionMessagesTests)
        assertTrue(call.contains("onCopy = { viewModel.copyMeal(meal) { announce(HomeDone.MealCopied(meal.type)) } },"))
        assertTrue(call.contains("onMove = { date, mealType ->"))
        assertTrue(call.contains("viewModel.moveMeal(meal, date, mealType) { announce(HomeDone.MealMoved(meal.type, fromDay, mealType, date, viewModel.today())) }"))
        // The delete is felt now and waits for its Undo, whose message says what was deleted (PolishHomeDeleteUndoTests)
        assertTrue(call.contains("viewModel.deleteMealWithUndo(meal, selectedMealDay ?: selectedDate)"))
    }

    // The numbers themselves: the new mode arrives in 220 ms after rising 10 dp, the old one leaves in 140 ms
    @Test
    fun theMealCardsModeChangeTakes220MsInAnd140MsOutWithA10DpRise() {
        assertEquals(220, MEAL_CARD_MODE_ENTER_MS)
        assertEquals(140, MEAL_CARD_MODE_EXIT_MS)
        assertEquals(10.dp, MealCardModeRise)

        val change = mealCardModeChange(reducedMotion = false, risePx = 30)
        assertEquals(fadeOut(tween(140, easing = MbMotion.Ease)), change.initialContentExit)
        // The rise it is built with, and that the rise is a slide over the same 220 ms
        assertEquals(30, mealCardRisePx(reducedMotion = false, risePx = 30))
        val build = source("feature/dashboard/MealCardDialog.kt").functionBody("internal fun mealCardModeChange(")
        assertTrue(build.contains("val rise = mealCardRisePx(reducedMotion, risePx)"))
        assertTrue(build.contains("fadeIn + slideInVertically(tween(MEAL_CARD_MODE_ENTER_MS, easing = MbMotion.Ease)) { rise }"))
        assertTrue(source("feature/dashboard/MealCardDialog.kt").contains("val risePx = with(LocalDensity.current) { MealCardModeRise.roundToPx() }"))
    }

    @Test
    fun withAnimationsRemovedTheMealCardsModesOnlyFade() {
        assertEquals(0, mealCardRisePx(reducedMotion = true, risePx = 30))

        val change = mealCardModeChange(reducedMotion = true, risePx = 30)
        // Exactly the fade, with no slide added to it
        assertEquals(fadeIn(tween(220, easing = MbMotion.Ease)), change.targetContentEnter)
        assertEquals(fadeOut(tween(140, easing = MbMotion.Ease)), change.initialContentExit)
    }

    // A spring would let the sheet's height run on past the tap; a tween on the app's curve ends with the fade
    @Test
    fun theMealCardsHeightFollowsOnATweenNotASpring() {
        val size = mealCardModeChange(reducedMotion = false, risePx = 30).sizeTransform!!
        val spec = size.createAnimationSpec(IntSize(300, 200), IntSize(300, 420))

        assertFalse(size.clip)
        assertFalse(spec is SpringSpec<*>)
        assertTrue(spec is TweenSpec<*>)
        assertEquals(220, (spec as TweenSpec<IntSize>).durationMillis)
        assertEquals(MbMotion.Ease, spec.easing)
    }

    @Test
    fun theMealCardAnimatesItsContentAndItsButtonsByTheModeEachIsShowing() {
        val card = source("feature/dashboard/MealCardDialog.kt")

        // One change drives both, so "finished changing" means the same thing for the content and the buttons
        assertTrue(card.contains("val modeChange = updateTransition(targetState = mode, label = \"mealCardMode\")"))
        assertEquals(2, Regex("""modeChange\.AnimatedContent\(""").findAll(card).count())
        assertEquals(2, Regex("""transitionSpec = \{ mealCardModeChange\(reducedMotion, risePx\) \}""").findAll(card).count())
        assertEquals(2, Regex("""when \(shown\) \{""").findAll(card).count())
        assertTrue(card.contains("val reducedMotion = rememberReducedMotion()"))
    }

    // The old mode's buttons stay under a finger for their 140 ms fade: Delete after Cancel, Copy after Move
    @Test
    fun aTapOnAModeThatIsOnItsWayOutDoesNothing() {
        assertTrue(mealCardTapCounts(shown = MealCardMode.INFO, target = MealCardMode.INFO))
        assertFalse(mealCardTapCounts(shown = MealCardMode.DELETE, target = MealCardMode.INFO))
        assertFalse(mealCardTapCounts(shown = MealCardMode.INFO, target = MealCardMode.MOVE))
        assertFalse(mealCardTapCounts(shown = MealCardMode.MOVE, target = MealCardMode.DELETE))

        // The old Danger "Delete" after Cancel, and the old "Copy" after Move, wherever the change has got to
        for (settled in MealCardMode.entries) {
            assertFalse(mealCardActionCounts(shown = MealCardMode.DELETE, target = MealCardMode.INFO, settled = settled))
            assertFalse(mealCardActionCounts(shown = MealCardMode.INFO, target = MealCardMode.MOVE, settled = settled))
        }
    }

    // The trash icon sits where the "Delete" check lands, so a double tap on it reaches the check before it has been seen
    @Test
    fun deleteCopyAndSaveActOnlyOnceTheCardHasFinishedChangingToTheirMode() {
        // Still changing from the totals to the delete check: the second tap of a double tap
        assertFalse(mealCardActionCounts(shown = MealCardMode.DELETE, target = MealCardMode.DELETE, settled = MealCardMode.INFO))
        // The check is there: Delete deletes
        assertTrue(mealCardActionCounts(shown = MealCardMode.DELETE, target = MealCardMode.DELETE, settled = MealCardMode.DELETE))
        // "Cancel" sits where "Copy" lands
        assertFalse(mealCardActionCounts(shown = MealCardMode.INFO, target = MealCardMode.INFO, settled = MealCardMode.DELETE))
        assertFalse(mealCardActionCounts(shown = MealCardMode.MOVE, target = MealCardMode.MOVE, settled = MealCardMode.INFO))
        // A card that has just opened is not changing: Copy works at once
        assertTrue(mealCardActionCounts(shown = MealCardMode.INFO, target = MealCardMode.INFO, settled = MealCardMode.INFO))
        assertTrue(mealCardActionCounts(shown = MealCardMode.MOVE, target = MealCardMode.MOVE, settled = MealCardMode.MOVE))
    }

    // ----- The wait after a mode change (review C1)

    // Android's double tap window is 300 ms: the wait is longer, and never under 400 ms
    @Test
    fun copySaveAndDeleteWaitLongerThanADoubleTapAfterAModeChange() {
        assertEquals(400L, mealCardActionWaitMs(doubleTapTimeoutMs = 300L))
        assertEquals(400L, mealCardActionWaitMs(doubleTapTimeoutMs = 120L))
        assertEquals(600L, mealCardActionWaitMs(doubleTapTimeoutMs = 500L))
    }

    // The second tap of a slow double tap on the trash icon, 280 ms after the first, lands on "Delete"
    @Test
    fun aTapJustAfterTheModeChangedIsIgnored() {
        assertFalse(mealCardActionWaitIsOver(changedAtMs = 10_000L, nowMs = 10_000L, waitMs = 400L))
        assertFalse(mealCardActionWaitIsOver(changedAtMs = 10_000L, nowMs = 10_280L, waitMs = 400L))
        assertFalse(mealCardActionWaitIsOver(changedAtMs = 10_000L, nowMs = 10_399L, waitMs = 400L))
    }

    // Never dead: from the end of the wait on, every tap acts
    @Test
    fun onceTheWaitIsOverTheButtonsAlwaysAct() {
        assertTrue(mealCardActionWaitIsOver(changedAtMs = 10_000L, nowMs = 10_400L, waitMs = 400L))
        assertTrue(mealCardActionWaitIsOver(changedAtMs = 10_000L, nowMs = 60_000L, waitMs = 400L))
        // A card that has not changed mode since it opened: Copy works at once
        assertTrue(mealCardActionWaitIsOver(changedAtMs = null, nowMs = 0L, waitMs = 400L))
    }

    // With animations off the change has settled in one frame; the wait still holds
    @Test
    fun withAnimationsOffTheChangeHasSettledButTheWaitStillHolds() {
        val settledAtOnce = mealCardActionCounts(shown = MealCardMode.DELETE, target = MealCardMode.DELETE, settled = MealCardMode.DELETE)
        val waited = mealCardActionWaitIsOver(changedAtMs = 10_000L, nowMs = 10_016L, waitMs = 400L)

        assertTrue(settledAtOnce)
        assertFalse(settledAtOnce && waited)
    }

    // Delete, then Cancel, then Delete again: the wait counts from the last change, not the first
    @Test
    fun aSecondModeChangeStartsTheWaitAgain() {
        val firstChange = 10_000L
        val secondChange = 11_000L

        assertTrue(mealCardActionWaitIsOver(changedAtMs = firstChange, nowMs = 11_100L, waitMs = 400L))
        assertFalse(mealCardActionWaitIsOver(changedAtMs = secondChange, nowMs = 11_100L, waitMs = 400L))
        assertTrue(mealCardActionWaitIsOver(changedAtMs = secondChange, nowMs = 11_400L, waitMs = 400L))
    }

    // Every change of mode stamps the time; the card opening does not, and the wait is the system's double tap time
    @Test
    fun everyModeChangeStartsTheWait() {
        val card = source("feature/dashboard/MealCardDialog.kt")

        assertTrue(card.contains("var modeChangedAtMs by remember(meal.type, day) { mutableStateOf<Long?>(null) }"))
        assertTrue(card.contains("val actionWaitMs = mealCardActionWaitMs(LocalViewConfiguration.current.doubleTapTimeoutMillis)"))
        assertTrue(card.contains("uptimeMs: () -> Long = SystemClock::uptimeMillis"))
        val change = card.functionBody("fun changeMode(")
        assertTrue(change.contains("mode = to"))
        assertTrue(change.contains("modeChangedAtMs = uptimeMs()"))
        // Nothing else sets the mode
        assertFalse(Regex("""\bmode = MealCardMode""").containsMatchIn(card))
        assertEquals(3, Regex("""changeMode\(MealCardMode\.""").findAll(card).count())
    }

    // Every tap inside the two animated parts says which mode it was drawn for; none acts on its own
    @Test
    fun everyButtonOfTheMealCardSaysWhichModeItIsFrom() {
        val card = source("feature/dashboard/MealCardDialog.kt")
        val animated = card.substring(card.indexOf("modeChange.AnimatedContent("), card.indexOf("private val SheetNoteStyle"))

        val clicks = Regex("""(?:onClick|onMealSelected|onDateSelected) = \{[^\n]*""").findAll(animated).map { it.value }.toList()
        assertEquals(9, clicks.size)
        for (click in clicks) {
            assertTrue(click, click.contains("onTap(shown)") || click.contains("actThenSlideAway(shown"))
        }
        assertEquals(2, Regex("""onTap\(shown\) \{ backToTotals\(\) \}""").findAll(animated).count())
        // The tap check reads the mode the card is in now, and nothing acts while the sheet slides away
        assertTrue(card.functionBody("fun onTap(").contains("if (closing || !mealCardTapCounts(shown, mode)) return"))
    }

    // ----- The "+" sheet

    // The one-tap guard is the first statement of the tap handler (BUG-023): nothing runs before it
    @Test
    fun theAddSheetsTapHandlerStartsWithItsOneTapGuard() {
        val sheet = source("core/navigation/AddFoodSheet.kt")

        assertTrue(
            Regex("""fun go\(afterSheet: Boolean = false, onDone: \(\) -> Unit = \{\}, action: \(onDone: \(\) -> Unit\) -> Unit\) \{\r?\n\s*if \(!firstTap\.claim\(\)\) return\r?\n""")
                .containsMatchIn(sheet)
        )
        // Then the saved "open" flag goes false, and the rest is leaveAddSheet, which the tests below run
        assertInOrder(
            sheet.functionBody("fun go(afterSheet: Boolean = false, onDone: () -> Unit = {}, action: (onDone: () -> Unit) -> Unit) {"),
            "if (!firstTap.claim()) return",
            "onLeaving()",
            "scope.leaveAddSheet(afterSheet, hide = { sheetState.hide() }, dismiss = onDismiss, onDone = onDone, action = action)"
        )
        // Only one place takes a tap, and only one place ends the slide
        assertEquals(1, Regex("""firstTap\.claim\(\)""").findAll(sheet).count())
        assertEquals(1, Regex("""invokeOnCompletion""").findAll(sheet).count())
    }

    /**
     * What one tap of the "+" sheet did, in order, for a slide that ends as [hide] does. The action's
     * work is done at once and then calls what it was handed ("onDone", the copy's basket).
     */
    private fun addSheetSteps(scope: CoroutineScope, afterSheet: Boolean, hide: suspend (MutableList<String>) -> Unit): MutableList<String> {
        val steps = mutableListOf<String>()
        scope.leaveAddSheet(
            afterSheet = afterSheet,
            hide = { hide(steps) },
            dismiss = { steps += "dismiss" },
            onDone = { steps += "onDone" },
            action = { onDone ->
                steps += "action"
                onDone()
            }
        )
        return steps
    }

    @Test
    fun aScreenRowOpensItsScreenBeforeTheSheetSlidesAway() = runTest {
        val steps = addSheetSteps(this, afterSheet = false) { it += "hide" }
        // With the tap, before the slide has even started
        assertEquals(listOf("action", "onDone"), steps)

        runCurrent()

        assertEquals(listOf("action", "onDone", "hide", "dismiss"), steps)
    }

    @Test
    fun copyFromYesterdayRunsOnlyAfterTheSheetHasGoneAndThenOpensTheBasket() = runTest {
        val steps = addSheetSteps(this, afterSheet = true) { it += "hide" }
        assertEquals(emptyList<String>(), steps)

        runCurrent()

        assertEquals(listOf("hide", "dismiss", "action", "onDone"), steps)
    }

    // Back or a finger on the sliding sheet: the sheet is taken off, the screen is opened once, the copy still
    // runs and the basket still opens: the screen is still there
    @Test
    fun aSlideOfTheAddSheetCutShortStillTakesItOffAndRunsItsActionOnce() = runTest {
        val atOnce = addSheetSteps(this, afterSheet = false) { throw CancellationException("the slide was interrupted") }
        val afterSheet = addSheetSteps(this, afterSheet = true) { throw CancellationException("the slide was interrupted") }

        runCurrent()

        assertEquals(listOf("action", "onDone", "dismiss"), atOnce)
        assertEquals(listOf("dismiss", "action", "onDone"), afterSheet)
    }

    // The screen was rebuilt during the slide (a rotation): its scope is cancelled. The sheet is still let go,
    // the screen that opened is not opened again, and a copy that was asked for is not dropped. What the copy
    // would open next belongs to the screen that is gone (its NavController), so that alone is skipped
    @Test
    fun aCancelledScopeStillTakesTheAddSheetOffAndRunsTheCopyButNotWhatFollowsIt() = runTest {
        val atOnceScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val afterSheetScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val atOnce = addSheetSteps(atOnceScope, afterSheet = false) { it += "hide"; awaitCancellation() }
        val afterSheet = addSheetSteps(afterSheetScope, afterSheet = true) { it += "hide"; awaitCancellation() }
        runCurrent()
        assertEquals(listOf("action", "onDone", "hide"), atOnce)
        assertEquals(listOf("hide"), afterSheet)

        atOnceScope.cancel()
        afterSheetScope.cancel()
        runCurrent()

        assertEquals(listOf("action", "onDone", "hide", "dismiss"), atOnce)
        assertEquals(listOf("hide", "dismiss", "action"), afterSheet)
    }

    @Test
    fun everyScreenRowOpensAtOnceAndOnlyCopyWaitsForTheSheet() {
        val sheet = source("core/navigation/AddFoodSheet.kt")

        for (row in listOf(
            "onClick = { go { onSearch(meal) } }",
            "onClick = { go { onScanLabel() } }",
            "onClick = { go { onCreateCustomFood() } }",
            "onClick = { go { onLogRecipe(meal) } }",
            "onClick = { go { onLogWater() } }",
            "onClick = { go { onLogWeight() } }"
        )) {
            assertTrue(row, sheet.contains(row))
        }
        // Copy from yesterday keeps its order: the sheet closes, the copy runs, the basket opens once the foods are in
        // (BUG-022). The basket is handed through the sheet, which leaves it out after a rotation during the slide
        assertEquals(1, Regex("""afterSheet = true""").findAll(sheet).count())
        assertTrue(
            sheet.contains(
                "go(afterSheet = true, onDone = onOpenBasket) { onDone -> homeViewModel.copyMealFrom(yesterday, target, toMeal = target, onDone = onDone) }"
            )
        )
        // Read before the sheet is let go: only this scope's own state tells a rotation from a slide cut short
        val leave = sheet.functionBody("internal fun CoroutineScope.leaveAddSheet(")
        assertInOrder(leave, "val screenStays = this@leaveAddSheet.isActive", "dismiss()", "if (afterSheet) action(if (screenStays) onDone else NothingAfterwards)")
    }

    // With the next screen already open, a rotation during the slide must not bring the sheet back over it
    @Test
    fun aSheetOnItsWayOutIsNotSavedAsOpen() {
        val scaffold = source("core/navigation/MacroBaseScaffold.kt")

        assertTrue(scaffold.contains("var showAddSheet by rememberSaveable { mutableStateOf(false) }"))
        assertTrue(scaffold.contains("var addSheetLeaving by remember { mutableStateOf(false) }"))
        assertTrue(scaffold.contains("if ((showAddSheet || addSheetLeaving) && homeViewModel != null) {"))
        assertTrue(
            Regex("""onLeaving = \{\s*addSheetLeaving = true\s*showAddSheet = false\s*\},""").containsMatchIn(scaffold)
        )
        assertTrue(
            Regex("""onDismiss = \{\s*showAddSheet = false\s*addSheetLeaving = false\s*\},""").containsMatchIn(scaffold)
        )
    }
}
