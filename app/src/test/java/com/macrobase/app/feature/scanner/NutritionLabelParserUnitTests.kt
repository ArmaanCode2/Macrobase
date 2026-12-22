package com.macrobase.app.feature.scanner

import org.junit.Assert.assertFalse
import android.graphics.Rect
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.model.scanner.ConfidenceLevel
import com.macrobase.app.domain.model.scanner.NutritionBasis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NutritionLabelParserUnitTests {

    private lateinit var parser: NutritionLabelParser

    @Before
    fun setUp() {
        parser = NutritionLabelParser()
    }

    @Test
    fun test1_StandardPer100gLabel() {
        val ocrText = """
            Nutrition Information
            Per 100 g
            Energy 500 kcal
            Protein 10 g
            Carbohydrate 60 g
            Total Sugars 15 g
            Fat 20 g
            Sodium 300 mg
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(NutritionBasis.PER_100_G, draft.detectedBasis)
        println("DRAFT CALORIES: ${draft.calories}")
        assertEquals(500.0, draft.calories!!.value, 0.01)
        assertEquals("kcal", draft.calories!!.unit)
        assertEquals("kcal", draft.calories!!.unit)

        assertNotNull(draft.protein)
        assertEquals(10.0, draft.protein!!.value, 0.01)

        assertNotNull(draft.carbs)
        assertEquals(60.0, draft.carbs!!.value, 0.01)

        assertNotNull(draft.sugar)
        assertEquals(15.0, draft.sugar!!.value, 0.01)

        assertNotNull(draft.fat)
        assertEquals(20.0, draft.fat!!.value, 0.01)

        assertNotNull(draft.sodium)
        assertEquals(300.0, draft.sodium!!.value, 0.01)

        assertNull(draft.fiber)
        assertNull(draft.cholesterol)
    }

    @Test
    fun test2_PerServingWithNormalizationToPer100g() {
        val ocrText = """
            Serving Size 30 g
            Energy 150 kcal
            Protein 5 g
            Carbohydrate 20 g
            Fat 6 g
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        // 30g serving normalized to 100g (100 / 30 = 3.3333x)
        assertEquals(NutritionBasis.PER_100_G, draft.detectedBasis)
        assertEquals(30.0, draft.servingGrams ?: 0.0, 0.01)

        assertNotNull(draft.calories)
        assertEquals(500.0, draft.calories!!.value, 0.1) // 150 * 100 / 30 = 500

        assertNotNull(draft.protein)
        assertEquals(16.67, draft.protein!!.value, 0.1) // 5 * 100 / 30 = 16.67

        assertNotNull(draft.carbs)
        assertEquals(66.67, draft.carbs!!.value, 0.1) // 20 * 100 / 30 = 66.67

        assertNotNull(draft.fat)
        assertEquals(20.0, draft.fat!!.value, 0.1) // 6 * 100 / 30 = 20.0
    }

    @Test
    fun test3_TwoColumnLabelPer100gAndPerServing() {
        val ocrText = """
            Nutritional Values Per 100g      Per Serving
            Energy             500 kcal      150 kcal
            Protein            10 g          3 g
            Carbohydrate       60 g          18 g
            Fat                20 g          6 g
            Sodium             500 mg        150 mg
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(NutritionBasis.PER_100_G, draft.detectedBasis)
        assertNotNull(draft.calories)
        assertEquals(500.0, draft.calories!!.value, 0.01)

        assertNotNull(draft.protein)
        assertEquals(10.0, draft.protein!!.value, 0.01)

        assertNotNull(draft.carbs)
        assertEquals(60.0, draft.carbs!!.value, 0.01)

        assertNotNull(draft.fat)
        assertEquals(20.0, draft.fat!!.value, 0.01)

        assertNotNull(draft.sodium)
        assertEquals(500.0, draft.sodium!!.value, 0.01)
    }

    @Test
    fun test4_DualEnergyKjAndKcal() {
        val ocrText = """
            Nutritional Values
            Per 100g
            Energy 1045 kJ / 250 kcal
            Protein 8 g
            Carbohydrate 45 g
            Total Fat 4 g
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertNotNull(draft.calories)
        assertEquals(250.0, draft.calories!!.value, 0.01)
    }

    @Test
    fun test5_OcrMisreadsNormalization() {
        val ocrText = """
            Energy 10O kcal
            Prote1n I.5 g
            Carbohydrat e 10.O g
            Sodlum 5O mg
            Cholestero1 1O mg
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertNotNull(draft.calories)
        assertEquals(100.0, draft.calories!!.value, 0.01) // 10O -> 100

        assertNotNull(draft.protein)
        assertEquals(1.5, draft.protein!!.value, 0.01) // I.5 -> 1.5

        assertNotNull(draft.carbs)
        assertEquals(10.0, draft.carbs!!.value, 0.01) // 10.O -> 10.0

        assertNotNull(draft.sodium)
        assertEquals(50.0, draft.sodium!!.value, 0.01) // 5O -> 50

        assertNotNull(draft.cholesterol)
        assertEquals(10.0, draft.cholesterol!!.value, 0.01) // 1O -> 10
    }

    @Test
    fun test4b_KjOnlyEnergyConversion() {
        val ocrText = """
            Energy 1045 kJ
            Protein 8 g
            Carbohydrate 45 g
            Fat 4 g
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertNotNull(draft.calories)
        // 1045 / 4.184 = 249.76 kcal -> ~249.8 kcal
        assertEquals(249.8, draft.calories!!.value, 0.2)
        assertTrue(draft.calories!!.isEstimated)
    }

    @Test
    fun test5_IndianPackagedFoodLabel() {
        val ocrText = """
            NUTRITION INFORMATION
            Approx. Values per 100g
            Energy 490 kcal
            Protein 7.0 g
            Total Carbohydrate 68.0 g
            Total Sugars 23.5 g
            Added Sugars 21.0 g
            Total Fat 21.0 g
            Saturated Fat 10.0 g
            Trans Fat 0 g
            Cholesterol 0 mg
            Sodium 240 mg
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(NutritionBasis.PER_100_G, draft.detectedBasis)
        assertEquals(490.0, draft.calories?.value ?: 0.0, 0.01)
        assertEquals(7.0, draft.protein?.value ?: 0.0, 0.01)
        assertEquals(68.0, draft.carbs?.value ?: 0.0, 0.01)
        assertEquals(23.5, draft.sugar?.value ?: 0.0, 0.01)
        assertEquals(21.0, draft.addedSugar?.value ?: 0.0, 0.01)
        assertEquals(21.0, draft.fat?.value ?: 0.0, 0.01)
        assertEquals(10.0, draft.saturatedFat?.value ?: 0.0, 0.01)
        assertEquals(0.0, draft.transFat?.value ?: 0.0, 0.01)
        assertEquals(0.0, draft.cholesterol?.value ?: 0.0, 0.01)
        assertEquals(240.0, draft.sodium?.value ?: 0.0, 0.01)
    }

    @Test
    fun test6_UkEuropeanSaltToSodiumEstimation() {
        val ocrText = """
            Typical Values per 100g
            Energy 360 kcal
            Fat 5.0 g
            Saturates 1.2 g
            Carbohydrate 70.0 g
            Sugars 3.5 g
            Fibre 8.0 g
            Protein 12.0 g
            Salt 0.76 g
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(360.0, draft.calories?.value ?: 0.0, 0.01)
        assertEquals(12.0, draft.protein?.value ?: 0.0, 0.01)
        assertEquals(70.0, draft.carbs?.value ?: 0.0, 0.01)
        assertEquals(5.0, draft.fat?.value ?: 0.0, 0.01)
        assertEquals(1.2, draft.saturatedFat?.value ?: 0.0, 0.01)
        assertEquals(8.0, draft.fiber?.value ?: 0.0, 0.01)
        assertEquals(3.5, draft.sugar?.value ?: 0.0, 0.01)

        assertNotNull(draft.salt)
        assertEquals(0.76, draft.salt!!.value, 0.01)

        // Estimated Sodium = 0.76 / 2.54 * 1000 ≈ 299.2 mg
        assertNotNull(draft.sodium)
        assertEquals(299.2, draft.sodium!!.value, 0.5)
        assertTrue(draft.sodium!!.isEstimated)
    }

    @Test
    fun test7_PartialLabelOnlySodiumDetected() {
        val ocrText = """
            Sodium 500 mg
            Ingredients list
            Batch #120349
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertNull(draft.calories)
        assertNull(draft.protein)
        assertNull(draft.carbs)
        assertNull(draft.fat)
        assertNotNull(draft.sodium)
        assertEquals(500.0, draft.sodium!!.value, 0.01)
        assertEquals(1, draft.recognizedFieldCount)
        assertTrue(draft.hasNutrientData)
    }

    @Test
    fun test8_LessThanValuesAndOvermatchFix() {
        val ocrText = """
            Per 100g
            Energy 200 kcal
            Protein 5 g
            Total Carbohydrate <1 g
            Sugars <0.5 g
            Fat < 1 g
            Natural flavors 50 mg
            Select harvest 10 mg
        """.trimIndent()

        val draft = parser.parseText(ocrText)
        
        // Check less than logic (value / 2)
        assertEquals(0.5, draft.carbs?.value ?: 0.0, 0.01)
        assertTrue(draft.carbs?.isEstimated == true)
        
        assertEquals(0.25, draft.sugar?.value ?: 0.0, 0.01)
        assertTrue(draft.sugar?.isEstimated == true)
        
        assertEquals(0.5, draft.fat?.value ?: 0.0, 0.01)
        assertTrue(draft.fat?.isEstimated == true)

        // Check overmatch fix ("Natural" should not match Sodium 'na', "Select" should not match Salt 'sel')
        assertNull(draft.sodium)
        assertNull(draft.salt)
    }

    @Test
    fun test9_LabelWithExtraUnrelatedAndBilingualText() {
        val ocrText = """
            MANUFACTURED BY ABC FOODS PVT LTD
            LIC NO. 10012022000123
            POIDS NET / NET WT 200g
            VALEURS NUTRITIONNELLES / NUTRITIONAL VALUES
            Per 100g
            ENERGIE / ENERGY 420 kcal
            PROTEINES / PROTEIN 8.4 g
            GLUCIDES / CARBOHYDRATE 54.0 g
            LIPIDES / FAT 18.0 g
            SODIUM 310 mg
            KEEP IN COOL PLACE
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(420.0, draft.calories?.value ?: 0.0, 0.01)
        assertEquals(8.4, draft.protein?.value ?: 0.0, 0.01)
        assertEquals(54.0, draft.carbs?.value ?: 0.0, 0.01)
        assertEquals(18.0, draft.fat?.value ?: 0.0, 0.01)
        assertEquals(310.0, draft.sodium?.value ?: 0.0, 0.01)
    }

    @Test
    fun test9_OcrSpacingAndCommaErrors() {
        val ocrText = """
            Per 100g
            Energy 245,5 kcal
            Protein 12,5 g
            Total Fat 3,8g
            Total Carbohydrate 40,2 g
            Sodium 120mg
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(245.5, draft.calories?.value ?: 0.0, 0.01)
        assertEquals(12.5, draft.protein?.value ?: 0.0, 0.01)
        assertEquals(3.8, draft.fat?.value ?: 0.0, 0.01)
        assertEquals(40.2, draft.carbs?.value ?: 0.0, 0.01)
        assertEquals(120.0, draft.sodium?.value ?: 0.0, 0.01)
    }

    @Test
    fun test10_2DSpatialBlockClusteringReconstruction() {
        // Simulates ML Kit splitting label names (left block) and values (right block) into separate lines
        val lines = listOf(
            // Left Column (Label Names)
            OcrLine("Energy", spatialBounds = NutritionLabelParser.SpatialBox(50, 100, 200, 130)),
            OcrLine("Protein", spatialBounds = NutritionLabelParser.SpatialBox(50, 140, 200, 170)),
            OcrLine("Total Fat", spatialBounds = NutritionLabelParser.SpatialBox(50, 180, 200, 210)),
            OcrLine("Total Carbohydrate", spatialBounds = NutritionLabelParser.SpatialBox(50, 220, 200, 250)),
            OcrLine("Sodium", spatialBounds = NutritionLabelParser.SpatialBox(50, 260, 200, 290)),

            // Right Column (Nutrient Values)
            OcrLine("500 kcal", spatialBounds = NutritionLabelParser.SpatialBox(300, 100, 450, 130)),
            OcrLine("10 g", spatialBounds = NutritionLabelParser.SpatialBox(300, 140, 450, 170)),
            OcrLine("20 g", spatialBounds = NutritionLabelParser.SpatialBox(300, 180, 450, 210)),
            OcrLine("60 g", spatialBounds = NutritionLabelParser.SpatialBox(300, 220, 450, 250)),
            OcrLine("500 mg", spatialBounds = NutritionLabelParser.SpatialBox(300, 260, 450, 290))
        )

        val ocrResult = OcrResult(
            fullText = lines.joinToString("\n") { it.text },
            blocks = emptyList(),
            lines = lines
        )

        val draft = parser.parse(ocrResult)

        // Verify that 2D spatial reconstruction correctly aligned every row
        assertNotNull("Calories must be extracted via 2D spatial alignment", draft.calories)
        assertEquals(500.0, draft.calories!!.value, 0.01)

        assertNotNull("Protein must be extracted via 2D spatial alignment", draft.protein)
        assertEquals(10.0, draft.protein!!.value, 0.01)

        assertNotNull("Fat must be extracted via 2D spatial alignment", draft.fat)
        assertEquals(20.0, draft.fat!!.value, 0.01)

        assertNotNull("Carbs must be extracted via 2D spatial alignment", draft.carbs)
        assertEquals(60.0, draft.carbs!!.value, 0.01)

        assertNotNull("Sodium must be extracted via 2D spatial alignment", draft.sodium)
        assertEquals(500.0, draft.sodium!!.value, 0.01)
    }

    @Test
    fun test11_PunctuationAndParenthesesDecorations() {
        val ocrText = """
            Per 100g
            Energy (kcal): 350
            Protein (g) = 14.5
            Carbohydrate (g) - 62.0
            Total Fat (g): 4.2
            Sodium (mg): 150
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(350.0, draft.calories?.value ?: 0.0, 0.01)
        assertEquals(14.5, draft.protein?.value ?: 0.0, 0.01)
        assertEquals(62.0, draft.carbs?.value ?: 0.0, 0.01)
        assertEquals(4.2, draft.fat?.value ?: 0.0, 0.01)
        assertEquals(150.0, draft.sodium?.value ?: 0.0, 0.01)
    }

    @Test
    fun test12_DifferentFieldOrder() {
        val ocrText = """
            Per 100g
            Sodium 400 mg
            Fat 15 g
            Carbohydrate 50 g
            Protein 8 g
            Calories 370
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(370.0, draft.calories?.value ?: 0.0, 0.01)
        assertEquals(8.0, draft.protein?.value ?: 0.0, 0.01)
        assertEquals(50.0, draft.carbs?.value ?: 0.0, 0.01)
        assertEquals(15.0, draft.fat?.value ?: 0.0, 0.01)
        assertEquals(400.0, draft.sodium?.value ?: 0.0, 0.01)
    }

    @Test
    fun test13_LargeLabelWithMicronutrients() {
        val ocrText = """
            Nutrition Facts
            Per 100g
            Calories 200
            Protein 10g
            Carbohydrates 30g
            Fat 4g
            Dietary Fiber 5g
            Total Sugars 8g
            Sodium 250mg
            Potassium 400mg
            Calcium 120mg
            Iron 3.5mg
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(200.0, draft.calories?.value ?: 0.0, 0.01)
        assertEquals(10.0, draft.protein?.value ?: 0.0, 0.01)
        assertEquals(30.0, draft.carbs?.value ?: 0.0, 0.01)
        assertEquals(4.0, draft.fat?.value ?: 0.0, 0.01)
        assertEquals(5.0, draft.fiber?.value ?: 0.0, 0.01)
        assertEquals(8.0, draft.sugar?.value ?: 0.0, 0.01)
        assertEquals(250.0, draft.sodium?.value ?: 0.0, 0.01)
        assertEquals(400.0, draft.potassium?.value ?: 0.0, 0.01)
        assertEquals(120.0, draft.calcium?.value ?: 0.0, 0.01)
        assertEquals(3.5, draft.iron?.value ?: 0.0, 0.01)
        assertTrue(draft.recognizedFieldCount >= 10)
    }

    @Test
    fun test14_SmallMinimalLabel() {
        val ocrText = """
            Per 100g
            Calories 90
            Protein 3g
            Fat 1g
        """.trimIndent()

        val draft = parser.parseText(ocrText)

        assertEquals(90.0, draft.calories?.value ?: 0.0, 0.01)
        assertEquals(3.0, draft.protein?.value ?: 0.0, 0.01)
        assertEquals(1.0, draft.fat?.value ?: 0.0, 0.01)
        assertNull(draft.carbs)
        assertNull(draft.sodium)
    }

    // ---------------------------------------------------------------------------------------
    // Audit of 13 Dec, BUG-002: a nutrient's grams are not the serving weight, and salt and kJ
    // are turned into sodium and kcal from the columns as they are once the swap has run
    // ---------------------------------------------------------------------------------------

    // "8g" is the fat, not the serving: read as 8 g, every value was scaled by 100 / 8
    @Test
    fun aNutrientsGramsOnAPerServingLineAreNotTheServingWeight() {
        val draft = parser.parseText(
            """
            Nutrition Facts
            Amount per serving: Fat 8g
            Energy 150 kcal
            Protein 24 g
            Carbohydrate 12 g
            """.trimIndent()
        )

        assertNull(draft.servingGrams)
        assertEquals(8.0, draft.fat!!.value, 0.01)
        assertEquals(24.0, draft.protein!!.value, 0.01)
    }

    @Test
    fun aNutrientNamedBeforePerServingIsNotTheServingWeight() {
        val draft = parser.parseText(
            """
            Nutrition Facts
            Protein per serving 24 g
            Energy 150 kcal
            Fat 8 g
            """.trimIndent()
        )

        assertNull(draft.servingGrams)
        assertEquals(24.0, draft.protein!!.value, 0.01)
    }

    // A gram figure that comes before any nutrient on the line is still the serving
    @Test
    fun aServingWeightBeforeTheNutrientsStillCounts() {
        val draft = parser.parseText(
            """
            Nutrition Facts
            Per serving 30 g: protein 6 g
            Energy 150 kcal
            Fat 8 g
            """.trimIndent()
        )

        assertEquals(30.0, draft.servingGrams ?: 0.0, 0.01)
    }

    /**
     * A label printed per 100 g first under a header that says per serving first (the report's
     * second case): 1800 kJ and 1.5 g salt per 100 g, 540 kJ and 0.45 g per 30 g serving.
     */
    private fun swappedSaltAndKilojouleLabel(header: OcrLine): OcrResult {
        val lines = listOf(
            makeLine("NUTRITION INFORMATION", 50, 20, 600, 50),
            makeLine("Serving Size: 30g", 50, 60, 300, 90),
            header,
            makeLine("Energy 1800 kJ 540 kJ", 50, 140, 650, 170),
            makeLine("Protein 20.0 g 6.0 g", 50, 180, 650, 210),
            makeLine("Carbohydrates 50.0 g 15.0 g", 50, 220, 650, 250),
            makeLine("Total Fat 10.0 g 3.0 g", 50, 260, 650, 290),
            makeLine("Salt 1.5 g 0.45 g", 50, 300, 650, 330)
        )
        return OcrResult(fullText = lines.joinToString("\n") { it.text }, blocks = emptyList(), lines = lines)
    }

    // The header read as one block, so the parser's own column check (5a) swaps the columns.
    // Sodium from salt and kcal from kJ were worked out before that, from the serving column
    @Test
    fun saltAndKilojoulesAreConvertedFromTheColumnsTheParserSwapped() {
        val header = "Nutrients Per Serving (30g) Per 100g"
        val box = Rect(50, 100, 650, 130)
        val spatial = NutritionLabelParser.SpatialBox(50, 100, 650, 130)
        val oneBlock = OcrLine(text = header, boundingBox = box, spatialBounds = spatial, elements = listOf(OcrElement(text = header, boundingBox = box, spatialBounds = spatial)))

        val draft = parser.parse(swappedSaltAndKilojouleLabel(oneBlock))

        assertTrue(draft.warnings.any { it.contains("swapped based on serving relationship") })
        assertEquals(20.0, draft.protein!!.value, 0.01)
        assertEquals(1.5, draft.salt!!.value, 0.01)
        // 1.5 g of salt is 590.6 mg of sodium; 0.45 g (the serving's) gave 177.2 mg
        assertEquals(590.6, draft.sodium!!.value, 0.5)
        assertTrue(draft.warnings.contains("Sodium estimated from 1.5g Salt (590.6 mg)"))
        // 1800 kJ is 430.2 kcal; the note said "from 540.0 kJ (129.1 kcal)", the serving's
        assertEquals(430.2, draft.calories!!.value, 0.5)
        assertEquals(1800.0, draft.caloriesKj!!.value, 0.01)
        assertTrue(draft.warnings.contains("Calories converted from 1800.0 kJ (430.2 kcal)"))
        assertEquals(129.1, draft.perServingValues.getValue("calories").value, 0.1)
    }

    // With word boxes the table detector swaps the columns itself, before any of this: still right
    @Test
    fun saltAndKilojoulesStayRightWhenTheTableDetectorSwapsTheColumns() {
        val draft = parser.parse(swappedSaltAndKilojouleLabel(makeLine("Nutrients Per Serving (30g) Per 100g", 50, 100, 650, 130)))

        assertTrue(draft.warnings.any { it.contains("swapped based on serving relationship") })
        assertEquals(1.5, draft.salt!!.value, 0.01)
        assertEquals(590.6, draft.sodium!!.value, 0.5)
        assertEquals(430.2, draft.calories!!.value, 0.5)
    }

    // ---------------------------------------------------------------------------------------
    // Review of the BUG-002 fix: a serving line whose description holds a nutrient's word keeps its
    // weight, and the guard knows the parser's other languages
    // ---------------------------------------------------------------------------------------

    /** A label whose serving line is [servingLine], with its values per serving. */
    private fun labelServedAs(servingLine: String) = """
        Nutrition Facts
        $servingLine
        Energy 210 kcal
        Protein 20 g
        Carbohydrate 22 g
        Total Fat 7 g
    """.trimIndent()

    // The guard used to cut at any nutrient's word before the figure, so "Protein Bar" lost its 60 g
    // and the values could not be turned into per 100 g
    @Test
    fun aServingDescribedWithANutrientsWordKeepsItsWeight() {
        val draft = parser.parseText(labelServedAs("Serving Size: 1 Protein Bar (60g)"))

        assertEquals(60.0, draft.servingGrams ?: 0.0, 0.01)
        // 22 g in a 60 g serving is 36.7 g per 100 g, and 7 g is 11.7 g
        assertEquals(36.7, draft.carbs!!.value, 0.1)
        assertEquals(11.7, draft.fat!!.value, 0.1)
    }

    @Test
    fun everyServingDescriptionWithANutrientsWordKeepsItsWeight() {
        val cases = mapOf(
            "Serving size (protein bar) 45 g" to 45.0,
            "Serving size: 2 Energy Balls (40 g)" to 40.0,
            "Serving size: 1 Sugar Free Bar (40 g)" to 40.0,
            "Serving size: 3 Fat-free crackers (30g)" to 30.0,
            "Serving size: 1 Salt & Vinegar pack (25 g)" to 25.0,
            "Per serving: Carbonara (300g)" to 300.0
        )
        for ((line, grams) in cases) {
            assertEquals(line, grams, parser.parseText(labelServedAs(line)).servingGrams ?: 0.0, 0.01)
        }
    }

    // A nutrient's word right before the figure still means the figure is the nutrient's
    @Test
    fun aNutrientNamedRightBeforeItsGramsIsStillNotTheServing() {
        for (line in listOf("Amount per serving: Fat 8g", "Protein per serving 24 g", "Protein (per serving) 24 g", "Sugars: 12 g per serving")) {
            assertNull(line, parser.parseText(labelServedAs(line)).servingGrams)
        }
    }

    // The guard used to know only English words: "Fett pro Portion 8 g" became an 8 g serving (x12.5)
    @Test
    fun aNutrientInAnotherLanguageIsNotTheServing() {
        val lines = listOf(
            "Fett pro Portion 8 g",
            "Eiweiss pro Portion 24 g",
            "Matieres grasses par portion 8 g",
            "Mati\u00e8res grasses par portion 8 g",
            "Kohlenhydrate je Portion 30 g"
        )
        for (line in lines) {
            val draft = parser.parseText(
                """
                Naehrwerte
                $line
                Energie 150 kcal
                """.trimIndent()
            )
            assertNull(line, draft.servingGrams)
        }
    }

    // In another language a serving weight before the nutrients still counts
    @Test
    fun aServingWeightInAnotherLanguageStillCounts() {
        val draft = parser.parseText(
            """
            Naehrwerte
            Pro Portion 30 g: Fett 8 g
            Energie 150 kcal
            """.trimIndent()
        )

        assertEquals(30.0, draft.servingGrams ?: 0.0, 0.01)
    }

    /** The table detector reads the serving from [servingLine] above a two-column table. */
    private fun tableServedAs(servingLine: String): OcrResult {
        val lines = listOf(
            makeLine("NUTRITION INFORMATION", 50, 20, 600, 50),
            makeLine(servingLine, 50, 60, 600, 90),
            makeLine("Nutrients Per 100g Per Serving", 50, 100, 650, 130),
            makeLine("Energy 350 kcal 210 kcal", 50, 140, 650, 170),
            makeLine("Protein 33.3 g 20.0 g", 50, 180, 650, 210),
            makeLine("Carbohydrates 36.7 g 22.0 g", 50, 220, 650, 250),
            makeLine("Total Fat 11.7 g 7.0 g", 50, 260, 650, 290)
        )
        return OcrResult(fullText = lines.joinToString("\n") { it.text }, blocks = emptyList(), lines = lines)
    }

    // The camera path's table detector had the same serving pattern and no reading of these lines at
    // all; its serving weight drives its own column check
    @Test
    fun theTableDetectorReadsAServingDescribedWithANutrientsWord() {
        val cases = mapOf(
            "Serving Size: 1 Protein Bar (60g)" to 60.0,
            "Serving size (protein bar) 45 g" to 45.0,
            "Serving size: 2 Energy Balls (40 g)" to 40.0
        )
        for ((line, grams) in cases) {
            assertEquals(line, grams, SpatialTableDetector().detectAndReconstruct(tableServedAs(line)).servingMassG ?: 0.0, 0.01)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Review of 8d2c60b, item 17: the serving line is never also a nutrient's row
    // ---------------------------------------------------------------------------------------

    // "Serving Size: 1 Protein Bar (60g)" was also read as the protein row: 60 g of protein in a
    // 60 g serving, 100 g per 100 g
    @Test
    fun theServingLineIsNeverAlsoTheNutrientsRow() {
        val draft = parser.parseText(labelServedAs("Serving Size: 1 Protein Bar (60g)"))

        // 20 g in a 60 g serving is 33.3 g per 100 g
        assertEquals(33.3, draft.protein!!.value, 0.1)
        assertEquals(20.0, draft.perServingValues.getValue("protein").value, 0.01)
    }

    @Test
    fun aServingLineNamingANutrientGivesThatNutrientNoValueOfItsOwn() {
        val cases = mapOf(
            "Serving Size: 1 Protein Bar (60g)" to "protein",
            "Serving size: 1 Sugar Free Bar (40 g)" to "sugar",
            "Serving size: 3 Fat-free crackers (30g)" to "fat"
        )
        for ((line, nutrient) in cases) {
            val draft = parser.parseText(
                """
                Nutrition Facts
                $line
                Energy 210 kcal
                """.trimIndent()
            )
            assertTrue(line, draft.servingGrams != null)
            assertFalse("$line: ${draft.perServingValues.keys}", draft.perServingValues.containsKey(nutrient))
            assertFalse("$line: ${draft.per100gValues.keys}", draft.per100gValues.containsKey(nutrient))
        }
    }

    // The serving line was dropped whole, and every nutrient printed on it with it
    @Test
    fun aNutrientOnTheServingLineIsStillRead() {
        fun values(line: String) = parser.parseText("Nutrition Facts\n$line").let { draft ->
            listOf("calories", "protein", "fat").associateWith { draft.perServingValues[it]?.value }.filterValues { it != null }
        }

        assertEquals(mapOf("protein" to 6.0), values("Per serving (30 g): Protein 6 g"))
        assertEquals(mapOf("calories" to 120.0, "protein" to 6.0, "fat" to 3.0), values("Per serving (30 g): Energy 120 kcal, Protein 6 g, Fat 3 g"))
        assertEquals(mapOf("calories" to 120.0, "protein" to 6.0), values("Per 30 g serving: Energy 120 kcal, Protein 6 g"))
        assertEquals(mapOf("calories" to 120.0, "protein" to 6.0, "fat" to 2.0), values("Serving size 30g Calories 120 Total Fat 2g Protein 6g"))
        assertEquals(mapOf("calories" to 120.0), values("Amount per serving (30 g) Calories 120"))
        assertEquals(mapOf("calories" to 120.0), values("Energy per portion 120 kcal"))
        assertEquals(mapOf("fat" to 8.0), values("Per portion: Fat 8 g"))
    }

    // Real labels print the accents; the word lists have none, so these were never read
    @Test
    fun accentedNutrientNamesAreRead() {
        val french = parser.parseText(
            "Valeurs nutritionnelles pour 100 g\n\u00c9nergie 350 kcal\nMati\u00e8res grasses 12 g\nGlucides 40 g\nProt\u00e9ines 8,5 g"
        )
        assertEquals(350.0, french.calories?.value ?: -1.0, 0.01)
        assertEquals(12.0, french.fat?.value ?: -1.0, 0.01)
        assertEquals(40.0, french.carbs?.value ?: -1.0, 0.01)
        assertEquals(8.5, french.protein?.value ?: -1.0, 0.01)

        val german = parser.parseText("N\u00e4hrwerte pro 100 g\nBrennwert 350 kcal\nFett 12 g\nEiwei\u00df 8,5 g")
        assertEquals(8.5, german.protein?.value ?: -1.0, 0.01)
        // On the serving line too
        val servingLine = parser.parseText("Valeurs nutritionnelles\nPar portion (30 g): Prot\u00e9ines 6 g")
        assertEquals(30.0, servingLine.servingGrams ?: 0.0, 0.01)
        assertTrue((servingLine.protein?.value ?: 0.0) > 0.0)
        // Units and other scripts keep their signs
        assertEquals("12 \u00b5g", NutritionLabelParser.withoutLatinAccents("12 \u00b5g"))
        assertEquals("\u0926\u0941\u0927", NutritionLabelParser.withoutLatinAccents("\u0926\u0941\u0927"))
    }

    // A weight in ounces, or one the camera misread, is not the nutrient the serving is named after
    @Test
    fun aServingWithoutAGramWeightGivesItsNutrientNoValue() {
        val servings = listOf(
            "Serving Size: 1 Protein Bar (609)", "Serving Size: 1 Protein Bar (2.1 oz)", "Serving Size: 1 Protein Shake (11 fl oz)",
            "Serving Size: 2 Energy Balls (1.4 oz)", "Serving Size: 3 Fat-free crackers (1 oz)", "Serving Size: 1 Protein Bar",
            "Whey Protein Serving size 1 scoop (30 g) Servings per container 33",
            "12 servings per container Serving size 1 bar (40g) Amount per serving Calories"
        )
        for (line in servings) {
            val draft = parser.parseText("Nutrition Facts\n$line\nCalories 200\nTotal Fat 5 g\nProtein 20 g")
            assertEquals(line, 200.0, draft.perServingValues["calories"]?.value ?: -1.0, 0.01)
            assertEquals(line, 5.0, draft.perServingValues["fat"]?.value ?: -1.0, 0.01)
            assertEquals(line, 20.0, draft.perServingValues["protein"]?.value ?: -1.0, 0.01)
        }
        // The nutrients after such a serving still count
        val oneLine = parser.parseText("Nutrition Facts\nServing size 2 cookies Calories 120 Protein 3 g")
        assertEquals(120.0, oneLine.perServingValues["calories"]?.value ?: -1.0, 0.01)
        assertEquals(3.0, oneLine.perServingValues["protein"]?.value ?: -1.0, 0.01)
    }

    // Its weight is still the serving's, never a nutrient's figure or the energy
    @Test
    fun aServingLineWithNutrientsStillGivesTheServing() {
        for (line in listOf("Per serving (30 g): Protein 6 g", "Per 30 g serving: Energy 120 kcal, Protein 6 g", "Serving size 30g Calories 120 Total Fat 2g Protein 6g")) {
            assertEquals(line, 30.0, parser.parseText("Nutrition Facts\n$line").servingGrams ?: 0.0, 0.01)
        }
        for (line in listOf("Energy per portion 120 kcal", "Per portion: Fat 8 g", "Protein per portion 24 g", "Energy (kcal) per portion 120", "Per portion: 120 kcal", "Carbohydrate, per portion 24 g")) {
            val draft = parser.parseText("Nutrition Facts\n$line")
            assertNull(line, draft.servingGrams)
            // The energy is not the serving's size either
            assertEquals(line, 1.0, draft.servingSize ?: 1.0, 0.0)
        }
    }

    // Printed under the column headers, where the table detector looks for rows
    @Test
    fun theCameraPathSkipsAServingLineUnderTheHeaders() {
        val lines = listOf(
            makeLine("NUTRITION INFORMATION", 50, 20, 600, 50),
            makeLine("Nutrients Per 100g Per Serving", 50, 60, 650, 90),
            makeLine("Serving Size: 1 Protein Bar (60g)", 50, 100, 600, 130),
            makeLine("Energy 350 kcal 210 kcal", 50, 140, 650, 170),
            makeLine("Protein 33.3 g 20.0 g", 50, 180, 650, 210)
        )
        val draft = parser.parse(OcrResult(fullText = lines.joinToString("\n") { it.text }, blocks = emptyList(), lines = lines))

        assertEquals(60.0, draft.servingGrams ?: 0.0, 0.01)
        assertEquals(33.3, draft.protein!!.value, 0.1)
    }

    // The camera path, with word boxes and its own table detector
    @Test
    fun theCameraPathNeverTakesTheServingLineForTheNutrientsRow() {
        val draft = parser.parse(tableServedAs("Serving Size: 1 Protein Bar (60g)"))

        assertEquals(60.0, draft.servingGrams ?: 0.0, 0.01)
        assertEquals(33.3, draft.protein!!.value, 0.1)
    }

    @Test
    fun theTableDetectorTakesNoNutrientsGramsForTheServing() {
        for (line in listOf("Serving size: Protein 24 g", "Serving size: Fett 8 g")) {
            assertNull(line, SpatialTableDetector().detectAndReconstruct(tableServedAs(line)).servingMassG)
        }
    }

    private fun makeLine(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrLine {
        val words = Regex("\\S+").findAll(text).toList()
        val charWidth = (right - left).toFloat() / text.length.coerceAtLeast(1)
        val elements = words.map { m ->
            val wLeft = (left + m.range.first * charWidth).toInt()
            val wRight = (left + (m.range.last + 1) * charWidth).toInt()
            OcrElement(text = m.value, boundingBox = Rect(wLeft, top, wRight, bottom), spatialBounds = NutritionLabelParser.SpatialBox(wLeft, top, wRight, bottom))
        }
        return OcrLine(text = text, boundingBox = Rect(left, top, right, bottom), spatialBounds = NutritionLabelParser.SpatialBox(left, top, right, bottom), elements = elements)
    }
}
