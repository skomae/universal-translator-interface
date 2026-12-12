package com.voicepad.app.bump

import java.io.DataInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The whole client over real sockets: wait pool → jolt → `paired` on the same
 * socket → turns. The relay here is a loopback one that echoes what it's sent,
 * which is enough to prove the wiring the fake link can't: one socket really
 * does become the conversation.
 */
class BumpLoopbackTest {
    /** Accepts one client, says 101, echoes every text frame back. */
    private class EchoRelay : AutoCloseable {
        val server = ServerSocket(0)
        val port get() = server.localPort
        val received = CopyOnWriteArrayList<String>()

        @Volatile private var client: Socket? = null
        @Volatile private var out: OutputStream? = null

        private val worker = thread(isDaemon = true, name = "echo-relay") {
            runCatching {
                val socket = server.accept()
                client = socket
                val input = DataInputStream(socket.getInputStream())
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) {
                    val byte = input.read()
                    if (byte < 0) return@runCatching
                    head.append(byte.toChar())
                }
                val key = Regex("Sec-WebSocket-Key: ?(\\S+)", RegexOption.IGNORE_CASE).find(head)!!.groupValues[1]
                val accept = Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
                )
                out = socket.getOutputStream().also {
                    it.write(
                        ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\n" +
                            "Connection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n").toByteArray(),
                    )
                    it.flush()
                }
                while (true) {
                    val text = readFrame(input) ?: break
                    received += text
                    send(text) // a relay that echoes: our turn comes back as the peer's
                }
            }
        }

        fun send(text: String) {
            val stream = out ?: return
            val payload = text.toByteArray()
            val frame = if (payload.size < 126) {
                byteArrayOf(0x81.toByte(), payload.size.toByte()) + payload
            } else {
                byteArrayOf(0x81.toByte(), 126.toByte(), (payload.size shr 8).toByte(), payload.size.toByte()) + payload
            }
            synchronized(stream) { stream.write(frame); stream.flush() }
        }

        private fun readFrame(input: DataInputStream): String? {
            val first = runCatching { input.readUnsignedByte() }.getOrNull() ?: return null
            if (first and 0x0f == 0x8) return null // close
            val second = input.readUnsignedByte()
            val masked = second and 0x80 != 0
            var length = second and 0x7f
            if (length == 126) length = (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
            val key = if (masked) ByteArray(4).also { input.readFully(it) } else ByteArray(4)
            val payload = ByteArray(length).also { input.readFully(it) }
            if (masked) for (i in 0 until length) payload[i] = (payload[i].toInt() xor key[i % 4].toInt()).toByte()
            return String(payload)
        }

        override fun close() {
            runCatching { out?.close() }
            runCatching { client?.close() }
            runCatching { server.close() }
        }
    }

    private fun await(timeoutMs: Long = 10_000, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(20)
        }
        return false
    }

    @Test fun waitingForABumpBecomesTheConversationOnTheSameSocket() {
        val relay = EchoRelay()
        val scope = CoroutineScope(Dispatchers.IO)
        val peerTurns = CopyOnWriteArrayList<BumpProtocol.Message.Turn>()
        val session = BumpSession(
            scope = scope,
            openLink = { OkHttpBumpLink() },
            name = "Test Phone",
            server = { "ws://127.0.0.1:${relay.port}/ws" },
        )
        scope.launch { session.turns.collect { peerTurns += it } }
        try {
            assertTrue(session.start("en"))
            assertTrue("in the pool", await { session.state.value.phase == BumpSession.Phase.WAITING })

            // The jolt goes out as the protocol says, while waiting.
            assertTrue(session.bump(System.currentTimeMillis(), 29.5f))
            assertTrue("the relay saw the jolt", await { relay.received.any { it.contains("\"t\":\"bump\"") } })

            // The relay decides the two phones knocked together: same socket, now a conversation.
            relay.send("""{"t":"paired","room":"tok-1","role":"guest"}""")
            assertTrue("paired", await { session.state.value.phase == BumpSession.Phase.PAIRED })
            assertEquals("tok-1", session.state.value.room)
            assertTrue("the hello went out on the same socket", await { relay.received.any { it.contains("\"t\":\"hello\"") } })

            // A turn travels, and comes back through the same socket as the peer's.
            assertTrue(session.sendTurn("你好，今天怎么样？", "zh"))
            assertTrue("a turn arrived", await { peerTurns.isNotEmpty() })
            assertEquals("你好，今天怎么样？", peerTurns.first().text)

            session.stop()
            assertTrue("stopping says bye", await { relay.received.any { it.contains("\"t\":\"bye\"") } })
            assertEquals(BumpSession.Phase.CLOSED, session.state.value.phase)
        } finally {
            session.reset()
            scope.cancel()
            relay.close()
        }
    }
}
