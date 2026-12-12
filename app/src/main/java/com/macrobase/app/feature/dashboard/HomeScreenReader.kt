package com.macrobase.app.feature.dashboard

import com.macrobase.app.domain.model.DiaryEntry

/**
 * What a screen reader says for a food on Home, as one phrase: "Rice, 2 bowl, 450 kcal". The row's
 * own texts are not read besides it, so its calories are never a bare number.
 */
internal fun diaryEntryRowDescription(entry: DiaryEntry): String =
    "${entry.food.name}, ${formatDiaryEntrySubtitle(entry)}, ${formatKcal(entry.calculatedNutrition.calories)} kcal"

/** The calories panel's "776 / 2,000 kcal" as one phrase: "776 of 2,000 kcal". */
internal fun caloriesHeroDescription(eaten: Double, goal: Double): String =
    "${formatKcal(eaten)} of ${formatKcal(goal)} kcal"

/**
 * What water's quick add is called: what a tap does ("Add 250 mL of water") and, for the moment
 * the card reads "Added", what it did ("Added 250 mL"), so its description follows its label.
 */
internal fun waterQuickAddDescription(amount: String, justAdded: Boolean): String =
    if (justAdded) "Added $amount" else "Add $amount of water"
