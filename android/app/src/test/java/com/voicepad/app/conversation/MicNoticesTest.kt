package com.voicepad.app.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which microphone line the screen shows, and that it never argues with itself. */
class MicNoticesTest {
    @Test
    fun `nothing is said while not listening`() {
        assertNull(MicNotices.of(listening = false, micBusy = false, micRestarted = false))
        assertNull(MicNotices.of(listening = false, micBusy = true, micRestarted = true))
    }

    @Test
    fun `a quiet listening room with a healthy microphone says nothing`() {
        assertNull(MicNotices.of(listening = true, micBusy = false, micRestarted = false))
    }

    @Test
    fun `another app having the microphone is said`() {
        assertEquals(MicNotice.BUSY, MicNotices.of(listening = true, micBusy = true, micRestarted = false))
    }

    @Test
    fun `a rebuilt stream is said`() {
        assertEquals(MicNotice.RESTARTED, MicNotices.of(listening = true, micBusy = false, micRestarted = true))
    }

    @Test
    fun `busy wins over restarted, since only the user can end it`() {
        assertEquals(MicNotice.BUSY, MicNotices.of(listening = true, micBusy = true, micRestarted = true))
    }
}
