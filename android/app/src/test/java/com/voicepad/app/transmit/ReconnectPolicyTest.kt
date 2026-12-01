package com.voicepad.app.transmit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectPolicyTest {

    @Test
    fun firstTryIsQuick() {
        assertEquals(1_000L, ReconnectPolicy.delayFor(0))
    }

    @Test
    fun delaysNeverShrink() {
        val delays = ReconnectPolicy.DELAYS_MS
        assertEquals(delays.sorted(), delays)
    }

    @Test
    fun givesUpAfterTheLastDelay() {
        assertNull(ReconnectPolicy.delayFor(ReconnectPolicy.DELAYS_MS.size))
    }

    @Test
    fun keepsTryingForAFewMinutes() {
        val total = ReconnectPolicy.DELAYS_MS.sum()
        assertTrue(total in 3 * 60_000L..10 * 60_000L)
    }
}
