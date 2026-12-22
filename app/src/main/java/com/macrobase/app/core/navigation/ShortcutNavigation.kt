package com.macrobase.app.core.navigation

import androidx.navigation.NavHostController
import com.macrobase.app.core.shortcuts.AppShortcut
import com.macrobase.app.domain.model.MealType

/**
 * Opens what a shortcut on the app's icon stands for, for today and [meal], over the screen in use,
 * so nothing half done on it is lost and Back returns to it. A screen already on top is not stacked
 * a second time, and a scanner that is open stays as it is: a second one would fight it for the camera.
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
        AppShortcut.LOG_WATER -> navigate(context.waterRoute) { launchSingleTop = true }
    }
}
