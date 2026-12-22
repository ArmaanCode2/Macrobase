package com.macrobase.app.domain.model

import java.util.Locale

/** An amount of a food: [quantity] of [serving]. */
data class FoodPortion(val serving: Serving, val quantity: Double)

/**
 * The food ids that name no food (AGENTS.md section 4.2): a diary entry has one when its custom
 * food or recipe is gone or replaced. No food is ever looked up, or remembered, by them.
 */
object UnlinkedFoodIds {
    const val CUSTOM_FOOD = 100_000_000L
    const val RECIPE = Recipe.UNLINKED_FOOD_ID

    operator fun contains(foodId: Long): Boolean = foodId == CUSTOM_FOOD || foodId == RECIPE
}

/**
 * This food's servings, and "1 g" ("1 ml" for a drink) when it has no single-unit serving and can
 * scale one, so 250 g is typed as 250 (BUG-019).
 */
fun Food.servingsWithSingleUnit(): List<Serving> {
    val own = servings.ifEmpty { listOf(Serving(description = "100 g", gramWeight = 100.0, isDefault = true)) }
    // By name: "1 leaf" may weigh 1 g, but it does not read as grams
    if (own.any { it.description.trim().lowercase(Locale.ROOT) in setOf("1 g", "1 ml") }) return own
    val unit = if (servingBasis.contains("ml", ignoreCase = true)) ServingUnit.MILLILITERS else ServingUnit.GRAMS
    val single = Serving(description = "1 ${unit.displayName}", unit = unit, gramWeight = 1.0)
    return if (canScale(single)) own + single else own
}

/**
 * A catalog food that only offers "100 g" also offers "1 g", so its weight can be typed and is
 * remembered as typed. Most packaged products are like this: their source states no pack size, and
 * none is made up. A food with a household portion keeps the servings it has.
 */
fun Food.withTypedGrams(): Food {
    val onlyHundredGrams = isCatalogFood && servings.singleOrNull()?.gramWeight == Serving.LEGACY_CATALOG_PORTION_GRAMS
    return if (onlyHundredGrams) copy(servings = servingsWithSingleUnit()) else this
}
