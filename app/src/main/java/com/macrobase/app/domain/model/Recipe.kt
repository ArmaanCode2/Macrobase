package com.macrobase.app.domain.model

import kotlin.math.roundToInt
import java.time.Instant

/**
 * Domain model representing a single ingredient item within a composite recipe.
 */
data class RecipeIngredient(
    val id: Long = 0,
    val food: Food,
    val serving: Serving,
    val quantity: Double,
    /**
     * Nutrition of one unit of [quantity], saved with the recipe so later edits to the
     * source food never change a saved recipe.
     */
    val snapshotPerUnit: Nutrition? = null
) {
    val nutrition: Nutrition
        get() = snapshotPerUnit?.scale(quantity) ?: food.nutritionFor(serving, quantity)
}

/**
 * Domain model representing a composite recipe.
 *
 * Implements automatic per-serving nutrition calculation across all ingredients.
 */
data class Recipe(
    val id: Long = 0,
    val uuid: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val servingsProduced: Int = 1,
    val ingredients: List<RecipeIngredient> = emptyList(),
    val instructions: String? = null,
    val createdAt: Instant = Instant.now(),
    /**
     * Per-serving nutrition stored with the recipe. Used only when the ingredient list is
     * unavailable: recipes saved before ingredients were persisted kept just these values.
     */
    val savedNutritionPerServing: Nutrition? = null,
    /** What the whole recipe weighs once cooked, in grams; null when it was not weighed. */
    val cookedWeightGrams: Double? = null
) {
    private val servingsDivisor: Double
        get() = if (servingsProduced > 0) servingsProduced.toDouble() else 1.0

    /**
     * Total composite nutritional facts across all ingredients.
     */
    val totalNutrition: Nutrition
        get() {
            if (ingredients.isEmpty() && savedNutritionPerServing != null) {
                return savedNutritionPerServing.scale(servingsDivisor)
            }
            return ingredients.fold(Nutrition.ZERO) { acc, ing -> acc + ing.nutrition }
        }

    /**
     * Nutrition per single serving produced by this recipe.
     */
    val nutritionPerServing: Nutrition
        get() {
            if (ingredients.isEmpty() && savedNutritionPerServing != null) return savedNutritionPerServing
            return totalNutrition.scale(1.0 / servingsDivisor)
        }

    /** What one serving weighs, or null when the cooked recipe was not weighed. */
    val gramsPerServing: Double?
        get() = cookedWeightGrams?.takeIf { it.isFinite() && it > 0.0 }?.let { it / servingsDivisor }

    /**
     * What this recipe is logged in: servings, and "1 g" when the cooked recipe was weighed. A
     * serving of a recipe that was not weighed has no gram weight, as in every entry logged before.
     */
    val servingsToLog: List<Serving>
        get() = toFood().servings.map { if (gramsPerServing == null) it.copy(gramWeight = 0.0) else it }

    /**
     * Converts Recipe into standard Food model for diary logging. With a cooked weight its serving
     * weighs its share of the pot and "1 g" is offered too (AGENTS.md section 2.1 does the rest).
     */
    fun toFood(): Food {
        val serving = Serving(
            id = 1,
            // Same label as diary entries for recipes, so a logged serving matches this one
            description = "Serving",
            unit = ServingUnit.SERVING,
            quantity = 1.0,
            gramWeight = gramsPerServing ?: 100.0,
            isDefault = true
        )
        val gram = Serving(id = 2, description = "1 g", unit = ServingUnit.GRAMS, quantity = 1.0, gramWeight = 1.0)

        return Food(
            id = FOOD_ID_OFFSET + id,
            uuid = uuid,
            source = FoodSource.RECIPE,
            name = name,
            category = "My Recipes",
            foodType = FoodType.RECIPE_COMPOSITE,
            isUserOwned = true,
            nutrition = nutritionPerServing,
            servings = if (gramsPerServing == null) listOf(serving) else listOf(serving, gram)
        )
    }

    companion object {
        /**
         * Logged recipes get food ids in their own range (AGENTS.md section 4.2), so a diary
         * entry for recipe #1 can never be mistaken for custom food #1. Entries logged by
         * earlier versions used the raw recipe id.
         */
        const val FOOD_ID_OFFSET = 200_000_000L
        const val FOOD_ID_RANGE_END = FOOD_ID_OFFSET + 100_000_000L

        /** Food id for a restored recipe entry whose recipe could not be identified. */
        const val UNLINKED_FOOD_ID = FOOD_ID_OFFSET

        /**
         * The amount of [serving] that is one serving of a recipe: 1, or the grams one serving
         * weighs. Never 0, which could not be logged.
         */
        fun oneServingIn(serving: Serving, gramsPerServing: Double?): Double =
            if (serving.unit != ServingUnit.GRAMS || gramsPerServing == null) 1.0 else gramsPerServing.roundToInt().coerceAtLeast(1).toDouble()

        /**
         * Whether [serving] is not the kind [other] is, grams or servings. Not whether they are equal:
         * the serving kept with an older or copied entry can differ from the recipe's own in its
         * weight, or in being the default, and choosing the one in use must change nothing.
         */
        fun isOtherMeasure(serving: Serving, other: Serving?): Boolean =
            (serving.unit == ServingUnit.GRAMS) != (other?.unit == ServingUnit.GRAMS)

        /** Recipe row id for a food id in the recipe range, or null for any other food id. */
        fun rowIdOrNull(foodId: Long): Long? =
            if (foodId > FOOD_ID_OFFSET && foodId < FOOD_ID_RANGE_END) foodId - FOOD_ID_OFFSET else null
    }
}
