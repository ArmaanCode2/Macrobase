package com.macrobase.app.domain.usecase

import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving

/**
 * [logged], what an entry says it held, with the secondary nutrients it never recorded (null)
 * filled from [food] as it is now, for [quantity] of [serving]. Older versions did not keep them.
 *
 * Calories and macros stay the logged ones even if the food changed since (AGENTS.md 1.4). A logged
 * 0.0 is a real zero and stays (BUG-037), and a food's 0.0 fills nothing in.
 */
internal fun nutritionFilledFrom(food: Food, logged: Nutrition, serving: Serving, quantity: Double): Nutrition {
    val stated = food.nutrition
    // A portion of the same name that weighs something else now was re-weighed since (cooked water,
    // catalog 2.5.0): its grams are not the food's grams any more, so the fill is scaled by the
    // entry's own calories, as the rank fills old entries. Per gram it would give an old, drier dosa
    // half of each nutrient
    val reweighed = serving !in food.servings && serving.hasKnownWeight &&
        food.servings.any { it.hasKnownWeight && it.description.trim().equals(serving.description.trim(), ignoreCase = true) }
    val now = if (reweighed && stated.calories > 0.0 && logged.calories > 0.0) {
        stated.scale(logged.calories / stated.calories)
    } else {
        food.nutritionFor(serving, quantity)
    }
    fun fill(nutrient: (Nutrition) -> Double?): Double? =
        nutrient(logged) ?: nutrient(stated)?.takeIf { it > 0.0 }?.let { nutrient(now) }
    return logged.copy(
        fiberGrams = fill { it.fiberGrams },
        sugarGrams = fill { it.sugarGrams },
        sodiumMg = fill { it.sodiumMg },
        saturatedFatGrams = fill { it.saturatedFatGrams },
        transFatGrams = fill { it.transFatGrams },
        cholesterolMg = fill { it.cholesterolMg },
        potassiumMg = fill { it.potassiumMg },
        calciumMg = fill { it.calciumMg },
        ironMg = fill { it.ironMg }
    )
}
