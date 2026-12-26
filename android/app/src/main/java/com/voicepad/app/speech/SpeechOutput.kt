package com.voicepad.app.speech

import android.content.Context
import com.voicepad.app.CrashGuard
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.edit
import com.voicepad.app.BuildConfig
import com.voicepad.app.DebugLog
import com.voicepad.app.transcription.InstallSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume

/**
 * Says text out loud. Uses a local voice ([LocalVoice]: Kitten for English,
 * MeloTTS for Mandarin and Cantonese) when there is one for the language and
 * it's downloaded, otherwise the phone's own text-to-speech.
 *
 * Every clip is cached as a WAV file (keyed by voice, language and text), so
 * saying something again is instant. Requests play one at a time: [say]
 * replaces what's playing (a tap), [enqueue] waits its turn (reading
 * translations aloud automatically).
 */
class SpeechOutput(private val context: Context) {
    sealed interface VoiceStatus {
        data object NotDownloaded : VoiceStatus
        /** [source] says whether the files are already on the phone or being fetched, so the UI can be worded "installing" vs "downloading". Defaults to the network. */
        data class Downloading(val progress: Double, val source: InstallSource = InstallSource.NETWORK) : VoiceStatus
        data object Ready : VoiceStatus
        data class Failed(val message: String) : VoiceStatus
    }

    data class State(
        /** Id of the request being prepared or played, for the UI's speaker icons. */
        val activeId: String? = null,
        /** True while the voice is being made — nothing audible yet, so the UI shows it's working. */
        val generating: Boolean = false,
        /** True while sound is coming out (the microphone should ignore it). */
        val playing: Boolean = false,
        val useLocalVoices: Boolean = true,
        val voices: Map<LocalVoice, VoiceStatus> = emptyMap(),
        val error: String? = null,
    )

    companion object {
        private const val TAG = "SpeechOutput"
        /** The cache is trimmed to this size, oldest clips first. */
        private const val CACHE_BYTES = 150L * 1024 * 1024
        /** 2: clips are peak-normalised before they're written (see [saveNormalized]). */
        private const val CACHE_VERSION = 2
        /** How long the phone's TTS engine gets to answer onInit before we call it missing. */
        private const val SYSTEM_INIT_TIMEOUT_MS = 8_000L
    }

    private val prefs = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val files = LocalVoiceFiles(context)
    private val cacheDir = File(context.cacheDir, "tts").apply { mkdirs() }
    private val synthMutex = Mutex()
    private val loaded = mutableMapOf<LocalVoice, LocalSynthesizer>()
    private val downloads = mutableMapOf<LocalVoice, Job>()

    private val _state = MutableStateFlow(
        State(
            useLocalVoices = prefs.getBoolean("useLocalVoices", true),
            voices = LocalVoice.entries.associateWith { if (files.isInstalled(it)) VoiceStatus.Ready else VoiceStatus.NotDownloaded },
        )
    )
    val state: StateFlow<State> = _state.asStateFlow()

    private class Request(
        val id: String, val text: String, val language: String,
        val done: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    private val queue = ArrayDeque<Request>()
    private var current: Job? = null
    private var player: MediaPlayer? = null

    fun setUseLocalVoices(enabled: Boolean) {
        prefs.edit { putBoolean("useLocalVoices", enabled) }
        _state.update { it.copy(useLocalVoices = enabled) }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    /** Says [text] now, replacing anything playing or queued. Saying the same [id] again stops it. */
    fun say(id: String, text: String, language: String) {
        val wasThis = _state.value.activeId == id
        stop()
        if (!wasThis) {
            queue += Request(id, text, language)
            next()
        }
    }

    /**
     * Says [text] after whatever is already playing or queued. The returned deferred
     * completes once the clip has been played and fails if the line couldn't be made,
     * so a caller that reads turns aloud can retry the ones that didn't come out.
     */
    fun enqueue(id: String, text: String, language: String): CompletableDeferred<Unit> {
        val request = Request(id, text, language)
        queue += request
        if (current?.isActive != true) next()
        return request.done
    }

    fun stop() {
        queue.clear()
        current?.cancel()
        current = null
        releasePlayer()
        _state.update { it.copy(activeId = null, generating = false, playing = false) }
    }

    private fun next() {
        val request = queue.removeFirstOrNull()
        if (request == null) {
            _state.update { it.copy(activeId = null, generating = false, playing = false) }
            return
        }
        _state.update { it.copy(activeId = request.id) }
        current = scope.launch {
            try {
                val clip = clipFor(request.text, request.language) { _state.update { it.copy(generating = true) } }
                _state.update { it.copy(generating = false) }
                play(clip)
                request.done.complete(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                request.done.completeExceptionally(e)
                DebugLog.w(TAG, "couldn't say '${request.text}' as '${request.language}'", e)
                _state.update { it.copy(generating = false, error = e.message ?: "Couldn't speak that.") }
            }
            current = null
            next()
        }
    }

    private suspend fun play(file: File) = suspendCancellableCoroutine { cont ->
        releasePlayer()
        val mp = MediaPlayer()
        player = mp
        fun finish() {
            if (player === mp) releasePlayer()
            _state.update { it.copy(playing = false) }
            if (cont.isActive) cont.resume(Unit)
        }
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.path)
            mp.setOnCompletionListener { finish() }
            mp.setOnErrorListener { _, _, _ -> finish(); true }
            mp.prepare()
            _state.update { it.copy(playing = true) }
            mp.start()
        } catch (e: Throwable) {
            finish()
        }
        cont.invokeOnCancellation { scope.launch { if (player === mp) releasePlayer() } }
    }

    private fun releasePlayer() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
    }

    // region Synthesis and cache

    /**
     * The cached clip for [text], synthesising it first if needed. [onSynthesize] runs
     * when there's no cached clip and the voice is about to be made — the UI shows
     * that it's working until the first sound comes out.
     */
    private suspend fun clipFor(text: String, language: String, onSynthesize: () -> Unit = {}): File {
        val local = localVoiceFor(language)
        if (local != null) {
            val prepared = if (local == LocalVoice.KITTEN_EN) SpeechText.spellNumbers(text) else text
            val file = cacheFile(local.name, language, prepared)
            if (file.exists()) return file.also { it.setLastModified(System.currentTimeMillis()) }
            onSynthesize()
            var leftOut: List<String> = emptyList()
            val made = synthMutex.withLock {
                withContext(Dispatchers.Default) {
                    val synth = loaded.getOrPut(local) {
                        CrashGuard.during(CrashGuard.Risky.LOCAL_VOICE) { LocalSynthesizer(local, files.directory(local)) }
                    }
                    // Kitten drops words that aren't in its dictionary. Where there's a
                    // phone engine that can actually speak the language, let it say the
                    // line properly; where there isn't one that can (the Retroid ships
                    // with no engine at all, and the Find N6's speaks only Chinese),
                    // saying the rest beats saying nothing, as long as the gap gets named.
                    val unknown = synth.knownWords?.let { SpeechText.unknownWords(prepared, it) }.orEmpty()
                    if (unknown.isNotEmpty() && systemCanSpeak(language)) {
                        null
                    } else {
                        leftOut = unknown
                        CrashGuard.during(CrashGuard.Risky.LOCAL_VOICE) { synth.generate(prepared) }?.let { audio ->
                            val tmp = File(file.path + ".part")
                            check(audio.saveNormalized(tmp)) { "Couldn't save speech." }
                            tmp.renameTo(file)
                            file
                        }
                    }
                }
            }
            if (made != null) {
                if (leftOut.isNotEmpty()) _state.update { it.copy(error = leftOutMessage(leftOut)) }
                trimCache()
                return made
            }
            // Falling through to the phone's voice: worth a line, since on a phone with
            // no TTS engine that is exactly where "isn't available" comes from.
            DebugLog.w(TAG, "local voice declined ${local.name} for '$text'; falling back to the phone's voice")
            return systemClip(text, language, local, onSynthesize)
        } else {
            DebugLog.w(TAG, "no local voice for '$language'; using the phone's voice for '$text'")
        }
        return systemClip(text, language, null, onSynthesize)
    }

    /** Whether the phone has any text-to-speech engine at all; asked once, it doesn't change. */
    private var systemEngines: Boolean? = null

    private fun hasSystemEngine(): Boolean = systemEngines ?: run {
        // The documented way to tell whether any engine is installed: the service intent
        // every engine declares. A phone without one (the Retroid Pocket ships bare)
        // never binds and always reports the error below.
        val found = runCatching {
            context.packageManager
                .queryIntentServices(android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
                .isNotEmpty()
        }.getOrDefault(true)
        systemEngines = found
        found
    }

    /** Whether the phone's own voice can speak [language]; per language, asked once. */
    private val systemLanguages = mutableMapOf<String, Boolean>()

    private suspend fun systemCanSpeak(language: String): Boolean = systemLanguages.getOrPut(language) {
        if (!hasSystemEngine()) return@getOrPut false
        val tts = runCatching { systemTts() }.getOrNull() ?: return@getOrPut false
        val result = tts.setLanguage(Locale.forLanguageTag(if (language == "yue") "zh-HK" else language))
        result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
    }

    /** The local voice to use for [language], downloading it in the background the first time. */
    private fun localVoiceFor(language: String): LocalVoice? {
        if (!_state.value.useLocalVoices) return null
        val voice = LocalVoice.spokenFor(language, files::isInstalled) ?: return null
        if (files.isInstalled(voice)) return voice
        download(voice)
        return null // the phone's voice speaks until the download is done
    }

    /** Whether [voice] is on the phone, ready to speak without the network. */
    fun isInstalled(voice: LocalVoice) = files.isInstalled(voice)

    /**
     * Installs [voice] now and waits for it (the trip check's "get everything"):
     * from the model folder or the APK when they have it, else the network.
     */
    suspend fun installNow(voice: LocalVoice, progress: (Double) -> Unit = {}) {
        if (files.isInstalled(voice)) return
        downloads[voice]?.let { if (it.isActive) { it.join(); if (files.isInstalled(voice)) return } }
        setVoice(voice, VoiceStatus.Downloading(0.0))
        try {
            files.install(voice, progress = progress)
            setVoice(voice, VoiceStatus.Ready)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            files.discard(voice)
            setVoice(voice, VoiceStatus.Failed(e.message ?: "Download failed."))
            throw e
        }
    }

    /**
     * Speaks [text] with [voice] into samples, without playing them (the trip
     * check's self-test, which then feeds them to the speech models). Returns
     * the samples and their sample rate; throws if the voice can't speak.
     */
    suspend fun synthesizeForTest(voice: LocalVoice, text: String): Pair<FloatArray, Int> = synthMutex.withLock {
        check(files.isInstalled(voice)) { "${voice.displayName} isn't on the phone." }
        withContext(Dispatchers.Default) {
            val synth = loaded.getOrPut(voice) {
                CrashGuard.during(CrashGuard.Risky.LOCAL_VOICE) { LocalSynthesizer(voice, files.directory(voice)) }
            }
            val audio = CrashGuard.during(CrashGuard.Risky.LOCAL_VOICE) { synth.generate(text) }
                ?: error("${voice.displayName} said nothing.")
            audio.samples to audio.sampleRate
        }
    }

    /** Downloads (or unpacks a bundled copy of) a local voice; also offered in settings. */
    fun download(voice: LocalVoice) {
        if (files.isInstalled(voice) || downloads[voice]?.isActive == true) return
        downloads[voice] = scope.launch {
            var progress = 0.0
            var last = -1
            var source = InstallSource.NETWORK
            fun show() {
                val percent = (progress * 100).toInt()
                if (percent != last) {
                    last = percent
                    val p = progress
                    val s = source
                    scope.launch { setVoice(voice, VoiceStatus.Downloading(p, s)) }
                }
            }
            setVoice(voice, VoiceStatus.Downloading(0.0, source))
            try {
                files.install(
                    voice,
                    // A bundled voice reports no progress of its own: the source
                    // callback re-words the line the moment unpacking begins.
                    onSource = {
                        source = it
                        last = Int.MIN_VALUE
                        show()
                    },
                    progress = { p ->
                        progress = p
                        show()
                    },
                )
                setVoice(voice, VoiceStatus.Ready)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                files.discard(voice)
                setVoice(voice, VoiceStatus.Failed(e.message ?: "Download failed."))
            }
        }
    }

    private fun setVoice(voice: LocalVoice, status: VoiceStatus) =
        _state.update { it.copy(voices = it.voices + (voice to status)) }

    private fun cacheFile(engine: String, language: String, text: String): File {
        // Bump CACHE_VERSION whenever how a clip is rendered changes: a cached
        // wav keyed on the old pipeline would otherwise be replayed forever.
        val digest = MessageDigest.getInstance("SHA-256").digest("$CACHE_VERSION|$engine|$language|$text".toByteArray())
        return File(cacheDir, digest.joinToString("") { "%02x".format(it) }.take(32) + ".wav")
    }

    private fun trimCache() {
        val clips = cacheDir.listFiles { f -> f.extension == "wav" }?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (f in clips) {
            total += f.length()
            if (total > CACHE_BYTES) f.delete()
        }
    }

    private var system: TextToSpeech? = null
    private var systemReady: CompletableDeferred<Boolean>? = null
    private val systemLock = Mutex()

    /** A clip from the phone's own text-to-speech, cached the same way. */
    private suspend fun systemClip(text: String, language: String, declined: LocalVoice? = null, onSynthesize: () -> Unit = {}): File {
        val file = cacheFile("system", language, text)
        if (file.exists()) return file.also { it.setLastModified(System.currentTimeMillis()) }
        // A phone with no engine at all (a handheld like the Retroid ships without one)
        // would otherwise have us build a TextToSpeech, wait for onInit to fail, and
        // report "isn't available" — while the line being spoken is only here because
        // the local voice declined it. Say what's actually missing instead.
        if (!hasSystemEngine()) throw IllegalStateException(missingVoiceMessage(language, declined?.displayName))
        onSynthesize()
        val tts = systemTts()
        val result = tts.setLanguage(Locale.forLanguageTag(if (language == "yue") "zh-HK" else language))
        check(result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
            "This phone has no voice for ${Locale.forLanguageTag(language).getDisplayLanguage(Locale.ENGLISH)}. " +
                "Add one in Android Settings → Text-to-speech."
        }
        val tmp = File(file.path + ".part")
        val utterance = file.name
        val ok = suspendCancellableCoroutine { cont ->
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { if (id == utterance && cont.isActive) cont.resume(true) }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { if (id == utterance && cont.isActive) cont.resume(false) }
                override fun onError(id: String?, errorCode: Int) { if (id == utterance && cont.isActive) cont.resume(false) }
            })
            if (tts.synthesizeToFile(text, null, tmp, utterance) != TextToSpeech.SUCCESS && cont.isActive) cont.resume(false)
        }
        check(ok && tmp.length() > 44) { "The phone's voice couldn't say that." }
        tmp.renameTo(file)
        trimCache()
        return file
    }

    /**
     * The phone's text-to-speech, initialised once.
     *
     * One caller at a time: two overlapping requests used to build two engines, and
     * the second one replaced the field — when its init reported a failure the caller
     * said "text-to-speech isn't available" while the first engine was still the one
     * doing the talking. A dead engine is released here too, so the next request
     * starts from a clean instance instead of awaiting a deferred that already
     * answered false (which leaked a binder connection per attempt).
     */
    private suspend fun systemTts(): TextToSpeech = systemLock.withLock {
        system?.let { existing -> if (systemReady?.await() == true) return existing }
        // Whatever was here either never came up or answered false: let it go.
        system?.let { stale -> runCatching { stale.shutdown() } }
        system = null
        val ready = CompletableDeferred<Boolean>()
        systemReady = ready
        val tts = TextToSpeech(context) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
        system = tts
        // A phone whose engine never answers onInit would otherwise hang the caller.
        val ok = withTimeoutOrNull(SYSTEM_INIT_TIMEOUT_MS) { ready.await() } == true
        if (!ok) {
            runCatching { tts.shutdown() }
            system = null
            systemReady = null
            throw IllegalStateException("The phone's text-to-speech isn't available.")
        }
        tts
    }

    // endregion

    // region Bench

    /**
     * Debug only — `--es ttsbench true`: measures every path that speaks.
     * Installed voices (and whether this network can download a missing one),
     * cold-load and per-phrase synthesis times, what the activation decision
     * picks per language, end-to-end time to first sound through [say], and
     * the phone's own engine. Writes `<external files>/tts-results.txt`.
     */
    fun runBench() {
        if (!BuildConfig.DEBUG) return
        val report = File(context.getExternalFilesDir(null) ?: context.filesDir, "tts-results.txt").apply { writeText("") }
        val log: (String) -> Unit = { line ->
            DebugLog.i(TAG, line)
            report.appendText(line + "\n")
        }
        scope.launch {
            try {
                log("device=${Build.MANUFACTURER} ${Build.MODEL} android=${Build.VERSION.SDK_INT} version=${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})")
                log("useLocalVoices=${_state.value.useLocalVoices} cacheClips=${cacheDir.listFiles()?.size ?: 0}")
                voiceFacts(log)
                // A voice that isn't installed yet: try to get it, capped — the
                // synthesis tests below need something to work with, and a
                // network that can't reach the download site is itself a finding.
                for (voice in LocalVoice.entries) {
                    if (files.isInstalled(voice)) continue
                    log("voice ${voice.name} not installed; trying to install (90 s cap)")
                    val t = SystemClock.elapsedRealtime()
                    val ok = withTimeoutOrNull(90_000) {
                        runCatching { files.install(voice) { } }
                            .onFailure { log("  install failed: ${it.message}") }
                            .isSuccess
                    } == true
                    log("  install ${if (ok) "ok" else "NOT complete"} in ${SystemClock.elapsedRealtime() - t} ms")
                }
                voiceFacts(log)
                synthBench(log)
                endToEnd(log)
                systemBench(log)
                log("DONE")
            } catch (e: Throwable) {
                log("ERROR: ${e.message ?: e}")
                DebugLog.w(TAG, "ttsbench failed", e)
            }
        }
    }

    private fun voiceFacts(log: (String) -> Unit) {
        for (voice in LocalVoice.entries) {
            val dir = files.directory(voice)
            val listing = dir.listFiles()?.sortedBy { it.name }?.joinToString(", ") { "${it.name}(${it.length()})" } ?: "dir missing"
            log("voice ${voice.name} installed=${files.isInstalled(voice)} languages=${voice.languages} files=[$listing]")
        }
        val engines = runCatching {
            context.packageManager.queryIntentServices(android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
        }.getOrNull().orEmpty()
        log("systemTtsEngines=${engines.size} ${engines.joinToString(", ") { it.serviceInfo.packageName }}")
        // What the activation decision picks per language, right now.
        for (language in listOf("en", "zh", "yue", "fr")) {
            val voice = LocalVoice.spokenFor(language, files::isInstalled)
            val path = when {
                !_state.value.useLocalVoices -> "system (local voices off)"
                voice == null -> "system (no local voice for $language)"
                files.isInstalled(voice) -> "local ${voice.name}"
                else -> "download ${voice.name}, then system"
            }
            log("decision $language -> $path")
        }
    }

    private suspend fun synthBench(log: (String) -> Unit) {
        val phrases = mapOf(
            LocalVoice.KITTEN_EN to listOf(
                "We should leave around six o'clock.",
                "The meeting was postponed until next Wednesday.",
                "I've been learning Chinese for about six months now.",
                "Could you help me with my luggage, Professor Zhang?",
                "The restaurant around the corner makes excellent dumplings.",
            ),
            LocalVoice.MELO_ZH to listOf(
                "我们大概六点钟出发。",
                "会议推迟到下星期三了。",
                "我学中文已经大约六个月了。",
                "你能帮我把行李拿一下吗？",
                "外面的天气好像要下雨。",
            ),
        )
        for ((voice, texts) in phrases) {
            if (!files.isInstalled(voice)) {
                log("voice ${voice.name}: not installed, skipping synthesis")
                continue
            }
            val made = withContext(Dispatchers.Default) {
                val t0 = SystemClock.elapsedRealtime()
                val synth = runCatching { CrashGuard.during(CrashGuard.Risky.LOCAL_VOICE) { LocalSynthesizer(voice, files.directory(voice)) } }
                val loadMs = SystemClock.elapsedRealtime() - t0
                val s = synth.getOrNull()
                if (s == null) {
                    log("voice ${voice.name}: LOAD FAILED after ${loadMs} ms: ${synth.exceptionOrNull()?.message}")
                    return@withContext null
                }
                log("voice ${voice.name}: cold load ${loadMs} ms, knownWords=${s.knownWords?.size ?: -1}")
                for (text in texts) {
                    val prepared = if (voice == LocalVoice.KITTEN_EN) SpeechText.spellNumbers(text) else text
                    val unknown = s.knownWords?.let { SpeechText.unknownWords(prepared, it) }.orEmpty()
                    val t1 = SystemClock.elapsedRealtime()
                    val audio = runCatching { s.generate(prepared) }
                    val genMs = SystemClock.elapsedRealtime() - t1
                    val a = audio.getOrNull()
                    if (a == null) {
                        log("  gen FAILED ${genMs} ms: ${audio.exceptionOrNull()?.message} — '${text.take(36)}'")
                        continue
                    }
                    val audioMs = a.samples.size * 1000L / a.sampleRate
                    val rtf = if (audioMs > 0) genMs * 100.0 / audioMs else -1.0
                    log("  gen ${genMs} ms, audio ${audioMs} ms, RTF ${"%.2f".format(rtf)}, unknown=${unknown.size}${if (unknown.isEmpty()) "" else unknown.take(6)} — '${text.take(36)}'")
                }
                s.release()
                true
            }
            if (made == null) continue
        }
    }

    private suspend fun endToEnd(log: (String) -> Unit) {
        val epoch = System.currentTimeMillis()
        val tests = listOf(
            Triple("en", "Test run $epoch clean English voice.", "all words known"),
            Triple("en", "Test run $epoch mapo tofu at huawei.", "OOV words — the local voice must still speak"),
            Triple("zh", "测试运行 $epoch 中文语音。", "MeloTTS"),
        )
        for ((language, text, what) in tests) {
            dismissError()
            val t0 = SystemClock.elapsedRealtime()
            say("bench-$language-$epoch", text, language)
            var soundMs = -1L
            var outcome = "no sound within 60 s"
            while (SystemClock.elapsedRealtime() - t0 < 60_000) {
                delay(50)
                val st = _state.value
                if (st.playing) {
                    soundMs = SystemClock.elapsedRealtime() - t0
                    // A line with gaps speaks AND notes them — playing wins over the note.
                    outcome = "playing" + (st.error?.let { " (note: $it)" } ?: "")
                    break
                }
                if (st.error != null) {
                    outcome = "error: ${st.error}"
                    break
                }
                if (st.activeId == null && !st.generating) {
                    outcome = "finished without sound"
                    break
                }
            }
            log("say($language) [$what]: $outcome after ${if (soundMs >= 0) "$soundMs ms" else "-"}")
            stop()
        }
    }

    private suspend fun systemBench(log: (String) -> Unit) {
        if (!hasSystemEngine()) {
            log("system engine: none installed — every fallback path on this phone is silence")
            return
        }
        val tts = runCatching { systemTts() }.getOrElse {
            log("system engine: init failed: ${it.message}")
            return
        }
        for (language in listOf("en", "zh", "yue")) {
            val tag = if (language == "yue") "zh-HK" else language
            val result = tts.setLanguage(Locale.forLanguageTag(tag))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                log("system tts $tag: $result (no voice for this language)")
                continue
            }
            val text = if (language == "en") "The quick brown fox jumps over the lazy dog." else "今天天气很好，我们出去散步吧。"
            val tmp = File(cacheDir, "bench-$language.tmp")
            val t0 = SystemClock.elapsedRealtime()
            val ok = suspendCancellableCoroutine { cont ->
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { if (cont.isActive) cont.resume(true) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { if (cont.isActive) cont.resume(false) }
                    override fun onError(id: String?, errorCode: Int) { if (cont.isActive) cont.resume(false) }
                })
                if (tts.synthesizeToFile(text, null, tmp, language) != TextToSpeech.SUCCESS && cont.isActive) cont.resume(false)
            }
            val ms = SystemClock.elapsedRealtime() - t0
            log("system tts $tag: ${if (ok && tmp.length() > 44) "ok" else "failed"} in $ms ms (${tmp.length()} bytes)")
            tmp.delete()
        }
        runCatching { tts.shutdown() }
        system = null
        systemReady = null
    }

    // endregion
}

/**
 * Shown when a line can't be spoken because the phone ships no text-to-speech engine.
 * [declinedVoice] is the bundled voice that was asked first, if any: it explains why an
 * app that talks perfectly well needs the phone's engine at all.
 */
internal fun missingVoiceMessage(language: String, declinedVoice: String?): String =
    if (declinedVoice != null) {
        "This phone has no text-to-speech engine, and $declinedVoice doesn't know a word in this line."
    } else {
        "This phone has no text-to-speech engine, and Universal's own voices only cover English, Mandarin and Cantonese — not “$language”."
    }

/**
 * Said when the bundled voice spoke the line minus words it has no pronunciation for —
 * on a phone with no engine to hand those words to, that's the closest thing to a full
 * sentence, but the gap shouldn't pass silently.
 */
internal fun leftOutMessage(words: List<String>): String {
    val quoted = words.joinToString(", ") { "“$it”" }
    val pronoun = if (words.size == 1) "that word" else "those words"
    return "Kitten has no pronunciation for $quoted, so it left $pronoun out."
}
