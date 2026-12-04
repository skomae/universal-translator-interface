package com.voicepad.app

/**
 * Thin JNI wrapper around the pre-built Bergamot (Marian) NMT engine. The
 * native library `libbergamot_translator.so` ships only for arm64-v8a; on
 * other ABIs (the x86_64 emulator) it is absent, so [available] stays false
 * and callers no-op instead of crashing.
 *
 * The single entry point is a hand-written JNI function whose mangled name is
 * `Java_com_voicepad_app_BergamotTranslator_nativeTranslate`, binding to the
 * instance method [nativeTranslate] below.
 */
class BergamotTranslator {
    external fun nativeTranslate(modelConfigYamlPath: String, inputText: String): String

    companion object {
        /** True when the native library loaded (arm64-v8a only). */
        val available: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
            runCatching { System.loadLibrary("bergamot_translator") }.isSuccess
        }
    }
}
