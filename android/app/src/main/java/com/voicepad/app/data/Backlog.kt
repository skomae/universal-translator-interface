package com.voicepad.app.data

/**
 * How far behind the recogniser is, for the one number the UI needs to break a
 * silent failure.
 *
 * Audio is captured whether or not the model keeps up, and a note is saved before
 * a word is transcribed, so a slow model costs time rather than content. What it
 * does cost is trust: the preview simply stops growing, and nothing on screen says
 * whether the pause is a quiet room or a model that is twenty seconds behind. That
 * is the failure the app is built to refuse — "I thought it was translating".
 *
 * The measure is the age of the oldest finished utterance still waiting for a model
 * call: audio that is captured, has speech in it, and has no text yet. Anything
 * below [NOTICE_SECONDS] is noise, not backlog — Whisper deliberately batches up to
 * fifteen seconds before it decodes, and the app must not call that "behind".
 *
 * The age must keep counting while a model call stalls: the utterance being
 * transcribed stays the oldest waiting one until its call returns, so the notice
 * rises for exactly as long as the model is stuck instead of freezing at zero.
 */
object Backlog {
    /** Waiting time that means the model is not keeping up, in seconds. */
    const val NOTICE_SECONDS = 20

    /**
     * Seconds of finished speech waiting for a model call, or 0 while the
     * recogniser is keeping up. [oldestPendingStart] is the position (in samples)
     * where the oldest waiting utterance begins, or null when nothing waits.
     */
    fun behindSeconds(audioEnd: Int, oldestPendingStart: Int?, sampleRate: Int): Int {
        if (oldestPendingStart == null || sampleRate <= 0) return 0
        val waiting = audioEnd - oldestPendingStart
        if (waiting <= 0) return 0
        val seconds = waiting / sampleRate
        return if (seconds < NOTICE_SECONDS) 0 else seconds
    }

    /**
     * The oldest position still waiting for a model call: the utterance a call
     * is stalled on — it leaves the pending queue before the call and only
     * comes back when the call returns, so without it the count would freeze
     * at zero for exactly the stall it exists to show — or the head of any
     * channel's pending queue, whichever is older. Null when nothing waits.
     */
    fun oldestWaiting(inFlightStart: Int?, pendingHeads: List<Int?>): Int? =
        (listOfNotNull(inFlightStart) + pendingHeads.filterNotNull()).minOrNull()
}