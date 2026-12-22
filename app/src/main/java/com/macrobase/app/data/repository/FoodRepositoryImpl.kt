package com.macrobase.app.data.repository

import com.macrobase.app.domain.model.Barcode
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.withContext
import com.macrobase.app.core.util.ownFoodSearchWords
import com.macrobase.app.core.util.nameHoldsWords
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import com.macrobase.app.core.util.onLane
import com.macrobase.app.data.database.dao.CustomFoodDao
import com.macrobase.app.data.database.dao.DiaryDao
import com.macrobase.app.data.database.entity.CustomFoodEntity
import com.macrobase.app.data.provider.FoodDataProvider
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.repository.FoodRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Concrete implementation of FoodRepository coordinating between the read-only built-in catalog
 * and user-created custom foods in Room database.
 */
class FoodRepositoryImpl(
    private val localDatabaseProvider: FoodDataProvider,
    private val customFoodDao: CustomFoodDao,
    /** The diary, for "Recently logged"; without it there are no recents. */
    private val diaryDao: DiaryDao? = null,
    /** Where the custom foods list is built; null builds it where collected (tests). */
    private val calculationDispatcher: CoroutineDispatcher? = null
) : FoodRepository {

    companion object {
        const val CUSTOM_FOOD_ID_OFFSET = 100_000_000L

        /**
         * Food id for a restored custom-food diary entry whose food could not be identified.
         * It resolves to no food, so the entry is always shown from its own snapshot.
         */
        const val UNLINKED_CUSTOM_FOOD_ID = CUSTOM_FOOD_ID_OFFSET

        /** Extra recent foods read, so ones the catalog no longer has can be skipped without a short list. */
        private const val RECENT_IDS_TO_SKIP = 20

        /** Room row id for a food id in the custom range, or null for any other food id. */
        fun customRowIdOrNull(foodId: Long): Long? =
            if (foodId > CUSTOM_FOOD_ID_OFFSET && foodId < com.macrobase.app.domain.model.Recipe.FOOD_ID_OFFSET) {
                foodId - CUSTOM_FOOD_ID_OFFSET
            } else null
    }

    /**
     * Custom foods first, then the built-in and branded catalog. Custom matches never take the whole
     * list (audit of 13 Dec, BUG-001): they keep at most half of it while the catalog has matches
     * for the rest, and any room the catalog leaves goes back to them. A catalog that fails (one
     * that cannot be installed or read) leaves the custom matches: it used to take them down too.
     */
    override suspend fun searchFoods(query: String, limit: Int): List<Food> {
        if (limit <= 0) return emptyList()
        val customMatches = customMatches(query, limit)
        val catalogMatches = try {
            localDatabaseProvider.searchFoods(query, limit - minOf(customMatches.size, customShare(limit)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("FoodRepository", "Catalog search failed; custom foods only", e)
            emptyList()
        }
        val customKept = customMatches.take(limit - catalogMatches.size).map { it.toDomainFood() }
        return customKept + catalogMatches.take(limit - customKept.size)
    }

    /**
     * The custom foods for [query]: those whose name holds it as typed, then those with a word
     * starting with each of its words, in any order and whatever the accents, as the catalog is
     * searched. So "creme brulee" finds a "Cr\u00E8me br\u00FBl\u00E9e" and "grilled chicken" a
     * "Chicken, grilled". One with a sign in it ("100% whey", "1/2") is only looked for as typed
     * ([ownFoodSearchWords]). Reading every name is left to [calculationDispatcher], off the main thread.
     */
    private suspend fun customMatches(query: String, limit: Int): List<CustomFoodEntity> {
        val asTyped = customFoodDao.searchCustomFoods(query, limit)
        val words = ownFoodSearchWords(query)
        if (asTyped.size >= limit || words.isEmpty()) return asTyped
        val found = asTyped.mapTo(HashSet()) { it.id }
        val everyFood = customFoodDao.getAllCustomFoods()
        val byWords = withContext(calculationDispatcher ?: EmptyCoroutineContext) {
            everyFood
                .filter { food -> food.id !in found && nameHoldsWords(food.name, words) }
                .sortedWith(compareBy({ it.name.length }, { it.name.lowercase(Locale.ROOT) }, { it.id }))
        }
        return (asTyped + byWords).take(limit)
    }

    /** The custom matches a list of [limit] always keeps room for: half, rounded up. */
    private fun customShare(limit: Int): Int = (limit + 1) / 2

    override suspend fun getFoodById(id: Long): Food? {
        val builtInFood = localDatabaseProvider.getFoodById(id)
        if (builtInFood != null) {
            return builtInFood
        }

        // Only ids in the custom range are custom foods. Smaller ids are recipes or foods from
        // earlier catalogs logged by older versions, never a raw custom-food row id.
        val customId = customRowIdOrNull(id) ?: return null
        return customFoodDao.getCustomFoodById(customId)?.toDomainFood()
    }

    /** One of the user's own foods first: they made it for this product, over what the catalog says. */
    override suspend fun getFoodByBarcode(barcode: String): Food? =
        customFoodDao.getCustomFoodByBarcode(Barcode.spellings(barcode))?.toDomainFood()
            ?: localDatabaseProvider.getFoodByBarcode(barcode)

    override suspend fun getFoodServings(foodId: Long): List<Serving> {
        val builtInServings = localDatabaseProvider.getFoodServings(foodId)
        if (builtInServings.isNotEmpty()) {
            return builtInServings
        }

        val customId = customRowIdOrNull(foodId) ?: return emptyList()
        return customFoodDao.getCustomFoodById(customId)?.toDomainFood()?.servings ?: emptyList()
    }

    /**
     * The catalog foods logged most recently, newest first (BUG-055). Custom foods are left out
     * because the Search screen lists every one of them above the recents, and recipes because
     * Food Detail cannot open a recipe id (they are logged from the Recipes screen).
     *
     * An id from an older catalog can be missing now, or name another food; only a food that still
     * carries the logged name is offered, and the next one takes the place of any that is not.
     */
    override suspend fun getRecentFoods(limit: Int): List<Food> {
        val dao = diaryDao ?: return emptyList()
        if (limit <= 0) return emptyList()
        val recents = mutableListOf<Food>()
        val catalogRefs = dao.getRecentCatalogFoods(
            userIdsStart = CUSTOM_FOOD_ID_OFFSET,
            userIdsEnd = Recipe.FOOD_ID_RANGE_END,
            limit = limit + RECENT_IDS_TO_SKIP
        )
        for (ref in catalogRefs) {
            if (recents.size == limit) break
            val food = localDatabaseProvider.getFoodById(ref.foodId) ?: continue
            if (food.name.trim().equals(ref.foodName.trim(), ignoreCase = true)) recents.add(food)
        }
        return recents
    }

    override fun observeCustomFoods(): Flow<List<Food>> {
        return customFoodDao.observeAllCustomFoods().map { list ->
            list.map { it.toDomainFood() }
        }.onLane(calculationDispatcher)
    }

    override suspend fun getCustomFoods(): List<Food> {
        return customFoodDao.getAllCustomFoods().map { it.toDomainFood() }
    }

    override suspend fun saveCustomFood(food: CustomFood): Long {
        val actualId = if (food.id >= CUSTOM_FOOD_ID_OFFSET) food.id - CUSTOM_FOOD_ID_OFFSET else food.id
        val entity = CustomFoodEntity(
            id = if (actualId > 0) actualId else 0,
            uuid = food.uuid,
            name = food.name,
            brand = food.brand,
            servingSize = food.servingSize,
            servingUnit = food.servingUnit.name,
            customUnitName = food.customUnitName,
            calories = food.nutritionPerServing.calories,
            proteinGrams = food.nutritionPerServing.proteinGrams,
            carbsGrams = food.nutritionPerServing.carbsGrams,
            fatGrams = food.nutritionPerServing.fatGrams,
            saturatedFatGrams = food.nutritionPerServing.saturatedFatGrams,
            fiberGrams = food.nutritionPerServing.fiberGrams,
            sugarGrams = food.nutritionPerServing.sugarGrams,
            sodiumMg = food.nutritionPerServing.sodiumMg,
            potassiumMg = food.nutritionPerServing.potassiumMg,
            calciumMg = food.nutritionPerServing.calciumMg,
            ironMg = food.nutritionPerServing.ironMg,
            barcode = food.barcode,
            createdAt = food.createdAt.toEpochMilli()
        )
        val insertedId = customFoodDao.insertCustomFood(entity)
        return CUSTOM_FOOD_ID_OFFSET + insertedId
    }

    override suspend fun getCustomFood(id: Long): CustomFood? {
        val actualId = if (id >= CUSTOM_FOOD_ID_OFFSET) id - CUSTOM_FOOD_ID_OFFSET else id
        return customFoodDao.getCustomFoodById(actualId)?.toCustomFood()
    }

    override suspend fun deleteCustomFood(id: Long) {
        val actualId = if (id >= CUSTOM_FOOD_ID_OFFSET) id - CUSTOM_FOOD_ID_OFFSET else id
        customFoodDao.deleteCustomFood(actualId)
    }

    private fun CustomFoodEntity.toDomainFood(): Food =
        toCustomFood().toFood()

    /** Domain custom food; [CustomFood.id] carries the offset id used across the app. */
    private fun CustomFoodEntity.toCustomFood(): CustomFood {
        val unit = try {
            ServingUnit.valueOf(servingUnit)
        } catch (ex: Exception) {
            ServingUnit.fromString(servingUnit)
        }
        val customName = customUnitName ?: if (unit == ServingUnit.CUSTOM && servingUnit != "CUSTOM" && servingUnit != "unit" && servingUnit != "Custom...") servingUnit else null

        return CustomFood(
            id = CUSTOM_FOOD_ID_OFFSET + id,
            uuid = uuid,
            name = name,
            brand = brand,
            servingSize = servingSize,
            servingUnit = unit,
            customUnitName = customName,
            nutritionPerServing = Nutrition(
                calories = calories,
                proteinGrams = proteinGrams,
                carbsGrams = carbsGrams,
                fatGrams = fatGrams,
                fiberGrams = fiberGrams,
                sugarGrams = sugarGrams,
                saturatedFatGrams = saturatedFatGrams,
                sodiumMg = sodiumMg,
                potassiumMg = potassiumMg,
                calciumMg = calciumMg,
                ironMg = ironMg
            ),
            barcode = barcode,
            createdAt = java.time.Instant.ofEpochMilli(createdAt)
        )
    }
}
