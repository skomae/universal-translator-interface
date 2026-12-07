package com.voicepad.app.transcription

/**
 * The README written into the user's model folder.
 *
 * A folder picked on a phone is awkward to read on that phone, so the name of
 * the file to fetch and where it comes from live next to the files themselves:
 * open the folder on a computer and everything needed to fetch a model by
 * hand is there. Written when the folder is chosen and again from Settings.
 */
object ModelReadme {
    const val NAME = "README.txt"

    val TEXT: String = """
        Universal Translator — model folder

        This folder holds the speech models the app uses. If the app can't download
        them (no network, or the download site is blocked), you can install them by
        hand:

        1. On a computer that can reach github.com, download the file(s) below.
        2. Copy the .tar.bz2 file(s) into this folder. Do NOT unzip them.
        3. Open the app; it finds them here and unpacks them instead of downloading.

        Speech models (https://github.com/k2-fsa/sherpa-onnx/releases — "asr-models"):

          sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2
            Chinese, English, Japanese, Korean, Cantonese.
            sha256 7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e

          sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2
            English (used with the Chinese pair).
            sha256 1495e91b59d7fc53ddca91f3431758ec99f8fa253fdb0e1e851be0f72b14b0f9

          sherpa-onnx-whisper-turbo.tar.bz2
            All languages (only needed for universal mode).
            (no checksum published by the provider)

        Voices (https://github.com/k2-fsa/sherpa-onnx/releases — "tts-models"):

          vits-melo-tts-zh_en.tar.bz2
            Chinese speech.
            sha256 e58351ed7149f290a54534538badd4077cdbe6fddc964b24d0bee870415d1514

          kitten-nano-en-v0_8-int8.tar.bz2
            English speech.
            sha256 6fa5be852612ce761094ba74ee6123b4fc4acfefa79bf64dc63acae4a83af2fd

        Checksums are for reference only; the app does not check them.
    """.trimIndent() + "\n"
}
