package com.macrobase.app.core.navigation

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController

/*
 * Where the barcode screen leads. Each takes that screen's place, so Back is the screen the scan was
 * started on, and only acts while [scan], its entry, is still the screen on top (BUG-011).
 */

/** A food was found: its page, for the meal and day of [context]. */
internal fun NavHostController.openScannedFood(scan: NavBackStackEntry, foodId: Long, context: LogContext) =
    replaceBarcodeScreen(scan, Screen.FoodDetail.createRoute(foodId, context.meal.name, context.date?.toEpochDay(), afterScan = true))

/**
 * No food has [barcode]: a new food's form that keeps the number, and over it the label scanner
 * when [scanLabel]. Saving the food opens its page for the meal and day of [context].
 */
internal fun NavHostController.openFormForBarcode(scan: NavBackStackEntry, barcode: String, context: LogContext, scanLabel: Boolean) {
    val opened = replaceBarcodeScreen(scan, Screen.EditCustomFood.createRoute(logAfterSave = context, barcode = barcode))
    if (opened && scanLabel) navigate(Screen.NutritionLabelScanner.route)
}

private fun NavHostController.replaceBarcodeScreen(scan: NavBackStackEntry, route: String): Boolean {
    if (currentBackStackEntry?.id != scan.id) return false
    navigate(route) { popUpTo(Screen.Barcode.route) { inclusive = true } }
    return true
}
