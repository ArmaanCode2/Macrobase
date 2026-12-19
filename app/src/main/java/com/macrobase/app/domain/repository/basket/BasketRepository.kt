package com.macrobase.app.domain.repository.basket

import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.basket.BasketItem
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

interface BasketRepository {
    val items: StateFlow<List<BasketItem>>
    
    fun addItem(item: BasketItem)
    fun removeItem(itemId: String)
    /** Removes exactly these items in one atomic update; items added meanwhile are kept. */
    fun removeItems(itemIds: Set<String>) = itemIds.forEach { removeItem(it) }
    fun updateItem(item: BasketItem)
    fun updateAllMeals(mealType: MealType)
    fun updateAllDates(date: LocalDate)
    fun updateAllDateAndMeal(date: LocalDate, mealType: MealType)
    fun clearBasket()

    /**
     * Empties the basket and returns once that is saved where the basket is kept, so the next start
     * cannot bring the old items back (audit of 13 Dec, BUG-003). A basket kept only in memory has
     * nothing more to do than [clearBasket].
     */
    suspend fun clearBasketDurably() = clearBasket()
}
