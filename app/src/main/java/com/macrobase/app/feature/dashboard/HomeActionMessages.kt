package com.macrobase.app.feature.dashboard

import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.feature.basket.basketDateLabel
import com.macrobase.app.feature.detail.FoodDetailDone
import com.macrobase.app.feature.detail.foodDetailDoneActionLabel
import com.macrobase.app.feature.detail.foodDetailDoneMessage
import java.time.LocalDate

/** What a copy, move or delete on Home did, once it is saved, for the message that says so. */
internal sealed interface HomeDone {
    /** A food's row Copy put it in the basket. */
    data object EntryCopied : HomeDone

    /** The meal card's Copy put every food of [meal] in the basket. */
    data class MealCopied(val meal: MealType) : HomeDone

    /**
     * The meal card's Move took the foods of [meal] on [fromDate] to [toMeal] on [toDate]. [today]
     * is the day when the move was saved, so the days are named as they are then.
     */
    data class MealMoved(
        val meal: MealType,
        val fromDate: LocalDate,
        val toMeal: MealType,
        val toDate: LocalDate,
        val today: LocalDate
    ) : HomeDone

    /** The meal card's Delete took every food of [meal] out of the diary. */
    data class MealDeleted(val meal: MealType) : HomeDone
}

/**
 * A day as a word inside a sentence: the basket's name for it ([basketDateLabel]), with "today"
 * and "yesterday" in lower case. A date ("Tue, 8 Dec") stays as it is.
 */
internal fun dayInSentence(date: LocalDate, today: LocalDate): String {
    val label = basketDateLabel(date, today)
    return if (date == today || date == today.minusDays(1)) label.lowercase() else label
}

/**
 * Where a meal went, in the words the move really changed: "Breakfast moved to Lunch" on the
 * same day, "Breakfast moved to yesterday" for the same meal on another day, and "Breakfast moved
 * to Lunch, yesterday" when both changed. The day is named as the basket names it, in lower case
 * inside the sentence ([dayInSentence]).
 */
internal fun mealMovedMessage(meal: MealType, fromDate: LocalDate, toMeal: MealType, toDate: LocalDate, today: LocalDate): String {
    val to = when {
        toDate == fromDate -> mealLabel(toMeal)
        toMeal == meal -> dayInSentence(toDate, today)
        else -> "${mealLabel(toMeal)}, ${dayInSentence(toDate, today)}"
    }
    return "${mealLabel(meal)} moved to $to"
}

/**
 * The one-line confirmation for [done]. A food copied from its row says what Food Detail's "Add
 * to basket" says, since it does the same.
 */
internal fun homeDoneMessage(done: HomeDone): String = when (done) {
    HomeDone.EntryCopied -> foodDetailDoneMessage(FoodDetailDone.AddedToBasket)
    is HomeDone.MealCopied -> "${mealLabel(done.meal)} copied to basket"
    is HomeDone.MealMoved -> mealMovedMessage(done.meal, done.fromDate, done.toMeal, done.toDate, done.today)
    is HomeDone.MealDeleted -> "${mealLabel(done.meal)} deleted"
}

/** The action on the confirmation: "View", which opens the basket, after a copy into it; none after a move or a delete. */
internal fun homeDoneActionLabel(done: HomeDone): String? = when (done) {
    HomeDone.EntryCopied, is HomeDone.MealCopied -> foodDetailDoneActionLabel(FoodDetailDone.AddedToBasket)
    is HomeDone.MealMoved, is HomeDone.MealDeleted -> null
}
