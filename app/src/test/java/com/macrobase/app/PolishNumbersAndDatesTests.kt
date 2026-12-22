package com.macrobase.app

import com.macrobase.app.feature.widget.widgetCalorieStatus
import com.macrobase.app.feature.preferences.pendingStrategyText
import com.macrobase.app.core.util.AppDates
import com.macrobase.app.core.util.wholeNumber
import com.macrobase.app.feature.dashboard.formatKcal
import com.macrobase.app.feature.importexport.backupCreatedText
import com.macrobase.app.feature.statistics.statsWholeNumber
import com.macrobase.app.feature.water.WaterUiState
import com.macrobase.app.feature.water.waterHeroText
import com.macrobase.app.feature.weight.weightInputError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/** Calories, counts, times and dates read the same on every screen. */
class PolishNumbersAndDatesTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText()

    @Test
    fun aWholeNumberIsRoundedNeverCut() {
        assertEquals("2,000", wholeNumber(1999.6))
        assertEquals("940", wholeNumber(940.4))
        assertEquals("0", wholeNumber(0.0))
    }

    @Test
    fun aWholeNumberHasAThousandsSeparator() {
        assertEquals("12,345", wholeNumber(12345.0))
        assertEquals("1,500", wholeNumber(1500))
    }

    @Test
    fun aValueThatIsNotANumberReadsAsADash() {
        assertEquals("-", wholeNumber(Double.NaN))
        assertEquals("-", wholeNumber(Double.POSITIVE_INFINITY))
        assertEquals("-", wholeNumber(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun theSeparatorIsACommaOnAPhoneSetToAnotherLanguage() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            assertEquals("2,000", wholeNumber(1999.6))
        } finally {
            Locale.setDefault(before)
        }
    }

    // The older helpers keep their names for the screens and tests that call them, and write the same
    @Test
    fun theOlderHelpersWriteWhatTheOneFormatterWrites() {
        for (value in listOf(1999.6, 940.4, 12345.0, Double.NaN)) {
            assertEquals(wholeNumber(value), formatKcal(value))
            assertEquals(wholeNumber(value), statsWholeNumber(value))
        }
    }

    @Test
    fun waterAmountsHaveAThousandsSeparator() {
        val hero = waterHeroText(WaterUiState(totalIntakeMl = 1250.0, dailyGoalMl = 3000.0, isLoaded = true))

        assertEquals("1,250", hero.total)
        assertEquals("3,000 mL", hero.goal)
    }

    @Test
    fun aTimeFollowsThePhonesClock() {
        assertEquals("21:05", AppDates.time(LocalTime.of(21, 5), is24Hour = true))
        assertEquals("9:05 PM", AppDates.time(LocalTime.of(21, 5), is24Hour = false))
        assertEquals("09:05", AppDates.time(LocalTime.of(9, 5), is24Hour = true))
        assertEquals("9:05 AM", AppDates.time(LocalTime.of(9, 5), is24Hour = false))
        assertEquals("12:00 AM", AppDates.time(LocalTime.MIDNIGHT, is24Hour = false))
    }

    @Test
    fun aTimeIsEnglishOnAPhoneSetToAnotherLanguage() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            assertEquals("9:05 PM", AppDates.time(LocalTime.of(21, 5), is24Hour = false))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun aBackupsCreationTimeIsShownInThePhonesZone() {
        val india = ZoneId.of("Asia/Kolkata")

        assertEquals("11 Dec 2026, 14:53", backupCreatedText("2026-12-11T09:23:45.123Z", india, is24Hour = true))
        assertEquals("11 Dec 2026, 2:53 PM", backupCreatedText("2026-12-11T09:23:45.123Z", india, is24Hour = false))
        // Late in the evening in UTC is the next morning in India
        assertEquals("12 Dec 2026, 04:30", backupCreatedText("2026-12-11T23:00:00Z", india, is24Hour = true))
    }

    @Test
    fun aCreationTimeThatIsNotAnInstantIsShownAsItIs() {
        val zone = ZoneId.of("UTC")

        assertEquals("yesterday", backupCreatedText("yesterday", zone, is24Hour = true))
        assertEquals("", backupCreatedText("", zone, is24Hour = true))
    }

    @Test
    fun theWaterLogsNoLongerForceATwelveHourClock() {
        val water = source("feature/water/WaterScreen.kt")

        assertFalse(water.contains("hh:mm a"))
        assertTrue(water.contains("DateFormat.is24HourFormat(context)"))
    }

    @Test
    fun aWeightThatIsNotAPositiveNumberIsRefusedInPlainWords() {
        assertEquals("Enter a number above 0", weightInputError(null, isImperial = false))
        assertEquals("Enter a number above 0", weightInputError(0.0, isImperial = true))
        assertEquals("Enter a number above 0", weightInputError(-3.0, isImperial = false))
    }

    @Test
    fun theWeightBoundsAreWrittenInTheUsersUnit() {
        assertEquals("Weight must be between 20.0 kg and 500.0 kg", weightInputError(10.0, isImperial = false))
        assertEquals("Weight must be between 44.1 lb and 1102.3 lb", weightInputError(10.0, isImperial = true))
        assertEquals("Weight must be between 44.1 lb and 1102.3 lb", weightInputError(600.0, isImperial = true))
    }

    @Test
    fun aWeightInsideTheBoundsIsAccepted() {
        assertNull(weightInputError(72.5, isImperial = false))
        assertNull(weightInputError(20.0, isImperial = true))
        assertNull(weightInputError(500.0, isImperial = false))
    }

    @Test
    fun recipesWriteKcalNotCal() {
        val recipes = source("feature/recipes/RecipesScreen.kt")

        assertFalse(recipes.contains(")} cal"))
        assertFalse(recipes.contains("roundToInt()} cal"))
    }

    // ----- Review: kcal and counts still printed without a thousands separator

    @Test
    fun aPendingStrategyChangeNamesItsMaintenanceWithASeparatorAndNeverNull() {
        assertEquals("Pending: Switching to Cutting (2,400 kcal) starting tomorrow.", pendingStrategyText("Cutting", 2400.0))
        assertEquals("Pending: Switching to Bulking (1,999 kcal) starting tomorrow.", pendingStrategyText("Bulking", 1999.4))
        // No maintenance stored for it: no number, never "null kcal"
        assertEquals("Pending: Switching to Cutting starting tomorrow.", pendingStrategyText("Cutting", null))
        val profile = source("feature/preferences/PreferencesScreen.kt")
        assertTrue(profile.contains("text = pendingStrategyText(goals.scheduledFitnessGoal?.displayName.orEmpty(), goals.scheduledMaintenanceCalories),"))
    }

    @Test
    fun theWidgetsCaloriesHaveASeparator() {
        assertEquals("1,250 kcal over", widgetCalorieStatus(3250.0, 2000.0).first)
        assertEquals("2,500 kcal remaining", widgetCalorieStatus(0.0, 2500.0).first)
        assertEquals("1,500 kcal", widgetCalorieStatus(1499.6, 0.0).first)
        assertTrue(source("feature/widget/MacroBaseWidgetProvider.kt").contains("\"\${wholeNumber(intake)} kcal intake\""))
    }

    @Test
    fun foodRowsAndRecipesPrintTheirCaloriesWithASeparator() {
        for (path in listOf("core/designsystem/components/CoreComponents.kt", "feature/customfoods/CustomFoodsScreen.kt")) {
            assertTrue(path, source(path).contains("value = wholeNumber(food.nutrition.calories),"))
        }
        val recipes = source("feature/recipes/RecipesScreen.kt")
        assertTrue(recipes.contains("text = \"\${wholeNumber(perServing.calories)} kcal per serving\","))
        assertTrue(recipes.contains("text = wholeNumber(perServingNutr.calories),"))
        assertTrue(source("feature/scanner/NutritionValidator.kt").contains("(\${wholeNumber(calories)} kcal)"))
    }

    // No calorie figure in the app is a bare rounded number followed by "kcal"
    @Test
    fun noKcalIsPrintedAsABareRoundedNumber() {
        val root = listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app")).first { it.isDirectory }
        val bare = Regex("""roundToInt\(\)\}\s?kcal""")
        val offenders = root.walkTopDown().filter { it.extension == "kt" }.filter { bare.containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
