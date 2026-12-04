package com.voicepad.app.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityTierTest {

    // region Static detection

    @Test
    fun `low ram forces lite`() {
        assertEquals(
            CapabilityTier.LITE,
            CapabilityDetector.detect(totalRamBytes = 2_000_000_000L, cores = 8, abis = listOf("arm64-v8a")),
        )
    }

    @Test
    fun `few cores force lite`() {
        assertEquals(
            CapabilityTier.LITE,
            CapabilityDetector.detect(totalRamBytes = 8_000_000_000L, cores = 3, abis = listOf("arm64-v8a")),
        )
    }

    @Test
    fun `no 64 bit abi forces lite`() {
        assertEquals(
            CapabilityTier.LITE,
            CapabilityDetector.detect(totalRamBytes = 8_000_000_000L, cores = 8, abis = listOf("armeabi-v7a")),
        )
    }

    @Test
    fun `plenty of everything is full`() {
        assertEquals(
            CapabilityTier.FULL,
            CapabilityDetector.detect(totalRamBytes = 8_000_000_000L, cores = 8, abis = listOf("arm64-v8a")),
        )
    }

    @Test
    fun `unknown ram does not force lite on its own`() {
        assertEquals(
            CapabilityTier.FULL,
            CapabilityDetector.detect(totalRamBytes = 0L, cores = 8, abis = listOf("x86_64")),
        )
    }

    @Test
    fun `x86_64 counts as 64 bit`() {
        assertEquals(
            CapabilityTier.FULL,
            CapabilityDetector.detect(totalRamBytes = 8_000_000_000L, cores = 8, abis = listOf("x86_64")),
        )
    }

    // endregion

    // region RTF threshold

    @Test
    fun `rtf needs a full window before locking`() {
        assertFalse(CapabilityDetector.shouldLockLite(listOf(2.0, 2.0)))
    }

    @Test
    fun `rtf at or below threshold does not lock`() {
        assertFalse(CapabilityDetector.shouldLockLite(listOf(1.5, 1.5, 1.5)))
        assertFalse(CapabilityDetector.shouldLockLite(listOf(1.0, 1.2, 1.4)))
    }

    @Test
    fun `rtf above threshold over the window locks`() {
        assertTrue(CapabilityDetector.shouldLockLite(listOf(1.6, 1.6, 1.6)))
    }

    @Test
    fun `one fast turn in the window does not lock`() {
        assertFalse(CapabilityDetector.shouldLockLite(listOf(2.0, 2.0, 2.0, 0.5)))
    }

    // endregion

    // region recommendedFor under LITE

    @Test
    fun `lite never recommends a heavy model for asian english`() {
        for (pair in listOf("en" to "zh", "en" to "ja", "en" to "ko", "zh" to "yue")) {
            val choice = EngineChoice.recommendedFor(pair.first, pair.second, emptySet(), CapabilityTier.LITE)
            assertFalse("$pair -> $choice is too heavy", choice.tooHeavyForLite)
        }
    }

    @Test
    fun `lite picks sense voice for english and chinese`() {
        assertEquals(
            EngineChoice.SENSE_VOICE,
            EngineChoice.recommendedFor("en", "zh", emptySet(), CapabilityTier.LITE),
        )
    }

    @Test
    fun `lite english only still starts with sense voice`() {
        assertEquals(
            EngineChoice.SENSE_VOICE,
            EngineChoice.recommendedFor("en", "en", emptySet(), CapabilityTier.LITE),
        )
    }

    @Test
    fun `lite falls back to sense voice for a european pair`() {
        // No light model understands French; fall back to SenseVoice rather than turbo/small.
        assertEquals(
            EngineChoice.SENSE_VOICE,
            EngineChoice.recommendedFor("en", "fr", emptySet(), CapabilityTier.LITE),
        )
    }

    @Test
    fun `lite prefers an installed light model`() {
        assertEquals(
            EngineChoice.WHISPER_BASE_EN,
            EngineChoice.recommendedFor("en", "en", setOf(EngineChoice.WHISPER_BASE_EN), CapabilityTier.LITE),
        )
    }

    @Test
    fun `full behavior is unchanged for asian english`() {
        assertEquals(
            EngineChoice.AUTO_ASIAN,
            EngineChoice.recommendedFor("en", "zh", emptySet(), CapabilityTier.FULL),
        )
    }

    // endregion
}
