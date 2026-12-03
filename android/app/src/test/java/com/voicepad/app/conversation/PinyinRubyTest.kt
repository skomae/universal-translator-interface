package com.voicepad.app.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinRubyTest {
    @Test fun oneSyllableOverEachCharacter() {
        val pieces = PinyinRuby.rows("你好世界", "nǐ hǎo shì jiè")
        assertEquals(listOf("nǐ", "hǎo", "shì", "jiè"), pieces.map { it.pinyin })
        assertEquals(listOf("你", "好", "世", "界"), pieces.map { it.text })
    }

    @Test fun latinAndPunctuationKeepTheirPlace() {
        val pieces = PinyinRuby.rows("我用 iPhone。", "wǒ yòng")
        assertEquals(listOf("wǒ", "yòng", null, null), pieces.map { it.pinyin })
        assertEquals("我用", pieces.take(2).joinToString("") { it.text })
        assertTrue(pieces.drop(2).joinToString("") { it.text }.contains("iPhone"))
    }

    @Test fun mismatchedSyllablesFallBackToPerCharacter() {
        val pieces = PinyinRuby.rows("你好", "nǐ hǎo ma", perCharacter = { "x" })
        // Three syllables for two characters: the sentence pinyin cannot be lined up.
        assertEquals(listOf("x", "x"), pieces.map { it.pinyin })
    }

    @Test fun withoutAnyPinyinItIsNotUsable() {
        val pieces = PinyinRuby.rows("你好", null)
        assertFalse(PinyinRuby.usable(pieces))
        assertEquals("你好", pieces.joinToString("") { it.text })
    }

    @Test fun textWithoutChineseIsOnePiece() {
        val pieces = PinyinRuby.rows("hello", "nǐ")
        assertEquals(1, pieces.size)
        assertEquals(null, pieces.first().pinyin)
    }

    @Test fun spacesSplitTheLine() {
        val pieces = PinyinRuby.rows("你 好", "nǐ hǎo")
        assertEquals(listOf("nǐ", "hǎo"), pieces.mapNotNull { it.pinyin })
        assertTrue(pieces.any { it.pinyin == null && it.text.isBlank() })
    }
}
