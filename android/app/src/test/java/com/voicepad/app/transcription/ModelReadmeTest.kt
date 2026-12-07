package com.voicepad.app.transcription

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The README is the whole instruction sheet for a phone with no access to the
 * download site, so it has to name every file the app can unpack and say
 * where it comes from.
 */
class ModelReadmeTest {

    @Test
    fun `lists the files to fetch with their checksums`() {
        val text = ModelReadme.TEXT
        listOf(
            "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2" to
                "7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e",
            "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2" to
                "1495e91b59d7fc53ddca91f3431758ec99f8fa253fdb0e1e851be0f72b14b0f9",
            "sherpa-onnx-whisper-turbo.tar.bz2" to null,
            "vits-melo-tts-zh_en.tar.bz2" to
                "e58351ed7149f290a54534538badd4077cdbe6fddc964b24d0bee870415d1514",
            "kitten-nano-en-v0_8-int8.tar.bz2" to
                "6fa5be852612ce761094ba74ee6123b4fc4acfefa79bf64dc63acae4a83af2fd",
        ).forEach { (file, sha) ->
            assertTrue("README does not name $file", text.contains(file))
            if (sha != null) assertTrue("README does not give the checksum of $file", text.contains("sha256 $sha"))
        }
    }

    @Test
    fun `names the release pages the files come from`() {
        assertTrue(ModelReadme.TEXT.contains("https://github.com/k2-fsa/sherpa-onnx/releases"))
        assertTrue(ModelReadme.TEXT.contains("\"asr-models\""))
        assertTrue(ModelReadme.TEXT.contains("\"tts-models\""))
    }

    @Test
    fun `says to copy the archives in without unzipping them`() {
        assertTrue(ModelReadme.TEXT.contains("Do NOT unzip them"))
    }

    @Test
    fun `names the archives the app actually installs`() {
        // A typo here would leave a file in the folder that is never recognised.
        assertTrue(ModelReadme.TEXT.contains("${EngineChoice.SENSE_VOICE.archive}.tar.bz2"))
        assertTrue(ModelReadme.TEXT.contains("${EngineChoice.PARAKEET_V3.archive}.tar.bz2"))
        assertTrue(ModelReadme.TEXT.contains("${EngineChoice.WHISPER_TURBO.archive}.tar.bz2"))
    }
}
