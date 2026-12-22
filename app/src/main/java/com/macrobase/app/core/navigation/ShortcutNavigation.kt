package com.macrobase.app.core.navigation

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import com.macrobase.app.core.shortcuts.AppShortcut
import com.macrobase.app.domain.model.MealType

/**
 * Opens what a shortcut on the app's icon stands for, for today and [meal], over the screen in use,
 * so nothing half done on it is lost and Back returns to it. A screen already on top is not stacked
 * a second time, and a scanner that is open stays as it is: a second one would fight it for the camera.
 * Water opens anew, so it is on today even when it was left on a day before.
 */
fun NavHostController.openShortcut(shortcut: AppShortcut, meal: MealType) {
    val context = LogContext(date = null, meal = meal)
    when (shortcut) {
        AppShortcut.SEARCH -> navigate(context.searchRoute) { launchSingleTop = true }
        AppShortcut.SCAN_LABEL -> if (currentDestination?.route != Screen.NutritionLabelScanner.route) {
            // The form first, so the scan lands in it, as from the "+" sheet
            navigate(Screen.EditCustomFood.createRoute(logAfterSave = context))
            navigate(Screen.NutritionLabelScanner.route)
        }
        AppShortcut.LOG_WATER -> {
            if (currentDestination?.route == Screen.Water.route) popBackStack()
            navigate(context.waterRoute)
        }
    }
}

/**
 * Set on the back stack entry of a custom food form while leaving it would lose something, and of a
 * food's page while it edits a diary entry ([holdsInput]). The screens above cannot ask a ViewModel.
 */
internal const val FORM_HOLDS_INPUT = "form_holds_input"

/**
 * Whether this open screen is one to come back to rather than to go past: a form, or a diary entry
 * being edited. A custom food form counts only once something is in it: the label scanner puts an
 * empty one under itself, which the user never saw. An entry's page counts until "Copy" turns it
 * into the page of a new basket item, which logging the basket finishes.
 */
private fun NavBackStackEntry.holdsInput(): Boolean = when (destination.route) {
    Screen.EditCustomFood.route, Screen.FoodDetail.route -> savedStateHandle.get<Boolean>(FORM_HOLDS_INPUT) == true
    Screen.EditRecipe.route, Screen.QuickCalories.route -> true
    else -> false
}

/** The form that is open under the screen in use; null when there is none. */
internal fun NavHostController.formLeftOpen(): NavBackStackEntry? = currentBackStack.value.dropLast(1).lastOrNull { it.holdsInput() }

/** Whether a form is open above the last Basket. */
internal fun NavHostController.formOverBasket(): Boolean = currentBackStack.value.let { open ->
    open.drop(open.indexOfLast { it.destination.route == Screen.Basket.route } + 1).any { it.holdsInput() }
}

/**
 * Back to Home once food is logged. When a shortcut opened the logging over a half-filled form, back
 * to that form: going past it would throw it away unasked. False when neither is open.
 */
fun NavHostController.returnFromLogging(): Boolean {
    val form = formLeftOpen() ?: return popBackStack(Screen.Home.route, inclusive = false)
    // To this very screen: another food's page has the same route as the entry being edited
    while (currentBackStackEntry?.id != form.id) if (!popBackStack()) return false
    return true
}

/**
 * [returnFromLogging] once the Basket on [basket] is logged. Nothing when Back has closed it before
 * the save ended: the screen it went back to, such as an entry being edited, must not be left too.
 */
internal fun NavHostController.returnFromLoggedBasket(basket: NavBackStackEntry) {
    if (currentBackStack.value.any { it.id == basket.id }) returnFromLogging()
}
