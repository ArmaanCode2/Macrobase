package com.macrobase.app

import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.feature.weight.WeightChangeTone
import com.macrobase.app.feature.weight.weightChangeColor
import com.macrobase.app.feature.weight.weightChangeTone
import org.junit.Assert.assertEquals
import org.junit.Test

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
}
