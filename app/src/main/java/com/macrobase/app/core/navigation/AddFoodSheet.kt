package com.macrobase.app.core.navigation

import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.components.MbChipRow
import com.macrobase.app.core.designsystem.components.MbRowTile
import com.macrobase.app.core.designsystem.components.MbSheet
import com.macrobase.app.core.designsystem.components.mealLabel
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.feature.dashboard.HomeViewModel
import kotlinx.coroutines.launch

/** A meal's name inside a sentence: "breakfast", keeping capitals that start a name ("AM snack"). */
private fun mealInSentence(meal: MealType): String {
    val label = mealLabel(meal)
    return if (label.length > 1 && label[1].isUpperCase()) label else label.replaceFirstChar { it.lowercase() }
}

/** "Copy breakfast from yesterday", keeping capitals that start a name ("AM snack"). */
internal fun copyFromYesterdayLabel(meal: MealType): String = "Copy ${mealInSentence(meal)} from yesterday"

/** Why the copy row is off, with the meal named as in its title: "Nothing logged for breakfast yesterday". */
internal fun copyFromYesterdayEmptyText(meal: MealType): String = "Nothing logged for ${mealInSentence(meal)} yesterday"

/** Lets only the first tap act: the sheet's rows stay tappable while it slides away (BUG-023). */
internal class FirstTapOnly {
    private var used = false

    /** True for the first call only. */
    fun claim(): Boolean {
        if (used) return false
        used = true
        return true
    }
}

/**
 * One tap of the "+" sheet, after its first-tap check. [action] runs at once, so the next screen
 * opens under the sheet while it slides away ([hide]); with [afterSheet] it runs once the slide
 * has ended instead. [dismiss] takes the sheet off the screen when the slide ends. [action] is
 * handed what to call once its work is done ([onDone]: the copy opens the basket).
 *
 * "Ends" is any ending: the slide finished, it was cut short (Back, a finger on the sheet), or
 * this scope was cancelled (the screen was rebuilt). [dismiss] and a waiting [action] run in all
 * three, so the sheet is never left on screen and a copy that was asked for is not dropped. Only
 * this scope being cancelled skips [onDone]: the screen that showed the sheet is gone (a
 * rotation), and [onDone] would act on it, on a NavController that no longer exists.
 */
internal fun CoroutineScope.leaveAddSheet(
    afterSheet: Boolean,
    hide: suspend () -> Unit,
    dismiss: () -> Unit,
    onDone: () -> Unit = {},
    action: (onDone: () -> Unit) -> Unit
) {
    if (!afterSheet) action(onDone)
    launch { hide() }.invokeOnCompletion {
        // A slide cut short ends with a cancellation too; only the scope's own state tells the two apart
        val screenStays = this@leaveAddSheet.isActive
        dismiss()
        if (afterSheet) action(if (screenStays) onDone else NothingAfterwards)
    }
}

/** What a sheet's action calls when its work is done and the screen that showed the sheet has gone. */
private val NothingAfterwards: () -> Unit = {}

/**
 * C7 The "+" button's sheet: a meal chip row (starting on the meal for the time of day) that sets
 * the meal for the actions below it. A row that opens a screen opens it at once, and the sheet
 * slides away over it. Copying yesterday's meal waits for the sheet to close, then fills the basket
 * and opens it; with nothing logged for that meal yesterday the row is disabled.
 *
 * [onLeaving] runs with the tap, before anything else: from then on the sheet is only on its way
 * out, and a screen rebuilt in that time (a rotation) must not show it again. [onDismiss] runs
 * once it has slid away, or as soon as the slide is cut short.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFoodSheet(
    homeViewModel: HomeViewModel,
    onDismiss: () -> Unit,
    onLeaving: () -> Unit,
    onSearch: (MealType) -> Unit,
    onScanLabelFor: (MealType) -> Unit,
    onScanBarcode: (MealType) -> Unit,
    onQuickCalories: (MealType) -> Unit,
    onCreateCustomFood: () -> Unit,
    onLogRecipe: (MealType) -> Unit,
    onOpenBasket: () -> Unit,
    onLogWater: () -> Unit,
    onLogWeight: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var meal by rememberSaveable { mutableStateOf(homeViewModel.currentMeal()) }

    val yesterday = remember { homeViewModel.today().minusDays(1) }
    val yesterdayDiary by remember(yesterday) { homeViewModel.summaryFor(yesterday) }.collectAsState(initial = null)
    val yesterdayMealIsEmpty = yesterdayDiary?.meals?.firstOrNull { it.type == meal }?.entries.isNullOrEmpty()
    // Until the diary has answered the row waits: it says "Nothing logged" only once that is known
    val yesterdayIsKnown = yesterdayDiary != null

    val firstTap = remember { FirstTapOnly() }

    // The scan is for the meal the chips are on when its row is tapped, as Search and the recipes are
    val onScanLabel: () -> Unit = { onScanLabelFor(meal) }

    // Only the first tap acts: two taps copied a meal twice and stacked two screens (BUG-023).
    // The action runs at once, so the next screen opens under the sheet while it slides away;
    // with [afterSheet] it waits until the sheet has gone. [onDone] is what the action calls once
    // its work is done; it is left out when the screen was rebuilt during the slide (leaveAddSheet).
    // Known cost, not checked on a phone: during the slide the sheet's window still takes Back and
    // touches, so a Back press in that time closes the sheet and a second press leaves the new screen
    fun go(afterSheet: Boolean = false, onDone: () -> Unit = {}, action: (onDone: () -> Unit) -> Unit) {
        if (!firstTap.claim()) return
        onLeaving()
        scope.leaveAddSheet(afterSheet, hide = { sheetState.hide() }, dismiss = onDismiss, onDone = onDone, action = action)
    }

    MbSheet(onDismiss = onDismiss, title = "Add food", sheetState = sheetState) {
        MbChipRow(modifier = Modifier.padding(top = 8.dp)) {
            MealType.entries.sortedBy { it.order }.forEach { option ->
                MbChip(text = mealLabel(option), selected = option == meal, onClick = { meal = option })
            }
        }
        Column(modifier = Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MbRowTile(title = "Search foods", icon = Ph.MagnifyingGlass.light, onClick = { go { onSearch(meal) } })
            MbRowTile(title = "Scan barcode", icon = Ph.Barcode.light, onClick = { go { onScanBarcode(meal) } })
            MbRowTile(title = "Scan nutrition label", icon = Ph.Scan.light, onClick = { go { onScanLabel() } })
            MbRowTile(title = "Quick calories", icon = Ph.Lightning.light, onClick = { go { onQuickCalories(meal) } })
            MbRowTile(title = "Create custom food", icon = Ph.NotePencil.light, onClick = { go { onCreateCustomFood() } })
            MbRowTile(title = "Log a recipe", icon = Ph.CookingPot.light, onClick = { go { onLogRecipe(meal) } })
            MbRowTile(
                title = copyFromYesterdayLabel(meal),
                subtitle = if (yesterdayMealIsEmpty && yesterdayIsKnown) copyFromYesterdayEmptyText(meal) else null,
                icon = Ph.Copy.light,
                onClick = if (yesterdayMealIsEmpty) null else {
                    {
                        val target = meal
                        // The basket opens once the foods are in it; a failed copy shows its message instead (BUG-022).
                        // Its order is as it was: the sheet closes, then the copy runs, then the basket opens.
                        // After a rotation during the slide the copy still runs, but the old screen opens nothing
                        go(afterSheet = true, onDone = onOpenBasket) { onDone -> homeViewModel.copyMealFrom(yesterday, target, toMeal = target, onDone = onDone) }
                    }
                },
                showChevron = !yesterdayMealIsEmpty,
                // Its title and icon look disabled; the line that says why stays readable
                dimmed = yesterdayMealIsEmpty && yesterdayIsKnown
            )
            MbRowTile(title = "Log water", icon = Ph.Drop.light, onClick = { go { onLogWater() } })
            MbRowTile(title = "Log weight", icon = Ph.Scales.light, onClick = { go { onLogWeight() } })
        }
    }
}
