package com.voicepad.app.conversation

import com.voicepad.app.data.PhrasePin
import com.voicepad.app.transcription.LanguageTags

/** Turns what's on screen (a live turn, or a turn read back from history) into a [PhrasePin]. */
object PhrasePins {
    /** A turn from the live conversation. */
    fun fromTurn(turn: Turn, noteId: String?, turnIndex: Int?, romanize: (String, String) -> String? = ::defaultRomanize): PhrasePin {
        val translation = turn.translation?.takeIf { it.isNotBlank() }
        return PhrasePin(
            noteId = noteId,
            turnIndex = turnIndex,
            original = turn.text.trim(),
            language = turn.language,
            translation = translation?.trim(),
            target = translation?.let { turn.target },
            romanization = turn.romanization?.takeIf { it.isNotBlank() }
                ?: romanization(turn.language, turn.text, turn.target, translation, romanize),
        )
    }

    /** A turn read back from a saved conversation, where the languages have to be guessed from the script. */
    fun fromHistory(
        turn: HistoryTranscript.HistoryTurn,
        noteId: String?,
        turnIndex: Int?,
        romanize: (String, String) -> String? = ::defaultRomanize,
    ): PhrasePin {
        val language = guessLanguage(turn.original)
        val translation = turn.translation?.takeIf { it.isNotBlank() }
        val target = translation?.let(::guessLanguage)
        return PhrasePin(
            noteId = noteId,
            turnIndex = turnIndex,
            original = turn.original.trim(),
            language = language,
            translation = translation?.trim(),
            target = target,
            romanization = romanization(language, turn.original, target, translation, romanize),
        )
    }

    /** "zh" for Chinese characters, "en" for mostly Latin letters, else "und" (unknown). */
    fun guessLanguage(text: String): String = when {
        LanguageTags.containsKana(text) -> "ja"
        LanguageTags.containsHan(text) -> "zh"
        HistoryTranscript.mostlyLatin(text) -> "en"
        else -> "und"
    }

    /** Pinyin for whichever side is Chinese (the original first). */
    private fun romanization(
        language: String,
        original: String,
        target: String?,
        translation: String?,
        romanize: (String, String) -> String?,
    ): String? {
        if (language != "en" && LanguageTags.hasNonLatinLetters(original)) {
            romanize(language, original)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        if (target != null && translation != null && target != "en" && LanguageTags.hasNonLatinLetters(translation)) {
            return romanize(target, translation)?.takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun defaultRomanize(language: String, text: String): String? =
        com.voicepad.app.transcription.DeviceRomanizer.romanizer.romanize(language, text)
}
