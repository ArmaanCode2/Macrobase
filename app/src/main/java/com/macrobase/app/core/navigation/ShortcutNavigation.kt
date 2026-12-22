package com.macrobase.app.core.navigation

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

private val FormRoutes: Set<String?> = setOf(Screen.EditCustomFood.route, Screen.EditRecipe.route, Screen.QuickCalories.route)

/** The form that is open under the screen in use, of the [openRoutes] from the first screen up; null when there is none. */
internal fun formLeftOpen(openRoutes: List<String?>): String? = openRoutes.dropLast(1).lastOrNull { it in FormRoutes }

/** Whether a form is open above the last Basket of the [openRoutes], from the first screen up. */
internal fun formOverBasket(openRoutes: List<String?>): Boolean =
    openRoutes.drop(openRoutes.lastIndexOf(Screen.Basket.route) + 1).any { it in FormRoutes }

/**
 * Back to Home once food is logged. When a shortcut opened the logging over a half-filled form, back
 * to that form: going past it would throw it away unasked. False when neither is open.
 */
fun NavHostController.returnFromLogging(): Boolean =
    popBackStack(formLeftOpen(openRoutes()) ?: Screen.Home.route, inclusive = false)
