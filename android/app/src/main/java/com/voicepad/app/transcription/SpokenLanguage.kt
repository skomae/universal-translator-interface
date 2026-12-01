package com.voicepad.app.transcription

/**
 * The language being spoken, pinned instead of guessed.
 *
 * Auto is what VoicePad has always done: the model labels each utterance and the
 * "Asian + English" model routes between SenseVoice and Parakeet. Pinning a
 * language turns that off — every utterance goes to the model that knows it, in
 * that language — which is what you want when a word like "OK" or a name would
 * otherwise flip the sentence to English (or when a quiet room makes the model
 * guess Japanese for Mandarin).
 *
 * Only the sherpa-onnx models that accept a language take part: SenseVoice takes
 * all six, Whisper takes any of them, and Parakeet has no language setting at all
 * (v2 is English-only; v3 simply detects the European language itself).
 */
enum class SpokenLanguage(
    val label: String,
    /** ISO tag used in the app ("zh", "yue", …); null for Auto. */
    val code: String?,
    /** What SenseVoice's `language` field expects. */
    val senseVoice: String,
) {
    AUTO("Auto", null, "auto"),
    ENGLISH("English", "en", "en"),
    MANDARIN("中文", "zh", "zh"),
    CANTONESE("粵語", "yue", "yue"),
    JAPANESE("日本語", "ja", "ja"),
    KOREAN("한국어", "ko", "ko"),
    ;

    val pinned: Boolean get() = code != null
}
