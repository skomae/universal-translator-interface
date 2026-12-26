package com.voicepad.app.trip

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.voicepad.app.DebugLog
import com.voicepad.app.R
import com.voicepad.app.TranslatorHost
import com.voicepad.app.conversation.ConversationController
import com.voicepad.app.conversation.SpeakerEmbedder
import com.voicepad.app.speech.LocalVoice
import com.voicepad.app.transcription.BergamotModels
import com.voicepad.app.transcription.DeviceRomanizer
import com.voicepad.app.transcription.EngineChoice
import com.voicepad.app.transcription.LanguageTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * The trip check: everything Chinese ↔ English needs, so the phone can leave
 * with no network at all (mainland China blocks Google, GitHub and Hugging
 * Face, where the models come from).
 *
 * [getEverything] installs whatever is missing; [testEverything] then runs
 * each piece for real on the phone: a Chinese and an English sentence are
 * spoken by the on-device voices, heard back by every speech model, and
 * translated both ways. "Ready" means it worked, not just that files exist.
 */
class TripCheck(
    private val context: Context,
    private val host: TranslatorHost,
    private val conversation: ConversationController,
) {
    enum class Item(val required: Boolean) {
        SPEECH_CHINESE(true),
        SPEECH_ENGLISH(true),
        SPEECH_NPU(true),
        SPEECH_ANY_LANGUAGE(false),
        VOICE_DETECTOR(true),
        TRANSLATE_OFFLINE(true),
        TRANSLATE_GOOGLE(false),
        VOICE_CHINESE(true),
        VOICE_ENGLISH(true),
        SPEAKER_ID(true),
        PINYIN(true),
        LANGUAGE_ID(true),
    }

    sealed interface Status {
        /** Not looked at yet. */
        data object Unknown : Status
        /** Doesn't apply on this phone (e.g. no supported NPU) or with these settings. */
        data class NotNeeded(val why: String) : Status
        data class Missing(val size: String?) : Status
        /** On the phone, not tested since the app started. */
        data object Present : Status
        data class Installing(val progress: Double?) : Status
        data object Testing : Status
        /** Tested and working; [detail] says what it did ("heard 你好…", "312 ms"). */
        data class Passed(val detail: String) : Status
        data class Failed(val message: String) : Status
    }

    data class State(
        val items: Map<Item, Status> = Item.entries.associateWith { Status.Unknown },
        val busy: Boolean = false,
        /** What the check is doing now, for the screen's progress line. */
        val doing: String? = null,
        /** The phone had no network during the last test: the strongest proof. */
        val testedOffline: Boolean = false,
        val lastPassedAt: Long? = null,
        val lastPassedOffline: Boolean = false,
    ) {
        /** Every required item that applies has passed its test. */
        val ready: Boolean
            get() = items.filterKeys { it.required }.values.all { it is Status.Passed || it is Status.NotNeeded }

        /** Required items not on the phone. */
        val missing: List<Item>
            get() = items.filter { (item, status) -> item.required && status is Status.Missing }.keys.toList()
    }

    private val prefs = context.getSharedPreferences("tripCheck", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    private val _state = MutableStateFlow(
        State(
            lastPassedAt = prefs.getLong("lastPassedAt", 0L).takeIf { it > 0 },
            lastPassedOffline = prefs.getBoolean("lastPassedOffline", false),
        )
    )
    val state: StateFlow<State> = _state.asStateFlow()

    private fun set(item: Item, status: Status) = _state.update { it.copy(items = it.items + (item to status)) }

    /** Whether the phone has any network that could reach the internet right now. */
    fun online(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    /** The voice that speaks English on this phone: Kitten once its optional
     *  download is on the phone, else the bundled MeloTTS. */
    private fun englishVoice(): LocalVoice =
        LocalVoice.spokenFor("en") { conversation.speech.isInstalled(it) } ?: LocalVoice.MELO_ZH

    /** Looks at what's on the phone, without loading or downloading anything. */
    fun refresh() {
        if (job?.isActive == true) return
        job = scope.launch { scan() }
    }

    private suspend fun scan() {
        val identify = conversation.state.value.settings.identifyVoices
        val npuSupported = withContext(Dispatchers.Default) { host.npuSupported() }
        val bergamot = conversation.bergamotAvailable
        val googlePack = runCatching { conversation.translatorForChecks.packsDownloaded(listOf("zh")) }.getOrDefault(false)
        val vad = withContext(Dispatchers.IO) { runCatching { context.assets.open("silero_vad.onnx").close(); true }.getOrDefault(false) }
        fun present(installed: Boolean, size: String?) = if (installed) Status.Present else Status.Missing(size)
        val found = mapOf(
            Item.SPEECH_CHINESE to present(host.isInstalled(EngineChoice.SENSE_VOICE), "${EngineChoice.SENSE_VOICE.sizeMb} MB"),
            Item.SPEECH_ENGLISH to present(host.isInstalled(EngineChoice.PARAKEET_V3), "${EngineChoice.PARAKEET_V3.sizeMb} MB"),
            Item.SPEECH_NPU to when {
                !npuSupported -> {
                    val probe = com.voicepad.app.transcription.NpuGate.probe(context)
                    if (!probe.chipAllowed) {
                        Status.NotNeeded(context.getString(R.string.trip_npu_chip_unsupported, probe.chip ?: "unknown"))
                    } else {
                        Status.Failed(context.getString(R.string.trip_npu_probe_failed, probe.chip ?: "unknown", probe.arch))
                    }
                }
                !host.state.value.npuEnabled -> Status.NotNeeded("Turned off in settings.")
                else -> present(host.npuModelInstalled, "${host.npuModelBytes / 1_000_000} MB")
            },
            Item.SPEECH_ANY_LANGUAGE to present(host.isInstalled(EngineChoice.WHISPER_TURBO), "${EngineChoice.WHISPER_TURBO.sizeMb} MB"),
            Item.VOICE_DETECTOR to if (vad) Status.Present else Status.Failed("The voice detector is missing from this build."),
            Item.TRANSLATE_OFFLINE to if (bergamot) Status.Present else Status.Failed("This build has no offline Chinese ↔ English translation. Install the full or zh-en APK."),
            Item.TRANSLATE_GOOGLE to present(googlePack, "30 MB"),
            Item.VOICE_CHINESE to present(conversation.speech.isInstalled(LocalVoice.MELO_ZH), LocalVoice.MELO_ZH.sizeLabel),
            Item.VOICE_ENGLISH to present(conversation.speech.isInstalled(englishVoice()), englishVoice().sizeLabel),
            Item.SPEAKER_ID to if (!identify) Status.NotNeeded("Telling voices apart is off.") else present(SpeakerEmbedder.isInstalled(context), SpeakerEmbedder.SIZE_LABEL),
            Item.PINYIN to Status.Present,
            Item.LANGUAGE_ID to Status.Present,
        )
        _state.update { st ->
            // Keep a result from this run of the app; a scan only fills in what isn't known.
            st.copy(items = found.mapValues { (item, status) ->
                val old = st.items[item]
                if (old is Status.Passed && status is Status.Present) old else status
            })
        }
    }

    /** Installs every missing item ([withOptional] also the any-language model and Google's pack), then tests. */
    fun getEverything(withOptional: Boolean) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                scan()
                val wanted = _state.value.items.filter { (item, status) ->
                    status is Status.Missing && (item.required || withOptional)
                }.keys
                for (item in Item.entries.filter { it in wanted }) install(item)
                scan()
                runTests()
            } finally {
                _state.update { it.copy(busy = false, doing = null) }
            }
        }
    }

    /** Runs every self-test on what's on the phone. */
    fun testEverything() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                scan()
                runTests()
            } finally {
                _state.update { it.copy(busy = false, doing = null) }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.update { it.copy(busy = false, doing = null) }
        refresh()
    }

    private suspend fun install(item: Item) {
        set(item, Status.Installing(0.0))
        _state.update { it.copy(doing = "Getting ${label(item)}…") }
        val progress: (Double) -> Unit = { p -> scope.launch { set(item, Status.Installing(p)) } }
        try {
            when (item) {
                Item.SPEECH_CHINESE -> host.installEngine(EngineChoice.SENSE_VOICE, progress)
                Item.SPEECH_ENGLISH -> host.installEngine(EngineChoice.PARAKEET_V3, progress)
                Item.SPEECH_ANY_LANGUAGE -> host.installEngine(EngineChoice.WHISPER_TURBO, progress)
                Item.SPEECH_NPU -> {
                    val watch = scope.launch {
                        host.state.collect { s ->
                            (s.npu as? TranslatorHost.NpuStatus.Downloading)?.let { set(item, Status.Installing(it.progress)) }
                        }
                    }
                    try { host.downloadNpuModel() } finally { watch.cancel() }
                }
                Item.TRANSLATE_GOOGLE -> conversation.translatorForChecks.downloadPack("zh")
                Item.VOICE_CHINESE -> conversation.speech.installNow(LocalVoice.MELO_ZH, progress)
                Item.VOICE_ENGLISH -> conversation.speech.installNow(englishVoice(), progress)
                Item.SPEAKER_ID -> SpeakerEmbedder.installWhole(context, progress)
                Item.VOICE_DETECTOR, Item.TRANSLATE_OFFLINE, Item.PINYIN, Item.LANGUAGE_ID -> Unit
            }
            set(item, Status.Present)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            DebugLog.w(TAG, "couldn't install $item", e)
            set(item, Status.Failed(e.message ?: "Couldn't get it."))
        }
    }

    private suspend fun runTests() {
        val offline = !online()
        // The voices go first: their speech is what the speech models are tested on.
        val chinese = test(Item.VOICE_CHINESE) {
            val (samples, rate) = conversation.speech.synthesizeForTest(LocalVoice.MELO_ZH, ZH_SENTENCE)
            Sample(resample(samples, rate), "said ${ZH_SENTENCE.length} characters")
        }
        val english = test(Item.VOICE_ENGLISH) {
            val (samples, rate) = conversation.speech.synthesizeForTest(englishVoice(), EN_SENTENCE)
            Sample(resample(samples, rate), "said ${EN_SENTENCE.split(' ').size} words")
        }
        test(Item.SPEECH_CHINESE) { hear(chinese, wantChinese = true) { host.testEngine(EngineChoice.SENSE_VOICE, it).text } }
        test(Item.SPEECH_ENGLISH) { hear(english, wantChinese = false) { host.testEngine(EngineChoice.PARAKEET_V3, it).text } }
        test(Item.SPEECH_NPU) {
            host.loadNpu()
            hear(chinese, wantChinese = true) { host.testNpu(it).text }
        }
        test(Item.SPEECH_ANY_LANGUAGE) { hear(chinese, wantChinese = true) { host.testEngine(EngineChoice.WHISPER_TURBO, it).text } }
        test(Item.VOICE_DETECTOR) { Sample(null, "bundled in the app") }
        test(Item.TRANSLATE_OFFLINE) {
            val translator = conversation.translatorForChecks
            BergamotModels.ensureUnpacked(context)
            val en = timed { translator.bergamotOnly(ZH_SENTENCE, "zh", "en") }
            val zh = timed { translator.bergamotOnly(EN_SENTENCE, "en", "zh") }
            check(en.first.isNotBlank() && LanguageTags.containsHan(zh.first)) { "Offline translation came back empty." }
            Sample(null, "“${en.first.take(40)}” · ${en.second + zh.second} ms both ways")
        }
        test(Item.TRANSLATE_GOOGLE) {
            val translator = conversation.translatorForChecks
            val en = timed { translator.mlKitOnly(ZH_SENTENCE, "zh", "en") }
            val zh = timed { translator.mlKitOnly(EN_SENTENCE, "en", "zh") }
            check(en.first.isNotBlank() && LanguageTags.containsHan(zh.first)) { "Google's translation came back empty." }
            Sample(null, "“${en.first.take(40)}” · ${en.second + zh.second} ms both ways")
        }
        test(Item.SPEAKER_ID) {
            val voice = chinese?.samples ?: error("Needs the Chinese voice to test.")
            // Offline, a damaged model can't be fetched again: better to fail here than on the trip.
            SpeakerEmbedder.installWhole(context) {}
            val embedder = SpeakerEmbedder.load(context, onDamaged = {}) {}
            try {
                checkNotNull(withContext(Dispatchers.Default) { embedder.embed(voice) }) { "Couldn't fingerprint a voice." }
            } finally {
                embedder.release()
            }
            Sample(null, "told a voice apart")
        }
        test(Item.PINYIN) {
            val pinyin = DeviceRomanizer.mandarinPinyin("你好")
            check(!pinyin.isNullOrBlank()) { "This phone's ICU can't make pinyin." }
            Sample(null, "你好 → $pinyin")
        }
        test(Item.LANGUAGE_ID) {
            val guesses = conversation.translatorForChecks.languageCandidates(ZH_SENTENCE)
            check(guesses.any { it.first.startsWith("zh") }) { "Couldn't tell Chinese text is Chinese." }
            Sample(null, "recognised Chinese text")
        }
        val now = System.currentTimeMillis()
        _state.update { it.copy(testedOffline = offline) }
        if (_state.value.ready) {
            prefs.edit().putLong("lastPassedAt", now).putBoolean("lastPassedOffline", offline).apply()
            _state.update { it.copy(lastPassedAt = now, lastPassedOffline = offline) }
        }
    }

    /** A self-test's result: speech to feed the next test, and what to show. */
    private class Sample(val samples: FloatArray?, val detail: String)

    /** Runs [block] as [item]'s test, unless the item doesn't apply or isn't on the phone. */
    private suspend fun test(item: Item, block: suspend () -> Sample): Sample? {
        val status = _state.value.items[item]
        if (status is Status.NotNeeded || status is Status.Missing) return null
        if (status is Status.Failed && item in setOf(Item.VOICE_DETECTOR, Item.TRANSLATE_OFFLINE)) return null
        set(item, Status.Testing)
        _state.update { it.copy(doing = "Testing ${label(item)}…") }
        return try {
            val result = withTimeout(TEST_TIMEOUT_MS) { block() }
            set(item, Status.Passed(result.detail))
            result
        } catch (e: CancellationException) {
            if (e is kotlinx.coroutines.TimeoutCancellationException) {
                set(item, Status.Failed("Took longer than ${TEST_TIMEOUT_MS / 1000} s."))
                null
            } else {
                throw e
            }
        } catch (e: Throwable) {
            DebugLog.w(TAG, "trip check: $item failed", e)
            set(item, Status.Failed(e.message ?: e.toString()))
            null
        }
    }

    /** Feeds [speech] to a model and checks it heard words in the right script. */
    private suspend fun hear(speech: Sample?, wantChinese: Boolean, transcribe: suspend (FloatArray) -> String): Sample {
        val samples = speech?.samples ?: error("Needs the ${if (wantChinese) "Chinese" else "English"} voice to test.")
        val (text, ms) = timed { transcribe(samples) }
        val heard = text.trim()
        check(heard.isNotEmpty()) { "Heard nothing." }
        check(!wantChinese || LanguageTags.containsHan(heard)) { "Heard “$heard” instead of Chinese." }
        val seconds = samples.size / 16_000.0
        return Sample(null, "heard “${heard.take(24)}” · ${ms} ms for ${"%.1f".format(seconds)} s")
    }

    private suspend fun <T> timed(block: suspend () -> T): Pair<T, Long> {
        val start = android.os.SystemClock.elapsedRealtime()
        val value = block()
        return value to (android.os.SystemClock.elapsedRealtime() - start)
    }

    companion object {
        private const val TAG = "TripCheck"
        private const val TEST_TIMEOUT_MS = 120_000L
        const val ZH_SENTENCE = "你好，请问火车站在哪里？"
        const val EN_SENTENCE = "Hello, where is the train station?"

        fun label(item: Item): String = when (item) {
            Item.SPEECH_CHINESE -> "Chinese speech recognition (SenseVoice)"
            Item.SPEECH_ENGLISH -> "English speech recognition (Parakeet)"
            Item.SPEECH_NPU -> "Fast recognition on the NPU (Qwen3-ASR)"
            Item.SPEECH_ANY_LANGUAGE -> "Any-language recognition (Whisper turbo)"
            Item.VOICE_DETECTOR -> "Voice detector"
            Item.TRANSLATE_OFFLINE -> "Offline Chinese ↔ English translation (Bergamot)"
            Item.TRANSLATE_GOOGLE -> "Google's Chinese translation pack"
            Item.VOICE_CHINESE -> "Chinese voice (MeloTTS)"
            Item.VOICE_ENGLISH -> "English voice (Kitten)"
            Item.SPEAKER_ID -> "Telling voices apart (CAM++)"
            Item.PINYIN -> "Pinyin"
            Item.LANGUAGE_ID -> "Recognising which language text is in"
        }

        /** Linear resampling to 16 kHz, enough for a self-test. */
        fun resample(samples: FloatArray, rate: Int, target: Int = 16_000): FloatArray {
            if (rate == target || samples.isEmpty()) return samples
            val outSize = (samples.size.toLong() * target / rate).toInt()
            val out = FloatArray(outSize)
            val step = rate.toDouble() / target
            for (i in 0 until outSize) {
                val pos = i * step
                val j = pos.toInt()
                val frac = (pos - j).toFloat()
                val a = samples[j.coerceAtMost(samples.lastIndex)]
                val b = samples[(j + 1).coerceAtMost(samples.lastIndex)]
                out[i] = a + (b - a) * frac
            }
            return out
        }
    }
}
