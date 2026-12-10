package com.macrobase.app

import androidx.compose.runtime.saveable.SaverScope
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.domain.model.WaterEntry
import com.macrobase.app.domain.model.WeightEntry
import com.macrobase.app.feature.statistics.averageAgainstTargetText
import com.macrobase.app.feature.statistics.averageTargetGramsText
import com.macrobase.app.feature.statistics.statsWholeNumber
import com.macrobase.app.feature.water.WaterEntrySaver
import com.macrobase.app.feature.weight.WeightChangeTone
import com.macrobase.app.feature.weight.WeightEntrySaver
import com.macrobase.app.feature.weight.weightChangeColor
import com.macrobase.app.feature.weight.weightChangeTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Polish phase 1: small display fixes on Stats, Weight and the trackers. */
class PolishSmallFixesTests {

    @Test
    fun aGainTowardsAHigherGoalWeightIsProgress() {
        assertEquals(WeightChangeTone.TOWARD_GOAL, weightChangeTone(startKg = 70.0, currentKg = 72.0, targetKg = 78.0))
        assertEquals(WeightChangeTone.AWAY_FROM_GOAL, weightChangeTone(startKg = 70.0, currentKg = 68.5, targetKg = 78.0))
    }

    @Test
    fun aLossTowardsALowerGoalWeightIsProgress() {
        assertEquals(WeightChangeTone.TOWARD_GOAL, weightChangeTone(startKg = 90.0, currentKg = 88.0, targetKg = 80.0))
        assertEquals(WeightChangeTone.AWAY_FROM_GOAL, weightChangeTone(startKg = 90.0, currentKg = 91.2, targetKg = 80.0))
    }

    @Test
    fun withoutAGoalWeightOrAChangeTheToneIsNeutral() {
        assertEquals(WeightChangeTone.NEUTRAL, weightChangeTone(startKg = 90.0, currentKg = 88.0, targetKg = null))
        assertEquals(WeightChangeTone.NEUTRAL, weightChangeTone(startKg = 90.0, currentKg = 90.0, targetKg = 80.0))
        assertEquals(WeightChangeTone.NEUTRAL, weightChangeTone(startKg = null, currentKg = 88.0, targetKg = 80.0))
        // Overshooting to the same distance on the other side is no nearer the goal
        assertEquals(WeightChangeTone.NEUTRAL, weightChangeTone(startKg = 82.0, currentKg = 78.0, targetKg = 80.0))
    }

    @Test
    fun theChangeTileIsGreenTowardsTheGoalRedAwayAndPlainOtherwise() {
        assertEquals(AppColors.Success, weightChangeColor(WeightChangeTone.TOWARD_GOAL))
        assertEquals(AppColors.Error, weightChangeColor(WeightChangeTone.AWAY_FROM_GOAL))
        assertEquals(AppColors.TextPrimary, weightChangeColor(WeightChangeTone.NEUTRAL))
    }

    @Test
    fun theAverageReadsAgainstItsTargetInWholeKcal() {
        assertEquals("60 under", averageAgainstTargetText(averageCalories = 1940.2, targetCalories = 2000.0))
        assertEquals("1,250 over", averageAgainstTargetText(averageCalories = 3250.0, targetCalories = 2000.0))
        // Rounded before comparing, so 1999.6 against 2000 is on target, not "0 under"
        assertEquals("on target", averageAgainstTargetText(averageCalories = 1999.6, targetCalories = 2000.0))
    }

    @Test
    fun wholeNumbersAreRoundedAndGetAThousandsSeparator() {
        assertEquals("2,000", statsWholeNumber(1999.8))
        assertEquals("940", statsWholeNumber(940.4))
    }

    @Test
    fun aMacrosTargetGramsComeFromTheTargetCaloriesAndItsShare() {
        // 2000 kcal at 25% protein is 500 kcal, 125 g at 4 kcal a gram
        assertEquals("of 125 g", averageTargetGramsText(targetCalories = 2000.0, targetPercent = 25.0, caloriesPerGram = 4.0))
        // 2000 kcal at 25% fat is 500 kcal, 55.6 g at 9 kcal a gram, rounded and not cut to 55
        assertEquals("of 56 g", averageTargetGramsText(targetCalories = 2000.0, targetPercent = 25.0, caloriesPerGram = 9.0))
        assertNull(averageTargetGramsText(targetCalories = 0.0, targetPercent = 25.0, caloriesPerGram = 4.0))
    }

    // A dialog open on an entry comes back on the same entry after a rotation
    @Test
    fun theWeighInBeingEditedSurvivesARotation() {
        val scope = SaverScope { true }
        val entry = WeightEntry(id = 7, date = LocalDate.of(2026, 12, 9), weightKg = 80.4, note = "after gym", loggedAt = Instant.ofEpochMilli(1_765_000_000_000))
        val saved = with(WeightEntrySaver) { scope.save(entry) }

        assertEquals(entry, WeightEntrySaver.restore(saved!!))
        // No note stays no note, not an empty one
        val plain = entry.copy(note = null)
        assertEquals(plain, WeightEntrySaver.restore(with(WeightEntrySaver) { scope.save(plain) }!!))
        // No dialog open: nothing is saved, so none opens after the rotation
        assertNull(with(WeightEntrySaver) { scope.save(null) })
    }

    @Test
    fun theWaterLogBeingEditedSurvivesARotation() {
        val scope = SaverScope { true }
        val entry = WaterEntry(id = 3, date = LocalDate.of(2026, 12, 9), amountMl = 250.0, loggedAt = Instant.ofEpochMilli(1_765_000_000_000))

        assertEquals(entry, WaterEntrySaver.restore(with(WaterEntrySaver) { scope.save(entry) }!!))
        assertNull(with(WaterEntrySaver) { scope.save(null) })
    }
}
