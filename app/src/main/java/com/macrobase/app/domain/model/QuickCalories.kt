package com.macrobase.app.domain.model

import java.util.UUID

/** The name an entry gets when the user types calories and no name. */
const val QUICK_CALORIES_NAME = "Quick calories"

/**
 * Calories typed without a food, as the food of a basket item. Its id is the one that names no food
 * (AGENTS.md section 4.2), so the entry it becomes always opens, edits and copies from its own
 * snapshot and is never taken for one of the user's foods. [nutrition] is one serving's.
 */
fun quickCaloriesFood(name: String, nutrition: Nutrition): Food = Food(
    id = UnlinkedFoodIds.CUSTOM_FOOD,
    uuid = UUID.randomUUID().toString(),
    source = FoodSource.CUSTOM_USER,
    name = name.trim().ifEmpty { QUICK_CALORIES_NAME },
    foodType = FoodType.CUSTOM,
    isUserOwned = true,
    nutrition = nutrition,
    servings = listOf(Serving(id = 1, description = "1 serving", unit = ServingUnit.SERVING, isDefault = true))
)

/**
 * Whether a logged entry states its calories and nothing else: typed as quick calories, with no
 * macros. Its 0 g of protein is not known to be none, so nothing may be concluded from it. The id
 * alone does not say so: a restored entry whose food is gone has it too, with its real macros.
 */
fun statesOnlyCalories(foodId: Long, calories: Double, proteinGrams: Double, carbsGrams: Double, fatGrams: Double): Boolean =
    foodId == UnlinkedFoodIds.CUSTOM_FOOD && calories > 0.0 && proteinGrams == 0.0 && carbsGrams == 0.0 && fatGrams == 0.0
