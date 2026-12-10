package com.voicepad.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BacklogTest {
    private val rate = 16_000
    private fun s(n: Int) = n * rate

    @Test
    fun `nothing waiting is not behind`() {
        assertEquals(0, Backlog.behindSeconds(s(60), oldestPendingStart = null, sampleRate = rate))
    }

    @Test
    fun `a whisper batch is not behind`() {
        // Whisper deliberately waits for fifteen seconds before it decodes.
        assertEquals(0, Backlog.behindSeconds(s(30), oldestPendingStart = s(15), sampleRate = rate))
    }

    @Test
    fun `a stalled recogniser reports how far behind it is`() {
        assertEquals(34, Backlog.behindSeconds(s(34), oldestPendingStart = 0, sampleRate = rate))
    }

    @Test
    fun `the notice starts at the threshold`() {
        assertEquals(Backlog.NOTICE_SECONDS, Backlog.behindSeconds(s(25), oldestPendingStart = s(25 - Backlog.NOTICE_SECONDS), sampleRate = rate))
    }

    @Test
    fun `an end before the utterance started is not behind`() {
        assertEquals(0, Backlog.behindSeconds(s(10), oldestPendingStart = s(20), sampleRate = rate))
    }

    @Test
    fun `no sample rate means nothing to report`() {
        assertEquals(0, Backlog.behindSeconds(s(60), oldestPendingStart = 0, sampleRate = 0))
    }

    @Test
    fun `the oldest of the waiting utterances is the one that counts`() {
        // Two channels: the older head decides, the newer one is irrelevant.
        assertEquals(s(10), Backlog.oldestWaiting(inFlightStart = null, pendingHeads = listOf(s(30), s(10), s(50))))
    }

    @Test
    fun `the utterance a call is stalled on stays the oldest waiting one`() {
        // #109's rule: the span leaves the pending queue before the model call,
        // so without the in-flight position the count would freeze at zero for
        // exactly the stall the notice exists to show.
        assertEquals(s(5), Backlog.oldestWaiting(inFlightStart = s(5), pendingHeads = listOf(s(40))))
        // ...and the age keeps rising while the call is stuck:
        val oldest = Backlog.oldestWaiting(inFlightStart = s(5), pendingHeads = emptyList())
        assertEquals(25, Backlog.behindSeconds(s(30), oldest, sampleRate = rate))
        assertEquals(45, Backlog.behindSeconds(s(50), oldest, sampleRate = rate))
    }

    @Test
    fun `nothing in flight and nothing pending means nothing waits`() {
        assertNull(Backlog.oldestWaiting(inFlightStart = null, pendingHeads = listOf(null, null)))
        assertNull(Backlog.oldestWaiting(inFlightStart = null, pendingHeads = emptyList()))
    }
}