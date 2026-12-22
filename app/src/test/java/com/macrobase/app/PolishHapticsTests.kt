package com.macrobase.app

import android.view.HapticFeedbackConstants
import android.view.View
import com.macrobase.app.core.designsystem.components.MbHaptics
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Polish phase 3: what the three new vibrations play, through the screen's view. */
@RunWith(RobolectricTestRunner::class)
class PolishHapticsTests {

    // On Android 14, the version every such test here runs on; what older phones play is checked
    // on the functions that choose it (PolishSharedPiecesTests)
    @Test
    @Config(sdk = [34])
    fun confirmRejectAndTickPlayTheSystemsOwnFeedback() {
        val view = View(RuntimeEnvironment.getApplication())
        val haptics = MbHaptics(view)

        haptics.confirm()
        assertEquals(HapticFeedbackConstants.CONFIRM, shadowOf(view).lastHapticFeedbackPerformed())

        haptics.reject()
        assertEquals(HapticFeedbackConstants.REJECT, shadowOf(view).lastHapticFeedbackPerformed())

        haptics.tick()
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, shadowOf(view).lastHapticFeedbackPerformed())
    }

}
