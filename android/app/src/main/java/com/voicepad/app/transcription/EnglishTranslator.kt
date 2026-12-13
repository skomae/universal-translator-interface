package com.voicepad.app.transcription

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.voicepad.app.BergamotTranslator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device translation to English with Google ML Kit (and, for Chinese ↔
 * English, the fully-offline Bergamot engine), plus romanisation; conversation
 * mode also uses it between any two languages.
 *
 * Each ML Kit pair's model (~30 MB) downloads the first time it's needed;
 * after that, translation works offline. Downloaded packs are kept in the
 * user's model folder when one is chosen (see [MlKitTranslationModels]), so a
 * reinstall doesn't download them again. The Bergamot zh↔en models are bundled
 * assets unpacked into the files dir the first time they're used.
 */
class EnglishTranslator(private val context: Context) {
    data class Result(val language: String?, val english: String?, val romanization: String?)

    /** Which engine to use. ConversationController keeps this in sync with Settings. */
    @Volatile
    var translationEngine: TranslationEngine = TranslationEngine.AUTO

    private val languageId by lazy { LanguageIdentification.getClient() }
    private val translators = mutableMapOf<String, Translator>()
    private val romanizer = DeviceRomanizer.romanizer
    private val bergamot = BergamotTranslator()

    private val restoreMutex = Mutex()
    private var restored = false

    /** True when the Bergamot library loaded and its models are (or will be) available. */
    val bergamotAvailable: Boolean by lazy {
        BergamotTranslator.available && BergamotModels.isAvailable(context)
    }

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
     * reported, if anything. Returns language null/\"en\" with no English when
     * no translation is needed. Throws if translation was needed but failed.
     */
    suspend fun translate(text: String, modelLanguage: String?): Result {
        val guess = runCatching { languageId.identifyLanguage(text).await() }.getOrNull()
        val language = LanguageTags.decide(modelLanguage, guess, text)
        if (language == null || LanguageTags.isEnglish(language)) return Result(language, null, null)

        val romanization = romanizer.romanize(language, text)
        val english = translateToEnglish(language, text)
        return Result(language, english, romanization)
    }

    /**
     * Translates [text] as [language] into English without identifying it again:
     * the reader said what they heard, and that outranks any guess. Null English
     * with a romanisation means no pack exists for it on this phone.
     */
    suspend fun translateAs(text: String, language: String): Result {
        if (LanguageTags.isEnglish(language)) return Result(language, null, null)
        val romanization = romanizer.romanize(language, text)
        val source = if (language == "yue") "zh" else language
        // ML Kit has no pack for many of the ~40 languages Whisper hears; Chinese
        // still works on a de-Googled phone thanks to Bergamot.
        if (!canTranslate(language) && !(source == "zh" && bergamotAvailable)) {
            return Result(language, null, romanization)
        }
        val english = translateToEnglish(language, text)
        return Result(language, english, romanization)
    }

    /** Turns [language] text into English, picking the engine per the current setting. */
    private suspend fun translateToEnglish(language: String, text: String): String =
        translatePair(language, "en", text)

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

    private suspend fun mlKitEnglish(from: String, text: String): String {
        restorePacks()
        val translator = englishClient(from)
        ensurePacks(listOf(from, "en"), translator)
        return translator.translate(text).await()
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

    private suspend fun mlKitTranslate(from: String, to: String, text: String): String {
        restorePacks()
        val client = pairClient(from, to)
        ensurePacks(listOf(from, to), client)
        return client.translate(text).await()
    }

    /**
     * Makes sure [client]'s packs are on the phone without ever waiting on a
     * network that may be blocked: when every pack is already downloaded the
     * download call is skipped entirely (behind a firewall it could hang
     * instead of failing), and a real download gives up after
     * [DOWNLOAD_TIMEOUT_MS] so the caller can fall back to Bergamot.
     */
    private suspend fun ensurePacks(languages: List<String>, client: Translator) {
        if (packsDownloaded(languages)) return
        download(client)
    }

    /** Downloads [client]'s packs; a timeout is reported as a failure, not as a cancellation. */
    private suspend fun download(client: Translator) {
        try {
            withTimeout(DOWNLOAD_TIMEOUT_MS) {
                client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw IllegalStateException("Couldn't download Google's translation pack (no connection?).", e)
        }
        savePacks()
    }

    /**
     * Whether ML Kit's packs for every one of [languages] are on this phone
     * (English is built in). Reads local state only; never touches the network.
     */
    suspend fun packsDownloaded(languages: List<String>): Boolean {
        restorePacks()
        val manager = RemoteModelManager.getInstance()
        for (language in languages) {
            val code = TranslateLanguage.fromLanguageTag(if (language == "yue") "zh" else language) ?: return false
            if (code == TranslateLanguage.ENGLISH || code in knownPacks) continue
            val model = TranslateRemoteModel.Builder(code).build()
            val present = runCatching { withTimeout(LOCAL_CHECK_TIMEOUT_MS) { manager.isModelDownloaded(model).await() } }
                .getOrDefault(false)
            if (!present) return false
            knownPacks += code
        }
        return true
    }

    /** Packs seen on the phone already, so each turn doesn't ask ML Kit again. */
    private val knownPacks: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    /**
     * Downloads ML Kit's pack for [language] now (the trip check's "get
     * everything" button). Throws if it can't, within [DOWNLOAD_TIMEOUT_MS].
     */
    suspend fun downloadPack(language: String) {
        if (packsDownloaded(listOf(language))) return
        if (LanguageTags.isEnglish(language)) return
        download(englishClient(language))
    }

    /**
     * Translates [text] with Bergamot only (the trip check's self-test): proves
     * the bundled offline engine works on this phone, whatever the setting.
     */
    suspend fun bergamotOnly(text: String, from: String, to: String): String = bergamotTranslate(from, to, text)

    /** Translates [text] with ML Kit only, never downloading (the trip check's self-test). */
    suspend fun mlKitOnly(text: String, from: String, to: String): String {
        check(packsDownloaded(listOf(from, to))) { "Google's translation pack isn't on this phone." }
        return pairClient(from, to).translate(text).await()
    }

    /** Downloads what translating between [a] and [b] needs (both directions), so the first turn isn't slow. */
    suspend fun prepare(a: String, b: String) {
        // Bergamot skips Google entirely: its models are bundled assets, not downloads.
        if (translationEngine == TranslationEngine.BERGAMOT) {
            if (isZhEnPair(a, b)) BergamotModels.ensureUnpacked(context)
            return
        }
        try {
            ensurePacks(listOf(a, b), pairClient(a, b))
            ensurePacks(listOf(b, a), pairClient(b, a))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // No Google (or no network): Chinese ↔ English still works offline through Bergamot.
            if (isZhEnPair(a, b) && bergamotAvailable) {
                BergamotModels.ensureUnpacked(context)
                return
            }
            throw e
        }
    }

    /**
     * Downloads what Universal mode needs for [source]: the pack that turns it
     * into English. English needs nothing; other languages download on first use.
     */
    suspend fun prepareEnglish(source: String) {
        val code = LanguageTags.fromModel(source)
        if (code == null || LanguageTags.isEnglish(code)) return
        // Bergamot skips Google entirely: its models are bundled assets, not downloads.
        if (translationEngine == TranslationEngine.BERGAMOT) {
            if (isZhEnPair(code, "en")) BergamotModels.ensureUnpacked(context)
            return
        }
        try {
            ensurePacks(listOf(code, "en"), englishClient(code))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (isZhEnPair(code, "en") && bergamotAvailable) {
                BergamotModels.ensureUnpacked(context)
                return
            }
            throw e
        }
    }

    /** Translates [text] from [from] to [to]. Throws if it can't. */
    suspend fun translate(text: String, from: String, to: String): String {
        if (from == to || (from == "yue" && to == "zh") || (from == "zh" && to == "yue")) return text
        return translatePair(from, to, text)
    }

    /** Routes one translation through the engine the setting picks for (from,to). */
    private suspend fun translatePair(from: String, to: String, text: String): String {
        val src = if (from == "yue") "zh" else from
        val dst = if (to == "yue") "zh" else to
        return when (resolveEngine(from, to, translationEngine, bergamotAvailable)) {
            TranslationEngine.BERGAMOT -> bergamotTranslate(src, dst, text)
            TranslationEngine.MLKIT -> mlKitTranslate(from, to, text)
            // A turn never waits on a download: with Google's packs missing, Chinese ↔ English
            // goes straight to the bundled Bergamot engine (the packs come with "Get everything").
            TranslationEngine.AUTO -> if (bergamotAvailable && !packsDownloaded(listOf(from, to))) {
                bergamotTranslate(src, dst, text)
            } else {
                tryMlKitThenBergamot(
                    { mlKitTranslate(from, to, text) },
                    { bergamotTranslate(src, dst, text) },
                )
            }
        }
    }

    /** ML Kit first, and when it can't (no Google / failed download), Bergamot. */
    private suspend fun tryMlKitThenBergamot(mlKit: suspend () -> String, bergamot: suspend () -> String): String =
        try {
            mlKit()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (bergamotAvailable) bergamot() else throw e
        }

    /** Runs the Bergamot engine for one Chinese ↔ English direction. */
    private suspend fun bergamotTranslate(from: String, to: String, text: String): String {
        if (!bergamotAvailable) throw UnsupportedOperationException("Offline translation isn't available on this phone.")
        BergamotModels.ensureUnpacked(context)
        val pair = when {
            from == "zh" && to == "en" -> "zhen"
            from == "en" && to == "zh" -> "enzh"
            else -> throw UnsupportedOperationException("Offline translation only covers Chinese ↔ English.")
        }
        val config = BergamotModels.configPath(context, pair)
        return withContext(Dispatchers.IO) {
            // The native engine can throw spdlog/logger errors (e.g. "logger with
            // name 'General' already exists") from its own re-initialisation. Don't
            // leak that raw message to the reader: report a clean, stable failure
            // and let the transcript keep its romanisation instead of crashing.
            try {
                bergamot.nativeTranslate(config, text)
            } catch (e: Throwable) {
                throw UnsupportedOperationException("Offline translation isn't available right now.", e)
            }
        }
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

/** Longest wait for an ML Kit pack download before giving up (a blocked network can hang). */
private const val DOWNLOAD_TIMEOUT_MS = 90_000L
/** Asking ML Kit what is on the phone is local; this only guards against a stuck call. */
private const val LOCAL_CHECK_TIMEOUT_MS = 5_000L

/**
 * Normalises Cantonese to written Chinese and reports whether the pair is
 * Chinese ↔ English, the only pair Bergamot can translate.
 */
internal fun isZhEnPair(from: String, to: String): Boolean {
    val a = if (from == "yue") "zh" else from
    val b = if (to == "yue") "zh" else to
    return (a == "zh" && b == "en") || (a == "en" && b == "zh")
}

/**
 * Which engine should attempt a (from,to) translation first. BERGAMOT is only
 * chosen when it is selected AND available AND the pair is zh↔en; AUTO means
 * \"ML Kit first, Bergamot on failure\" and only for zh↔en. Everything else
 * resolves to ML Kit.
 */
internal fun resolveEngine(
    from: String,
    to: String,
    selected: TranslationEngine,
    bergamotAvailable: Boolean,
): TranslationEngine = when (selected) {
    TranslationEngine.BERGAMOT -> if (isZhEnPair(from, to) && bergamotAvailable) TranslationEngine.BERGAMOT else TranslationEngine.MLKIT
    TranslationEngine.MLKIT -> TranslationEngine.MLKIT
    TranslationEngine.AUTO -> if (isZhEnPair(from, to)) TranslationEngine.AUTO else TranslationEngine.MLKIT
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
