package com.macrobase.app.feature.dashboard

import com.macrobase.app.domain.model.MealType
import com.macrobase.app.core.designsystem.components.UNDO_LABEL
import com.macrobase.app.core.designsystem.components.MbMessages
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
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
internal const val ENTRY_DELETED_UNDO = UNDO_LABEL

/** A whole meal whose delete waits for its Undo: every one of [entryIds] goes, or comes back. */
internal data class PendingMealDelete(val meal: MealType, val entryIds: List<Long>)

/** "Entry deleted" for a food, "Lunch deleted" for a whole meal. */
internal fun deletedMessage(pendingMeal: PendingMealDelete?): String =
    if (pendingMeal == null) ENTRY_DELETED_MESSAGE else homeDoneMessage(HomeDone.MealDeleted(pendingMeal.meal))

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
        totalPotassiumMg = secondary.potassiumMg,
        totalCalciumMg = secondary.calciumMg,
        totalIronMg = secondary.ironMg,
        meals = meals
    )
}

/** True when [summary] still lists the entry [entryId]. */
internal fun DailyNutritionSummary.hasEntry(entryId: Long): Boolean =
    meals.any { meal -> meal.entries.any { it.id == entryId } }

/**
 * The "Entry deleted" message of the delete waiting in [viewModel], on [messages]: what it says,
 * what its Undo does, and what its leaving means. The composable below only waits; this decides.
 */
internal class HomeDeleteUndo(private val viewModel: HomeViewModel, private val messages: MbMessages) {

    /**
     * Shows "Entry deleted" (or "Lunch deleted") with Undo for the entry [entryId] and returns the message's id. As an
     * Undo it always shows, and while it is up no other message replaces it but the next delete's
     * ([MbMessages.showUndo]): a copy's "Added to basket" does not end it.
     */
    fun show(entryId: Long): Long =
        messages.showUndo(deletedMessage(viewModel.pendingMealDelete), ENTRY_DELETED_UNDO) { viewModel.undoDelete(entryId) }

    /** True once the message [messageId] is no longer the one on screen: its time is up, it was acted on or replaced by the next delete's. A tap beside its Undo never sends it away. */
    fun hasLeft(messageId: Long): Boolean = messages.current?.id != messageId

    /**
     * The message for [entryId] left: the entry is really deleted. By this entry's id, so after an
     * Undo, or once a newer delete is waiting, this does nothing.
     */
    fun onMessageLeft(entryId: Long) = viewModel.commitPendingDelete(entryId)

    /** Takes the message [messageId] away if it is still up, so no Undo is left with nothing to undo. */
    fun withdraw(messageId: Long) = messages.dismiss(messageId)
}

/**
 * Home's "Entry deleted" message with its Undo, for the delete that is waiting in [viewModel].
 *
 * The message is the delete's time to be taken back. When it leaves without Undo (its time is up,
 * or the next delete's message takes its place) the entry is really deleted. No
 * other message takes its place ([MbMessages.showUndo]), so a copy or a meal's move confirmed
 * while it is up leaves the delete waiting. Leaving Home
 * and the app going to the background do the same. When the delete ends any other way (Undo, a
 * second delete, a day change) its message is taken away, so no Undo is left on screen with
 * nothing to undo.
 */
@Composable
internal fun HomeDeleteUndoMessage(viewModel: HomeViewModel) {
    val messages = LocalMbMessages.current
    val undo = remember(viewModel, messages) { HomeDeleteUndo(viewModel, messages) }
    val pendingId by viewModel.pendingDeleteId.collectAsState()
    LaunchedEffect(pendingId, undo) {
        val entryId = pendingId ?: return@LaunchedEffect
        val messageId = undo.show(entryId)
        try {
            snapshotFlow { undo.hasLeft(messageId) }.first { it }
            undo.onMessageLeft(entryId)
        } finally {
            undo.withdraw(messageId)
        }
    }
    // Home's own lifecycle: paused when another screen opens over it and when the app leaves the
    // foreground. A rotation pauses it too and so makes the delete real, which is the safe direction:
    // the user asked for the delete, and only the rest of its time to be undone is lost
    LifecycleResumeEffect(viewModel) {
        onPauseOrDispose { viewModel.commitPendingDelete() }
    }
    // The pause above is only heard after a resume. Home left while it was still arriving never
    // resumed, so leaving the composition commits as well; a second commit finds nothing waiting
    DisposableEffect(viewModel) {
        onDispose { viewModel.commitPendingDelete() }
    }
}
