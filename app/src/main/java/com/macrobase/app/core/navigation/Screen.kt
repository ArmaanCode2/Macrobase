package com.macrobase.app.core.navigation

import java.net.URLEncoder
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

import java.time.LocalDate

/**
 * Type-safe Screen destinations matching UI_UX_SPECIFICATION.md
 */
sealed class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector? = null,
    val isBottomNavTab: Boolean = false,
    val isDrawerItem: Boolean = false
) {
    data object Home : Screen("home?dateEpochDay={dateEpochDay}", "Dashboard", Icons.Default.Home, isBottomNavTab = true, isDrawerItem = true) {
        fun createRoute(dateEpochDay: Long? = null) = if (dateEpochDay != null) "home?dateEpochDay=$dateEpochDay" else "home"
        fun todayRoute(): String = "home"
        fun dateRoute(date: LocalDate): String = "home?dateEpochDay=${date.toEpochDay()}"
    }

    data object Calendar : Screen("calendar", "Food Logging Calendar", Icons.Default.CalendarMonth, isBottomNavTab = true)
    
    data object Search : Screen("search?mealType={mealType}&dateEpochDay={dateEpochDay}", "Search Foods", Icons.Default.Search) {
        fun createRoute(mealType: String? = null, dateEpochDay: Long? = null) = buildString {
            append("search")
            val params = mutableListOf<String>()
            if (mealType != null) params.add("mealType=$mealType")
            if (dateEpochDay != null) params.add("dateEpochDay=$dateEpochDay")
            if (params.isNotEmpty()) {
                append("?")
                append(params.joinToString("&"))
            }
        }
    }

    data object FoodDetail : Screen("food_detail/{foodId}?mealType={mealType}&dateEpochDay={dateEpochDay}&entryId={entryId}&basketItemId={basketItemId}&afterScan={afterScan}", "Food Detail") {
        /** [afterScan] marks the page a scan ends on, in place of its form: a tab is not kept with it on top ([savesTabLeft]). */
        fun createRoute(foodId: Long, mealType: String? = null, dateEpochDay: Long? = null, entryId: Long? = null, basketItemId: String? = null, afterScan: Boolean = false) = buildString {
            append("food_detail/$foodId")
            val params = mutableListOf<String>()
            if (mealType != null) params.add("mealType=$mealType")
            if (dateEpochDay != null) params.add("dateEpochDay=$dateEpochDay")
            if (entryId != null) params.add("entryId=$entryId")
            if (basketItemId != null) params.add("basketItemId=$basketItemId")
            if (afterScan) params.add("afterScan=true")
            if (params.isNotEmpty()) {
                append("?")
                append(params.joinToString("&"))
            }
        }
    }

    data object Weight : Screen("weight?dateEpochDay={dateEpochDay}&openLog={openLog}", "Weight Tracker", Icons.Default.Scale, isDrawerItem = true) {
        /** [openLog] opens the log dialog once, for the "+" sheet's and Home's "Log weight". */
        fun createRoute(dateEpochDay: Long? = null, openLog: Boolean = false) = buildString {
            append("weight")
            val params = mutableListOf<String>()
            if (dateEpochDay != null) params.add("dateEpochDay=$dateEpochDay")
            if (openLog) params.add("openLog=true")
            if (params.isNotEmpty()) {
                append("?")
                append(params.joinToString("&"))
            }
        }
    }
    data object Water : Screen("water?dateEpochDay={dateEpochDay}", "Water Tracker", Icons.Default.Opacity, isDrawerItem = true) {
        fun createRoute(dateEpochDay: Long? = null) = if (dateEpochDay != null) "water?dateEpochDay=$dateEpochDay" else "water"
    }
    data object Statistics : Screen("statistics", "Statistics", Icons.Default.Assessment, isBottomNavTab = true)
    data object CustomFoods : Screen("custom_foods", "Custom Foods", Icons.Default.Fastfood, isBottomNavTab = true, isDrawerItem = true)
    data object EditCustomFood : Screen(
        "edit_custom_food?foodId={foodId}&thenLog={thenLog}&mealType={mealType}&dateEpochDay={dateEpochDay}&barcode={barcode}",
        "Edit Custom Food"
    ) {
        /**
         * [logAfterSave] is for a form opened by a label scan that was started from Home to log a
         * food (its scan button, its "+" sheet): saving it opens the new food's page for that meal and day.
         * [barcode] starts the form with a barcode no food had, its digits only.
         */
        fun createRoute(foodId: Long? = null, logAfterSave: LogContext? = null, barcode: String? = null) = buildString {
            append("edit_custom_food")
            val params = mutableListOf<String>()
            if (foodId != null) params.add("foodId=$foodId")
            if (logAfterSave != null) {
                params.add("thenLog=true")
                params.add("mealType=${logAfterSave.meal.name}")
                // No day in the route means today when it is logged (BUG-040)
                logAfterSave.date?.let { params.add("dateEpochDay=${it.toEpochDay()}") }
            }
            if (barcode != null) params.add("barcode=$barcode")
            if (params.isNotEmpty()) {
                append("?")
                append(params.joinToString("&"))
            }
        }
    }
    data object QuickCalories : Screen("quick_calories?mealType={mealType}&dateEpochDay={dateEpochDay}&name={name}", "Quick calories") {
        /** [name] starts the form with what was searched for; it may hold any character. */
        fun createRoute(mealType: String? = null, dateEpochDay: Long? = null, name: String? = null) = buildString {
            append("quick_calories")
            val params = mutableListOf<String>()
            if (mealType != null) params.add("mealType=$mealType")
            if (dateEpochDay != null) params.add("dateEpochDay=$dateEpochDay")
            // URLEncoder writes a space as "+", which a route does not read back as one
            if (!name.isNullOrBlank()) params.add("name=${URLEncoder.encode(name.trim(), "UTF-8").replace("+", "%20")}")
            if (params.isNotEmpty()) {
                append("?")
                append(params.joinToString("&"))
            }
        }
    }
    data object Barcode : Screen("barcode?mealType={mealType}&dateEpochDay={dateEpochDay}", "Scan barcode") {
        /** No day means today when the food is logged (BUG-040). */
        fun createRoute(mealType: String, dateEpochDay: Long? = null) =
            "barcode?mealType=$mealType" + if (dateEpochDay != null) "&dateEpochDay=$dateEpochDay" else ""
    }
    data object NutritionLabelScanner : Screen("nutrition_label_scanner", "Scan Nutrition Label")
    data object Recipes : Screen("recipes", "My Recipes", Icons.Default.RestaurantMenu, isDrawerItem = true)
    data object EditRecipe : Screen("edit_recipe?recipeId={recipeId}", "Edit Recipe") {
        fun createRoute(recipeId: Long? = null) = if (recipeId != null) "edit_recipe?recipeId=$recipeId" else "edit_recipe"
    }
    data object DailyGoals : Screen("daily_goals", "Daily Goals", Icons.Default.Flag, isDrawerItem = false)
    data object Preferences : Screen("preferences", "Preferences", Icons.Default.Settings, isBottomNavTab = true, isDrawerItem = true)
    data object ImportExport : Screen("import_export", "Data & Backup", Icons.Default.ImportExport, isDrawerItem = true)
    data object Rank : Screen("rank", "Rank", Icons.Default.Flag, isBottomNavTab = true)

    data object Basket : Screen("basket", "Basket")

    companion object {
        /** In bar order: Home, Foods, Stats, Rank, Profile. */
        val bottomNavScreens: List<Screen>
            get() = listOf(Home, CustomFoods, Statistics, Rank, Preferences)

        /** Every place the old side drawer linked to; each is reachable from a tab, the "+" sheet or Profile. */
        val drawerScreens: List<Screen>
            get() = listOf(Home, CustomFoods, Recipes, Weight, Water, ImportExport, Preferences)
    }
}
