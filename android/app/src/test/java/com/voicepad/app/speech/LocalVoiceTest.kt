package com.voicepad.app.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which on-device voice speaks which language. */
class LocalVoiceTest {

    /** Cantonese is written like Mandarin, so the same MeloTTS voice reads it. */
    @Test
    fun `Cantonese uses the Chinese voice`() {
        assertEquals(LocalVoice.MELO_ZH, LocalVoice.spokenFor("yue") { false })
        assertEquals(LocalVoice.MELO_ZH, LocalVoice.spokenFor("zh") { false })
    }

    /** MeloTTS is bundled for English too; the Kitten download is an upgrade. */
    @Test
    fun `English speaks with MeloTTS unless Kitten is installed`() {
        assertEquals(LocalVoice.MELO_ZH, LocalVoice.spokenFor("en") { false })
        assertEquals(LocalVoice.KITTEN_EN, LocalVoice.spokenFor("en") { it == LocalVoice.KITTEN_EN })
    }

    /** Kitten is the only voice that is download-only, never bundled. */
    @Test
    fun `only Kitten is optional`() {
        assertEquals(listOf(LocalVoice.KITTEN_EN), LocalVoice.entries.filterNot { it.bundled })
    }

    @Test
    fun `languages without a bundled voice fall back to the phone`() {
        assertNull(LocalVoice.spokenFor("ja") { false })
        assertNull(LocalVoice.spokenFor("fr") { false })
    }
}
