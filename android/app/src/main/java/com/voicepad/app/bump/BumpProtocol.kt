package com.voicepad.app.bump

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.round

/**
 * What a phone says to the relay at bump.fr1.x0t.cc.
 *
 * Pairing is physical: two phones are bumped together, each phone feels the
 * jolt, and the relay pairs the two that reported one at the same moment (in
 * the same place, if either phone volunteered a coarse location). No code, no
 * QR, nothing typed.
 *
 * Both phones sit in the wait pool on `wss://…/ws`; the first two whose jolts
 * arrive together are told `paired` with a room token, and from then on the
 * same socket carries the conversation: a hello each way, then turns.
 *
 * Every message is one JSON object with a `t` type. Unknown types and unknown
 * fields are ignored, so either side can be newer than the other.
 */
object BumpProtocol {
    /** The wait pool and the conversation live on the same socket. */
    const val DEFAULT_SERVER = "wss://bump.fr1.x0t.cc/ws"

    /** A turn's text is a spoken sentence; anything far longer isn't a turn. */
    const val MAX_TEXT = 2_000

    sealed interface Message {
        /** The relay matched this phone with another one; the socket is the conversation now. */
        data class Paired(val room: String?, val role: String?) : Message
        /** What was said on the other phone: the transcript, and the language it was said in. */
        data class Turn(val text: String, val language: String?, val from: String? = null) : Message
        /** The other phone introducing itself, so each side knows what the other speaks. */
        data class Hello(val name: String?, val language: String?, val from: String? = null) : Message
        data class PeerJoined(val name: String?, val language: String? = null) : Message
        /** The other phone's socket went away. */
        data object PeerLeft : Message
        /** The other phone ended the conversation on purpose. */
        data object Bye : Message
        data object Ping : Message
        data class Pong(val kind: String? = null) : Message
        /** The relay refused something, e.g. `room_full`. */
        data class Error(val reason: String) : Message
    }

    /** The pool's URL; [server] is overridable so a debug build can point at a local relay. */
    fun socketUrl(server: String = DEFAULT_SERVER): String = server

    /**
     * A jolt. `ts` is this phone's clock, informational only: the relay matches
     * on when the message arrives, and a phone's clock is nobody's business.
     */
    fun bump(ts: Long, magnitude: Float): String = buildJsonObject {
        put("t", "bump")
        put("ts", ts)
        put("mag", round(magnitude * 10f) / 10f)
    }.toString()

    /**
     * Where this phone is, to about a kilometre, so the relay can tell two
     * phones bumped together from two strangers bumping in different cities.
     * Sent only when the user has already allowed location; never asked for.
     */
    fun location(lat: Double, lon: Double): String = buildJsonObject {
        put("t", "loc")
        put("lat", round(lat * 100) / 100)
        put("lon", round(lon * 100) / 100)
    }.toString()

    val bumpCancel = """{"t":"bump_cancel"}"""
    val bye = """{"t":"bye"}"""
    val ping = """{"t":"ping"}"""

    fun hello(name: String, language: String): String = buildJsonObject {
        put("t", "hello")
        put("name", name.take(60))
        put("lang", language)
    }.toString()

    fun turn(text: String, language: String): String = buildJsonObject {
        put("t", "turn")
        put("text", text.take(MAX_TEXT))
        put("lang", language)
    }.toString()

    /** [raw] as a message; null for anything this app has nothing to do with. */
    fun decode(raw: String?): Message? {
        val text = raw?.trim().orEmpty()
        if (!text.startsWith("{")) return null
        val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val type = obj.string("t") ?: return null
        val from = obj.string("from")
        return when (type) {
            "paired" -> Message.Paired(obj.string("room"), obj.string("role"))
            "turn" -> {
                // An empty turn is a pause, not speech: nothing to show or say.
                val said = obj.string("text")?.take(MAX_TEXT)?.takeIf { it.isNotBlank() } ?: return null
                Message.Turn(said, obj.string("lang"), from)
            }
            "hello" -> Message.Hello(obj.string("name"), obj.string("lang"), from)
            "peer_joined" -> Message.PeerJoined(obj.string("name"), obj.string("lang"))
            "peer_left" -> Message.PeerLeft
            "bye" -> Message.Bye
            "ping" -> Message.Ping
            "pong" -> Message.Pong(obj.string("kind"))
            "error" -> Message.Error(obj.string("reason") ?: "unknown")
            else -> null
        }
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { get(key)?.jsonPrimitive?.content?.takeIf { it.isNotEmpty() } }.getOrNull()
}
