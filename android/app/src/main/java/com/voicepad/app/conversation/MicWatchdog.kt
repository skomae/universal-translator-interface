package com.voicepad.app.conversation

/**
 * When the microphone's stream has stalled and only a new `AudioRecord` brings it
 * back.
 *
 * Android keeps an `AudioRecord`'s state at RECORDING while delivering nothing —
 * a known failure after a call, a device change or a long session — so the state
 * can't be trusted and the only honest signal is that no audio has arrived for a
 * while. The recorder rebuilds the stream; this object decides when, without a
 * phone, so the rule is testable.
 */
object MicWatchdog {
    /** No new audio for this long while listening means capture has stalled. */
    const val NO_AUDIO_RESTART_MS = 15_000L

    /** No audio has arrived for [minGapMs] (a clock that went backwards reads as no stall). */
    fun stalled(lastAdvanceMs: Long, nowMs: Long, minGapMs: Long = NO_AUDIO_RESTART_MS): Boolean =
        nowMs - lastAdvanceMs >= minGapMs

    /**
     * Whether the open stream should be rebuilt now.
     *
     * Deliberately not held back by another app having the microphone: a stream that
     * was silenced still delivers samples (so this never fires for it), while a
     * microphone that vanished — a headset unplugged mid-sentence, a USB interface
     * pulled — is exactly what a new `AudioRecord` fixes. The app says so on screen
     * either way.
     */
    fun shouldRestart(
        nowMs: Long,
        lastAdvanceMs: Long,
        listening: Boolean,
        running: Boolean,
        paused: Boolean,
    ): Boolean = listening && running && !paused && stalled(lastAdvanceMs, nowMs)
}
