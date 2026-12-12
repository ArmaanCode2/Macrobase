package com.macrobase.app.feature.dashboard

import com.macrobase.app.core.util.wholeNumber
import kotlin.math.max
import androidx.compose.ui.platform.LocalViewConfiguration
import android.os.SystemClock
import androidx.compose.animation.core.updateTransition
import kotlinx.coroutines.launch
import com.macrobase.app.core.designsystem.components.slideSheetAway
import com.macrobase.app.core.designsystem.components.rememberReducedMotion
import com.macrobase.app.core.designsystem.components.MbMotion
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.AppTypography
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbButton
import com.macrobase.app.core.designsystem.components.MbButtonKind
import com.macrobase.app.core.designsystem.components.MbDangerGhostButton
import com.macrobase.app.core.designsystem.components.MbPanel
import com.macrobase.app.core.designsystem.components.MbSheet
import com.macrobase.app.core.designsystem.components.MealAndDayPicker
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.domain.model.Meal
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.feature.basket.basketDateLabel
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/** What the meal card shows: the totals with the meal's actions, the move picker, or the delete check. */
internal enum class MealCardMode { INFO, MOVE, DELETE }

/** "1 food" or "3 foods". */
internal fun foodCountLabel(count: Int): String = if (count == 1) "1 food" else "$count foods"

/** "3 foods \u2022 640 kcal \u2022 Today": the meal a move or delete applies to. */
internal fun mealSummaryLine(meal: Meal, day: LocalDate, today: LocalDate): String =
    "${foodCountLabel(meal.entries.size)} \u2022 ${wholeNumber(meal.totalCalories)} kcal \u2022 ${basketDateLabel(day, today)}"

/** A move to the meal's own day and meal changes nothing, so Save waits for another choice. */
internal fun isMealMoveChange(fromDate: LocalDate, fromMeal: MealType, toDate: LocalDate, toMeal: MealType): Boolean =
    toDate != fromDate || toMeal != fromMeal

/** The meal card's mode change: how far the new mode rises as it fades in, and how long each way takes. */
internal val MealCardModeRise = 10.dp
internal const val MEAL_CARD_MODE_ENTER_MS = MbMotion.TabEnterMs
internal const val MEAL_CARD_MODE_EXIT_MS = MbMotion.ExitMs

/** How far the new mode rises, in pixels: [risePx], or nothing with animations removed. */
internal fun mealCardRisePx(reducedMotion: Boolean, risePx: Int): Int = if (reducedMotion) 0 else risePx

/**
 * How the meal card changes between its totals, the move picker and the delete check: the new one
 * fades in and rises [risePx] while the old one fades out, more quickly. With [reducedMotion] it
 * only fades. The height follows on the same curve, without a spring, so the sheet grows and
 * shrinks in one move instead of jumping.
 */
internal fun mealCardModeChange(reducedMotion: Boolean, risePx: Int): ContentTransform {
    val fadeIn = fadeIn(tween(MEAL_CARD_MODE_ENTER_MS, easing = MbMotion.Ease))
    val rise = mealCardRisePx(reducedMotion, risePx)
    val enter = if (rise == 0) {
        fadeIn
    } else {
        fadeIn + slideInVertically(tween(MEAL_CARD_MODE_ENTER_MS, easing = MbMotion.Ease)) { rise }
    }
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = fadeOut(tween(MEAL_CARD_MODE_EXIT_MS, easing = MbMotion.Ease)),
        sizeTransform = SizeTransform(clip = false) { _, _ -> tween(MEAL_CARD_MODE_ENTER_MS, easing = MbMotion.Ease) }
    )
}

/**
 * Whether a tap on something drawn for the [shown] mode counts. While the card changes mode the
 * old mode's buttons stay on screen for their fade under the new ones, and a tap that reaches
 * one of them must do nothing: [target] is the mode the card is in now.
 */
internal fun mealCardTapCounts(shown: MealCardMode, target: MealCardMode): Boolean = shown == target

/**
 * Whether Copy, Save or Delete acts. Each ends the card, and each can appear under a finger that
 * has just tapped something else (the trash icon sits where the "Delete" check lands, "Cancel"
 * where "Copy" lands), so besides [mealCardTapCounts] the change to its mode must have finished:
 * [settled] is the mode the card last finished changing to. A double tap therefore cannot
 * confirm a delete it never showed.
 */
internal fun mealCardActionCounts(shown: MealCardMode, target: MealCardMode, settled: MealCardMode): Boolean =
    mealCardTapCounts(shown, target) && settled == target

/**
 * How long Copy, Save and Delete wait after the card changes mode: longer than a double tap
 * ([doubleTapTimeoutMs], the system's, 300 ms on most phones) with 100 ms to spare, and never less
 * than 400 ms. The change itself is over in 220 ms, or in one frame with animations off, which is
 * inside a slow double tap: the trash icon sits where the Danger "Delete" lands.
 */
internal fun mealCardActionWaitMs(doubleTapTimeoutMs: Long): Long = max(400L, doubleTapTimeoutMs + 100L)

/**
 * Whether Copy, Save or Delete may act at [nowMs], besides [mealCardActionCounts]: [waitMs] has
 * passed since the card last changed mode, at [changedAtMs] (both uptime). Null [changedAtMs] is
 * a card that has not changed mode since it opened, so Copy works at once. Once the wait is over
 * they always act; nothing looks disabled meanwhile.
 */
internal fun mealCardActionWaitIsOver(changedAtMs: Long?, nowMs: Long, waitMs: Long): Boolean =
    changedAtMs == null || nowMs - changedAtMs >= waitMs

/**
 * Whether the card's title is read out when it changes ("Move Breakfast", "Delete Breakfast?",
 * back to "Breakfast nutrition"): once the card has changed mode ([changedAtMs] not null), since
 * the button that was tapped is gone from under a screen reader's focus. Not before, so the card
 * opening is announced once, as any sheet is, and not a second time by its title.
 */
internal fun mealCardTitleIsAnnounced(changedAtMs: Long?): Boolean = changedAtMs != null

/**
 * The sheet the meal's (i) opens: its calories and macros and, for a meal with food in it, Copy
 * (every food into the basket), Move (to another meal and day, with the basket's When table) and
 * Delete (after one check). [day] is the day the meal was logged on. While moving or deleting, the
 * sheet stays open until Cancel or the close button returns to the totals, so a stray tap never
 * loses the choice.
 *
 * [onCopy], [onMove] and [onDelete] start their work at once; the sheet then slides away and calls
 * [onDismiss], so they must not take the sheet off the screen themselves. Only the first of them
 * acts: the buttons stay on screen while the sheet slides. [uptimeMs] is the clock the wait after
 * a mode change is measured on ([mealCardActionWaitIsOver]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MealCardDialog(
    meal: Meal,
    day: LocalDate,
    today: LocalDate,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onMove: (LocalDate, MealType) -> Unit,
    onDelete: () -> Unit,
    uptimeMs: () -> Long = SystemClock::uptimeMillis
) {
    var mode by remember(meal.type, day) { mutableStateOf(MealCardMode.INFO) }
    // When the card last changed mode, on [uptimeMs]; null until it first does
    var modeChangedAtMs by remember(meal.type, day) { mutableStateOf<Long?>(null) }
    // The system's double tap time (ViewConfiguration.getDoubleTapTimeout())
    val actionWaitMs = mealCardActionWaitMs(LocalViewConfiguration.current.doubleTapTimeoutMillis)
    var moveToMeal by remember(meal.type, day) { mutableStateOf(meal.type) }
    var moveToDate by remember(meal.type, day) { mutableStateOf(day) }
    val mealName = mealLabel(meal.type)
    // Set by the first Copy, Save or Delete: its work has started and the sheet is sliding away
    var closing by remember { mutableStateOf(false) }

    val currentMode by rememberUpdatedState(mode)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        // A stray swipe or tap outside does not close the move picker or the delete check; the slide after an action does
        confirmValueChange = { value -> value != SheetValue.Hidden || currentMode == MealCardMode.INFO || closing }
    )
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    val risePx = with(LocalDensity.current) { MealCardModeRise.roundToPx() }
    // One change for the content and the buttons. Its current state is the mode the card last
    // finished changing to, and it equals the target at once when nothing is animating
    val modeChange = updateTransition(targetState = mode, label = "mealCardMode")

    // Every change of mode goes through here, so the wait after it starts with it
    fun changeMode(to: MealCardMode) {
        mode = to
        modeChangedAtMs = uptimeMs()
    }

    // Cancel returns to the totals and forgets the move choice
    fun backToTotals() {
        if (closing) return
        changeMode(MealCardMode.INFO)
        moveToMeal = meal.type
        moveToDate = day
    }

    // A tap on a button drawn for [shown]: nothing from a mode on its way out, nothing while the sheet slides away
    fun onTap(shown: MealCardMode, change: () -> Unit) {
        if (closing || !mealCardTapCounts(shown, mode)) return
        change()
    }

    // Copy, Save or Delete, from the row drawn for [shown], once the card has finished changing to it.
    // The work starts now and never waits for the slide; then the sheet slides away instead of vanishing
    fun actThenSlideAway(shown: MealCardMode, action: () -> Unit) {
        if (closing) return
        if (!mealCardActionCounts(shown, target = mode, settled = modeChange.currentState)) return
        // Nor within a double tap of the change, however quickly the change itself ended
        if (!mealCardActionWaitIsOver(modeChangedAtMs, nowMs = uptimeMs(), waitMs = actionWaitMs)) return
        closing = true
        action()
        scope.launch { slideSheetAway(hide = { sheetState.hide() }, dismiss = onDismiss) }
    }

    MbSheet(
        onDismiss = onDismiss,
        title = when (mode) {
            MealCardMode.INFO -> "$mealName nutrition"
            MealCardMode.MOVE -> "Move $mealName"
            MealCardMode.DELETE -> "Delete $mealName?"
        },
        sheetState = sheetState,
        onClose = if (mode == MealCardMode.INFO) null else { { backToTotals() } },
        // The new title is read out on a mode change; the button that was tapped has just gone
        titleLiveRegion = mealCardTitleIsAnnounced(modeChangedAtMs),
        // An empty meal has its totals only: no actions, so no footer
        footer = if (meal.entries.isEmpty()) {
            null
        } else {
            {
                modeChange.AnimatedContent(
                    modifier = Modifier.weight(1f),
                    transitionSpec = { mealCardModeChange(reducedMotion, risePx) }
                ) { shown ->
                    // Only this lambda's mode is drawn inside, so the buttons on their way out stay as they
                    // were. They are still under a finger for their fade, so every tap says which mode it is from
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when (shown) {
                            MealCardMode.INFO -> {
                                MbButton(
                                    text = "Copy",
                                    onClick = { actThenSlideAway(shown, onCopy) },
                                    kind = MbButtonKind.Secondary,
                                    icon = Ph.Copy.light,
                                    modifier = Modifier.weight(1f)
                                )
                                MbButton(
                                    text = "Move",
                                    onClick = { onTap(shown) { changeMode(MealCardMode.MOVE) } },
                                    kind = MbButtonKind.Secondary,
                                    icon = Ph.ArrowsLeftRight.light,
                                    modifier = Modifier.weight(1f)
                                )
                                MbDangerGhostButton(onClick = { onTap(shown) { changeMode(MealCardMode.DELETE) } }, contentDescription = "Delete")
                            }
                            MealCardMode.MOVE -> {
                                MbButton(text = "Cancel", onClick = { onTap(shown) { backToTotals() } }, kind = MbButtonKind.Secondary)
                                MbButton(
                                    text = "Save",
                                    onClick = { actThenSlideAway(shown) { onMove(moveToDate, moveToMeal) } },
                                    enabled = isMealMoveChange(day, meal.type, moveToDate, moveToMeal),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            MealCardMode.DELETE -> {
                                MbButton(text = "Cancel", onClick = { onTap(shown) { backToTotals() } }, kind = MbButtonKind.Secondary)
                                MbButton(
                                    text = "Delete",
                                    // Only once the check has finished appearing and a double tap's time has passed: a double tap on the trash icon lands here
                                    onClick = { actThenSlideAway(shown, onDelete) },
                                    kind = MbButtonKind.Danger,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    ) {
        modeChange.AnimatedContent(
            transitionSpec = { mealCardModeChange(reducedMotion, risePx) },
            contentAlignment = Alignment.TopStart
        ) { shown ->
            Column(modifier = Modifier.fillMaxWidth()) {
                when (shown) {
                    MealCardMode.INFO -> {
                        Text(
                            text = "${foodCountLabel(meal.entries.size)} \u2022 ${basketDateLabel(day, today)}",
                            style = SheetNoteStyle,
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                        )
                        MealTotals(meal)
                        if (meal.entries.isNotEmpty()) {
                            Text(
                                text = "Copy adds these foods to your basket.",
                                style = SheetNoteStyle,
                                color = AppColors.TextSecondary,
                                modifier = Modifier.padding(top = 14.dp)
                            )
                        }
                    }
                    MealCardMode.MOVE -> {
                        Text(
                            text = mealSummaryLine(meal, day, today),
                            style = SheetNoteStyle,
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                        )
                        MealAndDayPicker(
                            selectedMeal = moveToMeal,
                            selectedDate = moveToDate,
                            today = today,
                            onMealSelected = { picked -> onTap(shown) { moveToMeal = picked } },
                            onDateSelected = { picked -> onTap(shown) { moveToDate = picked } },
                            header = "To: ${basketDateLabel(moveToDate, today)}, ${mealLabel(moveToMeal)}"
                        )
                    }
                    MealCardMode.DELETE -> {
                        Text(
                            text = mealSummaryLine(meal, day, today),
                            style = SheetNoteStyle,
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                        )
                        Text(
                            text = "These foods will be removed from your diary. You can't undo this.",
                            style = AppTypography.Body1,
                            color = AppColors.TextPrimary
                        )
                    }
                }
            }
        }
    }
}

private val SheetNoteStyle = AppTypography.Body2.copy(fontSize = 13.sp)

/** The meal's calories, protein, carbs and fat as four tiles. */
@Composable
private fun MealTotals(meal: Meal) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TotalTile(label = "Calories", value = "${wholeNumber(meal.totalCalories)} kcal")
            TotalTile(label = "Protein", value = gramsLabel(meal.totalProtein))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TotalTile(label = "Carbs", value = gramsLabel(meal.totalCarbs))
            TotalTile(label = "Fat", value = gramsLabel(meal.totalFat))
        }
    }
}

private fun gramsLabel(grams: Double): String = "${String.format(Locale.US, "%.1f", grams)} g"

@Composable
private fun RowScope.TotalTile(label: String, value: String) {
    MbPanel(
        modifier = Modifier.weight(1f),
        shape = AppShapes.CardSmall,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(text = label, style = AppTypography.Caption, color = AppColors.TextSecondary)
        Text(text = value, style = AppTypography.Header2, color = AppColors.TextPrimary, modifier = Modifier.padding(top = 2.dp))
    }
}
