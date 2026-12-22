package com.macrobase.app.domain.usecase.basket

import com.macrobase.app.domain.model.DiaryEntry
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.basket.BasketItem
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.RecipeRepository
import com.macrobase.app.domain.repository.basket.BasketRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate

class AddFoodToBasketUseCase(
    private val basketRepository: BasketRepository
) {
    operator fun invoke(
        food: Food,
        serving: Serving,
        quantity: Double,
        calculatedNutrition: Nutrition,
        date: LocalDate,
        mealType: MealType
    ): String {
        val item = BasketItem.create(food, serving, quantity, calculatedNutrition, date, mealType)
        basketRepository.addItem(item)
        return item.id
    }
}

class GetBasketItemsUseCase(
    private val basketRepository: BasketRepository
) {
    operator fun invoke(): StateFlow<List<BasketItem>> = basketRepository.items
}

class RemoveBasketItemUseCase(
    private val basketRepository: BasketRepository
) {
    operator fun invoke(itemId: String) {
        basketRepository.removeItem(itemId)
    }
}

class UpdateBasketItemUseCase(
    private val basketRepository: BasketRepository
) {
    operator fun invoke(item: BasketItem) {
        basketRepository.updateItem(item)
    }
}

class UpdateAllBasketItemsUseCase(
    private val basketRepository: BasketRepository
) {
    operator fun invoke(mealType: MealType) {
        basketRepository.updateAllMeals(mealType)
    }

    operator fun invoke(date: LocalDate) {
        basketRepository.updateAllDates(date)
    }

    operator fun invoke(date: LocalDate, mealType: MealType) {
        basketRepository.updateAllDateAndMeal(date, mealType)
    }
}

class ClearBasketUseCase(
    private val basketRepository: BasketRepository
) {
    operator fun invoke() {
        basketRepository.clearBasket()
    }
}

/**
 * One basket commit at a time, app-wide (BUG-011). A second tap waits for the first commit and
 * then finds its items already gone, so nothing is logged twice.
 */
internal object BasketCommitLock {
    val mutex = Mutex()
}

/** The basket item to log no longer exists (removed elsewhere, or already logged). */
class BasketItemMissingException : IllegalStateException("This item is no longer in the basket, so nothing was logged.")

/** A basket item has an amount of 0 or less; nothing is logged until it is fixed (BUG-012). */
class InvalidBasketQuantityException : IllegalArgumentException("Enter an amount above 0 before logging.")

/** Like runCatching, but cancellation still cancels the caller instead of becoming a failure. */
private inline fun <T> commitCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/**
 * The diary entry for a basket item takes the item's id as its uuid. diary_entries.uuid is unique
 * and inserts REPLACE, so if a logged item ever comes back (the app died before the basket file
 * recorded its removal) logging it again replaces that entry instead of adding a duplicate.
 */
private fun BasketItem.toDiaryEntry(): DiaryEntry {
    if (!(quantity.isFinite() && quantity > 0.0)) throw InvalidBasketQuantityException()
    return DiaryEntry(
        id = 0L,
        uuid = id,
        date = date,
        mealType = mealType,
        food = food.copy(
            name = foodNameSnapshot,
            brand = brandSnapshot
        ),
        serving = serving,
        quantity = quantity,
        calculatedNutrition = calculatedNutrition,
        loggedAt = Instant.now()
    )
}

class CommitSingleBasketItemUseCase(
    private val basketRepository: BasketRepository,
    private val diaryRepository: DiaryRepository,
    /** As for [CommitBasketUseCase]: nothing is logged against another food (audit of 13 Dec, BUG-003). */
    private val foodRepository: FoodRepository? = null,
    private val recipeRepository: RecipeRepository? = null
) {
    suspend operator fun invoke(itemId: String): Result<Unit> = BasketCommitLock.mutex.withLock {
        commitCatching { commit(itemId) }
    }

    private suspend fun commit(itemId: String) {
        val items = basketRepository.items.value
        val item = items.firstOrNull { it.id == itemId } ?: throw BasketItemMissingException()

        diaryRepository.addEntries(listOf(linkedForLog(item, foodRepository, recipeRepository).toDiaryEntry()))
        basketRepository.removeItem(itemId)
    }
}

/**
 * Custom foods take food ids from here up to [Recipe.FOOD_ID_OFFSET], recipes from there (AGENTS.md
 * section 4.2). The first id of each names no food: an entry with it is a custom food's or a
 * recipe's whose own is gone, as a restore writes them too.
 */
private const val CUSTOM_FOOD_IDS_START = 100_000_000L

private fun isCustomFoodId(foodId: Long): Boolean = foodId > CUSTOM_FOOD_IDS_START && foodId < Recipe.FOOD_ID_OFFSET

/**
 * Whether a basket item staged with [food] still names the custom food or recipe at its id now: [currentUuid] and [currentName], both null when there is none (audit of 13 Dec,
 * BUG-003). A basket item names its food by row id; after an Overwrite restore, a basket brought
 * back from before it named rows the restore replaced, so an item could be logged against another
 * food. One that does not is logged without a link ([linkedForLog]). Only that same food passes: by uuid, or by name for a basket file without uuids. A snapshot
 * (Home's copy of a diary entry, whose uuid is the entry's) is judged by name, and one whose food is
 * gone is logged from its snapshot, as copying it always was. A catalog food is never held back.
 */
internal fun basketItemStillNamesItsFood(food: Food, currentUuid: String?, currentName: String?): Boolean {
    if (!isCustomFoodId(food.id) && Recipe.rowIdOrNull(food.id) == null) return true
    val sameName = currentName != null && currentName.trim().equals(food.name.trim(), ignoreCase = true)
    return when {
        food.isSnapshot -> currentName == null || sameName
        food.uuid.isBlank() -> sameName
        else -> currentUuid == food.uuid
    }
}

/**
 * [item] as it is logged now: as staged, or, when its custom food or recipe has since been deleted,
 * renamed under a copy of it, or replaced by a restore, without the link to it. What the user put in
 * the basket is always logged, with its name and values as staged; it only never points at another
 * food (audit of 13 Dec, BUG-003). It used to be thrown away without a word.
 */
private suspend fun linkedForLog(item: BasketItem, foods: FoodRepository?, recipes: RecipeRepository?): BasketItem {
    if (stillNamesItsFood(item, foods, recipes)) return item
    val unlinkedId = if (Recipe.rowIdOrNull(item.food.id) != null) Recipe.UNLINKED_FOOD_ID else CUSTOM_FOOD_IDS_START
    return item.copy(food = item.food.copy(id = unlinkedId))
}

/**
 * Whether [item] still names its food ([basketItemStillNamesItsFood]), reading the custom food or
 * recipe at its id now. Without the repositories (tests that build the use case bare) every item does.
 */
private suspend fun stillNamesItsFood(item: BasketItem, foods: FoodRepository?, recipes: RecipeRepository?): Boolean {
    val food = item.food
    val recipeRow = Recipe.rowIdOrNull(food.id)
    return when {
        recipeRow != null && recipes != null ->
            recipes.getRecipeById(recipeRow).let { basketItemStillNamesItsFood(food, it?.uuid, it?.name) }
        isCustomFoodId(food.id) && foods != null ->
            foods.getCustomFood(food.id).let { basketItemStillNamesItsFood(food, it?.uuid, it?.name) }
        else -> true
    }
}

class CommitBasketUseCase(
    private val basketRepository: BasketRepository,
    private val diaryRepository: DiaryRepository,
    /** For the backstop that logs nothing against another food (audit of 13 Dec, BUG-003); null skips it. */
    private val foodRepository: FoodRepository? = null,
    private val recipeRepository: RecipeRepository? = null
) {
    /** Logs every basket item in one insert; returns how many entries were logged. */
    suspend operator fun invoke(): Result<Int> = BasketCommitLock.mutex.withLock {
        commitCatching { commitAll() }
    }

    private suspend fun commitAll(): Int {
        val items = basketRepository.items.value
        if (items.isEmpty()) return 0

        // An item whose custom food or recipe id now holds another food, or none, is logged as it was
        // staged but without the link: never against another food (audit of 13 Dec, BUG-003), never dropped
        val entries = items.map { linkedForLog(it, foodRepository, recipeRepository).toDiaryEntry() }

        // One Room insert for all entries; then remove exactly the committed items, so anything
        // added to the basket while this ran is kept
        diaryRepository.addEntries(entries)
        basketRepository.removeItems(items.map { it.id }.toSet())
        return entries.size
    }
}
