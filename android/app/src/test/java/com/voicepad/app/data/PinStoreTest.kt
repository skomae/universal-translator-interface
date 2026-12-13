package com.voicepad.app.data

import com.voicepad.app.conversation.HistoryTranscript
import com.voicepad.app.conversation.PhrasePins
import com.voicepad.app.conversation.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PinStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun pin(original: String, translation: String?, at: Long = 1) =
        PhrasePin(original = original, language = "zh", translation = translation, target = "en", pinnedAt = at)

    @Test
    fun `pins survive a restart, newest first`() {
        val store = PinStore(tmp.root)
        store.pin(pin("你好", "Hello", at = 1))
        store.pin(pin("谢谢", "Thank you", at = 2))
        val reopened = PinStore(tmp.root)
        assertEquals(listOf("谢谢", "你好"), reopened.pins.value.map { it.original })
    }

    @Test
    fun `the same words are pinned once, whichever way round`() {
        val store = PinStore(tmp.root)
        store.pin(pin("你好", "Hello"))
        store.pin(PhrasePin(original = "hello", language = "en", translation = "你好", target = "zh"))
        assertEquals(1, store.pins.value.size)
    }

    @Test
    fun `toggle pins and unpins`() {
        val store = PinStore(tmp.root)
        assertTrue(store.toggle(pin("厕所在哪里？", "Where is the toilet?")))
        assertNotNull(store.find("厕所在哪里？", "Where is the toilet?"))
        assertFalse(store.toggle(pin("厕所在哪里？", "Where is the toilet?")))
        assertNull(store.find("厕所在哪里？", "Where is the toilet?"))
        assertTrue(PinStore(tmp.root).pins.value.isEmpty())
    }

    @Test
    fun `a corrupt file falls back to the backup`() {
        val store = PinStore(tmp.root)
        store.pin(pin("你好", "Hello", at = 1))
        store.pin(pin("谢谢", "Thank you", at = 2))
        File(tmp.root, "pins.json").writeText("{not json")
        assertEquals(listOf("你好"), PinStore(tmp.root).pins.value.map { it.original })
    }

    @Test
    fun `search matches either side and toneless pinyin`() {
        val p = pin("你好", "Hello").copy(romanization = "nǐ hǎo")
        assertTrue(p.matches("hello"))
        assertTrue(p.matches("你"))
        assertTrue(p.matches("nihao"))
        assertTrue(p.matches(""))
        assertFalse(p.matches("goodbye"))
    }

    @Test
    fun `a pin from history guesses languages from the script`() {
        val turn = HistoryTranscript.block("Speaker 1: 多少钱？\n→ How much is it?")!!
        val p = PhrasePins.fromHistory(turn, "note-1", 3) { _, _ -> "duō shǎo qián" }
        assertEquals("多少钱？", p.original)
        assertEquals("zh", p.language)
        assertEquals("How much is it?", p.translation)
        assertEquals("en", p.target)
        assertEquals("duō shǎo qián", p.romanization)
        assertEquals("note-1", p.noteId)
        assertEquals(3, p.turnIndex)
    }

    @Test
    fun `english said, chinese translation gets the pinyin`() {
        val turn = HistoryTranscript.block("English: I need a doctor\n→ 我需要医生")!!
        val p = PhrasePins.fromHistory(turn, null, null) { lang, text -> if (lang == "zh") "py:$text" else null }
        assertEquals("en", p.language)
        assertEquals("zh", p.target)
        assertEquals("py:我需要医生", p.romanization)
    }

    @Test
    fun `a pin from a live turn keeps its languages`() {
        val turn = Turn(id = 7, session = 1, speaker = null, language = "zh", text = "多少钱", target = "en", translation = "How much", romanization = "duō shǎo qián", start = 0, end = 1)
        val p = PhrasePins.fromTurn(turn, "n", 0) { _, _ -> null }
        assertEquals("zh", p.language)
        assertEquals("en", p.target)
        assertEquals("duō shǎo qián", p.romanization)
    }
}
