package com.voicepad.app.transmit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSendTest {

    @Test
    fun defaultIsTransformed() {
        assertEquals(KeyboardSend.TRANSFORMED, KeyboardSend.DEFAULT)
    }

    @Test
    fun labelsDistinguishTheTwoVersions() {
        assertEquals("Transcription", KeyboardSend.TRANSCRIBED.label)
        assertEquals("Transformed", KeyboardSend.TRANSFORMED.label)
    }

    @Test
    fun timerPresetsAreSortedAndReasonable() {
        assertEquals(listOf(2, 3, 5, 10), KeyboardSendTimer.PRESETS)
        assertEquals(KeyboardSendTimer.PRESETS.sorted(), KeyboardSendTimer.PRESETS)
    }

    @Test
    fun defaultTimerIsOneOfThePresets() {
        assertTrue(KeyboardSendTimer.DEFAULT in KeyboardSendTimer.PRESETS)
        assertEquals(3, KeyboardSendTimer.DEFAULT)
    }

    @Test
    fun timerRangeAllowsOneToThirtySeconds() {
        assertEquals(1, KeyboardSendTimer.RANGE.first)
        assertEquals(30, KeyboardSendTimer.RANGE.last)
    }

    @Test
    fun transformedSendsTheRewrite() {
        assertEquals("Rewritten.", KeyboardSend.textToSend(KeyboardSend.TRANSFORMED, "um rewritten", "Rewritten."))
    }

    @Test
    fun transcribedAlwaysSendsTheOriginal() {
        assertEquals("um rewritten", KeyboardSend.textToSend(KeyboardSend.TRANSCRIBED, "um rewritten", "Rewritten."))
    }

    @Test
    fun transformedFallsBackOnlyWithoutARewrite() {
        assertEquals("um rewritten", KeyboardSend.textToSend(KeyboardSend.TRANSFORMED, "um rewritten", null))
    }
}
