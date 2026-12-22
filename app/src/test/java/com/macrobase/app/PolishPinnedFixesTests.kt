package com.macrobase.app

import com.macrobase.app.domain.model.state.FoodDetailUiState
import com.macrobase.app.feature.detail.foodDetailIsWaiting
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Polish phase 2: small fixes to behaviour that tests already pinned. */
class PolishPinnedFixesTests {

    // The first frame is drawn before the food is asked for, and read "Food item not found"
    @Test
    fun foodDetailWaitsBeforeTheFoodWasAskedFor() {
        assertTrue(foodDetailIsWaiting(FoodDetailUiState()))
    }

    @Test
    fun foodDetailWaitsWhileTheFoodLoads() {
        assertTrue(foodDetailIsWaiting(FoodDetailUiState(isLoading = true)))
    }

    @Test
    fun aFoodThatWasNotFoundShowsItsMessageNotASpinner() {
        assertFalse(foodDetailIsWaiting(FoodDetailUiState(isLoading = false, errorMessage = "Food record not found")))
    }
}
