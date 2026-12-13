package com.voicepad.app.bump

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pairing state machine over a fake socket: the wait pool, what a jolt puts
 * on the wire, the move to a conversation when the relay says paired, and what
 * the user is left looking at when the link drops. No server, no Android.
 */
class BumpSessionTest {
    /** A socket that stays up until the test says otherwise. */
    private class FakeLink : BumpLink {
        private val events = MutableSharedFlow<BumpLink.Event>(extraBufferCapacity = 32)
        val sent = mutableListOf<String>()
        var url: String? = null
        var closed = false

        override fun connect(url: String): Flow<BumpLink.Event> {
            this.url = url
            return events
        }

        override fun send(text: String): Boolean {
            if (closed) return false
            sent += text
            return true
        }

        override fun close() {
            closed = true
        }

        fun open() = events.tryEmit(BumpLink.Event.Open)
        fun receive(text: String) = events.tryEmit(BumpLink.Event.Text(text))
        fun drop(reason: String? = "network lost") = events.tryEmit(BumpLink.Event.Closed(reason))
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val links = mutableListOf<FakeLink>()
    private val received = mutableListOf<BumpProtocol.Message.Turn>()

    private fun session(): BumpSession {
        val session = BumpSession(
            scope = scope,
            openLink = { FakeLink().also { links += it } },
            name = "Test Phone",
            server = { "wss://relay.test/ws" },
        )
        scope.launch { session.turns.collect { received += it } }
        return session
    }

    private val link get() = links.last()

    @After fun tearDown() = scope.cancel()

    /** A session in the pool, waiting for the bump. */
    private fun waiting(on: BumpSession = session()): BumpSession {
        on.start("en")
        link.open()
        return on
    }

    /** Two phones the relay has just matched. */
    private fun paired(): BumpSession = waiting().also { it.bump(1_000, 30f); link.receive(PAIRED) }

    private val messages get() = link.sent.mapNotNull { BumpProtocol.decode(it) }

    @Test fun startingJoinsTheWaitPoolOnOneSocket() {
        val s = session()
        assertTrue(s.start("en"))
        // No room, no code: the pool is the same endpoint the conversation will use.
        assertEquals("wss://relay.test/ws", link.url)
        assertEquals(BumpSession.Phase.CONNECTING, s.state.value.phase)
        link.open()
        assertEquals(BumpSession.Phase.WAITING, s.state.value.phase)
        // Nothing is said yet: the other phone doesn't exist until the bump.
        assertTrue(link.sent.isEmpty())
    }

    @Test fun oneStartOneSocket() {
        val s = session()
        assertTrue(s.start("en"))
        assertFalse(s.start("en"))
        assertEquals(1, links.size)
    }

    @Test fun aJoltGoesOutAtOnceWhileWaiting() {
        val s = waiting()
        assertTrue(s.bump(1_766_000_000_000L, 28.4f))
        // It's a bump, not a turn: the client has nothing to do with its own message.
        assertNull(BumpProtocol.decode(link.sent.last()))
        assertTrue(link.sent.last().contains(""""t":"bump""""))
        assertTrue(link.sent.last().contains(""""ts":1766000000000"""))
        assertEquals(1, s.state.value.bumpsSent)
    }

    @Test fun joltsAreOnlyForThePool() {
        val s = session()
        s.start("en")
        // The socket isn't up yet: a jolt would go nowhere.
        assertFalse(s.bump(1_000, 30f))
        link.open()
        assertTrue(s.bump(1_000, 30f))
        link.receive(PAIRED)
        val before = link.sent.size
        assertFalse(s.bump(2_000, 30f))
        assertEquals(before, link.sent.size)
        assertEquals(1, s.state.value.bumpsSent)
    }

    @Test fun aCoarseLocationIsAHintSentOnlyWhileWaiting() {
        val s = waiting()
        assertTrue(s.located(31.230416, 121.473701))
        assertTrue(link.sent.last().contains(""""t":"loc""""))
        assertTrue(link.sent.last().contains(""""lat":31.23"""))
        link.receive(PAIRED)
        assertFalse(s.located(31.23, 121.47))
    }

    @Test fun beingPairedMakesTheSameSocketTheConversation() {
        val s = waiting()
        link.receive("""{"t":"paired","room":"tok-9","role":"host"}""")
        assertEquals(BumpSession.Phase.PAIRED, s.state.value.phase)
        assertEquals("tok-9", s.state.value.room)
        assertEquals("host", s.state.value.role)
        // No reconnect: the hello goes out on the socket that's already open.
        assertEquals(1, links.size)
        val hello = BumpProtocol.decode(link.sent.last()) as BumpProtocol.Message.Hello
        assertEquals("Test Phone", hello.name)
        assertEquals("en", hello.language)
    }

    @Test fun theOtherPhonesHelloTeachesItsLanguage() {
        val s = waiting()
        link.receive(PAIRED)
        link.receive("""{"t":"hello","name":"Pixel","lang":"zh"}""")
        assertEquals(BumpSession.Phase.PAIRED, s.state.value.phase)
        assertEquals("Pixel", s.state.value.peerName)
        assertEquals("zh", s.state.value.peerLanguage)
    }

    @Test fun aTurnIsProofTheConversationIsOn() {
        val s = waiting()
        // A relay that paired us but lost its announcement still gets us talking.
        link.receive("""{"t":"turn","text":"你好","lang":"zh"}""")
        assertEquals(BumpSession.Phase.PAIRED, s.state.value.phase)
        assertEquals(1, received.size)
        assertEquals("你好", received.first().text)
        assertEquals("zh", received.first().language)
    }

    @Test fun turnsOnlyCrossBetweenPairedPhones() {
        val s = waiting()
        assertFalse(s.sendTurn("hello", "en"))
        link.receive(PAIRED)
        assertTrue(s.sendTurn("  hello  ", "en"))
        val turn = BumpProtocol.decode(link.sent.last()) as BumpProtocol.Message.Turn
        assertEquals("hello", turn.text)
        assertEquals("en", turn.language)
        assertFalse(s.sendTurn("   ", "en"))
    }

    @Test fun cancellingLeavesThePoolAndSaysSo() {
        val s = waiting()
        s.bump(1_000, 30f)
        s.cancel()
        assertEquals(BumpSession.Phase.CLOSED, s.state.value.phase)
        assertEquals(BumpProtocol.bumpCancel, link.sent.last())
        assertTrue(link.closed)
        // Nothing more can be said into a cancelled session.
        assertFalse(s.bump(2_000, 30f))
        assertFalse(s.sendTurn("hello", "en"))
    }

    @Test fun stoppingPairedPhonesSaysBye() {
        val s = paired()
        s.stop()
        assertEquals(BumpSession.Phase.CLOSED, s.state.value.phase)
        assertEquals(BumpProtocol.bye, link.sent.last())
        assertTrue(link.closed)
    }

    @Test fun theOtherPhoneLeavingOffersAnotherBump() {
        val s = paired()
        link.receive("""{"t":"bye"}""")
        assertEquals(BumpSession.Phase.PEER_LEFT, s.state.value.phase)
        assertTrue(s.state.value.retryable)

        // Trying again is a new wait in the pool, not a silent retry.
        assertTrue(s.retry())
        assertEquals(BumpSession.Phase.CONNECTING, s.state.value.phase)
        assertEquals(2, links.size)
        assertNull(s.state.value.room)
        assertEquals(0, s.state.value.bumpsSent)
        assertEquals("wss://relay.test/ws", links.last().url)
    }

    @Test fun aDroppedLinkMidConversationSaysSoAndStaysDropped() {
        val s = paired()
        link.drop("connection reset")
        assertEquals(BumpSession.Phase.PEER_LEFT, s.state.value.phase)
        assertEquals("connection reset", s.state.value.error)
        // No silent retry: a second socket is only opened when asked for.
        assertEquals(1, links.size)
        assertTrue(s.retry())
        assertEquals(2, links.size)
    }

    @Test fun aLinkThatNeverOpenedIsAFailureNotAPeerLeaving() {
        val s = session()
        s.start("en")
        link.drop("unreachable")
        assertEquals(BumpSession.Phase.FAILED, s.state.value.phase)
        assertTrue(s.state.value.retryable)
        assertNotNull(s.state.value.error)
    }

    @Test fun aRefusalIsSaidPlainly() {
        val s = session()
        s.start("en")
        link.open()
        link.receive("""{"t":"error","reason":"room_full"}""")
        assertEquals(BumpSession.Phase.FAILED, s.state.value.phase)
        assertEquals("room_full", s.state.value.error)
        assertTrue(s.state.value.retryable)
        assertTrue(link.closed)
    }

    @Test fun theOtherPhonesPingIsAnswered() {
        val s = waiting()
        link.sent.clear()
        link.receive("""{"t":"ping"}""")
        assertTrue(link.sent.any { BumpProtocol.decode(it) is BumpProtocol.Message.Pong })
    }

    @Test fun theLanguageCanChangeMidConversation() {
        val s = paired()
        s.setMyLanguage("zh")
        assertEquals("zh", s.state.value.myLanguage)
        val hello = BumpProtocol.decode(link.sent.last()) as BumpProtocol.Message.Hello
        assertEquals("zh", hello.language)
    }

    @Test fun theDialogCanBeReopenedAfterItIsClosed() {
        // Opening the sheet starts a session; closing it tears the session down; opening
        // it again starts a fresh one. One socket each time, none left behind.
        val s = waiting()
        s.reset()
        assertEquals(BumpSession.Phase.IDLE, s.state.value.phase)
        assertTrue(s.start("zh"))
        assertEquals(BumpSession.Phase.CONNECTING, s.state.value.phase)
        assertEquals(2, links.size)
        assertTrue(links.first().closed)
        link.open()
        assertEquals(BumpSession.Phase.WAITING, s.state.value.phase)
    }

    @Test fun changingMyLanguageWhileWaitingDoesNotDropTheSocket() {
        val s = waiting()
        s.setMyLanguage("zh")
        assertEquals("zh", s.state.value.myLanguage)
        // Still in the same socket, still waiting.
        assertEquals(BumpSession.Phase.WAITING, s.state.value.phase)
        assertEquals(1, links.size)
        assertFalse(link.closed)
        // Nothing is said yet; the hello at pairing carries the language chosen now.
        assertTrue(link.sent.isEmpty())
        link.receive(PAIRED)
        val hello = BumpProtocol.decode(link.sent.last()) as BumpProtocol.Message.Hello
        assertEquals("zh", hello.language)
    }

    @Test fun resettingWhileWaitingLeavesThePoolPolitely() {
        // Closing the dialog is a leave, not a silent socket drop: the relay is told.
        val s = waiting()
        s.reset()
        assertTrue(link.sent.contains(BumpProtocol.bumpCancel))
        assertTrue(link.closed)
        assertEquals(BumpSession.Phase.IDLE, s.state.value.phase)
    }

    @Test fun theSocketIsDisposedWhenTheSessionIsReset() {
        val s = waiting()
        s.reset()
        assertEquals(BumpSession.Phase.IDLE, s.state.value.phase)
        assertTrue(link.closed)
        assertNull(s.state.value.room)
    }

    private companion object {
        const val PAIRED = """{"t":"paired","room":"tok-9","role":"host"}"""
    }
}
