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

    // Android 8 to 10 have no confirm or reject feedback
    @Test
    @Config(sdk = [28])
    fun anOlderPhonePlaysTheNearestFeedbackItHas() {
        val view = View(RuntimeEnvironment.getApplication())
        val haptics = MbHaptics(view)

        haptics.confirm()
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, shadowOf(view).lastHapticFeedbackPerformed())

        haptics.reject()
        assertEquals(HapticFeedbackConstants.LONG_PRESS, shadowOf(view).lastHapticFeedbackPerformed())
    }
}
