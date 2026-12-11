package com.macrobase.app

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.unit.IntSize
import com.macrobase.app.core.designsystem.components.MbMotion
import com.macrobase.app.core.designsystem.components.slideSheetAway
import com.macrobase.app.feature.dashboard.mealCardModeChange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
        assertInOrder(sheet, "viewModel.logRecipeToDiary(", "onComplete = { slideAwayThen(onLogged) },", "onError = { message ->")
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
        assertTrue(screen.contains("onLogged = onLogSuccess,"))
    }

    @Test
    fun addedToBasketIsTheSharedMessageNotASnackbar() {
        val recipes = source("feature/recipes/RecipesScreen.kt")

        assertFalse(recipes.contains("Snackbar"))
        assertTrue(recipes.contains("val messages = LocalMbMessages.current"))
        assertTrue(recipes.contains("onAddedToBasket = { recipeName -> messages.show(\"\$recipeName added to basket\") }"))
    }

    // ----- The meal card

    @Test
    fun theMealCardStartsItsWorkBeforeTheSlideAndActsOnce() {
        val card = source("feature/dashboard/MealCardDialog.kt")
        val act = card.functionBody("fun actThenSlideAway(")

        assertInOrder(act, "if (closing) return", "closing = true", "action()", "slideSheetAway(hide = { sheetState.hide() }, dismiss = onDismiss)")
        assertTrue(card.contains("onClick = { actThenSlideAway(onCopy) },"))
        assertTrue(card.contains("onClick = { actThenSlideAway { onMove(moveToDate, moveToMeal) } },"))
        assertTrue(card.contains("onClick = { actThenSlideAway(onDelete) },"))
        // The move picker and the delete check still hold against a stray swipe; only the slide after an action passes
        assertTrue(card.contains("confirmValueChange = { value -> value != SheetValue.Hidden || currentMode == MealCardMode.INFO || closing }"))
    }

    @Test
    fun homeLeavesClosingTheMealCardToTheCard() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val call = home.substring(home.indexOf("MealCardDialog("), home.indexOf("if (showDailySummary)"))

        assertEquals(1, Regex("""selectedMealForInfo = null""").findAll(call).count())
        assertTrue(call.contains("onDismiss = { selectedMealForInfo = null },"))
        assertTrue(call.contains("onCopy = { viewModel.copyMeal(meal) },"))
        assertTrue(call.contains("onMove = { date, mealType -> viewModel.moveMeal(meal, date, mealType) },"))
        assertTrue(call.contains("onDelete = { viewModel.deleteMeal(meal) }"))
    }

    @Test
    fun theMealCardsModesChangeWithAFadeAndASmallRise() {
        val fade = fadeIn(tween(MbMotion.TabEnterMs, easing = MbMotion.Ease))
        val change = mealCardModeChange(reducedMotion = false, risePx = 30)

        // More than the fade alone: the rise
        assertNotEquals(fade, change.targetContentEnter)
        // The old mode leaves faster than the new one arrives
        assertEquals(fadeOut(tween(MbMotion.ExitMs, easing = MbMotion.Ease)), change.initialContentExit)
        assertTrue(MbMotion.ExitMs < MbMotion.TabEnterMs)
    }

    @Test
    fun withAnimationsRemovedTheMealCardsModesOnlyFade() {
        val change = mealCardModeChange(reducedMotion = true, risePx = 30)

        assertEquals(fadeIn(tween(MbMotion.TabEnterMs, easing = MbMotion.Ease)), change.targetContentEnter)
        assertEquals(fadeOut(tween(MbMotion.ExitMs, easing = MbMotion.Ease)), change.initialContentExit)
    }

    // A spring would let the sheet's height run on past the tap; a tween on the app's curve ends with the fade
    @Test
    fun theMealCardsHeightFollowsWithoutASpring() {
        val size = mealCardModeChange(reducedMotion = false, risePx = 30).sizeTransform!!

        assertFalse(size.clip)
        assertEquals(
            tween<IntSize>(MbMotion.TabEnterMs, easing = MbMotion.Ease),
            size.createAnimationSpec(IntSize(300, 200), IntSize(300, 420))
        )
    }

    @Test
    fun theMealCardAnimatesItsContentAndItsButtonsByTheModeEachIsShowing() {
        val card = source("feature/dashboard/MealCardDialog.kt")

        assertEquals(2, Regex("""AnimatedContent\(\s*targetState = mode,""").findAll(card).count())
        assertEquals(2, Regex("""transitionSpec = \{ mealCardModeChange\(reducedMotion, risePx\) \}""").findAll(card).count())
        assertEquals(2, Regex("""when \(shown\) \{""").findAll(card).count())
        assertTrue(card.contains("val reducedMotion = rememberReducedMotion()"))
    }

    // ----- The "+" sheet

    @Test
    fun theAddSheetOpensTheNextScreenWithTheTapAndStillActsOnce() {
        val go = source("core/navigation/AddFoodSheet.kt").functionBody("fun go(afterSheet: Boolean = false, action: () -> Unit) {")

        // The one-tap guard is first (BUG-023); then the screen opens, then the sheet slides away and is taken off
        assertInOrder(
            go,
            "if (!firstTap.claim()) return",
            "onLeaving()",
            "if (!afterSheet) action()",
            "scope.launch { sheetState.hide() }.invokeOnCompletion {",
            "onDismiss()",
            "if (afterSheet) action()"
        )
    }

    @Test
    fun everyScreenRowOpensAtOnceAndOnlyCopyWaitsForTheSheet() {
        val sheet = source("core/navigation/AddFoodSheet.kt")

        for (row in listOf(
            "onClick = { go { onSearch(meal) } }",
            "onClick = { go(action = onScanLabel) }",
            "onClick = { go(action = onCreateCustomFood) }",
            "onClick = { go { onLogRecipe(meal) } }",
            "onClick = { go(action = onLogWater) }",
            "onClick = { go(action = onLogWeight) }"
        )) {
            assertTrue(row, sheet.contains(row))
        }
        // Copy from yesterday keeps its order: the sheet closes, the copy runs, the basket opens once the foods are in (BUG-022)
        assertEquals(1, Regex("""afterSheet = true""").findAll(sheet).count())
        assertTrue(sheet.contains("go(afterSheet = true) { homeViewModel.copyMealFrom(yesterday, target, toMeal = target, onDone = onOpenBasket) }"))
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
