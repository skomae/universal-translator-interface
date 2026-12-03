package com.voicepad.app.conversation

/**
 * Pinyin lined up above each Chinese character.
 *
 * A pinyin line under a sentence can only be matched to the characters by counting, which
 * is exactly what a learner cannot do yet. One syllable over its own character ties the
 * sound to the shape, which is the point of the line.
 *
 * The sentence's pinyin arrives as syllables separated by spaces, one per Chinese character,
 * so the first syllable belongs to the first character and so on. Latin words, digits and
 * punctuation keep their place without a syllable above them.
 */
object PinyinRuby {
    /** One column: the characters to show, and what to show above them (null for none). */
    data class Piece(val text: String, val pinyin: String?)

    /**
     * Splits [text] and [pinyin] into columns. When the syllable count doesn't match the
     * character count, [perCharacter] is asked for a reading of each character instead, and
     * the result is only usable if some readings come back.
     */
    fun rows(
        text: String,
        pinyin: String?,
        perCharacter: (String) -> String? = { null },
    ): List<Piece> {
        val syllables = (pinyin ?: "")
            .split(Regex("\\s+"))
            .map { it.trim().trim(',', '.', '!', '?', ';', ':', '。', '，', '！', '？', '、') }
            .filter { syllable -> syllable.any { it.isLetter() } }
        val characters = text.codePoints().toArray().map { String(Character.toChars(it)) }
        val chinese = characters.count { isChinese(it) }
        if (chinese == 0) return listOf(Piece(text, null))
        val aligned = syllables.size == chinese
        val pieces = mutableListOf<Piece>()
        var index = 0
        val run = StringBuilder()
        fun flush() {
            if (run.isNotEmpty()) {
                pieces += Piece(run.toString(), null)
                run.clear()
            }
        }
        for (character in characters) {
            if (isChinese(character)) {
                flush()
                pieces += Piece(character, if (aligned) syllables[index] else perCharacter(character))
                index++
            } else {
                run.append(character)
                if (character.firstOrNull()?.isWhitespace() == true) flush()
            }
        }
        flush()
        return pieces
    }

    /** Whether [pieces] carries at least one syllable, so ruby is worth drawing. */
    fun usable(pieces: List<Piece>): Boolean = pieces.any { it.pinyin != null }

    private fun isChinese(character: String): Boolean {
        val code = character.codePointAt(0)
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF
    }
}
