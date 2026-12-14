package com.voicepad.app.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NpuSettingsTest {
    @Test
    fun `npu final pass is off by default`() {
        assertFalse(NpuSettings.DEFAULT_ENABLED)
        assertEquals("npu", NpuSettings.PREF_KEY)
    }

    @Test
    fun `only a supported chip and a passing probe leave a live switch`() {
        val supported = NpuSettings.gate(chipAllowed = true, supported = true)
        assertEquals(NpuSettings.Gate.Supported, supported)
        assertTrue(supported.actionable)

        val unsupportedChip = NpuSettings.gate(chipAllowed = false, supported = false)
        assertEquals(NpuSettings.Gate.ChipUnsupported, unsupportedChip)
        assertFalse(unsupportedChip.actionable)

        val probeFailed = NpuSettings.gate(chipAllowed = true, supported = false)
        assertEquals(NpuSettings.Gate.ProbeFailed, probeFailed)
        assertFalse(probeFailed.actionable)
    }
}
