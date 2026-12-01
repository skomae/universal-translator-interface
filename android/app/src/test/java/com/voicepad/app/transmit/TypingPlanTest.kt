package com.voicepad.app.transmit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingPlanTest {

    @Test
    fun `a chinese note has nothing a US keyboard can press`() {
        val plan = Typing.plan("银行")
        assertTrue(plan.empty)
        assertEquals(2, plan.droppedCount)
        assertEquals("银行", plan.dropped)
    }

    @Test
    fun `mixed text types its latin part and reports the rest`() {
        val plan = Typing.plan("open 银行 now")
        assertEquals(HidKeyMap.strokes("open  now"), plan.strokes)
        assertEquals(2, plan.droppedCount)
    }

    @Test
    fun `an emoji is dropped rather than silently mangled`() {
        val plan = Typing.plan("done 🙂")
        assertEquals(HidKeyMap.strokes("done "), plan.strokes)
        assertEquals(1, plan.droppedCount)
    }

    @Test
    fun `typography the models emit is typed, not dropped`() {
        assertEquals(0, Typing.plan("don\u2019t \u201Cquote\u201D \u2014 fine").droppedCount)
    }

    @Test
    fun `a carriage return is neither typed nor dropped`() {
        val plan = Typing.plan("a\r\nb")
        assertEquals(HidKeyMap.strokes("a\nb"), plan.strokes)
        assertEquals(0, plan.droppedCount)
    }

    @Test
    fun `blank text plans nothing and drops nothing`() {
        val plan = Typing.plan("")
        assertTrue(plan.empty)
        assertEquals(0, plan.droppedCount)
    }

    @Test
    fun `phones get the slower pace`() {
        assertEquals(TypePace.PHONE, Typing.paceFor(hostIsPhone = true))
        assertEquals(TypePace.COMPUTER, Typing.paceFor(hostIsPhone = false))
        assertTrue(TypePace.PHONE.downUpMs > TypePace.COMPUTER.downUpMs)
        assertTrue(TypePace.PHONE.keyGapMs > TypePace.COMPUTER.keyGapMs)
    }

    @Test
    fun `the estimate grows with the number of keys`() {
        val short = Typing.plan("hello")
        val long = Typing.plan("hello hello hello")
        assertTrue(long.estimateMs() > short.estimateMs())
        assertEquals(0, Typing.plan("").estimateMs())
    }

    @Test
    fun `a finished result means the send ran to its end`() {
        assertTrue(TypeResult(TypeOutcome.TYPED).finished)
        assertTrue(TypeResult(TypeOutcome.PARTLY_TYPEABLE, typed = 3, dropped = 1).finished)
        assertTrue(TypeResult(TypeOutcome.NOTHING_TYPEABLE, dropped = 4).finished)
        assertFalse(TypeResult(TypeOutcome.BUSY).finished)
        assertFalse(TypeResult(TypeOutcome.INTERRUPTED, typed = 2).finished)
        assertFalse(TypeResult(TypeOutcome.UNAVAILABLE).finished)
    }

    @Test
    fun `a dropped character count matches the reported text length`() {
        val plan = Typing.plan("中文 mixed 日本語")
        assertEquals(plan.dropped.length, plan.droppedCount)
        assertEquals(5, plan.droppedCount)
    }
}
