package com.voicepad.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The subtitle feed's text sizing: English big, long lines shrunk to fit. */
class SubtitleTextScaleTest {
    @Test fun shortLinesAreFullSize() {
        assertEquals(1f, subtitleTextScale(0))
        assertEquals(1f, subtitleTextScale(140))
    }

    @Test fun longerLinesStepDown() {
        assertEquals(0.85f, subtitleTextScale(141))
        assertEquals(0.85f, subtitleTextScale(220))
        assertEquals(0.72f, subtitleTextScale(221))
    }
}
