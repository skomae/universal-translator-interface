package com.voicepad.app.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTranscriptTest {
    @Test
    fun `blocks become pairs with their translations`() {
        val transcript = """
            Speaker 1: Hello there.
            → 你好。
            
            Speaker 2: 今天怎么样？
            → How is today?
        """.trimIndent()

        val pairs = HistoryTranscript.pairs(transcript)

        assertEquals(2, pairs.size)
        assertEquals("Hello there.", pairs[0].original)
        assertEquals("你好。", pairs[0].translation)
        assertEquals("Hello there.", pairs[0].english)
        assertEquals("你好。", pairs[0].other)
        // Spoken Chinese, translated English: English is the translation.
        assertEquals("How is today?", pairs[1].english)
        assertEquals("今天怎么样？", pairs[1].other)
    }

    @Test
    fun `a turn never translated has no other language`() {
        val pairs = HistoryTranscript.pairs("Speaker 1: 我还 tell。")

        assertEquals(1, pairs.size)
        assertEquals("我还 tell。", pairs[0].original)
        assertNull(pairs[0].translation)
        assertEquals("我还 tell。", pairs[0].english)
        assertNull(pairs[0].other)
    }

    @Test
    fun `speaker and microphone labels are stripped`() {
        assertEquals("And all of a sudden you don't exist.", HistoryTranscript.pairs("Speaker 1: And all of a sudden you don't exist.")[0].english)
        assertEquals("hello", HistoryTranscript.stripLabel("Mic 2: hello"))
        // A language name as the label (voices not told apart).
        assertEquals("你好", HistoryTranscript.stripLabel("Mandarin Chinese: 你好"))
        assertEquals("你好", HistoryTranscript.stripLabel("中文: 你好"))
        // A colon inside the words is not a label.
        assertEquals("It's 12: 30 already", HistoryTranscript.stripLabel("It's 12: 30 already"))
    }

    @Test
    fun `multi-line text joins onto one turn`() {
        val transcript = """
            Speaker 1: This is the first line
            and this continues it.
            → 这是第一行
            这继续下去。
        """.trimIndent()

        val pairs = HistoryTranscript.pairs(transcript)

        assertEquals(1, pairs.size)
        assertEquals("This is the first line and this continues it.", pairs[0].english)
        assertEquals("这是第一行 这继续下去。", pairs[0].other)
    }

    @Test
    fun `english spoken and translated keeps the original as the english side`() {
        val pair = HistoryTranscript.pairs("Speaker 1: Good morning.\n→ 早上好。").single()

        assertEquals("Good morning.", pair.english)
        assertEquals("早上好。", pair.other)
    }

    @Test
    fun `when both sides are latin the translation is english`() {
        val pair = HistoryTranscript.pairs("Speaker 1: Buenas días.\n→ Good morning.").single()

        assertEquals("Good morning.", pair.english)
        assertEquals("Buenas días.", pair.other)
    }

    @Test
    fun `when neither side is latin the translation is still the english side`() {
        val pair = HistoryTranscript.pairs("Speaker 1: 你好。\n→ こんにちは。").single()

        assertEquals("こんにちは。", pair.english)
        assertEquals("你好。", pair.other)
    }

    @Test
    fun `mostly latin counts letters only`() {
        assertTrue(HistoryTranscript.mostlyLatin("Hi, café — 12:30"))
        assertFalse(HistoryTranscript.mostlyLatin("你好，世界"))
        assertFalse(HistoryTranscript.mostlyLatin("12:30"))
        assertTrue(HistoryTranscript.mostlyLatin("咖啡 is fine"))
    }

    @Test
    fun `blank transcript and empty blocks are ignored`() {
        assertEquals(0, HistoryTranscript.pairs("").size)
        assertEquals(0, HistoryTranscript.pairs("\n \n\n").size)
        assertEquals(1, HistoryTranscript.pairs("\n\nSpeaker 1: hi\n\n\n").size)
    }
}
