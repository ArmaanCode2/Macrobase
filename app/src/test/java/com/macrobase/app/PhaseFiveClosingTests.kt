package com.macrobase.app

import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.components.chartLeftPadding
import com.macrobase.app.core.designsystem.components.chartStepPick
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.basket.BasketItem
import com.macrobase.app.feature.basket.basketSingleDay
import com.macrobase.app.feature.recipes.RecipeEditState
import com.macrobase.app.feature.recipes.RecipeForm
import com.macrobase.app.feature.recipes.recipeEditView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Small rules added while closing phase 5: charts for a screen reader, the day Home opens on, a deleted recipe's form. */
class PhaseFiveClosingTests {

    private val day: LocalDate = LocalDate.of(2026, 12, 21)

    @Test
    fun aScreenReaderStepsThroughAChartFromItsNewestPoint() {
        assertEquals(6, chartStepPick(picked = null, count = 7, step = -1))
        assertEquals(5, chartStepPick(picked = 6, count = 7, step = -1))
        assertEquals(6, chartStepPick(picked = 5, count = 7, step = 1))
        // Nothing past either end, nor on an empty chart
        assertNull(chartStepPick(picked = 6, count = 7, step = 1))
        assertNull(chartStepPick(picked = 0, count = 7, step = -1))
        assertNull(chartStepPick(picked = null, count = 0, step = 1))
    }

    @Test
    fun aChartsLeftEdgeGrowsWithTheFontAndNeverShrinks() {
        assertEquals(34.dp, chartLeftPadding(34.dp, fontScale = 1f))
        assertEquals(68.dp, chartLeftPadding(34.dp, fontScale = 2f))
        assertEquals(34.dp, chartLeftPadding(34.dp, fontScale = 0.85f))
    }

    private fun item(date: LocalDate): BasketItem {
        val food = Food(id = 1L, uuid = "u", name = "Oats", nutrition = Nutrition(100.0, 1.0, 1.0, 1.0))
        val serving = Serving(description = "100 g", gramWeight = 100.0, isDefault = true)
        return BasketItem.create(food, serving, 1.0, food.nutrition, date, MealType.LUNCH)
    }

    @Test
    fun homeOpensOnTheDayTheWholeBasketWasFor() {
        assertEquals(day, basketSingleDay(listOf(item(day), item(day))))
        assertNull(basketSingleDay(listOf(item(day), item(day.minusDays(1)))))
        assertNull(basketSingleDay(emptyList()))
    }

    // Clearing the name to type it again took the fields away
    @Test
    fun aDeletedRecipesFieldsStayOnceTheyWereShown() {
        fun view(form: RecipeForm, kept: Boolean) =
            recipeEditView(7L, loadFinished = true, recipeFound = false, loadFailed = false, form = form, keptGoneFields = kept)

        assertEquals(RecipeEditState.Gone, view(RecipeForm(), kept = false).state)
        assertFalse(view(RecipeForm(), kept = false).showsFields)
        assertTrue(view(RecipeForm(name = "Dal"), kept = false).showsFields)
        assertTrue(view(RecipeForm(), kept = true).showsFields)
        assertFalse(view(RecipeForm(), kept = true).offersGoBack)
    }
}
