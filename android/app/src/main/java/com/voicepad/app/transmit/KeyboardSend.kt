package com.voicepad.app.transmit

/**
 * What a keyboard-mode send types on the connected computer: the raw words the
 * user dictated ([TRANSCRIBED]) or the model's rewrite of them ([TRANSFORMED]).
 */
enum class KeyboardSend(val label: String, val iconName: String) {
    /** The transcription as dictated, untouched. */
    TRANSCRIBED("Transcription", "Description"),

    /** The model's cleaned-up version (falls back to the transcription). */
    TRANSFORMED("Transformed", "AutoAwesome"),
    ;

    companion object {
        /** The default choice: prefer the model's version. */
        val DEFAULT = TRANSFORMED
    }
}

/**
 * A keyboard-mode send waiting for the user to pick a version (or for the timer
 * to run out). [prompt] is non-null when a rewrite may be wanted, in which case
 * the rewrite of [original] is computed and shown next to it.
 */
data class PendingKeyboardSend(
    val original: String,
    val noteId: String?,
    val prompt: String?,
)

/** The keyboard-send interstitial's countdown, in seconds. */
object KeyboardSendTimer {
    /** The quick choices offered in the drag-up menu. */
    val PRESETS = listOf(2, 3, 5, 10)

    /** How long to wait before the toggle's current choice is sent. */
    val DEFAULT = 3

    /** Seconds the user may type for a custom timer. */
    val RANGE = 1..30
}
