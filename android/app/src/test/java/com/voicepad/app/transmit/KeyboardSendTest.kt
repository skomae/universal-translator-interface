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
}
