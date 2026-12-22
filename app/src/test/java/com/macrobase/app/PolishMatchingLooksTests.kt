package com.macrobase.app

import com.macrobase.app.core.designsystem.components.DatePickerPanelWidth
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.AppColors
import com.macrobase.app.core.designsystem.AppShapes
import com.macrobase.app.core.designsystem.components.MbMotion
import com.macrobase.app.core.designsystem.components.swipeActionInk
import com.macrobase.app.core.navigation.pinnedBarContentSpace
import com.macrobase.app.feature.detail.basketButtonsFitOneRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Pieces that should look like the rest of the app: dialogs, pinned bars, swipe rows, disabled controls, Water's bar. */
class PolishMatchingLooksTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    // ----- The date picker

    @Test
    fun theDatePickerHasTheAppsDialogLookAndButtons() {
        val picker = source("core/designsystem/components/MealDayPicker.kt")
        val dialog = picker.substring(picker.indexOf("fun MbDatePickerDialog("))

        assertFalse(dialog.contains("TextButton("))
        assertTrue(dialog.contains("tonalElevation = 0.dp"))
        // The outline's box is the panel's own width, so the two have the same edges on every window
        assertTrue(dialog.contains("modifier = Modifier.requiredWidth(DatePickerPanelWidth).border(1.dp, AppColors.Edge2, AppShapes.Dialog),"))
        assertTrue(dialog.contains("containerColor = AppColors.SheetFill"))
        // Cancel in the dismiss slot, OK in the confirm slot, as every other dialog of the app has them
        assertTrue(dialog.contains("MbButton(text = \"Cancel\", onClick = onDismiss, kind = MbButtonKind.Secondary)"))
        assertTrue(dialog.indexOf("confirmButton = {") < dialog.indexOf("text = \"OK\""))
    }

    // Review: on a window narrower than 360 dp the outline sat inside the panel. Its box now takes the
    // width Material gives the panel; read from material3 itself, so an upgrade that changes it fails here
    @Test
    fun theDatePickersOutlineIsAsWideAsMaterialsPanel() {
        val tokens = Class.forName("androidx.compose.material3.tokens.DatePickerModalTokens")
        val instance = tokens.getField("INSTANCE").get(null)
        val panelWidth = tokens.getMethod("getContainerWidth-D9Ej5fM").invoke(instance) as Float

        assertEquals(panelWidth, DatePickerPanelWidth.value, 0f)
    }

    // ----- Pinned bars

    @Test
    fun theContentLeavesItsUsualRoomUnderABarOfTheUsualHeight() {
        assertEquals(112.dp, pinnedBarContentSpace(0.dp))
        assertEquals(112.dp, pinnedBarContentSpace(76.dp))
    }

    @Test
    fun theContentLeavesMoreRoomUnderATallerBar() {
        // An error line above the buttons, or a large font
        assertEquals(139.dp, pinnedBarContentSpace(103.dp))
        assertEquals(176.dp, pinnedBarContentSpace(140.dp))
    }

    @Test
    fun bothPinnedBarsSizeTheRoomUnderTheirContentFromTheirMeasuredHeight() {
        for (path in listOf("feature/detail/FoodDetailScreen.kt", "feature/basket/BasketScreen.kt")) {
            val code = source(path)
            assertFalse(path, code.contains("Spacer(modifier = Modifier.height(112.dp))"))
            assertTrue(path, code.contains("Spacer(modifier = Modifier.height(pinnedBarContentSpace(with(LocalDensity.current) { actionBarHeightPx.toDp() })))"))
        }
    }

    // Measured with Jura Medium at 15.5 sp on a 360 dp phone (328 dp between the margins): "Keep in basket"
    // is 152 dp wide as a button and "Log 1 food" 116 dp, so beside the 48 dp remove button they no longer fit
    @Test
    fun theBasketButtonsStackWhenTheirLabelsDoNotFitBesideTheRemoveButton() {
        assertFalse(basketButtonsFitOneRow(available = 328, leading = 48, second = 152, primary = 116, gap = 10))
    }

    @Test
    fun theBasketButtonsShareTheRowWhenTheirLabelsFit() {
        // "Add to basket" (145 dp) and "Log 1 food" (116 dp) with no remove button
        assertTrue(basketButtonsFitOneRow(available = 328, leading = 0, second = 145, primary = 116, gap = 10))
        // Exactly the width is a fit
        assertTrue(basketButtonsFitOneRow(available = 330, leading = 48, second = 150, primary = 112, gap = 10))
        assertFalse(basketButtonsFitOneRow(available = 329, leading = 48, second = 150, primary = 112, gap = 10))
    }

    @Test
    fun foodDetailsBasketRowHasEachButtonOnce() {
        val detail = source("feature/detail/FoodDetailScreen.kt")

        assertTrue(detail.contains("FoodDetailBasketButtons("))
        assertEquals(1, Regex("""text = "Log 1 food",""").findAll(detail).count())
        assertEquals(1, Regex("""contentDescription = "Remove from basket",""").findAll(detail).count())
    }

    // Review: a diary entry's Copy and "Save changes" could be squeezed at a large font, as the basket's were
    @Test
    fun foodDetailsDiaryEditRowStacksAsTheBasketRowDoes() {
        val detail = source("feature/detail/FoodDetailScreen.kt")
        val edit = detail.substring(detail.indexOf("isDiaryEdit -> {"), detail.indexOf("                        else -> {"))

        assertTrue(edit.contains("FoodDetailBasketButtons("))
        assertTrue(edit.indexOf("leading = {") in 0 until edit.indexOf("contentDescription = \"Delete entry\","))
        assertTrue(edit.indexOf("second = {") in 0 until edit.indexOf("text = \"Copy\","))
        assertTrue(edit.indexOf("primary = {") in 0 until edit.indexOf("text = \"Save changes\","))
        // The layout decides the widths: only the row itself takes its share of the bar
        assertEquals(1, Regex("""Modifier\.weight\(1f\)""").findAll(edit).count())
    }

    // ----- Swipe rows

    @Test
    fun swipeRowsHaveTheSpecsRowCorners() {
        assertEquals(18.dp, AppShapes.RowRadius)
        val row = source("core/designsystem/components/MbSwipeRow.kt")
        assertTrue(row.contains("cornerRadius: Dp = AppShapes.RowRadius,"))
        // Home's empty meal tile has the same corners
        assertTrue(source("feature/dashboard/HomeScreen.kt").contains("cornerRadius = CornerRadius(AppShapes.RowRadius.toPx()),"))
    }

    @Test
    fun aSwipeActionsNameUsesTheInkOfItsFill() {
        assertEquals(AppColors.OnDanger, swipeActionInk(AppColors.DangerFill))
        assertEquals(AppColors.OnCopy, swipeActionInk(AppColors.CopyFill))
        assertTrue(source("core/designsystem/components/MbSwipeRow.kt").contains("style = AppTypography.Chip, color = swipeActionInk(fill)"))
    }

    // ----- Disabled controls

    private fun rgb(c: Color) = intArrayOf((c.red * 255f).roundToInt(), (c.green * 255f).roundToInt(), (c.blue * 255f).roundToInt())

    /** [fg] drawn at [alpha] over [bg], in 8-bit sRGB as the screen blends it. */
    private fun over(fg: IntArray, bg: IntArray, alpha: Float) = IntArray(3) { (fg[it] * alpha + bg[it] * (1f - alpha)).roundToInt() }

    private fun luminance(c: IntArray): Double = c.map { v ->
        val s = v / 255.0
        if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }.let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }

    private fun contrast(a: IntArray, b: IntArray): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** The panel fill (white 1.8%) over the black canvas. */
    private val panel = over(intArrayOf(255, 255, 255), intArrayOf(0, 0, 0), AppColors.PanelFill.alpha)

    @Test
    fun disabledTextStaysAtLeastThreeToOneOnThePanelFill() {
        val a = AppColors.DisabledAlpha
        for (ink in listOf(AppColors.TextPrimary, AppColors.ChipInk, AppColors.TextSecondary, AppColors.OnDanger, AppColors.IconCircleInk)) {
            assertTrue("$ink", contrast(over(rgb(ink), panel, a), panel) >= 3.0)
        }
        // A disabled Primary button's label against its own dimmed gradient, at the gradient's darkest stop
        assertTrue(contrast(over(rgb(AppColors.OnPrimary), panel, a), over(rgb(AppColors.PrimaryDark), panel, a)) >= 3.0)
        // And a disabled Danger button's
        assertTrue(contrast(over(rgb(AppColors.OnDanger), panel, a), over(rgb(AppColors.DangerFill), panel, a)) >= 3.0)
    }

    // The old 0.5 left the "+" sheet's reason line at 2.9:1
    @Test
    fun theOldHalfAlphaLeftSecondaryTextUnderThreeToOne() {
        assertTrue(contrast(over(rgb(AppColors.TextSecondary), panel, 0.5f), panel) < 3.0)
    }

    @Test
    fun everyDisabledControlUsesTheOneAlpha() {
        for (path in listOf(
            "core/designsystem/components/MbControls.kt",
            "core/designsystem/components/CoreComponents.kt",
            "core/navigation/AddFoodSheet.kt",
            "feature/preferences/PreferencesScreen.kt",
            "feature/scanner/NutritionLabelScannerScreen.kt"
        )) {
            val code = source(path)
            assertFalse(path, Regex("""1f else 0\.\d+f\)""").containsMatchIn(code))
            assertFalse(path, code.contains("Modifier.alpha(0.5f)"))
        }
        assertEquals(5, Regex("""\.alpha\(if \(enabled\) 1f else AppColors\.DisabledAlpha\)""").findAll(source("core/designsystem/components/MbControls.kt")).count())
    }

    // Only the title and icon of the "+" sheet's copy row are dimmed; the line that says why stays readable
    @Test
    fun theDisabledCopyRowDimsOnlyItsTitleAndIcon() {
        val tile = source("core/designsystem/components/MbSurfaces.kt")
        val body = tile.substring(tile.indexOf("fun MbRowTile("))

        assertTrue(source("core/navigation/AddFoodSheet.kt").contains("dimmed = yesterdayMealIsEmpty"))
        assertTrue(body.contains("MbIconCircle(icon = icon, size = 34.dp, iconSize = 17.dp, modifier = Modifier.alpha(dimAlpha))"))
        val subtitle = body.substring(body.indexOf("text = subtitle,")).substringBefore(")")
        assertFalse(subtitle.contains("alpha"))
    }

    // ----- Water

    @Test
    fun watersBarIsTheSharedBarAtATapsPace() {
        val water = source("feature/water/WaterScreen.kt")

        assertFalse(water.contains("FastOutSlowInEasing"))
        assertFalse(water.contains("durationMillis = 400"))
        assertTrue(water.contains("MbAnimatedBar("))
        assertTrue(water.contains("durationMs = MbMotion.LabelMs"))
        assertTrue(MbMotion.LabelMs <= 300)
    }

    @Test
    fun aWaterQuickAddIsFeltOnceSaved() {
        val water = source("feature/water/WaterScreen.kt")

        assertTrue(water.contains("viewModel.addWater(ml, onSaved = { addHaptics.confirm() })"))
    }
}
