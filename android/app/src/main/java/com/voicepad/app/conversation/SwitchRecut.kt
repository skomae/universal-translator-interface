package com.voicepad.app.conversation

/**
 * Cuts two clips that met at a language switch back into two phrases.
 *
 * One clip ends with the first words of the new language heard as the old one. Joining the
 * pair and listening again in halves puts each side back into its own language. The cut is
 * guessed from a couple of syllables at the new language's pace, then moved to the quietest
 * moment nearby — people usually pause when they change language.
 */
class SwitchRecut(
    private val transcribe: suspend (FloatArray, String?) -> String?,
) {
    data class Split(
        val leftText: String,
        val rightText: String,
        /** Samples into the union where the cut landed. */
        val cut: Int,
        /** True when the cut landed in an actual pause. */
        val quiet: Boolean,
    )

    /**
     * [union] is the two clips joined; [join] is where they met, in samples. [syllables] and
     * [newDurationSeconds] describe the second clip: its speaking pace sets how long the
     * absorbed words are.
     */
    suspend fun split(
        union: FloatArray,
        join: Int,
        previousLanguage: String,
        newLanguage: String,
        syllables: Int,
        newDurationSeconds: Float,
        sampleRate: Int = 16_000,
    ): Split? {
        if (union.size < sampleRate / 2 || join <= 0 || join >= union.size) return null
        val unionSeconds = union.size / sampleRate.toFloat()
        val pace = newDurationSeconds / syllables.coerceAtLeast(1)
        val absorbed = (pace * 4).coerceIn(0.3f, 1.4f)
        val estimate = ((join / sampleRate.toFloat()) - absorbed) / unionSeconds
        val cut = LanguageCut.find(union, estimate, sampleRate) ?: return null
        if (cut.index <= 0 || cut.index >= union.size) return null
        val left = transcribe(union.copyOfRange(0, cut.index), previousLanguage)?.trim().orEmpty()
        val right = transcribe(union.copyOfRange(cut.index, union.size), newLanguage)?.trim().orEmpty()
        if (left.isEmpty() || right.isEmpty()) return null
        if (!fits(left, previousLanguage) || !fits(right, newLanguage)) return null
        return Split(left, right, cut.index, cut.quiet)
    }

    /** The text is allowed to be script-less (numbers, names); a wrong script is not. */
    private fun fits(text: String, language: String): Boolean =
        ConversationDetect.byScript(text).let { it == null || it == language }
}
