package com.macrobase.app.feature.scanner

import com.macrobase.app.core.designsystem.components.MbMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Polish step 4.10: the label scanner used stock Material controls, white and hand-picked
 * colours, and nothing moved or ticked when a picture was taken. It now uses the app's own
 * pieces. Only its look and feel changed: what it does is pinned by the scanner's other tests.
 */
class ScannerLookTests {

    private val screen: String = run {
        val path = "src/main/java/com/macrobase/app/feature/scanner/NutritionLabelScannerScreen.kt"
        listOf(File(path), File("app/$path")).first { it.isFile }.readText().replace("\r\n", "\n")
    }

    /** The screen's code without its comments, so a rule about code is not tripped by a sentence. */
    private val code: String = screen.lines().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") || it.trimStart().startsWith("/**") }
        .joinToString("\n")

    // ----- The shutter

    @Test
    fun takingAPictureBlinksTheScreenUnlessAnimationsAreRemoved() {
        assertTrue(shutterBlinks(reducedMotion = false))
        assertFalse(shutterBlinks(reducedMotion = true))
        // About 140 ms, the app's quick way out
        assertEquals(140, SHUTTER_BLINK_MS)
        assertEquals(MbMotion.ExitMs, SHUTTER_BLINK_MS)
    }

    @Test
    fun theShutterShrinksWhilePressedUnlessAnimationsAreRemoved() {
        assertEquals(0.92f, shutterPressedScale(reducedMotion = false), 0f)
        assertEquals(1f, shutterPressedScale(reducedMotion = true), 0f)
    }

    // The tick is the one piece of feedback that stays with animations removed: it is outside the blink's check
    @Test
    fun aCaptureTicksOnceAndBlinksOnlyWhenItMay() {
        assertEquals(1, Regex("""haptics\.tick\(\)""").findAll(code).count())
        assertTrue(
            Regex("""isCaptureInProgress = true\s+haptics\.tick\(\)\s+if \(shutterBlinks\(reducedMotion\)\) \{""").containsMatchIn(code)
        )
        assertTrue(code.contains("shutterBlink.animateTo(0f, tween(SHUTTER_BLINK_MS, easing = MbMotion.Ease))"))
        assertTrue(code.contains(".mbClickable(enabled = isShutterEnabled, pressedScale = shutterPressedScale(reducedMotion)) {"))
        // Its picture is taken as before
        assertTrue(code.contains("viewModel.processCameraFrame(frame.bytes, frame.rotationDegrees)"))
    }

    // ----- The cards

    @Test
    fun aCardComesInFromNinetySixPercentOfItsSize() {
        assertEquals(0.96f, scannerModalScale(progress = 0f, reducedMotion = false), 0.0001f)
        assertEquals(0.98f, scannerModalScale(progress = 0.5f, reducedMotion = false), 0.0001f)
        assertEquals(1f, scannerModalScale(progress = 1f, reducedMotion = false), 0.0001f)
        // Never past either end
        assertEquals(0.96f, scannerModalScale(progress = -1f, reducedMotion = false), 0.0001f)
        assertEquals(1f, scannerModalScale(progress = 2f, reducedMotion = false), 0.0001f)
    }

    @Test
    fun withAnimationsRemovedACardOnlyFades() {
        for (progress in listOf(0f, 0.3f, 1f)) {
            assertEquals(1f, scannerModalScale(progress, reducedMotion = true), 0f)
        }
    }

    @Test
    fun theCardsUseTheAppsEnterTimingAndEase() {
        assertTrue(code.contains("LaunchedEffect(Unit) { enter.animateTo(1f, tween(MbMotion.TabEnterMs, easing = MbMotion.Ease)) }"))
        assertTrue(code.contains("val scale = scannerModalScale(progress, reducedMotion)"))
        assertTrue(code.contains("alpha = progress"))
    }

    // ----- The app's own pieces

    @Test
    fun noStockControlAndNoHandPickedColourIsLeft() {
        for (stock in listOf(
            "Color(0x", "Color.White", "Color.Black", "Icons.", "IconButton(", "TextButton(", "Surface(",
            "import androidx.compose.material3.Button", "import androidx.compose.material.icons", ".clickable"
        )) {
            assertFalse(stock, code.replace("MbIconButton(", "").contains(stock))
        }
    }

    @Test
    fun theControlsOverTheCameraAreOutlinedFortyEightDpAndNamed() {
        assertTrue(code.contains("private val ScannerControlSize = 48.dp"))
        val control = code.substring(code.indexOf("private fun ScannerControl("), code.indexOf("private fun ScannerCard("))
        assertTrue(control.contains("MbIconButton("))
        assertTrue(control.contains("size = ScannerControlSize,"))
        assertTrue(control.contains("outlined = !active,"))
        for (name in listOf("\"Back\"", "\"Choose a photo\"", "\"Flash\"")) {
            assertTrue(name, Regex("""ScannerControl\(\s+icon = [^\n]+\n\s+contentDescription = ${Regex.escape(name)},""").containsMatchIn(code))
        }
        assertTrue(code.contains("MbIcon(icon = Ph.Camera.regular, contentDescription = \"Capture label\", size = 30.dp, tint = AppColors.OnPrimary)"))
    }

    @Test
    fun theCardsAreTheAppsPanelAndTheirButtonsTheAppsButtons() {
        val card = code.substring(code.indexOf("private fun ScannerCard("), code.indexOf("private fun ScannerNote("))
        assertTrue(card.contains("MbPanel("))
        // The review, and the four cards that say why there is nothing to review
        assertEquals(5, Regex("""\bScannerCard(\(| \{)""").findAll(code.substringBefore("private fun ScannerCard(")).count() +
            Regex("""\bScannerCard(\(| \{)""").findAll(code.substringAfter("private fun ScannerNote(")).count())
        assertTrue(code.contains("text = \"Cancel\","))
        assertTrue(code.contains("text = \"Apply to custom food\","))
        assertEquals(5, Regex("""text = "Retake photo",""").findAll(code).count() + Regex("""text = "Try again",""").findAll(code).count())
    }

    @Test
    fun theDebugButtonAndItsOverlayStayInDebugBuildsOnly() {
        assertTrue(code.contains("if (com.macrobase.app.BuildConfig.DEBUG) ScannerControl("))
        assertTrue(code.contains("if (com.macrobase.app.BuildConfig.DEBUG && isDebugMode) {"))
        assertEquals(1, Regex(""""Debug Overlay"""").findAll(code).count())
    }
}
