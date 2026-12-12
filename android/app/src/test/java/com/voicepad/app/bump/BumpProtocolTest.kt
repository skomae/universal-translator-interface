package com.voicepad.app.bump

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wire format: what this app sends has to be what the relay and the other
 * phone expect, character for character, and what they send has to be read
 * even when it carries more than this version knows about.
 */
class BumpProtocolTest {
    @Test fun aJoltIsTheMomentAndItsForce() {
        val obj = Json.parseToJsonElement(BumpProtocol.bump(1_766_000_000_123L, 31.456f)).jsonObject
        assertEquals("bump", obj["t"]!!.jsonPrimitive.content)
        assertEquals("1766000000123", obj["ts"]!!.jsonPrimitive.content)
        // One decimal is plenty: the relay matches on arrival, not on precision.
        assertEquals("31.5", obj["mag"]!!.jsonPrimitive.content)
        assertEquals(setOf("t", "ts", "mag"), obj.keys)
    }

    @Test fun aLocationIsCoarseToAboutAKilometre() {
        val obj = Json.parseToJsonElement(BumpProtocol.location(31.230416, 121.473701)).jsonObject
        assertEquals("loc", obj["t"]!!.jsonPrimitive.content)
        assertEquals("31.23", obj["lat"]!!.jsonPrimitive.content)
        assertEquals("121.47", obj["lon"]!!.jsonPrimitive.content)
    }

    @Test fun cancelByeAndPingAreTheBareEnvelopes() {
        assertEquals("""{"t":"bump_cancel"}""", BumpProtocol.bumpCancel)
        assertEquals("""{"t":"bye"}""", BumpProtocol.bye)
        assertEquals("""{"t":"ping"}""", BumpProtocol.ping)
    }

    @Test fun theWaitPoolIsTheSameSocketAsTheConversation() {
        // No room in the URL: pairing happens by the bump, not by a code.
        assertEquals("wss://bump.fr1.x0t.cc/ws", BumpProtocol.socketUrl())
        assertEquals("ws://10.0.2.2:8080/ws", BumpProtocol.socketUrl("ws://10.0.2.2:8080/ws"))
    }

    @Test fun aTurnIsTheSentenceAndTheLanguageItWasSaidIn() {
        val obj = Json.parseToJsonElement(BumpProtocol.turn("你好，今天怎么样？", "zh")).jsonObject
        assertEquals("turn", obj["t"]!!.jsonPrimitive.content)
        assertEquals("你好，今天怎么样？", obj["text"]!!.jsonPrimitive.content)
        assertEquals("zh", obj["lang"]!!.jsonPrimitive.content)
        assertEquals(setOf("t", "text", "lang"), obj.keys)
    }

    @Test fun aHelloIsTheNameAndTheLanguage() {
        val obj = Json.parseToJsonElement(BumpProtocol.hello("Pixel 9", "en")).jsonObject
        assertEquals("hello", obj["t"]!!.jsonPrimitive.content)
        assertEquals("Pixel 9", obj["name"]!!.jsonPrimitive.content)
        assertEquals("en", obj["lang"]!!.jsonPrimitive.content)
    }

    @Test fun beingPairedCarriesTheRoomsTokenAndThisPhonesRole() {
        val paired = BumpProtocol.decode("""{"t":"paired","room":"a1b2c3","role":"host"}""") as BumpProtocol.Message.Paired
        assertEquals("a1b2c3", paired.room)
        assertEquals("host", paired.role)
        // Either may be missing, and that's not a failure.
        val bare = BumpProtocol.decode("""{"t":"paired"}""") as BumpProtocol.Message.Paired
        assertNull(bare.room)
        assertNull(bare.role)
    }

    @Test fun whatTheOtherPhoneSendsIsRead() {
        val turn = BumpProtocol.decode("""{"t":"turn","text":"hello","lang":"en"}""") as BumpProtocol.Message.Turn
        assertEquals("hello", turn.text)
        assertEquals("en", turn.language)

        val hello = BumpProtocol.decode("""{"t":"hello","name":"Phone","lang":"zh"}""") as BumpProtocol.Message.Hello
        assertEquals("Phone", hello.name)
        assertEquals("zh", hello.language)

        val joined = BumpProtocol.decode("""{"t":"peer_joined","name":"Pixel"}""") as BumpProtocol.Message.PeerJoined
        assertEquals("Pixel", joined.name)
        assertNull(joined.language)

        assertTrue(BumpProtocol.decode("""{"t":"peer_left"}""") is BumpProtocol.Message.PeerLeft)
        assertEquals("room_full", (BumpProtocol.decode("""{"t":"error","reason":"room_full"}""") as BumpProtocol.Message.Error).reason)
        assertTrue(BumpProtocol.decode("""{"t":"pong"}""") is BumpProtocol.Message.Pong)
        assertTrue(BumpProtocol.decode("""{"t":"pong","kind":"ping"}""") is BumpProtocol.Message.Pong)
    }

    @Test fun aRelayedMessageMayCarryFromAndItIsKept() {
        val from = BumpProtocol.decode("""{"t":"turn","text":"hi","lang":"en","from":"guest"}""") as BumpProtocol.Message.Turn
        assertEquals("guest", from.from)
        assertNull((BumpProtocol.decode("""{"t":"turn","text":"hi","lang":"en"}""") as BumpProtocol.Message.Turn).from)
    }

    @Test fun fieldsThisVersionDoesNotKnowAreIgnored() {
        val turn = BumpProtocol.decode("""{"t":"turn","text":"hi","lang":"en","id":42,"mood":"sunny"}""")
        assertEquals("hi", (turn as BumpProtocol.Message.Turn).text)
    }

    @Test fun rubbishIsNotAMessage() {
        assertNull(BumpProtocol.decode(null))
        assertNull(BumpProtocol.decode(""))
        assertNull(BumpProtocol.decode("not json"))
        assertNull(BumpProtocol.decode("[]"))
        assertNull(BumpProtocol.decode("""{"t":"something_new"}"""))
        assertNull(BumpProtocol.decode("""{"no":"type"}"""))
        // A turn with nothing said is a pause, not speech.
        assertNull(BumpProtocol.decode("""{"t":"turn","text":"   ","lang":"en"}"""))
        assertNull(BumpProtocol.decode("""{"t":"turn","lang":"en"}"""))
        // A turn whose language is missing still carries its words.
        val noLanguage = BumpProtocol.decode("""{"t":"turn","text":"hi"}""") as BumpProtocol.Message.Turn
        assertNull(noLanguage.language)
    }

    @Test fun aRunawayTurnIsCappedRatherThanTrusted() {
        val long = "x".repeat(BumpProtocol.MAX_TEXT + 500)
        val decoded = BumpProtocol.decode(BumpProtocol.turn(long, "en")) as BumpProtocol.Message.Turn
        assertEquals(BumpProtocol.MAX_TEXT, decoded.text.length)
    }

    @Test fun thisPhonesOwnConversationMessagesComeBackAsTheSameShapes() {
        // A round trip through the codec, as the relay's echo would do it. (A bump
        // and a loc are only ever sent: the client has nothing to do with its own.)
        assertNotNull(BumpProtocol.decode(BumpProtocol.hello("Phone", "zh")))
        assertNotNull(BumpProtocol.decode(BumpProtocol.turn("hello", "en")))
        assertNull(BumpProtocol.decode(BumpProtocol.bump(1L, 20f)))
    }
}
