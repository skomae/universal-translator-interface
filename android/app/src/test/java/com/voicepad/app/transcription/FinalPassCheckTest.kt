package com.voicepad.app.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FinalPassCheckTest {
    @Test
    fun countsEnglishWords() {
        assertEquals(0, FinalPassCheck.wordCount(""))
        assertEquals(5, FinalPassCheck.wordCount("Hello there, how are you?"))
        // Apostrophes, hyphens and decimals don't split a word.
        assertEquals(4, FinalPassCheck.wordCount("Don't e-mail version 3.5"))
    }

    @Test
    fun countsEachChineseCharacter() {
        assertEquals(4, FinalPassCheck.wordCount("我们走吧"))
        // Mixed Mandarin and English: 4 characters + 2 English words.
        assertEquals(6, FinalPassCheck.wordCount("我们用Google Docs吧。"))
        assertEquals(3, FinalPassCheck.wordCount("こんに"))
    }

    @Test
    fun trustsComparableLengths() {
        assertNull(FinalPassCheck.problem(liveWords = 10, finalWords = 10))
        assertNull(FinalPassCheck.problem(liveWords = 10, finalWords = 5))
        assertNull(FinalPassCheck.problem(liveWords = 10, finalWords = 22))
        // A short live note can grow a little (a word the live model missed).
        assertNull(FinalPassCheck.problem(liveWords = 1, finalWords = 4))
    }

    @Test
    fun rejectsEmptyShortOrRepeatingText() {
        assertNotNull(FinalPassCheck.problem(liveWords = 10, finalWords = 0))
        assertNotNull(FinalPassCheck.problem(liveWords = 10, finalWords = 4))
        assertNotNull(FinalPassCheck.problem(liveWords = 10, finalWords = 23))
    }

    @Test
    fun skipsSilentShortAndLongNotes() {
        assertEquals("nothing heard live", FinalPassCheck.skip(seconds = 10.0, liveWords = 0))
        assertEquals("too short", FinalPassCheck.skip(seconds = 1.5, liveWords = 2))
        assertEquals("long note", FinalPassCheck.skip(seconds = FinalPassCheck.MAX_SECONDS + 1, liveWords = 50))
        assertNull(FinalPassCheck.skip(seconds = 8.0, liveWords = 20))
    }
}
