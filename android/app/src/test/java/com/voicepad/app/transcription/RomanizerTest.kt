package com.voicepad.app.transcription

import com.ibm.icu.text.Transliterator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Inline pinyin for the floating widget: the reading after each Chinese
 * character, with whole words from PINYIN_WORDS read as one unit. ICU4J
 * runs the same transforms Android's built-in ICU does.
 */
class RomanizerTest {
    private val romanizer = Romanizer { id, text -> Transliterator.getInstance(id).transliterate(text) }

    @Test
    fun `inline pinyin puts the reading after each character, words grouped`() {
        assertEquals("汉hàn语yǔ是shì", romanizer.pinyinInline("汉语是"))
        // 银行 is one PINYIN_WORDS entry: the reading covers the whole word.
        assertEquals("去qù银行yín háng", romanizer.pinyinInline("去银行"))
    }

    @Test
    fun `inline pinyin keeps punctuation and spacing of the original`() {
        assertEquals("你nǐ好hǎo，世shì界jiè", romanizer.pinyinInline("你好，世界"))
        assertEquals("你nǐ好hǎo。", romanizer.pinyinInline("你好。"))
    }

    @Test
    fun `inline pinyin is null without Chinese to annotate`() {
        assertNull(romanizer.pinyinInline("Hello world"))
        assertNull(romanizer.pinyinInline("こんにちは"))
        assertNull(romanizer.pinyinInline(""))
        assertNull(romanizer.pinyinInline("   "))
    }
}