package com.macrobase.app.feature.scanner

import com.macrobase.app.domain.model.scanner.ConfidenceLevel
import com.macrobase.app.domain.model.scanner.NutritionBasis
import com.macrobase.app.domain.model.scanner.NutritionLabelDraft
import com.macrobase.app.domain.model.scanner.ParsedNutrientValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit of 13 Dec, BUG-013: fibre, trans fat, cholesterol and sodium read in grams are range
 * checked like the other values, so an impossible read is a critical warning and marked for review.
 */
class ScanRangeCheckTests {

    private fun per100g(value: Double, unit: String) = ParsedNutrientValue(value, unit, NutritionBasis.PER_100_G)

    private fun draft(
        fiber: ParsedNutrientValue? = null,
        transFat: ParsedNutrientValue? = null,
        cholesterol: ParsedNutrientValue? = null,
        sodium: ParsedNutrientValue? = null,
        carbs: ParsedNutrientValue? = null
    ) = NutritionLabelDraft(
        detectedBasis = NutritionBasis.PER_100_G,
        fiber = fiber,
        transFat = transFat,
        cholesterol = cholesterol,
        sodium = sodium,
        carbs = carbs
    )

    // "15 g" read as "150 g" when the decimal point is lost
    @Test
    fun fibreOver100gPer100gIsCriticalAndMarkedForReview() {
        val checked = assembleScanWarnings(draft(fiber = per100g(150.0, "g")), qualityWarnings = emptyList())

        assertTrue(checked.criticalWarnings.any { it.contains("Fiber exceeds 100g per 100g") })
        assertTrue(checked.fiber!!.needsReview)
        assertEquals(ConfidenceLevel.LOW, checked.fiber!!.confidence)
    }

    @Test
    fun fibreIsJudgedThroughTheServingWeight() {
        // 40 g of fibre in a 30 g serving is 133 g per 100 g
        val serving = NutritionLabelDraft(detectedBasis = NutritionBasis.PER_SERVING, servingGrams = 30.0, fiber = ParsedNutrientValue(40.0, "g"))

        assertTrue(withRangeWarnings(serving).criticalWarnings.any { it.contains("Fiber exceeds 100g") })
    }

    // EU labels state carbohydrate without fibre, so more fibre than carbohydrate is real (chia, bran)
    @Test
    fun moreFibreThanCarbohydrateIsNotAWarning() {
        val chia = withRangeWarnings(draft(fiber = per100g(34.0, "g"), carbs = per100g(2.0, "g")))

        assertTrue(chia.criticalWarnings.isEmpty())
        assertFalse(chia.fiber!!.needsReview)
    }

    // "trans fat" holds "fat": it must say trans fat, not fat
    @Test
    fun transFatOver100gPer100gSaysTransFat() {
        val checked = withRangeWarnings(draft(transFat = per100g(150.0, "g")))

        assertTrue(checked.criticalWarnings.any { it.contains("Trans fat exceeds 100g per 100g") })
        assertFalse(checked.criticalWarnings.any { it.startsWith("Fat exceeds") })
        assertTrue(checked.transFat!!.needsReview)
    }

    @Test
    fun cholesterolNoFoodCouldHaveIsCritical() {
        // Brain, the richest food, has about 3,100 mg per 100 g
        val misread = withRangeWarnings(draft(cholesterol = per100g(31000.0, "mg")))
        assertTrue(misread.criticalWarnings.any { it.contains("Cholesterol unusually high") })
        assertTrue(misread.cholesterol!!.needsReview)

        val eggYolk = withRangeWarnings(draft(cholesterol = per100g(1085.0, "mg")))
        assertTrue(eggYolk.criticalWarnings.isEmpty())
    }

    @Test
    fun cholesterolReadInGramsIsJudgedInMilligrams() {
        assertTrue(withRangeWarnings(draft(cholesterol = per100g(12.0, "g"))).criticalWarnings.any { it.contains("Cholesterol unusually high") })
        assertTrue(withRangeWarnings(draft(cholesterol = per100g(0.4, "g"))).criticalWarnings.isEmpty())
    }

    // Sodium read in grams skipped the check, which only knew milligrams
    @Test
    fun sodiumReadInGramsIsJudgedInMilligrams() {
        val impossible = withRangeWarnings(draft(sodium = per100g(50.0, "g")))
        assertTrue(impossible.criticalWarnings.any { it.contains("Sodium unusually high") })
        assertTrue(impossible.sodium!!.needsReview)

        val salty = withRangeWarnings(draft(sodium = per100g(2.4, "g")))
        assertTrue(salty.criticalWarnings.isEmpty())
        assertFalse(salty.sodium!!.needsReview)
    }

    @Test
    fun aNegativeFibreIsCritical() {
        assertTrue(withRangeWarnings(draft(fiber = per100g(-3.0, "g"))).criticalWarnings.any { it.contains("fiber cannot be negative") })
    }

    @Test
    fun theValidatorKnowsTheNewLimits() {
        val validator = NutritionValidator()
        val per100g = NutritionBasis.PER_100_G

        assertEquals("Fiber exceeds 100g per 100g (101.0 g)", validator.checkRangeSanity("fiber", 101.0, "g", per100g))
        assertNull(validator.checkRangeSanity("fiber", 100.0, "g", per100g))
        assertEquals("Trans fat exceeds 100g per 100g (120.0 g)", validator.checkRangeSanity("trans fat", 120.0, "g", per100g))
        assertNull(validator.checkRangeSanity("cholesterol", 5000.0, "mg", per100g))
        assertEquals("Cholesterol unusually high (5001.0 mg per 100g)", validator.checkRangeSanity("cholesterol", 5001.0, "mg", per100g))
        assertEquals("Sodium unusually high (41000.0 mg per 100g)", validator.checkRangeSanity("sodium", 41.0, "g", per100g))
        assertNull(validator.checkRangeSanity("sodium", 40.0, "g", per100g))
    }
}
