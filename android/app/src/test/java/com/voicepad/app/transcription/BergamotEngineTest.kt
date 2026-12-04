package com.voicepad.app.transcription

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Engine resolution is a pure function, so the choice can be tested without
 * the native Bergamot library or Android — exactly what a JVM unit test needs.
 */
class BergamotEngineTest {
    @Test
    fun `zh to en with bergamot selected resolves to bergamot`() {
        assertEquals(TranslationEngine.BERGAMOT, resolveEngine("zh", "en", TranslationEngine.BERGAMOT, true))
        assertEquals(TranslationEngine.BERGAMOT, resolveEngine("en", "zh", TranslationEngine.BERGAMOT, true))
    }

    @Test
    fun `non chinese pair with bergamot selected falls back to mlkit`() {
        assertEquals(TranslationEngine.MLKIT, resolveEngine("en", "es", TranslationEngine.BERGAMOT, true))
        assertEquals(TranslationEngine.MLKIT, resolveEngine("fr", "en", TranslationEngine.BERGAMOT, true))
    }

    @Test
    fun `bergamot selected but unavailable falls back to mlkit`() {
        assertEquals(TranslationEngine.MLKIT, resolveEngine("zh", "en", TranslationEngine.BERGAMOT, false))
    }

    @Test
    fun `mlkit selected always uses mlkit`() {
        assertEquals(TranslationEngine.MLKIT, resolveEngine("zh", "en", TranslationEngine.MLKIT, true))
        assertEquals(TranslationEngine.MLKIT, resolveEngine("en", "es", TranslationEngine.MLKIT, true))
    }

    @Test
    fun `auto uses mlkit for non chinese and auto for chinese`() {
        assertEquals(TranslationEngine.MLKIT, resolveEngine("en", "es", TranslationEngine.AUTO, true))
        assertEquals(TranslationEngine.AUTO, resolveEngine("zh", "en", TranslationEngine.AUTO, true))
    }

    @Test
    fun `cantonese normalises to chinese for the pair check`() {
        assertEquals(TranslationEngine.BERGAMOT, resolveEngine("yue", "en", TranslationEngine.BERGAMOT, true))
        assertEquals(TranslationEngine.BERGAMOT, resolveEngine("en", "yue", TranslationEngine.BERGAMOT, true))
        assertEquals(TranslationEngine.AUTO, resolveEngine("yue", "en", TranslationEngine.AUTO, true))
    }

    @Test
    fun `isZhEnPair only matches chinese and english`() {
        assertEquals(true, isZhEnPair("zh", "en"))
        assertEquals(true, isZhEnPair("en", "zh"))
        assertEquals(true, isZhEnPair("yue", "en"))
        assertEquals(false, isZhEnPair("zh", "zh"))
        assertEquals(false, isZhEnPair("en", "fr"))
    }
}
