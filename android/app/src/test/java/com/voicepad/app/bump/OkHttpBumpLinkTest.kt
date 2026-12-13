package com.voicepad.app.bump

import java.io.DataInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The real socket against a real (tiny) WebSocket server on loopback: the
 * handshake, a message in, a message out. Nothing here is faked, so a mistake
 * in how [OkHttpBumpLink] is wired up — the URL, the listener, masked frames,
 * closing — shows up.
 */
class OkHttpBumpLinkTest {
    /** The server side of RFC 6455, just enough for one conversation. */
    private class TinyServer : AutoCloseable {
        val server = ServerSocket(0)
        val port get() = server.localPort
        val requests = CopyOnWriteArrayList<String>()
        val frames = CopyOnWriteArrayList<String>()

        @Volatile var framesWereMasked = true

        @Volatile private var client: Socket? = null
        @Volatile private var out: OutputStream? = null

        private val worker = thread(isDaemon = true, name = "tiny-ws") {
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
                requests += head.toString()
                val key = Regex("Sec-WebSocket-Key: ?(\\S+)", RegexOption.IGNORE_CASE).find(head)!!.groupValues[1]
                val accept = Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
                )
                val answer = "HTTP/1.1 101 Switching Protocols\r\n" +
                    "Upgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n"
                out = socket.getOutputStream().also { it.write(answer.toByteArray()); it.flush() }
                // One message from the relay: the second phone arrived.
                send(textFrame("""{"t":"peer_joined","name":"Fake"}""", masked = false))
                // Then whatever the client says, for as long as it stays.
                while (true) frames += readFrame(input) ?: break
            }
        }

        fun send(frame: ByteArray) {
            val stream = out ?: return
            synchronized(stream) { stream.write(frame); stream.flush() }
        }

        /** One text frame. Clients mask theirs; servers don't. */
        fun textFrame(text: String, masked: Boolean): ByteArray {
            val payload = text.toByteArray()
            val maskBit = if (masked) 0x80 else 0
            val header = if (payload.size < 126) {
                byteArrayOf(0x81.toByte(), (maskBit or payload.size).toByte())
            } else {
                byteArrayOf(0x81.toByte(), (maskBit or 126).toByte(), (payload.size shr 8).toByte(), payload.size.toByte())
            }
            if (!masked) return header + payload
            val key = byteArrayOf(0x37, 0x21, 0x05, 0x7f)
            val body = ByteArray(payload.size) { (payload[it].toInt() xor key[it % 4].toInt()).toByte() }
            return header + key + body
        }

        /** The payload of the next frame, or null when the socket ends. */
        fun readFrame(input: DataInputStream): String? {
            val first = runCatching { input.readUnsignedByte() }.getOrNull() ?: return null
            if (first and 0x0f == 0x8) return null // close
            val second = input.readUnsignedByte()
            val masked = second and 0x80 != 0
            if (!masked) framesWereMasked = false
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

    @Test fun aLiveHandshakeCarriesMessagesBothWays() {
        val server = TinyServer()
        val link = OkHttpBumpLink()
        val events = CopyOnWriteArrayList<BumpLink.Event>()
        try {
            val thread = thread(isDaemon = true) {
                // Blocking collection, the way the session drives it.
                kotlinx.coroutines.runBlocking {
                    link.connect("ws://127.0.0.1:${server.port}/ws").collect { events += it }
                }
            }
            assertTrue("the socket opened", await { events.any { it is BumpLink.Event.Open } })
            assertTrue("the relay's message arrived", await { events.any { it is BumpLink.Event.Text } })
            assertEquals("""{"t":"peer_joined","name":"Fake"}""", (events.first { it is BumpLink.Event.Text } as BumpLink.Event.Text).text)

            // The URL the app builds is the one that reached the server: the pool,
            // with no room in it — pairing is the bump, not a code.
            assertTrue(server.requests.first().startsWith("GET /ws HTTP/1.1"))

            // A jolt goes out as one masked text frame, exactly as the protocol says.
            assertTrue(link.send(BumpProtocol.bump(1_766_000_000_123L, 28.4f)))
            assertTrue("the jolt reached the server", await { server.frames.isNotEmpty() })
            assertTrue(server.frames.first().contains("\"t\":\"bump\""))
            assertTrue(server.frames.first().contains("\"mag\":28.4"))
            assertTrue("client frames are masked", server.framesWereMasked)
            assertTrue(thread.isAlive)
        } finally {
            link.close()
            server.close()
        }
    }
}
