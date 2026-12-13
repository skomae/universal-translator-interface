package com.voicepad.app.conversation

import com.voicepad.app.transcription.CapabilityTier
import com.voicepad.app.transcription.EngineChoice

/**
 * The rules bump mode runs by, kept out of the controller so they can be
 * tested on their own: which speech model hears a two-phone pair, and how a
 * turn the other phone sent lands in this phone's transcript.
 */
object BumpEngine {
    /** Languages written in Chinese characters or kana/Hangul: the East-Asian models' corner of the world. */
    private val EAST_ASIAN = setOf("zh", "yue", "ja", "ko")

    fun eastAsian(language: String?): Boolean = language in EAST_ASIAN

    /**
     * The model to hear *this* wearer on, out of what's already on the phone —
     * never a download the user didn't ask for.
     *
     * Only one language matters: this phone transcribes its own microphone, and
     * the other phone's speech arrives as text with its own language tag. So an
     * East-Asian language of mine means the Auto Asian pipeline (SenseVoice, with
     * Parakeet for the English I mix in); everything else is Whisper turbo, which
     * hears the world. Null when neither is installed: the phone keeps the model
     * it has rather than stalling on a 560 MB download mid-conversation.
     */
    fun forMine(
        mine: String,
        installed: Set<EngineChoice>,
        tier: CapabilityTier = CapabilityTier.FULL,
    ): EngineChoice? {
        // Lite never runs the heavy models.
        if (tier == CapabilityTier.LITE) return EngineChoice.SENSE_VOICE
        if (eastAsian(mine)) {
            if (EngineChoice.AUTO_ASIAN in installed && EngineChoice.AUTO_ASIAN.understands(mine)) return EngineChoice.AUTO_ASIAN
            if (EngineChoice.SENSE_VOICE in installed && EngineChoice.SENSE_VOICE.understands(mine)) return EngineChoice.SENSE_VOICE
            return if (EngineChoice.WHISPER_TURBO in installed) EngineChoice.WHISPER_TURBO else null
        }
        return if (EngineChoice.WHISPER_TURBO in installed) EngineChoice.WHISPER_TURBO else null
    }
}

/** How a turn from the other phone becomes a turn on this one. */
object BumpTurns {
    /** Two turns this close together may be one utterance the sender cut at a pause. */
    const val MERGE_WINDOW_MS = 20_000L

    /**
     * Whether [spoken] needs translating for someone who reads [mine].
     * A language we don't know is treated as needing it: the translator will
     * say if it can't.
     */
    fun wantsTranslation(spoken: String?, mine: String): Boolean {
        val from = spoken?.takeIf { it.isNotBlank() } ?: return true
        if (from == mine) return false
        // Mandarin and Cantonese are written the same way: one isn't "translated" into the other.
        return setOf(from, mine) != setOf("zh", "yue")
    }

    /**
     * Whether [text] from the other phone continues [previous] rather than
     * starting something new: the sender's own pipeline cut one utterance in
     * two, or grew a turn it had already sent. One line on this screen should
     * stay one line.
     */
    fun continues(
        previous: Turn?,
        previousAtMs: Long,
        text: String,
        language: String,
        nowMs: Long,
        windowMs: Long = MERGE_WINDOW_MS,
    ): Boolean =
        previous != null &&
            previous.speaker?.source == SpeakerSource.PEER &&
            previous.language == language &&
            previous.text.isNotBlank() &&
            previousAtMs > 0L &&
            nowMs - previousAtMs in 0..windowMs &&
            text.length > previous.text.length &&
            text.startsWith(previous.text)
}
