package com.macrobase.app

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
        assertTrue(picker.contains("LazyColumn(modifier = Modifier.height(220.dp))"))
    }
}
