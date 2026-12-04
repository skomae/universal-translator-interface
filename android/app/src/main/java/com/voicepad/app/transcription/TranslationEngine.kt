package com.voicepad.app.transcription

/** Which engine turns text into another language. */
enum class TranslationEngine {
    /** Chinese ↔ English prefers ML Kit and falls back to the offline Bergamot engine; everything else is ML Kit. */
    AUTO,

    /** Google ML Kit only. */
    MLKIT,

    /** Bergamot (fully offline, Chinese ↔ English only); every other pair still uses ML Kit. */
    BERGAMOT,
}
