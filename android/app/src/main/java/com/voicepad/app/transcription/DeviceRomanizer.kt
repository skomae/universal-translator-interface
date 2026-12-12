package com.voicepad.app.transcription

import android.annotation.SuppressLint
import android.icu.text.Transliterator

/**
 * The [Romanizer] backed by Android's built-in ICU. Shared by translation, the
 * notes list's pinyin line and the word breakdown.
 *
 * Transliterator is only public API from Android 10, but the class is already
 * there on Android 8 (checked on a Galaxy S7). So it is tried on every version,
 * and a phone that hides or lacks it gets no romanisation.
 */
@SuppressLint("NewApi")
object DeviceRomanizer {
    private val cache = HashMap<String, Transliterator?>()

    /** ICU transform [id] applied to [text], or null when unavailable. */
    @Synchronized
    fun transliterate(id: String, text: String): String? {
        val t = cache.getOrPut(id) { runCatching { Transliterator.getInstance(id) }.getOrNull() } ?: return null
        return runCatching { t.transliterate(text) }.getOrNull()
    }

    val romanizer = Romanizer(::transliterate)

    /** Pinyin for [text] if it reads as Mandarin (Chinese characters, no Japanese kana), else null. */
    fun mandarinPinyin(text: String, language: String? = null): String? =
        romanizer.mandarinPinyin(text, language)

    /** The most common reading of one character, with tone marks ("le" for 了). */
    fun usualReading(char: String): String? = transliterate("Han-Latin", char)?.trim()?.takeIf { it.isNotEmpty() }

    /** The text with inline pinyin for its Chinese characters — "汉hàn" — or null when there is nothing to annotate. */
    fun inlinePinyin(text: String?): String? = text?.takeIf { it.isNotBlank() }?.let { romanizer.pinyinInline(it) }
}
