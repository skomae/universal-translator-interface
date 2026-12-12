package com.voicepad.app.bump

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * The real link: one OkHttp WebSocket to `wss://bump.fr1.x0t.cc/ws?room=<CODE>`.
 *
 * OkHttp brings the parts of RFC 6455 that are easy to get subtly wrong on a
 * phone network — the TLS handshake, masked client frames, fragmented and
 * control frames, answering the relay's pings, and noticing a dead link — so
 * this class is only the translation between that and [BumpLink].
 *
 * The socket is opened once and never re-opened by itself: a dropped link is a
 * state the user sees, with a Reconnect button (see [BumpSession]).
 */
class OkHttpBumpLink(
    private val client: OkHttpClient = defaultClient(),
) : BumpLink {
    @Volatile
    private var socket: WebSocket? = null

    override fun connect(url: String): Flow<BumpLink.Event> = callbackFlow {
        val request = Request.Builder().url(url).build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                trySend(BumpLink.Event.Open)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                trySend(BumpLink.Event.Text(text))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(NORMAL_CLOSURE, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                trySend(BumpLink.Event.Closed(reason.takeIf { it.isNotBlank() } ?: "closed ($code)"))
                channel.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                trySend(BumpLink.Event.Closed(t.message ?: t::class.java.simpleName))
                channel.close()
            }
        }
        val ws = client.newWebSocket(request, listener)
        socket = ws
        awaitClose {
            if (socket === ws) socket = null
            ws.cancel()
        }
    }

    override fun send(text: String): Boolean = socket?.send(text) == true

    override fun close() {
        socket?.let { runCatching { it.close(NORMAL_CLOSURE, null) } }
        socket = null
    }

    companion object {
        private const val NORMAL_CLOSURE = 1000

        /**
         * Keepalive: the relay expires an idle room after ten minutes, and a
         * phone walking out of Wi-Fi should find out the link is gone rather
         * than keep talking into it.
         */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // a quiet conversation isn't a dead one
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
