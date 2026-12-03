package com.voicepad.app.conversation

/**
 * A saved conversation, read back: the note's transcript is blocks of
 * "label: original" separated by blank lines, each optionally followed by a
 * line starting with "→" carrying the translation.
 *
 * The label says who spoke ("Speaker 1", a microphone, or the language's name);
 * it is stripped here, because the reader already knows whose conversation it is.
 */
object HistoryTranscript {
    private val BLOCK_BREAK = Regex("\\n\\s*\\n")
    private const val ARROW = "→"

    /** Labels the app writes in front of a turn, besides a language name. */
    private val SPEAKER_LABEL = Regex("""^(?:Speaker|Mic)\s*\d+\s*:\s*""", RegexOption.IGNORE_CASE)

    /**
     * Language-name labels ("English: …", "中文: …"), which the app writes when
     * voices aren't told apart. Built from the same names the picker shows.
     */
    private val LANGUAGE_LABELS: Set<String> by lazy {
        (LanguageNames.COMMON + listOf("en", "zh", "yue")).flatMap {
            listOf(LanguageNames.english(it), LanguageNames.native(it))
        }.toSet()
    }

    /** One turn, with the English side picked out for the reader. */
    data class HistoryTurn(
        /** What was said, in the language it was spoken. */
        val original: String,
        /** The translation, when the app managed to make one. */
        val translation: String?,
        /** The English side: the translation when it's English, else the original. */
        val english: String,
        /** The language that isn't English, when both sides exist. */
        val other: String?,
    )

    /** Reads [transcript] into turns; blank blocks are ignored. */
    fun pairs(transcript: String): List<HistoryTurn> = transcript.split(BLOCK_BREAK).mapNotNull(::block)

    /** Reads one block: "label: original", optionally followed by "→ translation". */
    fun block(block: String): HistoryTurn? {
        val spoken = mutableListOf<String>()
        val translated = mutableListOf<String>()
        var inTranslation = false
        for (raw in block.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith(ARROW)) {
                inTranslation = true
                line.removePrefix(ARROW).trim().takeIf { it.isNotEmpty() }?.let { translated += it }
            } else if (inTranslation) {
                // A long translation can wrap onto further lines.
                translated += line
            } else {
                spoken += line
            }
        }
        val first = spoken.firstOrNull()?.let(::stripLabel)?.trim()
        val original = (if (first.isNullOrEmpty()) spoken.drop(1) else listOf(first) + spoken.drop(1))
            .joinToString(" ")
            .trim()
        val translation = translated.joinToString(" ").trim().ifEmpty { null }
        // An empty block says nothing; a block with only a translation (which the
        // app never writes) is read as its own original.
        if (original.isEmpty()) return translation?.let { orient(it, null) }
        return orient(original, translation)
    }

    /** Removes the speaker label from the first line of a block. */
    fun stripLabel(line: String): String {
        SPEAKER_LABEL.find(line)?.let { return line.substring(it.range.last + 1) }
        val colon = line.indexOf(": ")
        if (colon in 1..20 && line.substring(0, colon).trim() in LANGUAGE_LABELS) {
            return line.substring(colon + 2)
        }
        return line
    }

    /** Most of [text]'s letters are Latin ones. */
    fun mostlyLatin(text: String): Boolean {
        val letters = text.filter(Char::isLetter)
        if (letters.isEmpty()) return false
        val latin = letters.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }
        return latin * 2 > letters.length
    }

    /**
     * Decides which side is English: the translation when it is Latin and the
     * original isn't, the original when it is Latin and the translation isn't;
     * when both (or neither) look Latin, the translation, since this fork
     * translates into English.
     */
    private fun orient(original: String, translation: String?): HistoryTurn {
        if (translation == null) return HistoryTurn(original, null, original, null)
        val originalLatin = mostlyLatin(original)
        val translationLatin = mostlyLatin(translation)
        return when {
            originalLatin && !translationLatin -> HistoryTurn(original, translation, original, translation)
            else -> HistoryTurn(original, translation, translation, original)
        }
    }
}
