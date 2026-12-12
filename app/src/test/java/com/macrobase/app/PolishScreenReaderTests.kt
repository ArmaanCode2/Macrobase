package com.macrobase.app

import com.macrobase.app.core.designsystem.components.messagePillDismissesOnTap
import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.scanner.ScannerState
import com.macrobase.app.feature.dashboard.caloriesHeroDescription
import com.macrobase.app.feature.dashboard.diaryEntryRowDescription
import com.macrobase.app.feature.dashboard.mealCardTitleIsAnnounced
import com.macrobase.app.feature.dashboard.waterQuickAddDescription
import com.macrobase.app.feature.scanner.ScannerUiState
import com.macrobase.app.feature.scanner.scannerControlsHidden
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Polish, audit fixes: what a screen reader hears and what a tap does where the two disagreed. There
 * is no Compose test setup here, so the wiring is read from the source, as the audit tests do; each
 * decision is a small function tested on its own.
 */
class PolishScreenReaderTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    // ---------------------------------------------------------------------------------------
    // The message pill
    // ---------------------------------------------------------------------------------------

    // A tap that just misses Undo sent "Entry deleted" away, and on Home its leaving made the delete final
    @Test
    fun aMessageWithAnActionIsNotDismissedByATapOnItsBody() {
        assertFalse(messagePillDismissesOnTap("Undo"))
        assertFalse(messagePillDismissesOnTap("View"))
        assertTrue(messagePillDismissesOnTap(null))
    }

    @Test
    fun aPillWithAnActionIsNoButtonButStillKeepsItsTapFromTheScreenUnderneath() {
        val pill = source("core/designsystem/components/MbMessage.kt").substringAfter("internal fun MbMessagePill(")

        assertTrue(pill.contains("if (messagePillDismissesOnTap(message.actionLabel)) {"))
        // "Dismiss" is offered on a message without an action only
        assertEquals(1, Regex("""onClickLabel = "Dismiss"""").findAll(pill).count())
        assertTrue(pill.contains("Modifier.mbClickable(pressedScale = 1f, role = null, onClickLabel = \"Dismiss\", onClick = onDismiss)"))
        // Otherwise the body only takes the tap, as a snackbar's surface does
        assertTrue(pill.contains("Modifier.pointerInput(Unit) { }"))
        // The action is drawn on the same condition, and stays its own button
        assertTrue(pill.contains("if (message.actionLabel != null) {"))
        assertTrue(pill.contains(".mbClickable(pressedScale = 0.96f, onClick = onAction)"))
    }

    // ---------------------------------------------------------------------------------------
    // The pinned bars' error lines
    // ---------------------------------------------------------------------------------------

    @Test
    fun anErrorAboveFoodDetailsOrTheBasketsButtonsIsReadOut() {
        val detail = source("feature/detail/FoodDetailScreen.kt")
        val basket = source("feature/basket/BasketScreen.kt")
        val detailError = detail.substring(detail.indexOf("uiState.actionError?.let { error ->")).substringBefore("Row(")
        val basketError = basket.substring(basket.indexOf("logBlockedMessage?.let { error ->")).substringBefore("Row(")

        for (line in listOf(detailError, basketError)) {
            assertTrue(line, line.contains("color = AppColors.Error,"))
            assertTrue(line, line.contains(".semantics { liveRegion = LiveRegionMode.Polite }"))
        }
    }

    // ---------------------------------------------------------------------------------------
    // Home
    // ---------------------------------------------------------------------------------------

    private val rice = Food(
        id = 2_345_678_901_234_567L,
        uuid = "rice",
        name = "Rice",
        nutrition = Nutrition(calories = 300.0, proteinGrams = 6.0, carbsGrams = 64.0, fatGrams = 0.6),
        servings = listOf(Serving(id = 1, description = "1 bowl", quantity = 1.0, gramWeight = 150.0, isDefault = true))
    )

    private fun logged(quantity: Double, calories: Double) = DiaryEntry(
        uuid = "rice-$quantity",
        date = LocalDate.of(2026, 12, 11),
        mealType = MealType.LUNCH,
        food = rice,
        serving = rice.servings[0],
        quantity = quantity,
        calculatedNutrition = rice.nutrition.copy(calories = calories)
    )

    // A food row read "..., 450", with no unit
    @Test
    fun aFoodOnHomeIsReadAsItsNameItsServingAndItsKcal() {
        assertEquals("Rice, 2 bowl, 450 kcal", diaryEntryRowDescription(logged(2.0, 450.0)))
        // Rounded, never cut down, and with the thousands separator the panel uses
        assertEquals("Rice, 1.5 bowl, 1,235 kcal", diaryEntryRowDescription(logged(1.5, 1234.6)))
    }

    @Test
    fun aFoodRowIsOnePhraseWithEditAsItsTapAndKeepsItsCopyAndDelete() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val row = home.substring(home.indexOf("fun DashboardFoodItemRow("), home.indexOf("/** A compact tracker card"))

        assertTrue(row.contains("val description = remember(entry) { diaryEntryRowDescription(entry) }"))
        assertTrue(row.contains(".clickable(interactionSource = rowInteraction, indication = null, onClickLabel = \"Edit\") {"))
        assertTrue(row.contains(".semantics { contentDescription = description }"))
        // The texts it replaces are not read a second time: the name and serving, and the bare number
        assertEquals(2, Regex("""\.clearAndSetSemantics \{ \}""").findAll(row).count())
        // On the element that carries the click, after the row's actions, which stay
        assertTrue(row.indexOf(".swipeRowActions()") < row.indexOf(".semantics { contentDescription = description }"))
        assertTrue(row.contains("accessibilityActions = listOf(MbSwipeRowAction(\"Copy\", copy), MbSwipeRowAction(\"Delete\", delete))"))
    }

    // The hero read "776", then "slash 2,000 kcal"
    @Test
    fun theCaloriesEatenAndTheTargetAreReadAsOnePhrase() {
        assertEquals("776 of 2,000 kcal", caloriesHeroDescription(776.0, 2000.0))
        assertEquals("2,000 of 2,000 kcal", caloriesHeroDescription(1999.6, 2000.0))
        assertEquals("0 of 1,850 kcal", caloriesHeroDescription(0.0, 1850.0))

        val day = source("feature/dashboard/HomeScreen.kt").substringAfter("private fun CaloriesOfDay(")
        // From the day's totals, not from the number while it counts
        assertTrue(day.contains(".clearAndSetSemantics { contentDescription = caloriesHeroDescription(summary.totalCaloriesIntake, summary.calorieGoal) }"))
    }

    // The basket button is drawn after the list, so it was reached only after the last meal
    @Test
    fun thePinnedBasketButtonIsReachedFirst() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val button = home.substring(home.indexOf("private fun StickyBasketButton(")).substringBefore("\n}\n")

        assertTrue(home.contains("Box(modifier = modifier.fillMaxSize().semantics { isTraversalGroup = true }) {"))
        assertTrue(button.contains("isTraversalGroup = true"))
        assertTrue(button.contains("traversalIndex = -1f"))
    }

    // "Added" showed while the card was still called "Add 250 mL of water"
    @Test
    fun watersQuickAddIsCalledWhatItShows() {
        assertEquals("Add 250 mL of water", waterQuickAddDescription("250 mL", justAdded = false))
        assertEquals("Added 250 mL", waterQuickAddDescription("250 mL", justAdded = true))
        assertEquals("Add 8 oz of water", waterQuickAddDescription("8 oz", justAdded = false))
        assertEquals("Added 8 oz", waterQuickAddDescription("8 oz", justAdded = true))
    }

    @Test
    fun watersAddedIsReadOutOnceAndItsWayBackIsNot() {
        val home = source("feature/dashboard/HomeScreen.kt")
        val water = home.substring(home.indexOf("private fun WaterQuickCard(")).substringBefore("\n}\n")
        val card = home.substring(home.indexOf("private fun TrackerCard(")).substringBefore("\n}\n")

        assertTrue(water.contains("actionDescription = waterQuickAddDescription(amount, justAdded),"))
        // A live region only while the card says "Added"
        assertTrue(water.contains("actionLiveRegion = justAdded"))
        assertTrue(card.contains("actionLiveRegion: Boolean = false"))
        assertTrue(card.contains("if (actionLiveRegion) liveRegion = LiveRegionMode.Polite"))
    }

    // ---------------------------------------------------------------------------------------
    // The Basket's rows
    // ---------------------------------------------------------------------------------------

    // Every row was clickable, but a shut row ignored the tap a screen reader offered
    @Test
    fun aTapOnAShutBasketRowOpensItsItemAsItsInfoButtonDoes() {
        val basket = source("feature/basket/BasketScreen.kt")
        val row = basket.substring(basket.indexOf("fun BasketItemRow("))

        assertTrue(row.contains("indication = null, onClickLabel = \"Edit\") {"))
        assertTrue(row.contains("if (isOpen) close() else onInfoClick()"))
        assertTrue(row.contains("contentDescription = \"Details for \${item.foodNameSnapshot}\""))
        assertFalse(row.contains("\"Item info\""))
    }

    // ---------------------------------------------------------------------------------------
    // Row buttons named for their item
    // ---------------------------------------------------------------------------------------

    @Test
    fun aCustomFoodsAndARecipesEditAndDeleteSayWhichOneTheyAreFor() {
        val foods = source("feature/customfoods/CustomFoodsScreen.kt").substringAfter("fun CustomFoodRow(").substringBefore("\n}\n")
        val recipes = source("feature/recipes/RecipesScreen.kt").substringAfter("fun RecipeCard(").substringBefore("\n}\n")

        assertTrue(foods.contains("contentDescription = \"Edit \${food.name}\""))
        assertTrue(foods.contains("contentDescription = \"Delete \${food.name}\""))
        assertTrue(recipes.contains("contentDescription = \"Edit \${recipe.name}\""))
        assertTrue(recipes.contains("contentDescription = \"Delete \${recipe.name}\""))
        for (row in listOf(foods, recipes)) {
            assertFalse(row.contains("contentDescription = \"Edit custom food\""))
            assertFalse(row.contains("contentDescription = \"Edit recipe\""))
        }
    }

    // ---------------------------------------------------------------------------------------
    // The meal card
    // ---------------------------------------------------------------------------------------

    // The tapped button vanished and "Move Breakfast" was never said
    @Test
    fun theMealCardsTitleIsReadOutOnceItChangesAndNotWhenItOpens() {
        assertFalse(mealCardTitleIsAnnounced(changedAtMs = null))
        assertTrue(mealCardTitleIsAnnounced(changedAtMs = 0L))
        assertTrue(mealCardTitleIsAnnounced(changedAtMs = 12_345L))

        assertTrue(source("feature/dashboard/MealCardDialog.kt").contains("titleLiveRegion = mealCardTitleIsAnnounced(modeChangedAtMs),"))
        val sheet = source("core/designsystem/components/MbSheet.kt")
        // Off for every other sheet
        assertTrue(sheet.contains("titleLiveRegion: Boolean = false,"))
        assertTrue(sheet.contains("if (titleLiveRegion) liveRegion = LiveRegionMode.Polite"))
    }

    // ---------------------------------------------------------------------------------------
    // The scanner
    // ---------------------------------------------------------------------------------------

    @Test
    fun theScannersControlsAreHiddenFromAScreenReaderBehindAModalOrTheAnalysingOverlay() {
        assertFalse(scannerControlsHidden(ScannerUiState()))
        assertFalse(scannerControlsHidden(ScannerUiState(state = ScannerState.CameraReady)))
        assertTrue(scannerControlsHidden(ScannerUiState(errorMessage = "Capture error")))
        assertTrue(scannerControlsHidden(ScannerUiState(state = ScannerState.NoTextDetected)))
        assertTrue(scannerControlsHidden(ScannerUiState(state = ScannerState.ParseFailed)))
        assertTrue(scannerControlsHidden(ScannerUiState(state = ScannerState.Capturing)))
        assertTrue(scannerControlsHidden(ScannerUiState(state = ScannerState.RunningOCR)))
    }

    @Test
    fun theScannersModalsNameThemselvesAndHideWhatIsBehindThem() {
        val screen = source("feature/scanner/NutritionLabelScannerScreen.kt")

        // All five modals, and the one definition
        assertEquals(5, Regex("""\bScannerModal\(paneTitle = """).findAll(screen).count())
        assertEquals(6, Regex("""\bScannerModal\(""").findAll(screen).count())
        assertTrue(screen.contains(".semantics { this.paneTitle = paneTitle }"))
        assertTrue(screen.contains(".then(if (scannerControlsHidden(uiState)) Modifier.clearAndSetSemantics { } else Modifier)"))
        // The camera's controls are off as before, too
        assertTrue(screen.contains("enabled = !uiState.hasOpenModal && !uiState.isAnalyzing"))
    }

    // The title and the hint sat on the camera picture under only a 40 % scrim
    @Test
    fun theScannersTitleAndHintSitOnTheBannersPillAndTheOverlayIsReadOut() {
        val screen = source("feature/scanner/NutritionLabelScannerScreen.kt")
        val title = screen.substring(screen.indexOf("text = \"Nutrition scanner\",")).substringBefore("\n                    )")
        val hint = screen.substring(screen.indexOf("text = \"Hold steady and tap to scan\",")).substringBefore("\n                    )")
        val banner = screen.substring(screen.indexOf("text = \"Fill the box with the Nutrition Facts panel.\",")).substringBefore("\n                    )")
        val analysing = screen.substring(screen.indexOf("text = \"Analyzing nutrition label\",")).substringBefore("\n                    )")

        for (text in listOf(title, hint, banner)) assertTrue(text, text.contains(".scannerTextPill()"))
        assertTrue(screen.contains("private fun Modifier.scannerTextPill(): Modifier = this"))
        assertTrue(analysing.contains(".semantics { liveRegion = LiveRegionMode.Polite }"))
    }
}
