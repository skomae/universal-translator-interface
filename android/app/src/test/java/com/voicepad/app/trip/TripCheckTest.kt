package com.voicepad.app.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripCheckTest {
    @Test
    fun `resampling keeps the duration`() {
        val oneSecond = FloatArray(44_100) { kotlin.math.sin(it / 10.0).toFloat() }
        val out = TripCheck.resample(oneSecond, 44_100)
        assertEquals(16_000, out.size)
        assertTrue(out.all { it in -1f..1f })
    }

    @Test
    fun `16 kHz passes through untouched`() {
        val same = FloatArray(10) { it.toFloat() }
        assertTrue(TripCheck.resample(same, 16_000) === same)
    }

    @Test
    fun `ready only when every required item passed or doesn't apply`() {
        val passed = TripCheck.Item.entries.associateWith { TripCheck.Status.Passed("ok") as TripCheck.Status }
        assertTrue(TripCheck.State(items = passed).ready)
        val optionalMissing = passed + (TripCheck.Item.TRANSLATE_GOOGLE to TripCheck.Status.Missing("30 MB"))
        assertTrue(TripCheck.State(items = optionalMissing).ready)
        val npuNotHere = passed + (TripCheck.Item.SPEECH_NPU to TripCheck.Status.NotNeeded("no NPU"))
        assertTrue(TripCheck.State(items = npuNotHere).ready)
        val voiceMissing = passed + (TripCheck.Item.VOICE_CHINESE to TripCheck.Status.Missing("167 MB"))
        assertTrue(!TripCheck.State(items = voiceMissing).ready)
        assertEquals(listOf(TripCheck.Item.VOICE_CHINESE), TripCheck.State(items = voiceMissing).missing)
        val untested = passed + (TripCheck.Item.SPEECH_CHINESE to TripCheck.Status.Present)
        assertTrue(!TripCheck.State(items = untested).ready)
    }
}
