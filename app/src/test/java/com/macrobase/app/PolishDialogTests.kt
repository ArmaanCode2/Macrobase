package com.macrobase.app

import androidx.compose.ui.unit.dp
import com.macrobase.app.feature.recipes.IngredientResultsHeight
import com.macrobase.app.feature.recipes.IngredientResultsMinHeight
import com.macrobase.app.feature.recipes.ingredientResultsHeightPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Polish step 4.6: every dialog is the app's own (MbDialog), and none is the stock Material one.
 * There is no Compose test setup here, so these read the source, as the audit tests do.
 */
class PolishDialogTests {

    private val sourceRoot: File =
        listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app")).first { it.isDirectory }

    private fun source(path: String): String = File(sourceRoot, path).readText()

    /** The text from [from] up to [to], so a check looks at one dialog only. */
    private fun String.between(from: String, to: String): String {
        val start = indexOf(from)
        assertTrue("missing: $from", start >= 0)
        val end = indexOf(to, start + from.length)
        assertTrue("missing: $to", end > start)
        return substring(start, end)
    }

    // No dialog is left on the stock look: the list of files allowed to keep one is empty
    @Test
    fun noStockMaterialDialogIsLeft() {
        val offenders = sourceRoot.walkTopDown()
            .filter { it.extension == "kt" }
            .filter { file -> file.readText().let { it.contains("AlertDialog(") || it.contains("material3.AlertDialog") } }
            .map { it.name }
            .toList()

        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun theSharedConfirmAndNotSavedDialogsAreTheAppsOwn() {
        val confirm = source("core/designsystem/components/MbConfirmDialog.kt")
        val notSaved = source("core/designsystem/components/WriteFailedDialog.kt")

        assertTrue(confirm.contains("MbDialog("))
        // What it confirms loses something, so its button is the danger kind
        assertTrue(confirm.contains("confirmKind = MbButtonKind.Danger"))
        assertTrue(notSaved.contains("MbDialog("))
        // One button: there is nothing to cancel
        assertTrue(notSaved.contains("dismissText = null"))
        assertTrue(notSaved.contains("confirmText = \"OK\""))
    }

    // A dialog is its own window, so the focus is asked for inside its content, after the dialog starts
    @Test
    fun theEmptyAmountFieldsStillTakeFocusInsideTheirDialog() {
        val water = source("feature/water/WaterScreen.kt").between("title = \"Add custom water amount\"", "// 6. Edit Entry Dialog")
        val weight = source("feature/weight/WeightScreen.kt").between("title = \"Log body weight\"", "// 9. Edit Weight Dialog")

        assertTrue(water.contains("val addFocus = rememberSearchFocus()"))
        assertTrue(water.contains(".focusRequester(addFocus)"))
        assertTrue(weight.contains("val logFocus = if (prefillKg == null) rememberSearchFocus() else null"))
        // The keyboard's Done still saves
        assertTrue(water.contains("keyboardActions = KeyboardActions(onDone = { addCustom() })"))
        assertTrue(weight.contains("keyboardActions = KeyboardActions(onDone = { saveLog() })"))
    }

    // The dialog scrolls its content; a second scroll inside it has no height to measure against and stops the app
    @Test
    fun theBackupPreviewDoesNotScrollInsideTheDialogsOwnScroll() {
        val preview = source("feature/importexport/ImportExportScreen.kt").between("title = \"Backup archive preview\"", "// 2. Overwrite Confirmation Dialog")

        assertFalse(preview.contains("verticalScroll("))
        // Its three choices, in their order
        val merge = preview.indexOf("\"Merge with existing data\"")
        val overwrite = preview.indexOf("\"Overwrite entire database\"")
        val cancel = preview.indexOf("text = \"Cancel\"")
        assertTrue(merge in 0 until overwrite && overwrite < cancel)
    }

    @Test
    fun aRestoreOrExportInProgressCannotBeDismissed() {
        val screen = source("feature/importexport/ImportExportScreen.kt")
        val exporting = screen.between("title = \"Exporting your data\"", "// 3. Restore in progress")
        val restoring = screen.between("title = \"Restoring your data\"", "// 4. Import Result Dialog")

        for (dialog in listOf(exporting, restoring)) {
            assertTrue(dialog.contains("dismissOnBackPress = false"))
            assertTrue(dialog.contains("dismissOnClickOutside = false"))
        }
        // The export can be hidden; the restore has no button at all
        assertTrue(exporting.contains("onConfirm = { exportDialogHidden = true }"))
        assertTrue(restoring.contains("buttons = null"))
    }

    @Test
    fun overwritingTheDatabaseIsADangerButton() {
        val overwrite = source("feature/importexport/ImportExportScreen.kt").between("title = \"Confirm database overwrite\"", "// Export in progress")

        assertTrue(overwrite.contains("confirmText = \"Overwrite database\""))
        assertTrue(overwrite.contains("confirmKind = MbButtonKind.Danger"))
    }

    // Two dialogs would close one window and open another when a food is picked, and the keyboard with it
    @Test
    fun addIngredientIsOneDialogForBothOfItsSteps() {
        val recipes = source("feature/recipes/RecipesScreen.kt")
        val picker = recipes.substring(recipes.indexOf("val picker by viewModel.ingredientPicker.collectAsState()"))

        assertEquals(1, Regex("""MbDialog\(""").findAll(picker).count())
        // Cancel is always there; "Add to recipe" only once a food is chosen
        val cancel = picker.indexOf("MbButton(text = \"Cancel\"")
        val guard = picker.indexOf("if (current.food != null) {", cancel)
        val add = picker.indexOf("text = \"Add to recipe\"", guard)
        assertTrue(cancel in 0 until guard && guard < add)
    }

    // With the keyboard up on a short screen, a dialog that scrolls as a whole lets the search field scroll out of view
    @Test
    fun addIngredientKeepsItsSearchFieldInViewWhileTheResultsScroll() {
        val recipes = source("feature/recipes/RecipesScreen.kt")
        val picker = recipes.substring(recipes.indexOf("val picker by viewModel.ingredientPicker.collectAsState()"))
        val dialog = source("core/designsystem/components/MbDialog.kt")

        // The dialog does not scroll this content, so the list is the one thing that does
        assertTrue(picker.contains("scrollContent = false,"))
        // 220 dp when there is room, less when the keyboard takes it, never under 96 dp (review C2): the search
        // step gives the list its height, and the list fills it
        assertTrue(picker.contains("IngredientSearchStep("))
        assertTrue(picker.contains("LazyColumn(modifier = Modifier.fillMaxSize())"))
        val step = recipes.substring(recipes.indexOf("private fun IngredientSearchStep("))
        assertTrue(step.contains("val resultsHeight = ingredientResultsHeightPx(roomPx, fieldPlaceable.height, minPx, fullPx)"))
        assertTrue(step.contains("val resultsPlaceable = measurables[1].measure(Constraints.fixed(width, resultsHeight))"))
        // The field is in one place only, so a change of window height never rebuilds it (and its focus)
        assertEquals(1, Regex("""placeholder = "Search ingredient\.\.\.",""").findAll(recipes).count())
        // The step without a list scrolls by itself
        val chosen = picker.substring(picker.indexOf("} else {", picker.indexOf("LazyColumn(")))
        assertTrue(chosen.contains("Column(modifier = Modifier.verticalScroll(rememberScrollState()))"))
        // Every other dialog still scrolls: the default is on, and off really leaves the scroll out
        assertEquals(2, Regex("""scrollContent: Boolean = true,""").findAll(dialog).count())
        assertTrue(dialog.contains(".then(if (scrollContent) Modifier.verticalScroll(rememberScrollState()) else Modifier)"))
        assertEquals(1, Regex("""scrollContent = false""").findAll(recipes).count())
    }

    // ----- "Add ingredient" on a short window (review C2)

    private val minPx = 96
    private val fullPx = 220

    @Test
    fun theIngredientResultsAre220DpWhenTheDialogHasRoom() {
        assertEquals(220, ingredientResultsHeightPx(roomPx = 600, fieldPx = 64, minPx = minPx, fullPx = fullPx))
        assertEquals(220, ingredientResultsHeightPx(roomPx = 284, fieldPx = 64, minPx = minPx, fullPx = fullPx))
    }

    // The keyboard takes part of the window: the list gives way, the field stays in view, nothing else scrolls
    @Test
    fun theResultsGiveWayToWhatIsLeftUnderTheField() {
        assertEquals(150, ingredientResultsHeightPx(roomPx = 214, fieldPx = 64, minPx = minPx, fullPx = fullPx))
        assertEquals(96, ingredientResultsHeightPx(roomPx = 160, fieldPx = 64, minPx = minPx, fullPx = fullPx))
        // The field and the results fit the room exactly: there is nothing to scroll
        assertTrue(64 + ingredientResultsHeightPx(roomPx = 214, fieldPx = 64, minPx = minPx, fullPx = fullPx) <= 214)
    }

    // Landscape, split screen or large text: the results keep 96 dp and the step scrolls as a whole
    @Test
    fun theResultsNeverShrinkBelow96DpAndTheStepScrollsInstead() {
        assertEquals(96, ingredientResultsHeightPx(roomPx = 120, fieldPx = 64, minPx = minPx, fullPx = fullPx))
        assertEquals(96, ingredientResultsHeightPx(roomPx = 0, fieldPx = 64, minPx = minPx, fullPx = fullPx))
        assertTrue(64 + ingredientResultsHeightPx(roomPx = 120, fieldPx = 64, minPx = minPx, fullPx = fullPx) > 120)
        assertEquals(96.dp, IngredientResultsMinHeight)
        assertEquals(220.dp, IngredientResultsHeight)
    }

    // A dialog with no bound on its height (never on a phone) gives the list its full height
    @Test
    fun anUnboundedRoomGivesTheFullHeight() {
        assertEquals(220, ingredientResultsHeightPx(roomPx = Int.MAX_VALUE, fieldPx = 64, minPx = minPx, fullPx = fullPx))
    }

    // "Restoring your data" must not be dismissable (BUG-010): what its call site asks for has to reach the window
    @Test
    fun bothFormsOfTheDialogPassTheirDismissRulesToTheWindow() {
        val dialog = source("core/designsystem/components/MbDialog.kt")
        val window = "properties = DialogProperties(dismissOnBackPress = dismissOnBackPress, dismissOnClickOutside = dismissOnClickOutside)"

        assertEquals(2, Regex(Regex.escape(window)).findAll(dialog).count())
        // The form with its own buttons, which the restore dialog uses
        val ownButtons = dialog.between("buttons: (@Composable ColumnScope.() -> Unit)?,", "MbDialogPanel(")
        assertTrue(ownButtons.contains("dismissOnBackPress: Boolean = true,"))
        assertTrue(ownButtons.contains("dismissOnClickOutside: Boolean = true,"))
        assertTrue(ownButtons.contains("onDismissRequest = onDismiss,"))
        assertTrue(ownButtons.contains(window))
    }

    // Material's dialog is announced as "Dialog" when it opens; ours says the same, and its title stays a heading
    @Test
    fun aScreenReaderIsToldADialogOpened() {
        val panel = source("core/designsystem/components/MbDialog.kt").let { it.substring(it.indexOf("internal fun MbDialogPanel(")) }

        assertTrue(panel.contains(".semantics { paneTitle = \"Dialog\" }"))
        assertTrue(panel.contains("modifier = Modifier.semantics { heading() }"))
        assertFalse(panel.contains("paneTitle = title"))
    }

    // Water's Add is the standard dialog: its confirm button is off while an add is running
    @Test
    fun watersAddDialogIsTheStandardOneAndItsButtonIsOffWhileAdding() {
        val add = source("feature/water/WaterScreen.kt").between("title = \"Add custom water amount\"", "// 6. Edit Entry Dialog")

        assertTrue(add.contains("confirmText = \"Add\","))
        assertTrue(add.contains("onConfirm = addCustom,"))
        assertTrue(add.contains("confirmEnabled = !addingWater"))
        assertFalse(add.contains("buttons ="))
    }
}
