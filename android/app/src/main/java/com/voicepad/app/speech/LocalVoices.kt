package com.voicepad.app.speech

import android.content.Context
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.voicepad.app.transcription.InstallSource
import com.voicepad.app.transcription.ModelDownloads
import com.voicepad.app.transcription.ModelArchivePaths
import com.voicepad.app.transcription.ModelFolder
import com.voicepad.app.transcription.TarBz2
import com.voicepad.models.ModelSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Speech voices that run on the phone through sherpa-onnx. MeloTTS ships in
 * the full APK and reads Mandarin, Cantonese and English; Kitten is a tiny
 * dedicated English voice, offered as an optional download (proprietary, so
 * never bundled). Both were checked by synthesising sentences and
 * transcribing the result back with SenseVoice, which recovered the text
 * exactly.
 */
enum class LocalVoice(
    /** Release asset under k2-fsa/sherpa-onnx `tts-models`. */
    val archive: String,
    val displayName: String,
    val sizeLabel: String,
    /** Languages this voice is used for (the others go to the phone's voice). */
    val languages: Set<String>,
    /** The archive's exact size, and its SHA-256 where GitHub states one. */
    val bytes: Long,
    val sha256: String? = null,
    /** Shipped inside the full/zh-en APK's assets; false = download-only. */
    val bundled: Boolean = true,
) {
    /**
     * KittenTTS nano v0.8 (int8): tiny, fast and English-only; needs its
     * pronunciation dictionary. Proprietary, so it is not bundled — an
     * optional download from Settings (or a folder drop), and the nicer
     * English voice once it is on the phone.
     */
    KITTEN_EN(
        "kitten-nano-en-v0_8-int8", "Kitten (English)", "37 MB", setOf("en"),
        bytes = 31_220_690, sha256 = "6fa5be852612ce761094ba74ee6123b4fc4acfefa79bf64dc63acae4a83af2fd",
        bundled = false,
    ),

    /**
     * MeloTTS Chinese + English: the bundled voice for both sides of the
     * pair. Its smaller int8 model in the archive fails to load, so the full
     * one is kept. Cantonese is written the same way as Mandarin, so the same
     * voice speaks yue.
     */
    MELO_ZH("vits-melo-tts-zh_en", "MeloTTS (Chinese + English)", "167 MB", setOf("zh", "yue", "en"), bytes = 167_006_755);

    val source get() = ModelSource("$BASE/$archive.tar.bz2", bytes, sha256)

    companion object {
        const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"
        /** Kitten's English pronunciation dictionary, a separate download. */
        val ENGLISH_LEXICON = ModelSource(
            "$BASE/lexicon-en-us.txt",
            bytes = 6_305_773,
            sha256 = "8b67ae549a465eee78f92ecb74644ad90c3c58ce65f19c68baf85878a10ef73a",
        )
        /** The same dictionary, as a separate download (it is no longer bundled). */
        const val ENGLISH_LEXICON_ASSET = "voices/lexicon-en-us.txt"

        /**
         * The voice that speaks [language] on a phone where [isInstalled] says
         * what it holds: an installed download wins (Kitten, once fetched, is
         * the nicer English), otherwise the bundled voice. Null when no local
         * voice covers the language — the phone's own voice speaks those.
         */
        fun spokenFor(language: String, isInstalled: (LocalVoice) -> Boolean): LocalVoice? {
            val candidates = entries.filter { language in it.languages }
            return candidates.firstOrNull(isInstalled) ?: candidates.firstOrNull { it.bundled }
        }
    }
}

/** Downloads and unpacks local voices into app storage. */
class LocalVoiceFiles(private val context: Context) {
    private val root = File(context.filesDir, "voices").apply { mkdirs() }
    private val downloads = ModelDownloads.get(context)
    /** One install per voice at a time. */
    private val installing = ConcurrentHashMap<LocalVoice, Mutex>()

    fun directory(voice: LocalVoice) = File(root, voice.archive)

    /**
     * Whether [voice] can speak. Builds up to 1.5.1 marked a bundled Kitten
     * complete without its dictionary, which it can't load without, so the
     * marker alone isn't enough: [install] then adds what is missing.
     */
    fun isInstalled(voice: LocalVoice) = isMarked(voice) && hasDictionary(voice, directory(voice))

    private fun isMarked(voice: LocalVoice) = File(directory(voice), ".complete").exists()

    fun discard(voice: LocalVoice) = directory(voice).deleteRecursively()

    /** Files kept from the archive (paths below its top folder). */
    private fun wanted(voice: LocalVoice, path: String): Boolean = when (voice) {
        // The espeak data in the archive is unused: the dictionary replaces it.
        LocalVoice.KITTEN_EN -> path in setOf("model.int8.onnx", "voices.bin", "tokens.txt")
        LocalVoice.MELO_ZH -> path == "model.onnx" || path == "lexicon.txt" || path == "tokens.txt" ||
            path.endsWith(".fst") || path.startsWith("dict/")
    }

    /**
     * Installs [voice] (and its dictionary); [progress] reports 0..1.
     * [onSource] says whether the files come from the phone (the model folder
     * or the APK's assets) or from the network, so the UI can be worded
     * "installing" instead of "downloading". It defaults to silence, and a
     * caller that never hears it should assume the network. [onSource] comes
     * before [progress] so the trailing-lambda call style keeps binding to
     * the progress callback.
     */
    suspend fun install(voice: LocalVoice, onSource: (InstallSource) -> Unit = {}, progress: (Double) -> Unit) =
        installing.getOrPut(voice) { Mutex() }.withLock {
            if (isInstalled(voice)) return@withLock
            installFromBestSource(voice, onSource, progress)
            // Installed another way, the start of an earlier download is no longer needed.
            downloads.discard(voice.source)
        }

    private suspend fun installFromBestSource(voice: LocalVoice, onSource: (InstallSource) -> Unit, progress: (Double) -> Unit) = withContext(Dispatchers.IO) {
        val target = directory(voice)
        val folder = ModelFolder.get(context)
        // Unpacked by an older build that left the dictionary out.
        if (isMarked(voice)) {
            addDictionary(voice, target, onSource, progress)
            progress(1.0)
            return@withContext
        }
        if (folder.restore(ModelArchivePaths.directory(ModelArchivePaths.VOICES, voice.archive), target)) {
            onSource(InstallSource.LOCAL)
            // The copy in the folder may come from such a build too.
            addDictionary(voice, target, onSource, progress)
            progress(1.0)
            return@withContext
        }
        // A .tar.bz2 copied into that folder by hand: the way in when the
        // download site can't be reached. Unpacked exactly as a download is.
        if (installFromFolderArchive(voice, target, folder, onSource)) {
            progress(1.0)
            return@withContext
        }
        target.deleteRecursively()
        target.mkdirs()
        // The full build ships the voices inside the APK; unpack that before
        // spending a download on them.
        if (unpackBundled(voice, target, onSource)) {
            addDictionary(voice, target, onSource, progress)
            finishInstall(voice, target, folder)
            progress(1.0)
            return@withContext
        }
        target.deleteRecursively()
        target.mkdirs()
        val extra = if (voice == LocalVoice.KITTEN_EN) 0.15 else 0.0
        onSource(InstallSource.NETWORK)
        downloads.fetchAndUnpack(voice.source, voice.displayName, { p -> progress(p * (1 - extra)) }) { input ->
            // Runs again if the download has to start over.
            target.deleteRecursively()
            target.mkdirs()
            unpack(voice, target, input)
        }
        addDictionary(voice, target, onSource) { p -> progress(1 - extra + p * extra) }
        finishInstall(voice, target, folder)
        progress(1.0)
    }

    /**
     * Unpacks `voices/<archive>.tar.bz2` from the user's folder into [target],
     * then mirrors the result back as the unpacked directory, so the next
     * install takes the fast path above.
     *
     * False when the folder holds no such file, or it can't be unpacked: the
     * caller moves on to the bundled copy or the download. [onSource] hears
     * [InstallSource.LOCAL] once the archive is in hand, and
     * [InstallSource.NETWORK] if Kitten's dictionary has to be fetched.
     */
    private suspend fun installFromFolderArchive(voice: LocalVoice, target: File, folder: ModelFolder, onSource: (InstallSource) -> Unit): Boolean {
        val raw = File(context.cacheDir, "${voice.archive}.tar.bz2")
        raw.delete()
        // A single file: the folder copies it by its path, no listing needed.
        if (!folder.restore(ModelArchivePaths.rawArchive(ModelArchivePaths.VOICES, voice.archive), raw, writeMarker = false)) return false
        // The archive is on the phone now: unpacking, not fetching.
        onSource(InstallSource.LOCAL)
        return try {
            target.deleteRecursively()
            target.mkdirs()
            raw.inputStream().buffered(1 shl 16).use { unpack(voice, target, it) }
            // Kitten's dictionary is a second download, and a voice without it
            // can't speak: take it from the APK or fetch it, or let the normal
            // path report the failure properly.
            addDictionary(voice, target, onSource) {}
            check(File(target, "tokens.txt").exists()) { "The archive held no voice files." }
            finishInstall(voice, target, folder)
            true
        } catch (e: Throwable) {
            // Damaged, or not one of ours: leave nothing half-installed and download instead.
            target.deleteRecursively()
            false
        } finally {
            raw.delete()
        }
    }

    /** Whether [dir] holds the dictionary [voice] needs; only Kitten's comes separately. */
    private fun hasDictionary(voice: LocalVoice, dir: File) =
        voice != LocalVoice.KITTEN_EN || File(dir, LEXICON).length() > 0L

    /**
     * Puts Kitten's dictionary into [target] if it isn't there: from the APK
     * when the build bundled it, else from the network. Written under another
     * name first, so half a dictionary is never taken for a whole one.
     */
    private suspend fun addDictionary(voice: LocalVoice, target: File, onSource: (InstallSource) -> Unit, progress: (Double) -> Unit) {
        if (hasDictionary(voice, target)) return
        val part = File(target, "$LEXICON.part")
        val write: suspend (InputStream) -> Unit = { input -> part.outputStream().use { input.copyTo(it, 1 shl 16) } }
        val bundled = runCatching { context.assets.open(LocalVoice.ENGLISH_LEXICON_ASSET) }.getOrNull()
        if (bundled != null) {
            onSource(InstallSource.LOCAL)
            bundled.use { write(it) }
        } else {
            onSource(InstallSource.NETWORK)
            downloads.fetchAndUnpack(LocalVoice.ENGLISH_LEXICON, voice.displayName, progress, write)
        }
        check(part.length() > 0L && part.renameTo(File(target, LEXICON))) { "Couldn't store the voice's dictionary." }
    }

    private fun finishInstall(voice: LocalVoice, target: File, folder: ModelFolder) {
        File(target, ".complete").writeText(voice.archive)
        folder.saveLater("voices/${voice.archive}", target)
    }

    /**
     * Unpacks `assets/voices/<archive>.tar.bz2` into [target] when the build
     * bundled it. False when there is no such asset (a lite build) or it can't
     * be read; the caller clears any partial files and downloads instead.
     * [onSource] hears [InstallSource.LOCAL] once the asset is open.
     */
    private suspend fun unpackBundled(voice: LocalVoice, target: File, onSource: (InstallSource) -> Unit): Boolean {
        val asset = runCatching { context.assets.open("voices/${voice.archive}.tar.bz2") }.getOrNull()
            ?: return false
        // The voice ships inside the APK: unpacking, not fetching.
        onSource(InstallSource.LOCAL)
        return try {
            asset.use { unpack(voice, target, it) }
            true
        } catch (e: java.io.IOException) {
            // A damaged asset shouldn't wedge the install: fall back to the download.
            false
        }
    }

    /** Extracts the files [wanted] keeps from a `.tar.bz2` stream. */
    private suspend fun unpack(voice: LocalVoice, target: File, input: InputStream) =
        TarBz2.unpack(input, target) { path -> wanted(voice, path) }
}

/** What Kitten's dictionary is called once installed. */
private const val LEXICON = "lexicon.txt"

/** One loaded local voice. Not thread-safe; callers serialise access. */
class LocalSynthesizer(val voice: LocalVoice, dir: File) {
    private val tts: OfflineTts
    /** Words the voice can say (English only; null = no check needed). */
    val knownWords: Set<String>?

    init {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        fun path(name: String) = File(dir, name).absolutePath
        val config = when (voice) {
            LocalVoice.KITTEN_EN -> OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kitten = OfflineTtsKittenModelConfig(
                        model = path("model.int8.onnx"),
                        voices = path("voices.bin"),
                        tokens = path("tokens.txt"),
                        lexicon = path("lexicon.txt"),
                    ),
                    numThreads = threads,
                ),
                maxNumSentences = 1,
            )
            LocalVoice.MELO_ZH -> OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = path("model.onnx"),
                        lexicon = path("lexicon.txt"),
                        tokens = path("tokens.txt"),
                        dictDir = path("dict"),
                    ),
                    numThreads = threads,
                ),
                // Reads dates, numbers and phone numbers properly.
                ruleFsts = listOf("date.fst", "number.fst", "phone.fst").map(::path).filter { File(it).exists() }.joinToString(","),
                maxNumSentences = 1,
            )
        }
        tts = OfflineTts(config = config)
        knownWords = if (voice == LocalVoice.KITTEN_EN) {
            File(dir, "lexicon.txt").bufferedReader().useLines { SpeechText.dictionaryWords(it) }
        } else {
            null
        }
    }

    /** Speech for [text] (already prepared), or null when it came out empty. */
    fun generate(text: String): GeneratedAudio? =
        tts.generate(text, sid = 0, speed = 1f).takeIf { it.samples.isNotEmpty() && it.sampleRate > 0 }

    fun release() = tts.release()
}

/**
 * Writes [this] as a 16-bit mono WAV, scaled so the loudest sample sits near
 * full scale.
 *
 * MeloTTS comes back quiet. Measured with this model, same config: a sentence
 * peaks at -18.8 dBFS, a two-character word at -25.5, a single hanzi at -32 to
 * -38 — so 没 played as a click ("blep") on the phone speaker while the same
 * clip is perfectly good speech (periodicity 0.8-0.9, low zero-crossing rate).
 * Normalising brings all of them to about -0.5 dBFS. Only ever boosts, and the
 * library's own save() does no scaling at all.
 */
fun GeneratedAudio.saveNormalized(file: File): Boolean = runCatching {
    if (samples.isEmpty() || sampleRate <= 0) return@runCatching false
    var peak = 0f
    for (sample in samples) {
        val level = kotlin.math.abs(sample)
        if (level > peak) peak = level
    }
    // A single hanzi needs about +32 dB; the cap stops a near-silent clip's dither
    // being amplified into noise.
    val gain = if (peak > 1e-4f) (0.95f / peak).coerceAtMost(64f) else 1f
    file.outputStream().buffered().use { out ->
        val dataBytes = samples.size * 2
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        header.putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        header.put("data".toByteArray()).putInt(dataBytes)
        out.write(header.array())
        val pcm = java.nio.ByteBuffer.allocate(dataBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (sample in samples) {
            pcm.putShort((sample * gain * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        }
        out.write(pcm.array())
    }
    true
}.getOrDefault(false)
