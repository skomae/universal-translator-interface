package com.voicepad.app.conversation

/**
 * What the screen should say about the microphone right now, if anything.
 *
 * Two different things can make a listening session go quiet, and they are not
 * the same news: something else has the microphone (only the user can end that),
 * or capture stalled and was rebuilt (it should come back on its own). The words
 * are string resources; which one wins is decided here, so it can be tested
 * without a phone.
 */
enum class MicNotice {
    /** Another app has the microphone — a call, a recorder, the system mute. */
    BUSY,

    /** Capture had stalled and was rebuilt; audio has not come back yet. */
    RESTARTED,
}

object MicNotices {
    /**
     * The one line to show. Busy wins over restarted: it is why audio is still not
     * arriving after the rebuild, and only the user can do something about it.
     * Nothing is said while not listening — a paused room is not a problem.
     */
    fun of(listening: Boolean, micBusy: Boolean, micRestarted: Boolean): MicNotice? = when {
        !listening -> null
        micBusy -> MicNotice.BUSY
        micRestarted -> MicNotice.RESTARTED
        else -> null
    }
}
