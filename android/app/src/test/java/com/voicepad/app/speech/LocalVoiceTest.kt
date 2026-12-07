package com.voicepad.app.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which on-device voice is chosen for a language. */
class LocalVoiceTest {

    /** Cantonese is written like Mandarin, so the same MeloTTS voice reads it. */
    @Test
    fun `Cantonese uses the Chinese voice`() {
        assertEquals(LocalVoice.MELO_ZH, LocalVoice.forLanguage("yue"))
        assertEquals(LocalVoice.MELO_ZH, LocalVoice.forLanguage("zh"))
    }

    @Test
    fun `English uses Kitten`() {
        assertEquals(LocalVoice.KITTEN_EN, LocalVoice.forLanguage("en"))
    }

    @Test
    fun `languages without a bundled voice fall back to the phone`() {
        assertNull(LocalVoice.forLanguage("ja"))
        assertNull(LocalVoice.forLanguage("fr"))
    }
}
