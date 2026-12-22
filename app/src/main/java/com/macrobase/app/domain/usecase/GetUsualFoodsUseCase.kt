package com.macrobase.app.domain.usecase

import com.macrobase.app.core.util.DeviceClock
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.UnlinkedFoodIds
import com.macrobase.app.domain.repository.DailyFoodLogs
import com.macrobase.app.domain.repository.DiaryRepository
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.repository.RecipeRepository
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.LocalDate
import java.util.Locale

/** Your usuals look back this many days, today included. */
const val USUALS_DAYS = 60

/** A food logged this often in that time is a usual; once can be chance. */
const val USUALS_MIN_TIMES = 2

/** How many usuals Search lists. */
const val USUALS_LIMIT = 6

/**
 * The foods and recipes logged most over the last [USUALS_DAYS] days, most often first, as they are
 * now: each still exists under the name it was logged with. An id from an older catalog can name
 * another food by now, and an unlinked id names none, so those are left out and the next takes the place.
 */
class GetUsualFoodsUseCase(
    private val diaryRepository: DiaryRepository,
    private val foodRepository: FoodRepository,
    private val recipeRepository: RecipeRepository,
    private val clock: Clock = DeviceClock
) {
    suspend operator fun invoke(): List<Food> {
        val today = LocalDate.now(clock)
        val logs = diaryRepository.observeDailyFoodLogs(today.minusDays(USUALS_DAYS - 1L), today).first()
        val usuals = mutableListOf<Food>()
        for (candidate in usualCandidates(logs)) {
            if (usuals.size == USUALS_LIMIT) break
            val food = foodNow(candidate.first) ?: continue
            if (sameNameKey(food.name) == candidate.second) usuals += food
        }
        return usuals
    }

    /** The food or recipe [foodId] names today, or null when there is none. */
    private suspend fun foodNow(foodId: Long): Food? {
        val recipeId = Recipe.rowIdOrNull(foodId) ?: return foodRepository.getFoodById(foodId)
        return recipeRepository.getRecipeById(recipeId)?.toFood()
    }
}

/**
 * The ids in [logs] logged at least [USUALS_MIN_TIMES] times, with the name each was logged under as
 * [sameNameKey] writes it, ranked as Stats' most logged foods are. A food whose name only changed
 * its capitals counts once, with all its logs.
 */
internal fun usualCandidates(logs: List<DailyFoodLogs>): List<Pair<Long, String>> =
    mostLoggedFoods(
        rows = logs.filterNot { it.foodId in UnlinkedFoodIds }.map { it.copy(foodName = sameNameKey(it.foodName)) },
        finishedDays = null,
        limit = Int.MAX_VALUE
    ).filter { it.timesLogged >= USUALS_MIN_TIMES }.map { it.foodId to it.foodName }

private fun sameNameKey(name: String): String = name.trim().lowercase(Locale.ROOT)
