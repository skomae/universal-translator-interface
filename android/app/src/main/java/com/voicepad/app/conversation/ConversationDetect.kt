package com.voicepad.app.conversation

import com.voicepad.app.transcription.LanguageTags

/**
 * Picks the language an utterance was spoken in when the conversation has no
 * fixed pair (Universal mode): any language is allowed, and everything ends
 * up translated into English.
 *
 * Detection on a few spoken words is unreliable, so the writing system
 * settles what it can first, then the speech model's own tag, then the text
 * detector's best guess, then the language the other person is expected to
 * speak. Pure Kotlin so it can be unit-tested.
 */
object ConversationDetect {
    private const val DEFAULT = "en"

    /**
     * The spoken language of [text].
     *
     * @param modelLanguage what the speech model reported, if anything ("fr", "<|ja|>")
     * @param candidates the text detector's guesses with confidence, e.g. ("es", 0.8)
     * @param expected the language to assume when nothing else points anywhere (theirLanguage)
     */
    fun language(
        modelLanguage: String?,
        candidates: List<Pair<String, Float>>,
        text: String,
        expected: String?,
    ): String {
        // 1. The writing system: kana, Hangul, Han, Cyrillic… can't be anything else.
        byScript(text)?.let { return it }

        // 2. What the speech model heard it as.
        LanguageTags.fromModel(modelLanguage)?.let { return it }

        // 3. The text detector's most confident guess.
        candidates
            .mapNotNull { (code, confidence) ->
                LanguageTags.fromModel(code.substringBefore('-'))?.let { it to confidence }
            }
            .maxByOrNull { it.second }
            ?.let { return it.first }

        // 4. What the other person is expected to speak, else English.
        return expected?.let { LanguageTags.fromModel(it) } ?: DEFAULT
    }

    /** The language the letters of [text] must be, or null for Latin/unknown scripts. */
    fun byScript(text: String): String? {
        var han = false
        var kana = false
        var hangul = false
        var cyrillic = false
        var greek = false
        var arabic = false
        var hebrew = false
        var thai = false
        var devanagari = false
        for (ch in text) {
            if (!ch.isLetter()) continue
            when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.HAN -> han = true
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> kana = true
                Character.UnicodeScript.HANGUL -> hangul = true
                Character.UnicodeScript.CYRILLIC -> cyrillic = true
                Character.UnicodeScript.GREEK -> greek = true
                Character.UnicodeScript.ARABIC -> arabic = true
                Character.UnicodeScript.HEBREW -> hebrew = true
                Character.UnicodeScript.THAI -> thai = true
                Character.UnicodeScript.DEVANAGARI -> devanagari = true
                else -> {}
            }
        }
        return when {
            // Kana wins over Han: Japanese writes Chinese characters with them.
            kana -> "ja"
            hangul -> "ko"
            // Chinese characters without kana are Chinese (text detectors often say Japanese).
            han -> "zh"
            cyrillic -> "ru"
            greek -> "el"
            arabic -> "ar"
            hebrew -> "he"
            thai -> "th"
            devanagari -> "hi"
            else -> null
        }
    }
}

/** The Universal rule, in one place: the target is always English, and English needs no translation. */
object UniversalPipeline {
    const val TARGET = "en"

    /** Whether speech in [language] has to be translated (English is already the reader's language). */
    fun needsTranslation(language: String?): Boolean = !LanguageTags.isEnglish(language)

    /** What [language] is translated into. */
    @Suppress("UNUSED_PARAMETER")
    fun target(language: String): String = TARGET
}
