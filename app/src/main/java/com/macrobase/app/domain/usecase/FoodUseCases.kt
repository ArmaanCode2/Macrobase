package com.macrobase.app.domain.usecase

import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.model.UnlinkedFoodIds
import com.macrobase.app.domain.model.FoodPortion
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.repository.FoodRepository

/**
 * Use case to search foods across all registered data providers and custom user foods.
 */
class SearchFoodsUseCase(
    private val foodRepository: FoodRepository
) {
    suspend operator fun invoke(query: String, limit: Int = 30): List<Food> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            return emptyList()
        }
        return foodRepository.searchFoods(trimmed, limit)
    }
}

/**
 * Use case to retrieve detailed information for a food item by its internal ID.
 */
class GetFoodDetailsUseCase(
    private val foodRepository: FoodRepository
) {
    suspend operator fun invoke(foodId: Long): Food? {
        return foodRepository.getFoodById(foodId)
    }
}

/**
 * Use case to retrieve all available portion/serving options for a specific food.
 */
class GetFoodServingsUseCase(
    private val foodRepository: FoodRepository
) {
    suspend operator fun invoke(foodId: Long): List<Serving> {
        return foodRepository.getFoodServings(foodId)
    }
}

/**
 * The serving and amount a food was last logged with, so its page can open there. Null when it was
 * never logged, when the id was another food's then (ids from an older catalog can name another
 * food now, as FoodRepositoryImpl.getRecentFoods checks), when no serving of the food is that one,
 * or when the amount meant something else then: until version 1.2.2 "100 g" was typed as 150 for
 * 150 g, which is 150 times 100 g now. What the entry itself says it held tells the two apart.
 */
class GetLastPortionUseCase(
    private val diaryRepository: DiaryRepository
) {
    suspend operator fun invoke(food: Food): FoodPortion? {
        if (food.id in UnlinkedFoodIds) return null
        val last = diaryRepository.getLastEntryForFood(food.id) ?: return null
        if (!food.isSameFoodAs(last.food)) return null
        if (!last.quantity.isFinite() || last.quantity <= 0.0) return null
        val serving = food.servingLike(last.serving) ?: return null
        if (!sameAmountOfFood(food.nutritionFor(serving, last.quantity), last.calculatedNutrition)) return null
        return FoodPortion(serving, last.quantity)
    }

    /**
     * Whether [now], the portion worked out today, is about what was [logged] with it. Wide enough for
     * a corrected label or a portion weighed again; an old amount is off by the serving's own grams,
     * 100 times for "100 g" and still 3 times for a 3 g one. Not alike only means the usual portion.
     */
    private fun sameAmountOfFood(now: Nutrition, logged: Nutrition): Boolean =
        listOf<(Nutrition) -> Double>({ it.calories }, { it.proteinGrams }, { it.carbsGrams }, { it.fatGrams })
            // The largest one stated both times: a food's 0.1 g of fat says little about its amount
            .filter { it(now) > 0.0 && it(logged) > 0.0 }
            .maxByOrNull { it(logged) }
            ?.let { it(now) / it(logged) in 1.0 / MOST_TIMES_APART..MOST_TIMES_APART }
            ?: true

    private companion object {
        const val MOST_TIMES_APART = 2.0
    }
}

/**
 * Pure business logic use case to calculate scaled nutritional values for a selected portion.
 * Does not depend on UI or database.
 */
class CalculateNutritionForServingUseCase {
    operator fun invoke(food: Food, serving: Serving, userQuantity: Double): Nutrition =
        food.nutritionFor(serving, userQuantity)
}
