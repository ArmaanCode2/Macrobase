package com.macrobase.app

import android.os.Build
import android.view.HapticFeedbackConstants
import com.macrobase.app.core.designsystem.components.MbMessages
import com.macrobase.app.core.designsystem.components.MbMotion
import com.macrobase.app.core.designsystem.components.SWIPE_ROW_OPEN_SLOP_PX
import com.macrobase.app.core.designsystem.components.MbSwipeRowAction
import com.macrobase.app.core.designsystem.components.swipeRowCustomActions
import com.macrobase.app.core.designsystem.components.swipeRowIsShut
import com.macrobase.app.core.designsystem.components.swipeRowIsOpen
import com.macrobase.app.core.designsystem.components.messagePillShown
import com.macrobase.app.core.designsystem.components.confirmFeedback
import com.macrobase.app.core.designsystem.components.countingValue
import com.macrobase.app.core.designsystem.components.messageDurationMs
import com.macrobase.app.core.designsystem.components.messageTimeoutMs
import com.macrobase.app.core.designsystem.components.nearestIndexByX
import com.macrobase.app.core.designsystem.components.rejectFeedback
import com.macrobase.app.core.designsystem.components.ScrubMove
import com.macrobase.app.core.designsystem.components.scrubMove
import com.macrobase.app.core.designsystem.components.swipeSettlesOpen
import com.macrobase.app.core.designsystem.components.wholeNumberText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    // A message that only says something stays longer when the phone asks, but never past ten seconds
    @Test
    fun aMessageStaysLongerWhenThePhoneAsksButNeverForEver() {
        assertEquals(4_000L, messageTimeoutMs(time = 4_000L, recommended = null))
        assertEquals(6_500L, messageTimeoutMs(time = 4_000L, recommended = 6_500L))
        assertEquals(10_000L, messageTimeoutMs(time = 4_000L, recommended = Long.MAX_VALUE))
        assertEquals(10_000L, messageTimeoutMs(time = 4_000L, recommended = 120_000L))
        assertEquals(10_000L, messageTimeoutMs(time = 4_000L, recommended = 120_000L, hasAction = false))
        // Never shorter than its own time
        assertEquals(4_000L, messageTimeoutMs(time = 4_000L, recommended = 1_000L))
    }

    // "Time to take action" set to 30 seconds gives 30 seconds to reach Undo: the cap is for messages without one
    @Test
    fun aMessageWithAnActionStaysAsLongAsThePhoneAsks() {
        assertEquals(30_000L, messageTimeoutMs(time = 4_000L, recommended = 30_000L, hasAction = true))
        assertEquals(120_000L, messageTimeoutMs(time = 4_000L, recommended = 120_000L, hasAction = true))
        assertEquals(6_500L, messageTimeoutMs(time = 4_000L, recommended = 6_500L, hasAction = true))
        // Still never shorter than its own time, and its own time when the phone asks for nothing
        assertEquals(4_000L, messageTimeoutMs(time = 4_000L, recommended = 1_000L, hasAction = true))
        assertEquals(4_000L, messageTimeoutMs(time = 4_000L, recommended = null, hasAction = true))
    }

    // At its time's end the pill fades out first and is dismissed only then: Undo tapped while it fades still works
    @Test
    fun aMessageOnItsWayOutIsOffTheScreenButStillTheCurrentOneSoItsActionStillWorksOnce() {
        val messages = MbMessages()
        var undone = 0
        val id = messages.show("Entry deleted", actionLabel = "Undo") { undone += 1 }
        assertTrue(messagePillShown(messages.current, leavingId = null))

        // Its time is up: it starts to leave, and is not dismissed yet
        assertFalse(messagePillShown(messages.current, leavingId = id))
        assertEquals(id, messages.current?.id)
        messages.act(id)
        messages.act(id)
        assertEquals(1, undone)

        // Acted on, it is gone; the dismiss that follows the fade finds nothing
        assertNull(messages.current)
        assertFalse(messagePillShown(messages.current, leavingId = id))
        messages.dismiss(id)
        assertNull(messages.current)
    }

    @Test
    fun aNewMessageShowsThoughTheOneBeforeItWasOnItsWayOut() {
        val messages = MbMessages()
        val first = messages.show("Entry deleted", actionLabel = "Undo") {}
        val second = messages.show("Logged to Lunch")

        assertTrue(messagePillShown(messages.current, leavingId = first))
        // The first one's dismiss after its fade leaves the newer message alone
        messages.dismiss(first)
        assertEquals(second, messages.current?.id)
        assertFalse(messagePillShown(null, leavingId = null))
    }

    @Test
    fun theHostFadesAMessageOutBeforeItDismissesIt() {
        val host = source("core/designsystem/components/MbMessage.kt").replace("\r\n", "\n")
        val body = host.substring(host.indexOf("fun MbMessageHost("), host.indexOf("internal fun MbMessagePill("))

        // The timeout and a tap on the pill only start the way out
        assertTrue(body.contains("            leavingId = current.id\n"))
        assertTrue(body.contains("onDismiss = { leavingId = shown.id }"))
        assertTrue(body.contains("visible = messagePillShown(current, leavingId),"))
        // The dismiss comes after the exit's time, and nowhere else
        assertEquals(1, Regex("""messages\.dismiss\(""").findAll(body).count())
        assertTrue(body.contains("delay(MbMotion.ExitMs.toLong())\n        // Gone from the screen: only now is it dismissed. A newer message, or one already acted on, is left alone\n        messages.dismiss(leaving)"))
        assertTrue(body.contains("onAction = { messages.act(shown.id) },"))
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

    // "Entry deleted / Undo" stays on screen while it fades, and a fast second tap ran Undo again
    @Test
    fun aMessagesActionRunsOnceHoweverOftenItIsTapped() {
        val messages = MbMessages()
        var undone = 0
        val id = messages.show("Entry deleted", actionLabel = "Undo") { undone += 1 }

        messages.act(id)
        messages.act(id)
        assertEquals(1, undone)
        assertNull(messages.current)
    }

    @Test
    fun aScreenCanWithdrawItsOwnMessageAndAnOldActionDoesNothing() {
        val messages = MbMessages()
        var undone = 0
        val first = messages.show("Entry deleted", actionLabel = "Undo") { undone += 1 }
        val second = messages.show("Logged to Lunch")

        // The first message was replaced: its Undo is gone with it
        messages.act(first)
        assertEquals(0, undone)
        assertEquals("Logged to Lunch", messages.current?.text)

        messages.dismiss(second)
        assertNull(messages.current)
    }

    // ----- The swipe row's taps and its actions for a screen reader

    // A row in the last pixels of sliding shut looks closed: a tap on it opens its item
    @Test
    fun aRowCountsAsOpenOnlyPastItsLastFewPixels() {
        assertFalse(swipeRowIsOpen(0f))
        assertFalse(swipeRowIsOpen(-3f))
        assertFalse(swipeRowIsOpen(-SWIPE_ROW_OPEN_SLOP_PX))
        assertTrue(swipeRowIsOpen(-SWIPE_ROW_OPEN_SLOP_PX - 0.5f))
        assertTrue(swipeRowIsOpen(-140f))
        assertEquals(10f, SWIPE_ROW_OPEN_SLOP_PX, 0f)
    }

    @Test
    fun aRowWithinHalfAPixelOfShutHasNothingToClose() {
        assertTrue(swipeRowIsShut(0f))
        assertTrue(swipeRowIsShut(-0.5f))
        assertFalse(swipeRowIsShut(-0.6f))
        assertFalse(swipeRowIsShut(-9f))
        assertFalse(swipeRowIsShut(-140f))
    }

    @Test
    fun theRowTellsItsContentItIsOpenByThatRuleAndCloseDoesNothingOnAShutRow() {
        val row = source("core/designsystem/components/MbSwipeRow.kt")

        assertTrue(row.contains("val isOpen by remember { derivedStateOf { swipeRowIsOpen(offsetX.value) } }"))
        assertTrue(row.contains("if (!swipeRowIsShut(offsetX.value)) {"))
    }

    @Test
    fun aRowsActionsAreOfferedToAScreenReaderByNameAndRunTheGivenCallback() {
        var copied = 0
        var deleted = 0
        val offered = swipeRowCustomActions(listOf(MbSwipeRowAction("Copy") { copied += 1 }, MbSwipeRowAction("Delete") { deleted += 1 }))

        assertEquals(listOf("Copy", "Delete"), offered.map { it.label })
        // Each reports that it handled the action
        assertTrue(offered[1].action!!.invoke())
        assertEquals(1, deleted)
        assertEquals(0, copied)
        assertTrue(offered[0].action!!.invoke())
        assertEquals(1, copied)
        assertTrue(swipeRowCustomActions(emptyList()).isEmpty())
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

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText()

    // The names are for timings the screens already use: if one of those changes, its name must too
    @Test
    fun theTimingNamesMatchTheTimingsInUse() {
        val nav = source("core/navigation/NavGraph.kt")
        assertTrue(nav.contains("fadeIn(tween(${MbMotion.TabEnterMs}, easing = MbMotion.Ease)) + slideInVertically"))
        assertTrue(nav.contains("fadeIn(tween(${MbMotion.PushEnterMs}, easing = MbMotion.Ease)) + slideInHorizontally"))
        assertTrue(nav.contains("fadeIn(tween(${MbMotion.PopEnterMs}, easing = MbMotion.Ease)) + slideInHorizontally"))
        assertTrue(source("core/designsystem/components/MbHeader.kt").contains("animationSpec = tween(${MbMotion.HeaderBandMs})"))
    }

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

    // A share worked out as 0 / 0 must not crash the screen that shows it
    @Test
    fun aNumberThatIsNotANumberShowsADash() {
        assertEquals("-", wholeNumberText(Double.NaN))
        assertEquals("-", wholeNumberText(Double.POSITIVE_INFINITY))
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

    // A page scroll that started on the chart picked a point and left its tooltip up
    @Test
    fun onlyASidewaysDragScrubsAndAnUpOrDownDragIsLeftToThePage() {
        assertEquals(ScrubMove.UNDECIDED, scrubMove(movedX = 3f, movedY = 4f, slop = 8f))
        assertEquals(ScrubMove.SIDEWAYS, scrubMove(movedX = -12f, movedY = 4f, slop = 8f))
        assertEquals(ScrubMove.UP_OR_DOWN, scrubMove(movedX = 4f, movedY = 12f, slop = 8f))
        // Past the slop both ways: the larger movement decides
        assertEquals(ScrubMove.UP_OR_DOWN, scrubMove(movedX = 10f, movedY = -20f, slop = 8f))
        assertEquals(ScrubMove.SIDEWAYS, scrubMove(movedX = 20f, movedY = 10f, slop = 8f))
    }
}
