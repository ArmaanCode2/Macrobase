package com.macrobase.app

import com.macrobase.app.core.navigation.copyFromYesterdayEmptyText
import com.macrobase.app.core.navigation.copyFromYesterdayLabel
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.UnitConversions
import com.macrobase.app.feature.water.waterInputError
import com.macrobase.app.feature.water.waterMaxText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Copy in sentence case and plain words, saying the same as before. */
class PolishWordingTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText()

    @Test
    fun theCopyRowNamesTheMealTheSameWayInItsTitleAndItsReason() {
        assertEquals("Copy breakfast from yesterday", copyFromYesterdayLabel(MealType.BREAKFAST))
        assertEquals("Nothing logged for breakfast yesterday", copyFromYesterdayEmptyText(MealType.BREAKFAST))
        // A name that starts with capitals keeps them
        assertEquals("Nothing logged for AM snack yesterday", copyFromYesterdayEmptyText(MealType.AM_SNACK))
        assertEquals("Nothing logged for late snack yesterday", copyFromYesterdayEmptyText(MealType.SNACK))
    }

    @Test
    fun theWaterLimitIsWrittenInTheUsersUnit() {
        assertEquals("Enter 10,000 mL or less", waterMaxText(isImperial = false))
        assertEquals("Enter 338.1 fl oz or less", waterMaxText(isImperial = true))
        assertEquals("Enter 338.1 fl oz or less", waterInputError("400", UnitConversions.flOzToMl(400.0), isImperial = true))
    }

    // The fl oz limit is rounded down, so the amount the message names is one the field takes
    @Test
    fun theImperialWaterLimitItNamesIsAccepted() {
        assertNull(waterInputError("338.1", UnitConversions.flOzToMl(338.1), isImperial = true))
    }

    @Test
    fun nutrientNamesAreInSentenceCaseOnEveryScreen() {
        for (path in listOf(
            "feature/dashboard/HomeScreen.kt",
            "feature/detail/FoodDetailScreen.kt",
            "feature/scanner/NutritionLabelScannerScreen.kt",
            "feature/customfoods/CustomFoodsScreen.kt"
        )) {
            val code = source(path)
            for (name in listOf("\"Dietary Fiber", "\"Total Sugars", "\"Total Fat", "\"Saturated Fat", "\"Trans Fat", "\"Total Carbohydrate")) {
                assertFalse("$path has $name", code.contains(name))
            }
        }
        assertTrue(source("feature/dashboard/HomeScreen.kt").contains("text = \"Dietary fiber: "))
        assertTrue(source("feature/dashboard/HomeScreen.kt").contains("text = \"Total sugars: "))
    }

    @Test
    fun theFormAndTheScannerUsePlainWords() {
        assertTrue(source("feature/customfoods/CustomFoodsScreen.kt").contains("label = \"Brand or origin (optional)\""))

        val scanner = source("feature/scanner/NutritionLabelScannerScreen.kt")
        assertFalse(scanner.contains("Return to manual form"))
        assertFalse(scanner.contains("u26A0"))
        assertTrue(scanner.contains("text = \"Tap an item marked Check to see where it was read.\""))
    }

    @Test
    fun theBackupScreenUsesNormalCaseAndNoJargon() {
        val backup = source("feature/importexport/ImportExportScreen.kt")

        assertTrue(backup.contains("title = \"Replace your data?\""))
        for (gone in listOf("REPLACE", " NOT ", "Schema v", "50k", "Format v")) {
            assertFalse(gone, backup.contains(gone))
        }
        // The bundled catalogs hold about 1,000 and 1,600 foods: no count is given, so none is wrong
        assertTrue(backup.contains("text = \"The built-in food catalog is not changed.\","))
        assertFalse(backup.contains("50,000"))
        assertTrue(backup.contains("confirmText = \"Replace my data\""))
    }

    @Test
    fun noButtonLabelStartsWithAPlusSign() {
        for (path in listOf("feature/search/SearchScreen.kt", "feature/customfoods/CustomFoodsScreen.kt", "feature/recipes/RecipesScreen.kt")) {
            assertFalse(path, Regex("""text = "\+ """).containsMatchIn(source(path)))
            assertFalse(path, source(path).contains("'+ "))
        }
    }
}
