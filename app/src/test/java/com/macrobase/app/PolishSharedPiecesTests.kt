package com.macrobase.app

import android.os.Build
import android.view.HapticFeedbackConstants
import com.macrobase.app.core.designsystem.components.MbMessages
import com.macrobase.app.core.designsystem.components.MbMotion
import com.macrobase.app.core.designsystem.components.confirmFeedback
import com.macrobase.app.core.designsystem.components.countingValue
import com.macrobase.app.core.designsystem.components.messageDurationMs
import com.macrobase.app.core.designsystem.components.nearestIndexByX
import com.macrobase.app.core.designsystem.components.rejectFeedback
import com.macrobase.app.core.designsystem.components.swipeSettlesOpen
import com.macrobase.app.core.designsystem.components.wholeNumberText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Polish phase 3: the decisions inside the new shared pieces, before any screen uses them. */
class PolishSharedPiecesTests {

    // ----- The message pill

    @Test
    fun aMessageStaysLongEnoughToReadAndNeverPastFourSeconds() {
        assertEquals(1_600L + 40L * 19, messageDurationMs("Logged to Breakfast", hasAction = false))
        assertEquals(4_000L, messageDurationMs("x".repeat(200), hasAction = false))
    }

    @Test
    fun aMessageWithAnActionStaysTheFullTimeSoTheActionCanBeReached() {
        assertEquals(4_000L, messageDurationMs("Entry deleted", hasAction = true))
    }

    @Test
    fun aNewMessageReplacesTheOneOnScreenAndAnOldDismissLeavesItAlone() {
        val messages = MbMessages()
        assertNull(messages.current)

        messages.show("Logged to Breakfast")
        val first = messages.current!!
        messages.show("Added to basket", actionLabel = "View") {}
        val second = messages.current!!
        assertEquals("Added to basket", second.text)
        assertTrue(second.id != first.id)

        // The first message's timer ends after it was replaced: the newer one stays
        messages.dismiss(first.id)
        assertEquals(second, messages.current)
        messages.dismiss(second.id)
        assertNull(messages.current)
    }

    // ----- Vibrations

    @Test
    fun confirmAndRejectUseTheSystemsOwnFeedbackFromAndroid11() {
        assertEquals(HapticFeedbackConstants.CONFIRM, confirmFeedback(Build.VERSION_CODES.R))
        assertEquals(HapticFeedbackConstants.REJECT, rejectFeedback(Build.VERSION_CODES.R))
        assertEquals(HapticFeedbackConstants.CONFIRM, confirmFeedback(35))
    }

    @Test
    fun olderPhonesGetTheNearestFeedbackTheyHave() {
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, confirmFeedback(Build.VERSION_CODES.Q))
        assertEquals(HapticFeedbackConstants.LONG_PRESS, rejectFeedback(Build.VERSION_CODES.O))
    }

    // ----- Timings

    @Test
    fun aWayOutIsQuickerThanEveryWayIn() {
        for (enter in listOf(MbMotion.TabEnterMs, MbMotion.PushEnterMs, MbMotion.PopEnterMs, MbMotion.LabelMs, MbMotion.SwipeMs)) {
            assertTrue("$enter", MbMotion.ExitMs < enter)
        }
        // Nothing that answers a tap runs past 400 ms; the rings' fill is the one longer move
        for (tap in listOf(MbMotion.PressMs, MbMotion.CapsuleMs, MbMotion.TabEnterMs, MbMotion.PushEnterMs, MbMotion.SwipeMs)) {
            assertTrue("$tap", tap <= 400)
        }
    }

    // ----- The swipe row

    @Test
    fun aSlowReleaseOpensOnlyPastFortyPercent() {
        assertFalse(swipeSettlesOpen(offsetPx = -50f, actionsWidthPx = 140f, velocityPxPerSecond = 0f, flickPxPerSecond = 1000f))
        assertTrue(swipeSettlesOpen(offsetPx = -57f, actionsWidthPx = 140f, velocityPxPerSecond = 0f, flickPxPerSecond = 1000f))
    }

    // A quick short flick fell back closed: only the distance counted
    @Test
    fun aFlickDecidesByItsDirectionHoweverShort() {
        assertTrue(swipeSettlesOpen(offsetPx = -10f, actionsWidthPx = 140f, velocityPxPerSecond = -1500f, flickPxPerSecond = 1000f))
        assertFalse(swipeSettlesOpen(offsetPx = -130f, actionsWidthPx = 140f, velocityPxPerSecond = 1500f, flickPxPerSecond = 1000f))
        // Slower than a flick: the distance decides again
        assertFalse(swipeSettlesOpen(offsetPx = -10f, actionsWidthPx = 140f, velocityPxPerSecond = -900f, flickPxPerSecond = 1000f))
    }

    @Test
    fun aRowWithNoActionsNeverOpens() {
        assertFalse(swipeSettlesOpen(offsetPx = -10f, actionsWidthPx = 0f, velocityPxPerSecond = -5000f, flickPxPerSecond = 1000f))
    }

    // ----- The counting number

    @Test
    fun aCountLandsExactlyOnTheTrueValue() {
        assertEquals(1999.8, countingValue(from = 0.0, to = 1999.8, fraction = 1f), 0.0)
        assertEquals("2,000", wholeNumberText(countingValue(from = 1200.0, to = 1999.8, fraction = 1f)))
        // An animation that overshoots its end still shows the true value
        assertEquals(1999.8, countingValue(from = 0.0, to = 1999.8, fraction = 1.02f), 0.0)
    }

    @Test
    fun aCountStartsWhereItWasAndMovesTowardsTheNewValue() {
        assertEquals(1200.0, countingValue(from = 1200.0, to = 1500.0, fraction = 0f), 0.0)
        assertEquals(1350.0, countingValue(from = 1200.0, to = 1500.0, fraction = 0.5f), 0.0)
        // Counting down, after a delete
        assertEquals(1350.0, countingValue(from = 1500.0, to = 1200.0, fraction = 0.5f), 0.0)
        assertEquals(1200.0, countingValue(from = 1200.0, to = 1500.0, fraction = -0.1f), 0.0)
    }

    @Test
    fun wholeNumbersAreRoundedNotCut() {
        assertEquals("2,000", wholeNumberText(1999.8))
        assertEquals("776", wholeNumberText(775.5))
    }

    // ----- The chart scrub

    @Test
    fun aFingerPicksThePointNearestAlongTheChart() {
        val xs = listOf(100f, 200f, 1100f)

        assertEquals(0, nearestIndexByX(0f, xs))
        assertEquals(1, nearestIndexByX(160f, xs))
        assertEquals(1, nearestIndexByX(640f, xs))
        assertEquals(2, nearestIndexByX(660f, xs))
        // Anywhere up or down the chart: only x counts, so no touch misses
        assertEquals(2, nearestIndexByX(5000f, xs))
        assertNull(nearestIndexByX(10f, emptyList()))
    }
}
