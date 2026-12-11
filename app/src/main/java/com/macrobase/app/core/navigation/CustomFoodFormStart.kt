package com.macrobase.app.core.navigation

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController

/** How the custom food form was opened, which decides where saving it leads. */
enum class CustomFoodFormStart {
    /**
     * To make or edit a food: the Foods tab, Search's "Create custom food", the "+" sheet's
     * "Create custom food", and a scan from the "+" sheet on any tab but Home. Saving goes back to
     * the screen the form was opened from.
     */
    FORM,

    /**
     * By a label scan started from Home in order to log a food: Home's scan button, and the "+"
     * sheet's "Scan nutrition label" while Home is the screen under it. Saving opens the new food's
     * page, ready to add to the basket.
     */
    SCAN_TO_LOG
}

/**
 * The start of a form from its route: a scan to log only for a new food ([foodId] 0) whose route
 * says so ([thenLog]). A form opened to edit a food is never one.
 */
internal fun customFoodFormStart(thenLog: Boolean, foodId: Long): CustomFoodFormStart =
    if (thenLog && foodId <= 0L) CustomFoodFormStart.SCAN_TO_LOG else CustomFoodFormStart.FORM

/**
 * What a scan from the "+" sheet carries: the sheet's meal and day ([context]) when the sheet was
 * opened on Home, so the scanned food can be logged there; nothing on any other tab, whose scan
 * fills a plain form and goes back to that tab, as before.
 */
internal fun sheetScanLogContext(onHome: Boolean, context: LogContext): LogContext? = if (onHome) context else null

/** Where the app goes once a custom food has been saved. */
sealed interface AfterCustomFoodSave {
    /** Back to the screen the form was opened from. */
    data object GoBack : AfterCustomFoodSave

    /** The saved food's page at [route], in place of the form. */
    data class OpenFood(val route: String) : AfterCustomFoodSave
}

/**
 * Where saving a custom food leads. A food scanned in order to log it opens its own page for the
 * meal and day the scan was started for ([mealType], and [dateEpochDay], null for "today when it
 * is logged", BUG-040), so it can go straight into the basket instead of being searched for.
 * Everything else goes back, as before; so does a save that returned no id ([savedFoodId] 0).
 * Nothing is logged here: the food's page adds to the basket like any other.
 */
internal fun afterCustomFoodSave(
    start: CustomFoodFormStart,
    savedFoodId: Long,
    mealType: String?,
    dateEpochDay: Long?
): AfterCustomFoodSave =
    if (start == CustomFoodFormStart.SCAN_TO_LOG && savedFoodId > 0L) {
        AfterCustomFoodSave.OpenFood(Screen.FoodDetail.createRoute(savedFoodId, mealType, dateEpochDay))
    } else {
        AfterCustomFoodSave.GoBack
    }

/**
 * Leaves the custom food form [formEntry] for [next], only while that form is the screen on top:
 * a save that ends after Back was tapped must not pop, or open a food over, the screen underneath
 * (BUG-011). The food's page takes the form's place, so Back from it is where the scan started.
 */
internal fun NavHostController.leaveCustomFoodForm(formEntry: NavBackStackEntry, next: AfterCustomFoodSave) {
    if (currentBackStackEntry?.id != formEntry.id) return
    when (next) {
        AfterCustomFoodSave.GoBack -> popBackStack()
        is AfterCustomFoodSave.OpenFood -> navigate(next.route) {
            popUpTo(Screen.EditCustomFood.route) { inclusive = true }
            launchSingleTop = true
        }
    }
}
