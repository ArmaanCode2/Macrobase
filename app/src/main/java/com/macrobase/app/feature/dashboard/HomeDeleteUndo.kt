package com.macrobase.app.feature.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.macrobase.app.core.designsystem.components.LocalMbMessages
import com.macrobase.app.domain.model.DailyNutritionSummary
import com.macrobase.app.domain.model.Nutrition
import kotlinx.coroutines.flow.first

/** What Home says once a swiped food is deleted, and the action that takes the delete back. */
internal const val ENTRY_DELETED_MESSAGE = "Entry deleted"
internal const val ENTRY_DELETED_UNDO = "Undo"

/**
 * [summary] as it reads without the entries in [entryIds]: their rows are gone from their meals
 * and every total is worked out again from the foods that are left, by the diary's own rules. The
 * foods are summed in id order as the diary sums a day, so the totals are exactly the ones the day
 * has once the entries are really deleted. A secondary nutrient no remaining food states is null
 * ("-"), never 0 (AGENTS.md section 2.4). The goal, the macro split and the water stay as they are.
 *
 * With nothing to leave out it returns [summary] itself, so taking a delete back shows the very
 * day that was there before.
 */
internal fun summaryWithoutEntries(summary: DailyNutritionSummary, entryIds: Set<Long>): DailyNutritionSummary {
    if (entryIds.isEmpty() || summary.meals.none { meal -> meal.entries.any { it.id in entryIds } }) return summary
    val meals = summary.meals.map { meal ->
        if (meal.entries.none { it.id in entryIds }) meal else meal.copy(entries = meal.entries.filterNot { it.id in entryIds })
    }
    val left = meals.flatMap { it.entries }.sortedBy { it.id }
    // Nutrition.plus keeps a total null only when every food left is null
    val secondary = left.fold(Nutrition.ZERO) { total, entry -> total + entry.calculatedNutrition }
    return summary.copy(
        totalCaloriesIntake = left.sumOf { it.calculatedNutrition.calories },
        totalProteinGrams = left.sumOf { it.calculatedNutrition.proteinGrams },
        totalCarbsGrams = left.sumOf { it.calculatedNutrition.carbsGrams },
        totalFatGrams = left.sumOf { it.calculatedNutrition.fatGrams },
        totalFiberGrams = secondary.fiberGrams,
        totalSugarGrams = secondary.sugarGrams,
        totalSodiumMg = secondary.sodiumMg,
        meals = meals
    )
}

/** True when [summary] still lists the entry [entryId]. */
internal fun DailyNutritionSummary.hasEntry(entryId: Long): Boolean =
    meals.any { meal -> meal.entries.any { it.id == entryId } }

/**
 * Home's "Entry deleted" message with its Undo, for the delete that is waiting in [viewModel].
 *
 * The message is the delete's time to be taken back. When it leaves without Undo (its time is up,
 * it is tapped away or another message takes its place) the entry is really deleted. Leaving Home
 * and the app going to the background do the same. When the delete ends any other way (Undo, a
 * second delete, a day change) its message is taken away, so no Undo is left on screen with
 * nothing to undo.
 */
@Composable
internal fun HomeDeleteUndoMessage(viewModel: HomeViewModel) {
    val messages = LocalMbMessages.current
    val pendingId by viewModel.pendingDeleteId.collectAsState()
    LaunchedEffect(pendingId, messages) {
        val entryId = pendingId ?: return@LaunchedEffect
        val messageId = messages.show(ENTRY_DELETED_MESSAGE, ENTRY_DELETED_UNDO) { viewModel.undoDelete(entryId) }
        try {
            snapshotFlow { messages.current?.id }.first { it != messageId }
            // By this entry's id: after an Undo, or once a newer delete is waiting, this does nothing
            viewModel.commitPendingDelete(entryId)
        } finally {
            messages.dismiss(messageId)
        }
    }
    // Home's own lifecycle: paused when another screen opens over it and when the app leaves the foreground
    LifecycleResumeEffect(viewModel) {
        onPauseOrDispose { viewModel.commitPendingDelete() }
    }
}
