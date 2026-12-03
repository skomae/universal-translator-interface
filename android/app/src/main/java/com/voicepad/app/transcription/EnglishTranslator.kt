package com.voicepad.app.transcription

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device translation to English with Google ML Kit, plus romanisation;
 * conversation mode also uses it between any two languages.
 * Each language pair's model (~30 MB) downloads the first time it's needed;
 * after that, translation works offline. Downloaded packs are kept in the
 * user's model folder when one is chosen (see [MlKitTranslationModels]), so
 * a reinstall doesn't download them again.
 */
class EnglishTranslator(private val context: Context) {
    data class Result(val language: String?, val english: String?, val romanization: String?)

    private val languageId by lazy { LanguageIdentification.getClient() }
    private val translators = mutableMapOf<String, Translator>()
    private val romanizer = DeviceRomanizer.romanizer

    private val restoreMutex = Mutex()
    private var restored = false

    /**
     * Copies the packs kept in the model folder back before ML Kit is first
     * used: without its files ML Kit downloads them again. Cheap when there's
     * nothing to restore.
     */
    private suspend fun restorePacks() {
        if (restored) return
        restoreMutex.withLock {
            if (restored) return@withLock
            MlKitTranslationModels.restore(context)
            restored = true
        }
    }

    /** Keeps a freshly downloaded pack in the model folder. */
    private fun savePacks() = MlKitTranslationModels.saveAll(context)

    /**
     * Translates [text] to English. [modelLanguage] is what the speech model
     * reported, if anything. Returns language null/"en" with no English when
     * no translation is needed. Throws if translation was needed but failed.
     */
    suspend fun translate(text: String, modelLanguage: String?): Result {
        restorePacks()
        val guess = runCatching { languageId.identifyLanguage(text).await() }.getOrNull()
        val language = LanguageTags.decide(modelLanguage, guess, text)
        if (language == null || LanguageTags.isEnglish(language)) return Result(language, null, null)

        val romanization = romanizer.romanize(language, text)
        // ML Kit translates written Chinese; Cantonese text is written the same way.
        val translator = englishClient(language)
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        savePacks()
        val english = translator.translate(text).await()
        return Result(language, english, romanization)
    }

    /**
     * Translates [text] as [language] into English without identifying it again:
     * the reader said what they heard, and that outranks any guess. Null English
     * with a romanisation means no pack exists for it on this phone.
     */
    suspend fun translateAs(text: String, language: String): Result {
        restorePacks()
        if (LanguageTags.isEnglish(language)) return Result(language, null, null)
        val romanization = romanizer.romanize(language, text)
        if (!canTranslate(language)) return Result(language, null, romanization)
        val translator = englishClient(language)
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        savePacks()
        return Result(language, translator.translate(text).await(), romanization)
    }

    /** The client that translates [from] into English (ML Kit has no English→English pack). */
    private fun englishClient(from: String): Translator {
        // ML Kit translates written Chinese; Cantonese text is written the same way.
        val source = TranslateLanguage.fromLanguageTag(if (from == "yue") "zh" else from)
            ?: throw UnsupportedOperationException("Translation from ${LanguageTags.displayName(from)} isn't supported on-device.")
        return translators.getOrPut(source) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(source)
                    .setTargetLanguage(TranslateLanguage.ENGLISH)
                    .build()
            )
        }
    }

    // Conversation mode translates both ways between any two languages.

    private val pairTranslators = mutableMapOf<String, Translator>()

    private fun pairClient(from: String, to: String): Translator {
        fun mlKit(code: String) = TranslateLanguage.fromLanguageTag(if (code == "yue") "zh" else code)
            ?: throw UnsupportedOperationException("Translation for ${LanguageTags.displayName(code)} isn't supported on-device.")
        val source = mlKit(from)
        val target = mlKit(to)
        return pairTranslators.getOrPut("$source>$target") {
            Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        }
    }

    /** Downloads what translating between [a] and [b] needs (both directions), so the first turn isn't slow. */
    suspend fun prepare(a: String, b: String) {
        restorePacks()
        pairClient(a, b).downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        pairClient(b, a).downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        savePacks()
    }

    /**
     * Downloads what Universal mode needs for [source]: the pack that turns it
     * into English. English needs nothing; other languages download on first use.
     */
    suspend fun prepareEnglish(source: String) {
        val code = LanguageTags.fromModel(source)
        if (code == null || LanguageTags.isEnglish(code)) return
        restorePacks()
        englishClient(code).downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        savePacks()
    }

    /** Translates [text] from [from] to [to]. Throws if it can't. */
    suspend fun translate(text: String, from: String, to: String): String {
        if (from == to || (from == "yue" && to == "zh") || (from == "zh" && to == "yue")) return text
        restorePacks()
        val client = pairClient(from, to)
        client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        savePacks()
        return client.translate(text).await()
    }

    /** The text detector's guesses for [text], with confidence (0..1). */
    suspend fun languageCandidates(text: String): List<Pair<String, Float>> {
        restorePacks()
        return runCatching { languageId.identifyPossibleLanguages(text).await() }.getOrNull()
            ?.map { it.languageTag to it.confidence }
            .orEmpty()
    }

    /** Pinyin or other Latin letters for [text] in [language], or null. */
    fun romanize(language: String, text: String): String? = romanizer.romanize(language, text)

    /** Whether ML Kit has a translation pack for [language] at all (Whisper hears ~40 more it doesn't). */
    fun canTranslate(language: String?): Boolean {
        if (language == null) return false
        val code = if (language == "yue") "zh" else language
        return TranslateLanguage.fromLanguageTag(code) != null
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
