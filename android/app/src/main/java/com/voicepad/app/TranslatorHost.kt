package com.voicepad.app

import android.content.Context
import androidx.core.content.edit
import com.voicepad.app.audio.AudioInputs
import com.voicepad.recorder.AudioRecorder
import com.voicepad.app.audio.InputDevice
import com.voicepad.app.audio.WavFile
import com.voicepad.app.data.Note
import com.voicepad.app.data.NoteRetention
import com.voicepad.app.data.NoteStore
import com.voicepad.app.data.PinStore
import com.voicepad.app.data.RevisionSource
import com.voicepad.app.data.TranscriptionStatus
import com.voicepad.app.data.TranscriptGuard
import com.voicepad.app.data.withTranscription
import com.voicepad.app.conversation.ConversationMode
import com.voicepad.app.transcription.AutoEngine
import com.voicepad.app.transcription.CapabilityDetector
import com.voicepad.app.transcription.EngineChoice
import com.voicepad.app.transcription.InstallSource
import com.voicepad.app.transcription.ModelManager
import com.voicepad.app.transcription.NpuGate
import com.voicepad.app.transcription.NpuModelFiles
import com.voicepad.app.transcription.NpuSettings
import com.voicepad.app.transcription.Qwen3NpuEngine
import com.voicepad.app.transcription.SherpaEngine
import com.voicepad.app.transcription.SpeechEngine
import com.voicepad.app.transcription.SpokenLanguage
import com.voicepad.app.transcription.Transcript
import com.voicepad.app.ui.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * Everything conversation mode needs from the app: the saved-session store,
 * the speech model, and the microphone.
 *
 * This replaced the notes app's controller (a 3,000-line recorder that also
 * owned queues, rewrites, typing and model downloads). A translator has one
 * engine and one microphone; this host is that, and nothing else.
 */
class TranslatorHost(
    private val context: Context,
    val store: NoteStore,
    /** Pinned phrases, beside the notes (see docs/pins.md). */
    val pins: PinStore = PinStore(context.filesDir),
) {
    sealed interface EngineStatus {
        data object Idle : EngineStatus
        /** [source] says whether the files are already on the phone or being fetched, so the UI can be worded "installing" vs "downloading". Defaults to the network. */
        data class Loading(val progress: Double, val downloading: Boolean, val source: InstallSource = InstallSource.NETWORK) : EngineStatus
        data object Ready : EngineStatus
        data class Failed(val message: String) : EngineStatus
    }

    /** Qwen3-ASR on the Snapdragon NPU, which transcribes each finished turn when it's ready. */
    sealed interface NpuStatus {
        /** This phone's chip isn't one the NPU path was tested on: the CPU models do everything. */
        data object Unsupported : NpuStatus
        /** Turned off in settings (or after the user chose the CPU following a crash). */
        data object Off : NpuStatus
        /** On, but the ~1 GB model isn't on the phone yet. */
        data object NotDownloaded : NpuStatus
        data class Downloading(val progress: Double, val source: InstallSource = InstallSource.NETWORK) : NpuStatus
        data object Loading : NpuStatus
        data object Ready : NpuStatus
        /** The app closed while the NPU was working: held back until the user says. */
        data object HeldBack : NpuStatus
        data class Failed(val message: String) : NpuStatus
    }

    data class UiState(
        val engineStatus: EngineStatus = EngineStatus.Idle,
        val engineChoice: EngineChoice = EngineChoice.PARAKEET_V3,
        /** Models already on the phone. */
        val installedEngines: Set<EngineChoice> = emptySet(),
        /** The model actually in use. */
        val activeEngine: EngineChoice = EngineChoice.PARAKEET_V3,
        /** Chosen microphone's key; null means the phone picks (automatic). */
        val selectedInputKey: String? = null,
        /** Microphones currently connected. */
        val inputDevices: List<InputDevice> = emptyList(),
        /** Light, dark, pure black (OLED), or follow the phone. */
        val themeMode: ThemeMode = ThemeMode.SYSTEM,
        /** False until first-run setup is finished: onboarding stands in for the conversation. */
        val onboarded: Boolean = false,
        val npu: NpuStatus = NpuStatus.Unsupported,
        /** The one cached gate answer; null until the probe has run. */
        val npuGate: NpuGate.Probe? = null,
        /** The user wants finished turns transcribed on the NPU where the phone supports it. */
        val npuEnabled: Boolean = NpuSettings.DEFAULT_ENABLED,
        /** How long the last few finished turns took to transcribe, for the trip check (ms, newest last). */
        val recentTurnMs: List<Long> = emptyList(),
        val lastTurnEngine: String? = null,
    )

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val models = ModelManager(context)
    private val inputs = AudioInputs(context)
    private val engineMutex = Mutex()

    /**
     * The model to start with: the one last chosen, or, on a first run, one that
     * understands both of the conversation's languages (Parakeet, the notes app's
     * default, can't hear Mandarin at all).
     */
    private fun initialEngine(): EngineChoice {
        prefs.getString("engine", null)?.let { stored ->
            runCatching { EngineChoice.valueOf(stored) }.getOrNull()?.let { return it }
        }
        val conversation = context.getSharedPreferences("conversation", Context.MODE_PRIVATE)
        val pair = (conversation.getString("myLanguage", null) ?: "en") to
            (conversation.getString("theirLanguage", null) ?: "zh")
        return EngineChoice.recommendedFor(pair.first, pair.second, tier = CapabilityDetector.current(context))
    }

    private val _state = MutableStateFlow(
        UiState(
            engineChoice = initialEngine(),
            activeEngine = initialEngine(),
            themeMode = prefs.getString("theme", null)
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            inputDevices = inputs.devices.value,
            selectedInputKey = prefs.getString("inputDevice", null),
            onboarded = prefs.getBoolean("onboarded", false),
            npuEnabled = prefs.getBoolean(NpuSettings.PREF_KEY, NpuSettings.DEFAULT_ENABLED),
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var engine: SpeechEngine? = null
    private var loadJob: Job? = null

    private val npuFiles = NpuModelFiles(context)
    private val npuMutex = Mutex()
    private var npuEngine: Qwen3NpuEngine? = null
    private var npuJob: Job? = null

    private val spokenLanguage: SpokenLanguage = SpokenLanguage.AUTO

    /**
     * Notes still marked RECORDING when this process started: the app died
     * mid-conversation, so nothing is writing them. Taken now, before a new
     * session can create a note of its own.
     */
    private val abandonedAtStartup: List<Note> =
        store.notes.value.filter { it.status == TranscriptionStatus.RECORDING }

    init {
        scope.launch { inputs.devices.collect { list -> _state.update { it.copy(inputDevices = list) } } }
        // So the NPU setting can show the switch or its reason before the model loads.
        scope.launch {
            val probe = withContext(Dispatchers.Default) { NpuGate.probe(context) }
            _state.update { it.copy(npuGate = probe) }
        }
        // So the model pickers can say what's already on the phone before anything loads.
        refreshInstalled()
        // Finish whatever an unexpected exit left mid-session.
        scope.launch(Dispatchers.IO) { recoverAbandonedSessions() }
    }

    /**
     * Settles conversations the app died in the middle of: the WAV is repaired
     * and its duration read, the transcript saved so far becomes the note's
     * text, and the note is marked done. A session that never got any words is
     * dropped along with its audio. Nothing is transcribed and nothing is
     * queued; running it again finds no RECORDING notes and does nothing.
     */
    fun recoverAbandonedSessions() {
        for (abandoned in abandonedAtStartup) {
            val note = store.note(abandoned.id) ?: continue
            if (note.status != TranscriptionStatus.RECORDING) continue
            val audio = store.audioFile(note)
            val duration = audio?.let { runCatching { WavFile.repair(it) }.getOrDefault(0.0) } ?: 0.0
            val partial = note.partialText
            if (partial.isNullOrBlank()) {
                // Nothing was said before the app died: there is no conversation to keep.
                store.delete(note.id)
            } else {
                store.update(note.id) { current ->
                    current
                        .withTranscription(partial, RevisionSource.TRANSCRIPTION, "Conversation", null)
                        .copy(
                            status = TranscriptionStatus.DONE,
                            durationSeconds = duration,
                            partialText = null,
                            lastError = null,
                        )
                }
            }
        }
    }

    // region Retention

    /**
     * Deletes the recordings older than the age the user chose, and keeps every
     * note and transcript (see [com.voicepad.app.data.AudioRetention]).
     *
     * Called when the app opens, at the end of each session and every so often
     * while it is open, so a long conversation doesn't wait for a restart to give
     * its disk back. Deletes files, so call it off the main thread.
     *
     * @return how many recordings went.
     */
    fun sweepAudioRetention(busyIds: Set<String> = emptySet()): Int =
        runCatching { store.deleteAgedAudio(NoteRetention.load(context), busyIds = busyIds) }
            .onFailure { DebugLog.i(TAG, "retention sweep failed: ${it.message}") }
            .getOrDefault(0)

    // endregion

    // region Engine

    /** Loads (or downloads) the chosen model, once. */
    fun loadEngine() {
        val choice = _state.value.activeEngine
        loadJob?.cancel()
        loadJob = scope.launch {
            val old = engineMutex.withLock { engine.also { engine = null } }
            old?.release()
            val downloading = !models.isInstalled(choice)
            setStatus(EngineStatus.Loading(0.0, downloading))
            try {
                var source = InstallSource.NETWORK
                var progress = 0.0
                fun show(p: Double) {
                    progress = p
                    val s = source
                    scope.launch { if (_state.value.activeEngine == choice) setStatus(EngineStatus.Loading(p, true, s)) }
                }
                models.install(
                    choice,
                    // The source can settle after the first status went up (a
                    // bundled model is only found once the folder paths are
                    // ruled out): re-post at the last progress so the line
                    // re-words itself from "downloading" to "installing".
                    onSource = { source = it; show(progress) },
                    progress = ::show,
                )
                setStatus(EngineStatus.Loading(1.0, false))
                val loaded = withContext(Dispatchers.Default) { createEngine(choice) }
                engineMutex.withLock { engine = loaded }
                setStatus(EngineStatus.Ready)
                refreshInstalled()
                // The CPU model comes first, so the conversation can start; the NPU joins after.
                loadNpu()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Whole but won't load: fetch it again next time. A download that
                // stopped goes on from where it was instead.
                if (models.isInstalled(choice)) models.discard(choice)
                setStatus(EngineStatus.Failed(e.message ?: e.toString()))
            }
        }
    }

    private fun createEngine(choice: EngineChoice): SpeechEngine =
        if (choice.kind == EngineChoice.Kind.AUTO) {
            AutoEngine(
                parakeet = SherpaEngine(
                    EngineChoice.PARAKEET_V3,
                    models.directory(EngineChoice.PARAKEET_V3),
                    spokenLanguage,
                ),
                senseVoice = SherpaEngine(
                    EngineChoice.SENSE_VOICE,
                    models.directory(EngineChoice.SENSE_VOICE),
                    spokenLanguage,
                ),
                forced = spokenLanguage,
            )
        } else {
            SherpaEngine(choice, models.directory(choice), spokenLanguage)
        }

    private fun setStatus(status: EngineStatus) = _state.update { it.copy(engineStatus = status) }

    val isEngineReady: Boolean get() = _state.value.engineStatus == EngineStatus.Ready

    /** Picks the speech model from now on (and loads it). */
    fun setEngineChoice(choice: EngineChoice) {
        if (choice == _state.value.engineChoice) return
        prefs.edit { putString("engine", choice.name) }
        _state.update { it.copy(engineChoice = choice, activeEngine = choice) }
        loadEngine()
    }

    fun refreshInstalled() =
        _state.update { s -> s.copy(installedEngines = EngineChoice.entries.filter(models::isInstalled).toSet()) }

    /**
     * First-run setup is done: remember the language pair where
     * [com.voicepad.app.conversation.ConversationController] reads it, keep the
     * chosen model, and start loading it. Listening itself begins when the
     * conversation screen opens.
     */
    fun completeOnboarding(myLanguage: String, theirLanguage: String, choice: EngineChoice, mode: ConversationMode) {
        context.getSharedPreferences("conversation", Context.MODE_PRIVATE).edit {
            putString("myLanguage", myLanguage)
            putString("theirLanguage", theirLanguage)
            putString("mode", mode.name)
        }
        prefs.edit { putBoolean("onboarded", true) }
        // Say so before the model load starts, so the screen switches straight away.
        _state.update { it.copy(onboarded = true) }
        setEngineChoice(choice)
        loadEngine()
    }

    /** Called whenever the app comes to the foreground: make sure the model is on its way. */
    fun appBecameActive() {
        if (engine == null && loadJob?.isActive != true) loadEngine()
    }

    /**
     * A finished turn goes to the NPU when it's loaded (one call at a time, its
     * own lock, so the CPU keeps previewing speech in progress meanwhile); a
     * preview, a clip it doesn't take, or any NPU error goes to the CPU model.
     */
    private suspend fun transcribe(
        samples: FloatArray,
        languageHint: String? = null,
        preview: Boolean = false,
        live: Boolean = preview,
    ): Transcript {
        val started = android.os.SystemClock.elapsedRealtime()
        val seconds = samples.size.toDouble() / AudioRecorder.SAMPLE_RATE
        if (!live && seconds in Qwen3NpuEngine.MIN_SECONDS..Qwen3NpuEngine.MAX_SECONDS) {
            val npuResult = npuMutex.withLock {
                val npu = npuEngine ?: return@withLock null
                withContext(Dispatchers.Default) {
                    try {
                        npu.transcribe(samples)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        DebugLog.w(TAG, "NPU transcription failed; using the CPU model", e)
                        null
                    }
                }
            }
            if (npuResult != null && npuResult.text.isNotBlank()) {
                val text = TranscriptGuard.clean(npuResult.text, seconds)
                // Qwen3 names no language for a mix: the CPU model's guess fills in from the hint.
                val result = npuResult.copy(text = text, language = npuResult.language ?: languageHint)
                recordTurn(started, Qwen3NpuEngine.DISPLAY_NAME)
                return result
            }
        }
        return transcribeOnCpu(samples, languageHint, preview).also {
            if (!live) recordTurn(started, _state.value.activeEngine.shortName)
        }
    }

    private fun recordTurn(startedAt: Long, engineName: String) {
        val ms = android.os.SystemClock.elapsedRealtime() - startedAt
        DebugLog.i(TAG, "turn via $engineName in $ms ms")
        _state.update { it.copy(recentTurnMs = (it.recentTurnMs + ms).takeLast(10), lastTurnEngine = engineName) }
    }

    /** One CPU model call at a time, on a background thread. */
    private suspend fun transcribeOnCpu(samples: FloatArray, languageHint: String? = null, preview: Boolean = false): Transcript =
        engineMutex.withLock {
            val current = engine ?: throw IllegalStateException("The model isn't loaded.")
            withContext(Dispatchers.Default) {
                val result = current.transcribe(samples, languageHint, preview)
                // A decoder loop is cut here, before it reaches a turn, a
                // translation, the glasses or the saved note: the audio is
                // measured, not guessed, from the samples this call actually
                // saw. Every engine's output passes through this one call, so
                // previews, commits, re-cuts and the final pass all get the
                // same rule — and it runs on the source transcript, before any
                // romanisation, so pinyin is never judged by word rate.
                val text = TranscriptGuard.clean(result.text, samples.size.toDouble() / AudioRecorder.SAMPLE_RATE)
                if (text != result.text) {
                    val seconds = samples.size / AudioRecorder.SAMPLE_RATE
                    DebugLog.i(TAG, "transcript guard: ${result.text.length} chars -> ${text.length} for ${seconds}s of audio")
                }
                result.copy(text = text)
            }
        }

    // endregion

    // region Conversation

    /**
     * [live] marks the preview of speech still in progress: it stays on the CPU
     * model (called every half second), while finished turns go to the NPU.
     */
    suspend fun transcribeForConversation(samples: FloatArray, languageHint: String? = null, live: Boolean = false): Transcript =
        transcribe(samples, languageHint, preview = false, live = live)

    /** The chosen microphone for conversation mode (null = the phone's default), Bluetooth switched on. */
    fun beginConversationInput(): android.media.AudioDeviceInfo? = inputs.beginRecording(_state.value.selectedInputKey)

    fun endConversationInput() = inputs.endRecording()

    /** Hands the microphone to conversation mode; the model load is shared with nothing else now. */
    fun enterConversation() {
        if (engine == null && loadJob?.isActive != true) loadEngine()
    }

    fun leaveConversation() = Unit

    /** Channels the chosen microphone (or the built-in one) can record. */
    fun conversationMicChannels(): Int {
        val s = _state.value
        val device = s.inputDevices.firstOrNull { it.key == s.selectedInputKey }
            ?: s.inputDevices.firstOrNull { it.kind == "Built-in microphone" }
        return device?.maxChannels ?: 2
    }

    // endregion

    // region NPU

    /** Whether this phone may use the NPU path at all. */
    fun npuSupported(): Boolean = NpuGate.isSupported(context)

    val npuModelInstalled: Boolean get() = npuFiles.isInstalled()

    val npuModelBytes: Long get() = npuFiles.totalBytes

    /** Turns NPU transcription on or off (on loads it; off frees its ~2 GB). */
    fun setNpuEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(NpuSettings.PREF_KEY, enabled) }
        _state.update { it.copy(npuEnabled = enabled) }
        if (enabled) loadNpu() else releaseNpu(NpuStatus.Off)
    }

    /** The user answered the crash prompt with "keep using the NPU". */
    fun npuCrashResolved(keep: Boolean) {
        CrashGuard.resolved(CrashGuard.Risky.NPU_ASR)
        if (keep) loadNpu() else setNpuEnabled(false)
    }

    private fun releaseNpu(status: NpuStatus) {
        npuJob?.cancel()
        scope.launch {
            val old = npuMutex.withLock { npuEngine.also { npuEngine = null } }
            old?.let { withContext(Dispatchers.Default) { runCatching { it.release() } } }
            _state.update { it.copy(npu = status) }
        }
    }

    /**
     * Loads the NPU model if it's wanted, allowed and on the phone. Never
     * downloads: that's an explicit step ([downloadNpuModel], from the trip
     * check), as it's ~1 GB from a site that is blocked in some countries.
     */
    fun loadNpu() {
        if (npuEngine != null || npuJob?.isActive == true) return
        npuJob = scope.launch {
            val probe = withContext(Dispatchers.Default) { NpuGate.probe(context) }
            val status = withContext(Dispatchers.Default) {
                when {
                    !probe.supported -> NpuStatus.Unsupported
                    !_state.value.npuEnabled -> NpuStatus.Off
                    CrashGuard.Risky.NPU_ASR in CrashGuard.crashedDuring -> NpuStatus.HeldBack
                    !npuFiles.isInstalled() -> NpuStatus.NotDownloaded
                    else -> null
                }
            }
            if (status != null) {
                _state.update { it.copy(npu = status, npuGate = probe) }
                return@launch
            }
            _state.update { it.copy(npu = NpuStatus.Loading, npuGate = probe) }
            try {
                val loaded = withContext(Dispatchers.Default) { Qwen3NpuEngine.create(context, npuFiles.directory) }
                npuMutex.withLock { npuEngine = loaded }
                _state.update { it.copy(npu = NpuStatus.Ready) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                DebugLog.w(TAG, "NPU model didn't load", e)
                _state.update { it.copy(npu = NpuStatus.Failed(e.message ?: "The NPU model didn't load.")) }
            }
        }
    }

    /** Downloads (or restores from the model folder) the NPU model, then loads it. */
    suspend fun downloadNpuModel() {
        var source = InstallSource.NETWORK
        _state.update { it.copy(npu = NpuStatus.Downloading(0.0, source)) }
        var last = -1
        try {
            npuFiles.install(onSource = { source = it }) { p ->
                val percent = (p * 100).toInt()
                if (percent != last) {
                    last = percent
                    _state.update { it.copy(npu = NpuStatus.Downloading(p, source)) }
                }
            }
        } catch (e: CancellationException) {
            _state.update { it.copy(npu = NpuStatus.NotDownloaded) }
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(npu = NpuStatus.Failed(e.message ?: "The NPU model didn't download.")) }
            throw e
        }
        _state.update { it.copy(npu = NpuStatus.NotDownloaded) }
        loadNpu()
    }

    /** Transcribes [samples] on the NPU only (the trip check's self-test); throws if it can't. */
    suspend fun testNpu(samples: FloatArray): Transcript {
        npuJob?.join()
        return npuMutex.withLock {
            val npu = npuEngine ?: error("The NPU model isn't loaded.")
            withContext(Dispatchers.Default) { npu.transcribe(samples) }
        }
    }

    // endregion

    // region Self-test

    /**
     * Transcribes [samples] with [choice] whether or not it's the model in use
     * (the trip check proves every model on the phone loads and hears). The
     * model in use is reused; any other is loaded for this call and released.
     */
    suspend fun testEngine(choice: EngineChoice, samples: FloatArray): Transcript {
        check(models.isInstalled(choice)) { "${choice.shortName} isn't on the phone." }
        if (choice == _state.value.activeEngine && engine != null) return transcribeOnCpu(samples)
        return withContext(Dispatchers.Default) {
            val temporary = createEngine(choice)
            try {
                temporary.transcribe(samples, null, false)
            } finally {
                temporary.release()
            }
        }
    }

    /** Installs [choice] (from the folder, the APK or the network) without making it the model in use. */
    suspend fun installEngine(choice: EngineChoice, progress: (Double) -> Unit) {
        models.install(choice, progress = progress)
        refreshInstalled()
    }

    fun isInstalled(choice: EngineChoice) = models.isInstalled(choice)

    // endregion

    // region Settings

    /** Chooses the mic to record from (null = automatic). */
    fun setInput(key: String?) {
        prefs.edit { putString("inputDevice", key) }
        _state.update { it.copy(selectedInputKey = key) }
    }

    private companion object {
        const val TAG = "TranslatorHost"
    }

    fun setTheme(mode: ThemeMode) {
        prefs.edit { putString("theme", mode.name) }
        _state.update { it.copy(themeMode = mode) }
    }

    // endregion
}
