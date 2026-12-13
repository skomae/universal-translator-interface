package com.voicepad.app.conversation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The restart rule, with no microphone and no phone: Android's AudioRecord can't run
 * on the JVM, so the decision lives in plain Kotlin and only the rebuild touches it.
 */
class MicWatchdogTest {
    private val gap = MicWatchdog.NO_AUDIO_RESTART_MS

    private fun restart(
        nowMs: Long,
        lastAdvanceMs: Long = 0L,
        listening: Boolean = true,
        running: Boolean = true,
        paused: Boolean = false,
    ) = MicWatchdog.shouldRestart(nowMs, lastAdvanceMs, listening, running, paused)

    @Test
    fun `audio under the limit is not a stall`() {
        assertFalse(MicWatchdog.stalled(0L, gap - 1))
        assertFalse(restart(gap - 1))
    }

    @Test
    fun `a full quiet interval is a stall and restarts capture`() {
        assertTrue(MicWatchdog.stalled(0L, gap))
        assertTrue(restart(gap))
        assertTrue(restart(gap * 3))
    }

    @Test
    fun `nothing restarts while not listening or not recording`() {
        assertFalse(restart(gap, listening = false))
        assertFalse(restart(gap, running = false))
    }

    @Test
    fun `a paused microphone is closed on purpose, not stalled`() {
        assertFalse(restart(gap, paused = true))
    }

    @Test
    fun `a clock that went backwards is not a stall`() {
        assertFalse(MicWatchdog.stalled(lastAdvanceMs = gap, nowMs = 0L))
    }
}
