package com.voicepad.app.bump

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * One bump session: two phones knocked together, one relay, one conversation.
 *
 * Pairing is physical and needs no code. This phone joins the relay's wait
 * pool, the user bumps the two phones together, the phone reports the jolt,
 * and the relay answers `paired` — on the same socket, which from then on
 * carries the conversation. Nothing here pairs by itself: the socket is opened
 * because the user pressed Start, and no timer moves the session to another
 * state.
 *
 * Every change of state is one of: the user started, cancelled, stopped, or
 * asked to try again. A link that drops stays dropped, on screen, until it's
 * pressed.
 *
 * Pure Kotlin behind [BumpLink], so the machine can be tested against a fake.
 */
class BumpSession(
    private val scope: CoroutineScope,
    private val openLink: () -> BumpLink,
    /** This phone's name in the other phone's UI: the model, or "Phone". */
    private val name: String,
    /** Where the relay is, read at each attempt so a debug build can be pointed elsewhere. */
    private val server: () -> String = { BumpProtocol.DEFAULT_SERVER },
) {
    enum class Phase {
        /** No session. */
        IDLE,
        /** Dialling the relay. */
        CONNECTING,
        /** In the wait pool: bump the phones together. */
        WAITING,
        /** The relay matched two bumping phones: the conversation is on. */
        PAIRED,
        /** The other phone went away (or the socket did). Try again, or stop. */
        PEER_LEFT,
        /** The user stopped, or cancelled before anything was paired. */
        CLOSED,
        /** The relay refused, or couldn't be reached. */
        FAILED,
    }

    data class State(
        val phase: Phase = Phase.IDLE,
        /** The relay's token for the paired conversation, for logs; nothing is typed by hand. */
        val room: String? = null,
        /** `host` or `guest`, as the relay decided; only used to word the screen. */
        val role: String? = null,
        /** The wearer's own language: what the other phone's turns are translated into here. */
        val myLanguage: String = "en",
        val peerName: String? = null,
        /** The other phone's declared language, once its hello arrives. */
        val peerLanguage: String? = null,
        /** Jolts this phone has reported while waiting, so the screen can show it felt the bump. */
        val bumpsSent: Int = 0,
        /** Why the last attempt failed, when it did. */
        val error: String? = null,
    ) {
        /** A session the user is in, whether or not the other phone is there yet. */
        val running: Boolean get() = phase == Phase.CONNECTING || phase == Phase.WAITING || phase == Phase.PAIRED

        /** The conversation is on: turns can be sent and arrive. */
        val paired: Boolean get() = phase == Phase.PAIRED

        /** Can it be started again from here? */
        val retryable: Boolean get() = phase == Phase.PEER_LEFT || phase == Phase.FAILED
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** The other phone's turns, in the order they arrived. */
    private val _turns = MutableSharedFlow<BumpProtocol.Message.Turn>(extraBufferCapacity = 32)
    val turns: SharedFlow<BumpProtocol.Message.Turn> = _turns.asSharedFlow()

    private var link: BumpLink? = null
    private var socketJob: Job? = null
    private var pingJob: Job? = null

    /** The socket is open right now. */
    @Volatile
    private var open = false

    /** Joins the wait pool and waits for the bump. One press of Start, one socket. */
    fun start(myLanguage: String): Boolean {
        if (_state.value.running) return false
        _state.update { State(phase = Phase.CONNECTING, myLanguage = myLanguage, bumpsSent = 0, error = null) }
        connect()
        return true
    }

    /**
     * The phone felt a knock. Reported at once, with this phone's clock for
     * information only: the relay matches on when the message arrives. No-op
     * unless we're still in the pool.
     */
    fun bump(atMs: Long, magnitude: Float): Boolean {
        val s = _state.value
        if (!open || s.phase != Phase.WAITING) return false
        val sent = link?.send(BumpProtocol.bump(atMs, magnitude)) == true
        if (sent) _state.update { it.copy(bumpsSent = it.bumpsSent + 1) }
        return sent
    }

    /** A coarse hint of where the bump happened, when the user already allows location. */
    fun located(lat: Double, lon: Double): Boolean {
        if (!open || _state.value.phase != Phase.WAITING) return false
        return link?.send(BumpProtocol.location(lat, lon)) == true
    }

    /** Gives up waiting, without pairing: tells the relay, closes the socket. */
    fun cancel() {
        if (open) link?.send(BumpProtocol.bumpCancel)
        teardown()
        _state.update { it.copy(phase = Phase.CLOSED, peerName = null, peerLanguage = null) }
    }

    /** Ends a paired conversation on purpose: tells the other phone, closes the socket. */
    fun stop() {
        if (open) link?.send(BumpProtocol.bye)
        teardown()
        _state.update { it.copy(phase = Phase.CLOSED, peerName = null, peerLanguage = null, error = null) }
    }

    /**
     * Try again, after the other phone left or the link failed: a fresh wait in
     * the pool, for another bump. Nothing repeats on its own.
     */
    fun retry(): Boolean {
        if (_state.value.running) return false
        _state.update {
            it.copy(
                phase = Phase.CONNECTING, room = null, role = null, peerName = null,
                peerLanguage = null, bumpsSent = 0, error = null,
            )
        }
        connect()
        return true
    }

    /**
     * Forgets the session entirely (closed → idle): drops out of the pool if we're
     * still in it — saying so, rather than leaving a socket to time out — and
     * closes everything.
     */
    fun reset() {
        if (open && _state.value.phase == Phase.WAITING) link?.send(BumpProtocol.bumpCancel)
        teardown()
        _state.update { State(myLanguage = it.myLanguage) }
    }

    /**
     * The wearer picked another language for this phone. The other phone is told
     * at once — its translations come from this one — and its turns are translated
     * into the new language here.
     */
    fun setMyLanguage(language: String) {
        if (language == _state.value.myLanguage) return
        _state.update { it.copy(myLanguage = language) }
        if (open && _state.value.phase == Phase.PAIRED) sayHello()
    }

    /** Sends one finished turn of ours. False when there's no one to send it to. */
    fun sendTurn(text: String, language: String): Boolean {
        val said = text.trim()
        if (said.isEmpty()) return false
        if (!open || _state.value.phase != Phase.PAIRED) return false
        return link?.send(BumpProtocol.turn(said, language)) == true
    }

    // region The socket

    private fun connect() {
        teardownSocket()
        val fresh = openLink()
        link = fresh
        socketJob = scope.launch {
            fresh.connect(BumpProtocol.socketUrl(server())).collect { event ->
                when (event) {
                    BumpLink.Event.Open -> {
                        open = true
                        if (_state.value.phase == Phase.CONNECTING) _state.update { it.copy(phase = Phase.WAITING) }
                        startPinging()
                    }
                    is BumpLink.Event.Text -> onText(event.text)
                    is BumpLink.Event.Closed -> onClosed(event.reason)
                }
            }
        }
    }

    private fun sayHello() {
        val s = _state.value
        link?.send(BumpProtocol.hello(name, s.myLanguage))
    }

    private fun startPinging() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive && open) {
                delay(PING_MS)
                if (!open) break
                link?.send(BumpProtocol.ping)
            }
        }
    }

    private fun onText(raw: String) {
        when (val message = BumpProtocol.decode(raw)) {
            is BumpProtocol.Message.Paired -> {
                // Same socket, now a conversation: the relay has done the pairing.
                _state.update {
                    it.copy(phase = Phase.PAIRED, room = message.room ?: it.room, role = message.role ?: it.role)
                }
                // Say who we are, so the other phone knows what it's translating.
                sayHello()
            }
            is BumpProtocol.Message.Hello -> {
                _state.update {
                    it.copy(
                        peerName = message.name ?: it.peerName,
                        peerLanguage = message.language ?: it.peerLanguage,
                        // A hello only comes from the phone we've been paired with.
                        phase = if (it.running) Phase.PAIRED else it.phase,
                    )
                }
            }
            is BumpProtocol.Message.PeerJoined -> {
                _state.update { it.copy(peerName = message.name ?: it.peerName, peerLanguage = message.language ?: it.peerLanguage) }
                sayHello()
            }
            is BumpProtocol.Message.Turn -> {
                if (_state.value.phase != Phase.PAIRED && _state.value.running) {
                    _state.update { it.copy(phase = Phase.PAIRED) }
                }
                _turns.tryEmit(message)
            }
            BumpProtocol.Message.Bye, BumpProtocol.Message.PeerLeft -> peerGone(null)
            is BumpProtocol.Message.Error -> {
                // The relay has left the room; the socket goes with it. Not our own
                // collection, so this doesn't cancel the coroutine reading it.
                open = false
                link?.close()
                _state.update { it.copy(phase = Phase.FAILED, error = message.reason) }
            }
            BumpProtocol.Message.Ping -> link?.send("""{"t":"pong"}""")
            is BumpProtocol.Message.Pong -> Unit
            null -> Unit
        }
    }

    private fun onClosed(reason: String?) {
        open = false
        pingJob?.cancel()
        val s = _state.value
        when {
            s.phase == Phase.CLOSED || s.phase == Phase.FAILED -> Unit
            // The other phone's socket went away, or ours did mid-conversation: either
            // way the user is looking at a dead session and decides what happens next.
            s.phase == Phase.PAIRED -> peerGone(reason)
            else -> _state.update { it.copy(phase = Phase.FAILED, error = reason ?: "The pairing server couldn't be reached.") }
        }
    }

    /**
     * The other phone is gone. A drop in the wait pool is a failure, not a peer
     * leaving; [onClosed] decides which.
     */
    private fun peerGone(reason: String?) {
        _state.update { it.copy(phase = Phase.PEER_LEFT, error = reason) }
    }

    private fun teardownSocket() {
        socketJob?.cancel()
        socketJob = null
        pingJob?.cancel()
        pingJob = null
        open = false
        link?.close()
        link = null
    }

    private fun teardown() = teardownSocket()

    // endregion

    companion object {
        /** How often a quiet session tells the relay it's still here. */
        const val PING_MS = 60_000L
    }
}
