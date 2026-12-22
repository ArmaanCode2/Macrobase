package com.macrobase.app.domain.usecase

import com.macrobase.app.domain.model.Barcode
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.repository.FoodRepository

/** The food a barcode belongs to: one of the user's own first, then a packaged one; null when neither has it. */
class FindFoodByBarcodeUseCase(private val foodRepository: FoodRepository) {
    suspend operator fun invoke(digits: String): Food? =
        if (Barcode.isValid(digits)) foodRepository.getFoodByBarcode(digits) else null
}
