package com.voicepad.app.conversation

import kotlinx.coroutines.runBlocking
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfusableLanguagesTest {
    @Test fun spanishAndPortugueseAreSiblings() {
        assertTrue(ConfusableLanguages.siblings("es", "pt"))
        assertTrue(ConfusableLanguages.siblings("pt", "es"))
    }

    @Test fun serbianCroatianAndBosnianAreSiblings() {
        assertTrue(ConfusableLanguages.siblings("sr", "hr"))
        assertTrue(ConfusableLanguages.siblings("hr", "bs"))
        assertTrue(ConfusableLanguages.siblings("sr", "bs"))
    }

    @Test fun germanAndFrenchAreNot() {
        assertFalse(ConfusableLanguages.siblings("de", "fr"))
        assertFalse(ConfusableLanguages.siblings("en", "es"))
    }

    @Test fun aLanguageIsNotItsOwnSibling() {
        assertFalse(ConfusableLanguages.siblings("es", "es"))
    }
}

class SwitchRecutTest {
    private val sr = 16_000

    private fun tone(seconds: Float) =
        FloatArray((seconds * sr).toInt()) { sin(2 * PI * 220 * it / sr).toFloat() * 0.3f }

    private fun silence(seconds: Float) = FloatArray((seconds * sr).toInt())

    private fun union() = tone(1f) + silence(0.35f) + tone(1f)

    private fun recut(hearings: MutableList<SwitchRecut.Hearing>) = SwitchRecut { _, _ ->
        hearings.firstOrNull()?.also { hearings.removeAt(0) }
    }

    private val join = (1.15f * 16_000).toInt()

    @Test fun aConfusableNeighbourKeepsTheLanguageItHeard() = runBlocking {
        val split = recut(
            mutableListOf(
                SwitchRecut.Hearing("hoje eu me chamo", "pt"),
                SwitchRecut.Hearing("introduce yourself", "en"),
            ),
        ).split(union(), join = join, previousLanguage = "es", newLanguage = "en", syllables = 8, newDurationSeconds = 1f)
        assertNotNull(split)
        assertEquals("pt", split!!.leftLanguage)
        assertEquals("en", split.rightLanguage)
    }

    @Test fun aDistantLanguageDoesNotOverrideWhatWasAsked() = runBlocking {
        val split = recut(
            mutableListOf(
                SwitchRecut.Hearing("bonjour", "fr"),
                SwitchRecut.Hearing("hello", "en"),
            ),
        ).split(union(), join = 1_150 * 16, previousLanguage = "de", newLanguage = "en", syllables = 2, newDurationSeconds = 1f)
        assertNotNull(split)
        assertEquals("de", split!!.leftLanguage)
    }

    @Test fun emptyHalvesAreRefused() = runBlocking {
        val split = recut(
            mutableListOf(SwitchRecut.Hearing("", "es"), SwitchRecut.Hearing("hola", "es")),
        ).split(union(), join = join, previousLanguage = "es", newLanguage = "es", syllables = 2, newDurationSeconds = 1f)
        assertEquals(null, split)
    }
}
