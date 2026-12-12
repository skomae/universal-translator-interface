package com.voicepad.app.bump

import kotlinx.coroutines.flow.Flow

/**
 * One WebSocket to the pairing relay.
 *
 * Behind an interface so the session's rules can be tested without a server:
 * tests drive a fake, and the real one is [OkHttpBumpLink].
 */
interface BumpLink {
    sealed interface Event {
        /** The socket is up and handshaked: messages can be sent. */
        data object Open : Event
        /** One text message from the relay. */
        data class Text(val text: String) : Event
        /** The socket is gone. [reason] is whatever the library or the relay said. */
        data class Closed(val reason: String? = null) : Event
    }

    /**
     * Opens [url] and reports what happens to it. The flow completes when the
     * socket closes; cancelling the collection closes the socket.
     */
    fun connect(url: String): Flow<Event>

    /** Sends one text message. False when the socket isn't there to send it. */
    fun send(text: String): Boolean

    /** Closes the socket now. Safe to call more than once. */
    fun close()
}
