package com.voicepad.app.conversation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.voicepad.app.BuildConfig
import com.voicepad.app.CrashGuard
import com.voicepad.app.CrashLog
import com.voicepad.app.DebugLog
import com.voicepad.app.TranslatorHost
import com.voicepad.app.TypingBubble
import com.voicepad.app.WidgetMode
import com.voicepad.app.data.Backlog
import com.voicepad.app.data.Note
import com.voicepad.app.data.NoteStore
import com.voicepad.app.data.NoteTranslation
import com.voicepad.app.data.RevisionSource
import com.voicepad.app.data.TranscriptionStatus
import com.voicepad.app.data.TranslationStatus
import com.voicepad.app.data.withTranscription
import com.voicepad.app.glasses.GlassesController
import com.voicepad.app.glasses.GlassesScope
import com.voicepad.app.transcription.ChunkPlanner.Span
import com.voicepad.app.transcription.CapabilityDetector
import com.voicepad.app.transcription.CapabilityTier
import com.voicepad.app.transcription.EnglishTranslator
import com.voicepad.app.transcription.InstallSource
import com.voicepad.app.transcription.LanguageTags
import com.voicepad.app.transcription.TranslationEngine
import com.voicepad.app.transcription.EngineChoice
import com.voicepad.app.transcription.SpeechDetector
import com.voicepad.app.speech.SpeechOutput
import com.voicepad.recorder.AudioRecorder
import com.voicepad.recorder.AudioSources
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.voicepad.app.audio.WavFile
import com.voicepad.app.bump.BumpLink
import com.voicepad.app.bump.BumpProtocol
import com.voicepad.app.bump.BumpSession
import com.voicepad.app.bump.OkHttpBumpLink
import com.voicepad.app.bump.BumpDetector
import com.voicepad.app.bump.BumpSensor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/**
 * Conversation mode: live two-way translation between two languages, shown
 * in big text, with each turn labelled by who said it.
 *
 * - Each finished utterance (found by the voice detector at its pause) is
 *   transcribed with the model notes use, assigned to one of the two
 *   languages, and translated into the other; the utterance still being
 *   spoken is previewed every [TICK_MS].
 * - **Several microphone channels** (a stereo wireless kit with one
 *   transmitter per person, a multi-channel USB interface, or the phone's
 *   own pair of mics) each get their own voice detector; each channel is one
 *   speaker, and speech leaking into the other mics is dropped where it is
 *   quieter ([ChannelAttribution]).
 * - **One channel**: voices are told apart by their sound ([SpeakerEmbedder]
 *   + [SpeakerClustering]), or, without the voice model, by language.
 *
 * Every listening session is also saved as a note (audio plus a speaker-
 * labelled transcript with translations), so nothing is lost.
 */
class ConversationController(
    private val context: Context,
    private val host: TranslatorHost,
    val speech: SpeechOutput,
    val glasses: GlassesController,
) {
    data class Settings(
        val myLanguage: String = "en",
        val theirLanguage: String = "zh",
        /** Universal translates anything into English; Paired is the locked two-language rule. */
        val mode: ConversationMode = ConversationMode.UNIVERSAL,
        /** Microphone channels to record; 1 tells voices apart by sound. */
        val channels: Int = 1,
        val layout: ConversationLayout = ConversationLayout.TRANSCRIPT,
        /** Foldable: the layout remembered for the closed (cover-screen) state. */
        val layoutFolded: ConversationLayout? = null,
        /** Foldable: the layout remembered for the open (inner-screen) state. */
        val layoutUnfolded: ConversationLayout? = null,
        /** Main text size in sp. */
        val textSize: Int = 34,
        /** With one channel, tell speakers apart by voice (downloads a small model). */
        val identifyVoices: Boolean = true,
        /** Open conversation mode when a foldable phone is unfolded. */
        val openOnUnfold: Boolean = false,
        /** Read each translation aloud once its turn is finished. */
        val autoSpeak: Boolean = false,
        /** Which engine translates: Auto, Google ML Kit, or the offline Bergamot (Chinese ↔ English). */
        val translationEngine: TranslationEngine = TranslationEngine.AUTO,
        /**
         * Seconds a turn that sounds unfinished is held open before it's
         * translated anyway, so a pause to think doesn't cut it in two; 0 turns holding off.
         */
        val thinkingPause: Int = 5,
        /** On a foldable, show their side on the cover screen when the phone offers it. */
        val coverScreen: Boolean = true,
        /** Quarter turns to rotate the cover screen's picture by, if the phone shows it sideways. */
        val coverRotation: Int = 0,
        /** Animate the stage even when the phone's own animations are off (e.g. by power saving). */
        val forceAnimations: Boolean = false,
        /** Show the conversation on Even Realities G1 glasses. */
        val glasses: Boolean = false,
        /** What the glasses show: the other person only, or both sides. */
        val glassesScope: GlassesScope = GlassesScope.THEM,
        /** FULL runs the large speech models; LITE drops to SenseVoice for weak hardware. */
        val capabilityTier: CapabilityTier = CapabilityTier.FULL,
        /** Whether the floating capsule is drawn over other apps: off, while translating, or always. */
        val widgetMode: WidgetMode = WidgetMode.OFF,
        /** Annotate the widget's Chinese characters with inline pinyin, e.g. 汉hàn. */
        val widgetPinyin: Boolean = true,
        /** A wider capsule with bigger text that shows more of the conversation at once. */
        val widgetLarge: Boolean = false,
        /** What a second built-in screen (the AYN Thor's lower one) shows. */
        val secondScreen: SecondScreenLayout = SecondScreenLayout.TABLETOP,
        /** Extra quarter turns for the second screen, on top of the layout's own. */
        val secondRotation: Int = 0,
    ) {
        val pair: Pair<String, String> get() = myLanguage to theirLanguage
    }

    sealed interface Readiness {
        data object Off : Readiness
        /**
         * [progress] 0..1 while installing, null while loading. [source] says
         * whether the files are already on the phone or being fetched, so the
         * UI can be worded "installing" vs "downloading"; it defaults to the
         * network. Translation packs are always downloaded, so they keep the
         * default.
         */
        data class Preparing(val progress: Double? = null, val source: InstallSource = InstallSource.NETWORK) : Readiness
        data object Ready : Readiness
        data class Failed(val message: String) : Readiness
    }

    /** A turn held open: [endsAtMs] (uptime) is when it's translated unless speech resumes. */
    data class Hold(val turnId: Long, val endsAtMs: Long, val totalMs: Long)

    /** Where a half-open foldable bends, in window pixels from the top. */
    data class FoldLine(val top: Int, val bottom: Int)

    /** Whether their side can be shown on a foldable's cover screen. */
    enum class Cover(val label: String) {
        UNKNOWN("Not checked yet"),
        UNSUPPORTED("This phone doesn't offer its cover screen to apps"),
        UNAVAILABLE("Offered by this phone, but not available right now"),
        AVAILABLE("Available"),
        ACTIVE("Showing their side"),
    }

    data class UiState(
        val visible: Boolean = false,
        val listening: Boolean = false,
        val settings: Settings = Settings(),
        val turns: List<Turn> = emptyList(),
        /** Speech in progress: not final, may still change. */
        val live: Turn? = null,
        /** A voice is being heard right now. */
        val hearing: Boolean = false,
        /** A finished utterance is being transcribed. */
        val working: Boolean = false,
        /**
         * Seconds of finished speech the recogniser has not transcribed yet, or 0
         * while it keeps up. Shown while listening so a stalled model cannot pass
         * for a quiet room; see [com.voicepad.app.data.Backlog].
         */
        val behindSeconds: Int = 0,
        val hold: Hold? = null,
        /** A foldable is open (flat or half open). */
        val unfolded: Boolean = false,
        /** Set while a foldable stands half open like a laptop. */
        val fold: FoldLine? = null,
        val cover: Cover = Cover.UNKNOWN,
        /** A second screen apps can draw on (the AYN Thor's lower screen), by name; null when there's none. */
        val secondDisplay: String? = null,
        /** Something is showing on that second screen right now. */
        val secondActive: Boolean = false,
        /** Channels actually being recorded. */
        val recordingChannels: Int = 1,
        /** The channels carry the same sound, so voices are told apart by sound instead. */
        val channelsIdentical: Boolean = false,
        /**
         * Something else has the microphone — a call, another recorder, the system mute — so
         * this recording is going nowhere. The recorder never stops or pauses over it; the
         * screen says so, and [MicNotices] decides which line wins.
         */
        val micBusy: Boolean = false,
        /**
         * Capture had stalled (Android kept the stream open but delivered nothing) and was
         * rebuilt; cleared once audio arrives again, so the line is honest about now.
         */
        val micRestarted: Boolean = false,
        val translation: Readiness = Readiness.Off,
        val voiceModel: Readiness = Readiness.Off,
        /** The voice model on the phone was damaged and is being fetched again. */
        val voiceModelDamaged: Boolean = false,
        val message: String? = null,
        /**
         * Features that were running when the app last closed unexpectedly
         * (a native crash, most likely): each is held back until the user
         * says whether to turn it off. See [CrashGuard].
         */
        val crashedDuring: List<CrashGuard.Risky> = emptyList(),
        /** The two-phone (bump) pairing: no room, waiting, paired, or the other phone left. */
        val bump: BumpSession.State = BumpSession.State(),
    ) {
        val layout: ConversationLayout get() = settings.layout

        /** Bump mode is chosen; whether a room is live is [bump]'s business. */
        val bumpMode: Boolean get() = settings.mode == ConversationMode.BUMP

        /** How speakers are being told apart right now. */
        val speakerSource: SpeakerSource
            get() = when {
                recordingChannels > 1 && !channelsIdentical -> SpeakerSource.CHANNEL
                settings.identifyVoices && voiceModel == Readiness.Ready -> SpeakerSource.VOICE
                else -> SpeakerSource.LANGUAGE
            }

        val stage: Stage get() = Stage.of(turns, live, working)

        /** A second built-in screen is showing their side, so this screen can be all yours. */
        /**
         * The far side drawn on a second screen (the AYN Thor's lower one). Two-phone
         * mode has no "their language" pane — its turns carry their own language — so
         * there's nothing to put there.
         */
        val theirsOnSecondScreen: Boolean
            get() = secondActive && settings.mode != ConversationMode.BUMP && settings.secondScreen.showsTheirs
    }

    companion object {
        private const val TICK_MS = 500L
        /** How often the "behind" notice is refreshed; independent of model calls. */
        private const val BACKLOG_TICK_MS = 500L
        /** How many times a turn's read-aloud is tried before it's given up on. */
        private const val MAX_SPEAK_ATTEMPTS = 3
        private const val SR = AudioRecorder.SAMPLE_RATE
        /** Context kept either side of detected speech. */
        private const val PAD = SR / 4
        /** Longest preview of speech in progress. */
        private const val MAX_LIVE = SR * 20
        /** Average dB between the loudest and next channel below which channels count as identical. */
        private const val IDENTICAL_DB = 1.5f
        /** Session number demo turns are filed under: no recording ever uses it, so they're never saved. */
        private const val DEMO_SESSION = 0
        /** How often the audio sweep checks for recordings past their age; 15 minutes to match a session's pace. */
        private const val AUDIO_RETENTION_INTERVAL_MS = 15L * 60L * 1000L

        /** Identifies a turn read out in one language, for the speaker icons. */
        fun speechId(turnId: Long, language: String) = "$turnId:$language"

        /** Who said [turn], for labels and the saved transcript. */
        fun speakerLabel(turn: Turn): String = speakerLabel(turn.speaker, turn.language)

        /**
         * A turn is named by the language it was spoken in, never by a side: in
         * Universal the reader may not know what they heard, and in bump mode
         * "you" and "them" depend on which phone is holding the screen.
         */
        fun speakerLabel(turn: Turn, mode: ConversationMode, @Suppress("UNUSED_PARAMETER") myLanguage: String = "en"): String =
            if (mode == ConversationMode.UNIVERSAL || mode == ConversationMode.BUMP) LanguageNames.label(turn.language)
            else speakerLabel(turn)

        fun speakerLabel(speaker: SpeakerRef?, language: String): String = when (speaker?.source) {
            null -> LanguageNames.native(language)
            SpeakerSource.CHANNEL -> "Mic ${speaker.index + 1}"
            SpeakerSource.VOICE -> "Speaker ${speaker.index + 1}"
            SpeakerSource.LANGUAGE -> LanguageNames.native(language)
            // The other phone: named by its language, like every turn in bump mode.
            SpeakerSource.PEER -> LanguageNames.native(language)
        }
    }

    private val prefs = context.getSharedPreferences("conversation", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recorder = AudioRecorder(context)
    private val translator by lazy { EnglishTranslator(context) }

    /** The translator, for the trip check's self-tests. */
    internal val translatorForChecks: EnglishTranslator get() = translator

    /** Checks, downloads and tests everything the phone needs to work with no network. */
    val tripCheck by lazy { com.voicepad.app.trip.TripCheck(context, host, this) }
    private val store: NoteStore get() = host.store

    private val _state = MutableStateFlow(
        UiState(
            settings = loadSettings(),
            crashedDuring = CrashGuard.crashedDuring,
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    private val settings get() = _state.value.settings

    /** Live level 0..1 of each recorded channel, polled by the UI. */
    val channelLevels: FloatArray get() = recorder.channelLevels

    // region Two phones (bump)

    /**
     * Where the pairing relay is. The real one, unless a debug build was pointed
     * somewhere else (`--es bumpserver ws://10.0.2.2:8080/ws`), so the client can be
     * exercised against a local server before bump.fr1.x0t.cc is up.
     */
    private fun bumpServer(): String =
        prefs.getString("bumpServer", null)?.takeIf { it.isNotBlank() } ?: BumpProtocol.DEFAULT_SERVER

    /** Debug only: point the pairing client at another relay (a laptop's test server). */
    fun setBumpServer(url: String?) {
        if (!BuildConfig.DEBUG) return
        prefs.edit { if (url.isNullOrBlank()) remove("bumpServer") else putString("bumpServer", url) }
    }

    /**
     * The two-phone session: the relay's wait pool, the jolt that pairs it with
     * another phone, this phone's hello, and the other phone's turns. Every
     * state it can be in is something the user did — start, cancel, stop, try
     * again — so two phones never pair themselves.
     */
    val bump: BumpSession = BumpSession(
        scope = scope,
        openLink = { OkHttpBumpLink() },
        name = deviceName(),
        server = ::bumpServer,
    )

    /** The mode bump was entered from, restored when the user stops the session. */
    private var modeBeforeBump: ConversationMode? = null

    /** This phone's name in the other phone's UI. */
    private fun deviceName(): String =
        runCatching { android.os.Build.MODEL }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Phone"

    /** Feels the knock that pairs two phones. */
    private val bumpSensor by lazy { BumpSensor(context) }

    /**
     * Waits for a bump: joins the relay's pool and starts feeling for the knock.
     * This is what opening the two-phone dialog does — opening it is the explicit
     * start, so there's no second tap — and the pair itself is made by bumping the
     * two phones together, not by anything typed or shown.
     */
    fun startBump(): Boolean {
        switchToBump()
        if (!bump.start(settings.myLanguage)) return false
        bumpSensor.start(::onJolt)
        return true
    }

    /**
     * The two-phone dialog was opened. Idempotent: a live session (waiting or
     * paired) is left exactly as it is.
     */
    fun openBumpDialog() {
        if (bump.state.value.running) return
        startBump()
    }

    /**
     * The dialog was closed. A conversation that's already paired outlives the
     * sheet (the strip and the transcript are the conversation); anything else is
     * torn down — socket closed, sensor unregistered, back to no session.
     */
    fun dismissBumpDialog() {
        if (bump.state.value.paired) return
        bump.reset()
        bumpSensor.stop()
        restoreModeAfterBump()
    }

    /** The phone felt the knock: through the relay inside a millisecond or two. */
    private fun onJolt(jolt: BumpDetector.Jolt) {
        bump.bump(jolt.atMs, jolt.magnitude)
    }

    /** A synthetic jolt waiting for the pool to be joined (debug: `--es bumpfire`). */
    private var pendingSyntheticJolt: Float? = null

    /**
     * Debug only: knock the phone's own accelerometer from the outside, so one
     * phone can be both sides of a live pairing test. The sample goes through the
     * same [BumpDetector] a real jolt does — threshold and debounce included — and
     * is sent down the same path. Fired now when the pool is waiting, otherwise
     * held until it is (a launch-time extra arrives before the socket is up).
     */
    fun fireSyntheticBump(strength: Float) {
        if (!BuildConfig.DEBUG) return
        if (!strength.isFinite() || strength <= 0f) return
        if (bump.state.value.phase != BumpSession.Phase.WAITING) {
            pendingSyntheticJolt = strength
            DebugLog.i("BUMP", "synthetic jolt ${strength} m/s² held until the pool is joined")
            return
        }
        val before = bump.state.value.bumpsSent
        val jolt = bumpSensor.inject(strength)
        DebugLog.i(
            "BUMP",
            if (jolt == null) "synthetic jolt ${strength} m/s² ignored by the detector (below the threshold, or inside the debounce)"
            else "synthetic jolt ${strength} m/s² recognised: sample ${jolt.magnitude} m/s² at ${jolt.atMs}, sent=${bump.state.value.bumpsSent > before}",
        )
    }

    /** Gives up waiting for a bump and goes back to the single-phone conversation. */
    fun cancelBump() {
        bump.cancel()
        bumpSensor.stop()
        restoreModeAfterBump()
    }

    /** The language picker in the two-phone dialog: mine, and only mine. */
    fun bumpLanguage(): String = settings.myLanguage

    /**
     * In bump mode each phone declares only its own language: changing it names
     * what this phone hears and speaks, and leaves the room alone.
     */
    fun setMyLanguage(language: String) {
        if (language == settings.myLanguage) return
        changeSettings { it.copy(myLanguage = language) }
        if (settings.mode == ConversationMode.BUMP) {
            bump.setMyLanguage(language)
            ensureEngineFitsMode()
            prepareTranslation()
        } else {
            setLanguages(language, settings.theirLanguage)
        }
    }

    /** Ends the session on both phones and goes back to the single-phone conversation. */
    fun stopBump() {
        bump.stop()
        bumpSensor.stop()
        restoreModeAfterBump()
    }

    /**
     * Tries again, after the other phone left or the link failed: back to the
     * pool for another bump, on the user's tap and never on a timer. The other
     * phone has to do the same, and then the phones are knocked together again.
     */
    fun retryBump(): Boolean {
        if (!bump.retry()) return false
        bumpSensor.start(::onJolt)
        startListening()
        return true
    }

    private fun switchToBump() {
        if (settings.mode == ConversationMode.BUMP) return
        modeBeforeBump = settings.mode
        changeSettings { it.copy(mode = ConversationMode.BUMP) }
        ensureEngineFitsMode()
        clearTurns()
        prepareTranslation()
    }

    private fun restoreModeAfterBump() {
        if (settings.mode != ConversationMode.BUMP) return
        val back = modeBeforeBump ?: ConversationMode.PAIRED
        modeBeforeBump = null
        changeSettings { it.copy(mode = back) }
        ensureEngineFitsMode()
        prepareTranslation()
    }

    /** A session nobody is in shouldn't keep a socket open: leaving bump mode ends the room. */
    private fun endBumpIfLeaving(next: ConversationMode) {
        if (settings.mode == ConversationMode.BUMP && next != ConversationMode.BUMP) {
            bump.stop()
            bumpSensor.stop()
            modeBeforeBump = null
        }
    }

    // endregion

    // region Settings

    private fun loadSettings() = Settings(
        myLanguage = prefs.getString("myLanguage", null) ?: "en",
        theirLanguage = prefs.getString("theirLanguage", null) ?: "zh",
        mode = prefs.getString("mode", null)?.let { runCatching { ConversationMode.valueOf(it) }.getOrNull() }
            ?: ConversationMode.UNIVERSAL,
        channels = prefs.getInt("channels", 1),
        layout = prefs.getString("layout", null)?.let { runCatching { ConversationLayout.valueOf(it) }.getOrNull() }
            ?: ConversationLayout.TRANSCRIPT,
        layoutFolded = prefs.getString("layoutFolded", null)?.let { runCatching { ConversationLayout.valueOf(it) }.getOrNull() },
        layoutUnfolded = prefs.getString("layoutUnfolded", null)?.let { runCatching { ConversationLayout.valueOf(it) }.getOrNull() },
        textSize = prefs.getInt("textSize", 34),
        identifyVoices = prefs.getBoolean("identifyVoices", true),
        openOnUnfold = prefs.getBoolean("openOnUnfold", false),
        autoSpeak = prefs.getBoolean("autoSpeak", false),
        translationEngine = prefs.getString("translationEngine", null)?.let { runCatching { TranslationEngine.valueOf(it) }.getOrNull() }
            ?: TranslationEngine.AUTO,
        thinkingPause = prefs.getInt("thinkingPause", 5),
        coverScreen = prefs.getBoolean("coverScreen", true),
        coverRotation = prefs.getInt("coverRotation", 0),
        forceAnimations = prefs.getBoolean("forceAnimations", false),
        glasses = prefs.getBoolean("glasses", false),
        glassesScope = prefs.getString("glassesScope", null)?.let { runCatching { GlassesScope.valueOf(it) }.getOrNull() }
            ?: GlassesScope.THEM,
        widgetMode = prefs.getString("widgetMode", null)?.let { runCatching { WidgetMode.valueOf(it) }.getOrNull() }
            ?: WidgetMode.OFF,
        widgetPinyin = prefs.getBoolean("widgetPinyin", true),
        widgetLarge = prefs.getBoolean("widgetLarge", false),
        secondScreen = prefs.getString("secondScreen", null)?.let { runCatching { SecondScreenLayout.valueOf(it) }.getOrNull() }
            ?: SecondScreenLayout.TABLETOP,
        secondRotation = prefs.getInt("secondRotation", 0),
        capabilityTier = CapabilityDetector.current(context),
    )

    private fun saveSettings(s: Settings) = prefs.edit {
        putString("myLanguage", s.myLanguage)
        putString("theirLanguage", s.theirLanguage)
        putString("mode", s.mode.name)
        putInt("channels", s.channels)
        putString("layout", s.layout.name)
        putString("layoutFolded", s.layoutFolded?.name)
        putString("layoutUnfolded", s.layoutUnfolded?.name)
        putInt("textSize", s.textSize)
        putBoolean("identifyVoices", s.identifyVoices)
        putBoolean("openOnUnfold", s.openOnUnfold)
        putBoolean("autoSpeak", s.autoSpeak)
        putString("translationEngine", s.translationEngine.name)
        putInt("thinkingPause", s.thinkingPause)
        putBoolean("coverScreen", s.coverScreen)
        putInt("coverRotation", s.coverRotation)
        putBoolean("forceAnimations", s.forceAnimations)
        putBoolean("glasses", s.glasses)
        putString("glassesScope", s.glassesScope.name)
        putString("widgetMode", s.widgetMode.name)
        putBoolean("widgetPinyin", s.widgetPinyin)
        putBoolean("widgetLarge", s.widgetLarge)
        putString("secondScreen", s.secondScreen.name)
        putInt("secondRotation", s.secondRotation)
    }

    private fun changeSettings(transform: (Settings) -> Settings): Settings {
        val updated = transform(settings)
        saveSettings(updated)
        _state.update { it.copy(settings = updated) }
        return updated
    }

    /** Sets the two languages; picking the other side's language swaps them. */
    fun setLanguages(mine: String, theirs: String) {
        val (a, b) = if (mine == theirs) settings.theirLanguage to settings.myLanguage else mine to theirs
        changeSettings { it.copy(myLanguage = a, theirLanguage = b) }
        if (_state.value.visible) prepareTranslation()
    }

    /**
     * Switches between Universal, Paired and the two-phone rule. Old turns were
     * translated under the other rule, so the feed is cleared rather than
     * reinterpreting them. Leaving bump mode ends the room it was in.
     */
    fun setMode(mode: ConversationMode) {
        if (mode == settings.mode) return
        endBumpIfLeaving(mode)
        changeSettings { it.copy(mode = mode) }
        if (mode == ConversationMode.BUMP) ensureEngineFitsMode()
        clearTurns()
        if (_state.value.visible) prepareTranslation()
    }

    fun swapLanguages() = setLanguages(settings.theirLanguage, settings.myLanguage)

    /**
     * A language was picked by hand: the pair is back in charge, in both
     * directions. Universal is chosen from the same list and turns that off.
     */
    fun chooseLanguage(mine: String, theirs: String) {
        if (mine == theirs) return
        if (settings.mode == ConversationMode.PAIRED && mine == settings.myLanguage && theirs == settings.theirLanguage) return
        endBumpIfLeaving(ConversationMode.PAIRED)
        changeSettings { it.copy(myLanguage = mine, theirLanguage = theirs, mode = ConversationMode.PAIRED) }
        clearTurns()
        if (_state.value.visible) prepareTranslation()
    }

    /** '中文 ⇄ English': the pair the app is best at, selected from a language picker. */
    fun chooseChinesePair() {
        if (settings.mode == ConversationMode.PAIRED && settings.myLanguage == "en" && settings.theirLanguage == "zh") return
        endBumpIfLeaving(ConversationMode.PAIRED)
        changeSettings { it.copy(myLanguage = "en", theirLanguage = "zh", mode = ConversationMode.PAIRED) }
        clearTurns()
        if (_state.value.visible) prepareTranslation()
    }

    /** 'All languages → English': the universal rule, selected from a language picker. */
    fun chooseUniversal() {
        if (settings.mode == ConversationMode.UNIVERSAL) return
        endBumpIfLeaving(ConversationMode.UNIVERSAL)
        changeSettings { it.copy(mode = ConversationMode.UNIVERSAL) }
        ensureEngineFitsMode()
        clearTurns()
        if (_state.value.visible) prepareTranslation()
    }

    /**
     * The reader says a message was in another language, not the one the speech
     * model heard: that message is re-read as the language they pick and
     * translated again, without touching the rest of the feed.
     */
    fun retranslateAs(id: Long, language: String) {
        val turn = _state.value.turns.firstOrNull { it.id == id } ?: return
        if (turn.language == language) return
        _state.update { st ->
            st.copy(turns = st.turns.map { t ->
                if (t.id != id) t else t.copy(
                    language = language,
                    target = UniversalPipeline.TARGET,
                    translation = null,
                    translationRomanization = null,
                    translationFailed = false,
                    untranslatable = false,
                    pending = true,
                    held = false,
                    romanization = translator.romanize(language, t.text),
                )
            })
        }
        translate(id, asLanguage = language)
    }

    /**
     * Pins the conversation: English and [language], each direction, from here on.
     * What is already on screen is left alone — it was translated into English
     * under the universal rule, which is exactly what the reader has been reading.
     */
    fun pinLanguage(language: String) {
        if (language == settings.myLanguage) return
        if (settings.mode == ConversationMode.PAIRED && settings.theirLanguage == language) return
        endBumpIfLeaving(ConversationMode.PAIRED)
        changeSettings { it.copy(myLanguage = "en", theirLanguage = language, mode = ConversationMode.PAIRED) }
        if (_state.value.visible) prepareTranslation()
    }

    /**
     * Universal hears the world; the paired engines (SenseVoice, Parakeet) only hear
     * their own corner of it. If a world model is already on the phone, use it rather
     * than silently transcribing Bulgarian as Russian.
     *
     * Bump mode has a pair of its own — each phone knows both languages — so it
     * follows the pair rule instead: an East-Asian side means the Auto Asian
     * pipeline, anything else Whisper turbo (see [BumpEngine]), and only a model
     * already on the phone: nothing starts a big download mid-conversation.
     */
    private fun ensureEngineFitsMode() {
        // Lite never runs the heavy models: drop to SenseVoice.
        if (settings.capabilityTier == CapabilityTier.LITE) {
            if (host.state.value.activeEngine.tooHeavyForLite) host.setEngineChoice(EngineChoice.SENSE_VOICE)
            return
        }
        val s = host.state.value
        if (settings.mode == ConversationMode.BUMP) {
            // My own language decides how my speech is heard; the other phone's speech
            // arrives as text and is translated, never transcribed here.
            val engine = BumpEngine.forMine(settings.myLanguage, s.installedEngines, settings.capabilityTier)
            if (engine != null && engine != s.activeEngine) host.setEngineChoice(engine)
            return
        }
        if (settings.mode != ConversationMode.UNIVERSAL) return
        if (s.activeEngine.hearsTheWorld) return
        val target = listOf(EngineChoice.WHISPER_TURBO, EngineChoice.WHISPER_SMALL)
            .firstOrNull { it in s.installedEngines } ?: return
        host.setEngineChoice(target)
    }

    /** Records [channels] mic channels from now on (restarts listening if it's on). */
    fun setChannels(channels: Int) {
        if (channels == settings.channels) return
        changeSettings { it.copy(channels = channels) }
        if (_state.value.listening) {
            stopListening()
            startListening()
        }
    }

    /** Switches to the next layout (the control strip's layout button); returns it. */
    fun cycleLayout(): ConversationLayout {
        val next = _state.value.layout.next()
        setLayout(next)
        return next
    }

    /** Sets the layout, and on a foldable remembers it for whichever state the phone is in. */
    fun setLayout(layout: ConversationLayout) {
        changeSettings { s ->
            if (_state.value.unfolded) s.copy(layout = layout, layoutUnfolded = layout)
            else s.copy(layout = layout, layoutFolded = layout)
        }
    }

    fun setTextSize(size: Int) { changeSettings { it.copy(textSize = size.coerceIn(18, 96)) } }

    fun setIdentifyVoices(enabled: Boolean) {
        changeSettings { it.copy(identifyVoices = enabled) }
        if (enabled && _state.value.visible) ensureVoiceModel()
    }

    fun setOpenOnUnfold(enabled: Boolean) { changeSettings { it.copy(openOnUnfold = enabled) } }

    fun setAutoSpeak(enabled: Boolean) {
        // Only what's said from now on is read out, not the conversation so far.
        if (enabled) spokenTurns += _state.value.turns.map { it.id }
        changeSettings { it.copy(autoSpeak = enabled) }
        if (!enabled) speech.stop()
    }

    /** Picks which engine translates, then warms up what that engine needs. */
    fun setTranslationEngine(engine: TranslationEngine) {
        if (engine == settings.translationEngine) return
        changeSettings { it.copy(translationEngine = engine) }
        translator.translationEngine = engine
        if (_state.value.visible) prepareTranslation()
    }

    /** Whether the fully-offline Bergamot engine can translate on this phone. */
    val bergamotAvailable get() = translator.bergamotAvailable

    /** Which saved note each listening session writes to, for pins made from its turns. */
    private val sessionNotes = mutableMapOf<Int, String>()

    /**
     * Pins [turn] as a phrase, or unpins it when its words are pinned already.
     * Returns true when it is pinned now.
     */
    fun togglePin(turn: Turn): Boolean {
        val sessionTurns = _state.value.turns.filter { it.session == turn.session }
        val index = sessionTurns.indexOfFirst { it.id == turn.id }.takeIf { it >= 0 }
        return host.pins.toggle(PhrasePins.fromTurn(turn, sessionNotes[turn.session], index))
    }

    /** Whether [turn]'s words are pinned. */
    fun isPinned(turn: Turn): Boolean = host.pins.find(turn.text, turn.translation) != null

    /** Says [text] in [language], e.g. a pinned phrase; saying the same [id] again stops it. */
    fun say(id: String, text: String, language: String) = speech.say(id, text, language)

    /** Says [turn] in [language] (its original or its translation); tapping again stops it. */
    fun speak(turn: Turn, language: String) {
        val text = turn.textIn(language) ?: return
        speech.say(speechId(turn.id, language), text, language)
    }
    fun setThinkingPause(seconds: Int) { changeSettings { it.copy(thinkingPause = seconds.coerceIn(0, 15)) } }

    fun setCoverScreen(enabled: Boolean) { changeSettings { it.copy(coverScreen = enabled) } }

    fun setCoverRotation(quarterTurns: Int) { changeSettings { it.copy(coverRotation = quarterTurns.mod(4)) } }

    fun setForceAnimations(enabled: Boolean) { changeSettings { it.copy(forceAnimations = enabled) } }

    /** Shows the conversation on the glasses from now on (and connects them), or stops doing so. */
    fun setGlasses(enabled: Boolean) {
        changeSettings { it.copy(glasses = enabled) }
        applyGlasses()
    }

    fun setGlassesScope(scope: GlassesScope) { changeSettings { it.copy(glassesScope = scope) } }

    /**
     * Overrides the hardware tier: FULL runs the large models, LITE drops to
     * SenseVoice. Re-enabling FULL clears the RTF window so a fresh start
     * doesn't immediately re-lock.
     */
    fun setCapabilityTier(tier: CapabilityTier) {
        if (tier == settings.capabilityTier) return
        CapabilityDetector.set(context, tier)
        if (tier == CapabilityTier.FULL) CapabilityDetector.resetRtf()
        changeSettings { it.copy(capabilityTier = tier) }
        if (_state.value.visible) ensureEngineFitsMode()
    }

    /** Starts or stops the glasses' view of the conversation; on, it connects them if they aren't yet. */
    private fun applyGlasses() {
        if (settings.glasses && _state.value.visible) glasses.follow(_state) else glasses.stop()
    }

    /** Reported by the activity as the phone's cover screen comes and goes. */
    fun setCover(cover: Cover) = _state.update { it.copy(cover = cover) }

    fun setSecondScreen(layout: SecondScreenLayout) { changeSettings { it.copy(secondScreen = layout) } }

    fun setSecondRotation(quarterTurns: Int) { changeSettings { it.copy(secondRotation = quarterTurns.mod(4)) } }

    /** What [com.voicepad.app.DualScreen] found and is doing. */
    fun setSecondDisplay(name: String?, active: Boolean) =
        _state.update { it.copy(secondDisplay = name, secondActive = active && name != null) }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private fun showMessage(message: String) = _state.update { it.copy(message = message) }

    /** Clears the screen (everything is already saved as notes). */
    fun clearTurns() {
        heldTurnId = null
        _state.update { it.copy(turns = emptyList(), live = null, hold = null) }
        // A cleared history means no translation to carry to the next turn,
        // and nothing left for the capsule to keep showing.
        lastTranslation = null
        lastTranslationLanguage = null
        widgetText = null
        widgetTranslation = null
    }

    /**
     * Debug only — launch the activity with `--ez demo true`: fills the screen
     * with settled turns and one pending one so the subtitle layout can be
     * photographed without speaking. Nothing here is ever saved: the turns
     * belong to session [DEMO_SESSION], which no real recording uses, and no
     * session is started. Release builds refuse it.
     */
    fun injectDemo() {
        if (!BuildConfig.DEBUG) return
        val demo = listOf(
            Turn(
                id = 1, session = DEMO_SESSION, speaker = SpeakerRef(SpeakerSource.VOICE, 1),
                language = "fr", text = "On devrait partir vers six heures.", target = "en",
                translation = "We should leave around six.", start = 0, end = SR,
            ),
            Turn(
                id = 2, session = DEMO_SESSION, speaker = SpeakerRef(SpeakerSource.VOICE, 1),
                language = "es", text = "¿Dónde está la estación de tren?", target = "en",
                translation = "Where is the train station?", start = SR, end = 2 * SR,
            ),
            Turn(
                id = 3, session = DEMO_SESSION, speaker = SpeakerRef(SpeakerSource.VOICE, 0),
                // English is never translated in Universal: there is no translation line.
                language = "en", text = "Sounds good — see you at six.", target = "en",
                translation = null, start = 2 * SR, end = 3 * SR,
            ),
            Turn(
                id = 4, session = DEMO_SESSION, speaker = SpeakerRef(SpeakerSource.VOICE, 1),
                language = "zh", text = "你好，今天过得怎么样？", target = "en",
                translation = "Hi — how's your day going?",
                romanization = "nǐ hǎo, jīn tiān guò de zěn me yàng?",
                start = 3 * SR, end = 4 * SR,
            ),
            Turn(
                id = 5, session = DEMO_SESSION, speaker = SpeakerRef(SpeakerSource.VOICE, 1),
                // No English pack for Georgian: the transcript stands, with its pronunciation above.
                language = "ka", text = "გამარჯობა, როგორ ხარ?", target = "en",
                translation = null, untranslatable = true,
                romanization = "gamarjoba, rogor khar?",
                start = 4 * SR, end = 5 * SR,
            ),
            Turn(
                id = 6, session = DEMO_SESSION, speaker = SpeakerRef(SpeakerSource.VOICE, 0),
                // English spoken, Chinese translated: the pinyin belongs over those characters.
                language = "en", text = "The train leaves at six.", target = "zh",
                translation = "火车六点出发。",
                translationRomanization = "huǒ chē liù diǎn chū fā.",
                start = 5 * SR, end = 6 * SR,
            ),
        )
        // Visible, so opening the app doesn't start listening or touch the note store.
        // A smaller size so all four sample turns fit in one photograph.
        _state.update {
            it.copy(
                visible = true, listening = false, turns = demo, live = null, hold = null,
                settings = it.settings.copy(
                    layout = ConversationLayout.TRANSCRIPT,
                    textSize = 20,
                    // The demo shows what the product is for: anything in, English out.
                    mode = ConversationMode.UNIVERSAL,
                ),
            )
        }
    }

    // endregion

    // region Floating widget

    /** The loop pushing live state into the bubble while it's shown; null when hidden. */
    private var bubbleJob: Job? = null

    /**
     * The last utterance the capsule showed, kept across brief silences,
     * pauses and turn commits so a glance between sentences still reads;
     * cleared by clearTurns(), close() and a new listening session.
     */
    private var widgetText: String? = null
    private var widgetTranslation: String? = null

    /** Off, while translating, or always: whether the capsule floats over other apps. */
    fun setWidgetMode(mode: WidgetMode) {
        changeSettings { it.copy(widgetMode = mode) }
        if (mode != WidgetMode.OFF && !android.provider.Settings.canDrawOverlays(context)) {
            // The widget draws over other apps; ask for that the first time it's needed.
            requestOverlayPermission()
        }
        syncWidget()
    }

    /** Show pinyin in the widget next to the Chinese characters, e.g. 汉hàn. */
    fun setWidgetPinyin(enabled: Boolean) {
        changeSettings { it.copy(widgetPinyin = enabled) }
    }

    /** A larger capsule: wider, bigger text, more lines of the live text and translation. */
    fun setWidgetLarge(enabled: Boolean) {
        changeSettings { it.copy(widgetLarge = enabled) }
    }

    private fun widgetWanted(): Boolean = when (settings.widgetMode) {
        WidgetMode.OFF -> false
        WidgetMode.ALWAYS -> true
        WidgetMode.WHILE_TRANSLATING -> _state.value.listening
    }

    /** Opens the system screen for "Display over other apps", so the bubble can float. */
    private fun requestOverlayPermission() {
        runCatching {
            val intent = Intent(
                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /** Shows the bubble when it's wanted and allowed, hides it otherwise. */
    private fun syncWidget() {
        if (widgetWanted() && android.provider.Settings.canDrawOverlays(context)) showWidget() else hideWidget()
    }

    private fun showWidget() {
        if (!widgetWanted()) return
        if (!android.provider.Settings.canDrawOverlays(context)) return
        TypingBubble.show(
            context,
            onPause = ::stopListening,
            onOpen = {
                TypingBubble.openApp()
                resumeConversation()
            },
        )
        if (bubbleJob?.isActive == true) return
        bubbleJob = scope.launch {
            while (isActive) {
                val s = _state.value
                val live = s.live
                if (live != null && live.text.isNotBlank()) {
                    // A live utterance: the capsule follows it. Its translation
                    // may still be in flight — the turn carries the carried-over
                    // one, which is better than a blank line.
                    widgetText = live.text
                    widgetTranslation = live.translation
                }
                // No live utterance (a silence, a pause, a commit): the capsule
                // keeps the last one instead of going blank.
                TypingBubble.update(
                    translating = s.listening,
                    text = widgetText ?: "",
                    translation = widgetTranslation,
                    pinyin = settings.widgetPinyin,
                    large = settings.widgetLarge,
                    level = channelLevels.maxOrNull() ?: 0f,
                    noAudio = recorder.captureError != null,
                    micBusy = s.micBusy,
                )
                delay(100)
            }
        }
    }

    private fun hideWidget() {
        bubbleJob?.cancel()
        bubbleJob = null
        TypingBubble.hide()
    }

    /**
     * The user tapped the capsule: bring the conversation back — open it when
     * it's closed, resume listening when it's paused. A no-op while translating.
     * open() alone is not enough: it ignores the call while the conversation is
     * already visible, and onAppStarted only resumes a conversation that was
     * paused by going to the background.
     */
    private fun resumeConversation() {
        if (!_state.value.visible) open()
        else if (!_state.value.listening) startListening()
    }

    // endregion

    // region Audio tests

    /**
     * Debug only — `--es switchtest <dir>` replays pairs of WAVs through the language-switch
     * cut: each pair is joined with a short silence where the clips met, and both halves are
     * listened to in their own language, exactly as the live re-cut does.
     */
    fun runSwitchTests(dir: File) {
        if (!BuildConfig.DEBUG) return
        scope.launch {
            val report = File(dir.parentFile, "switch-results.txt").apply { writeText("") }
            fun log(line: String) {
                android.util.Log.i("SWITCHTEST", line)
                report.appendText(line + "\n")
            }
            val files = dir.listFiles { f -> f.isFile && f.extension.equals("wav", true) }
                ?.sortedBy { it.name }.orEmpty()
            var waited = 0
            while (!host.isEngineReady && waited < 120_000) {
                delay(500)
                waited += 500
            }
            log("engine=${host.state.value.activeEngine} pairs=${files.size / 2}")
            val recut = SwitchRecut { samples, hint ->
                host.transcribeForConversation(samples, hint)?.let { SwitchRecut.Hearing(it.text, it.language) }
            }
            for (i in 0 until files.size - 1 step 2) {
                val a = WavFile.read(files[i]) ?: continue
                val b = WavFile.read(files[i + 1]) ?: continue
                val aText = runCatching { host.transcribeForConversation(a) }.getOrNull()?.text?.trim().orEmpty()
                val bTranscript = runCatching { host.transcribeForConversation(b) }.getOrNull()
                val bText = bTranscript?.text?.trim().orEmpty()
                val aLanguage = ConversationDetect.language(
                    null, translator.languageCandidates(aText), aText, settings.theirLanguage,
                )
                val bLanguage = ConversationDetect.language(
                    bTranscript?.language, translator.languageCandidates(bText), bText, settings.theirLanguage,
                )
                // The clips as the recorder would hold them: second one right after the first.
                val union = a + FloatArray(SR * 15 / 100) + b
                val started = System.currentTimeMillis()
                val split = runCatching {
                    recut.split(
                        union,
                        join = a.size + SR * 15 / 100,
                        previousLanguage = aLanguage,
                        newLanguage = bLanguage,
                        syllables = LanguageCut.syllables(bText),
                        newDurationSeconds = b.size / SR.toFloat(),
                    )
                }.getOrNull()
                val took = System.currentTimeMillis() - started
                log("${files[i].name}+${files[i + 1].name}|$aLanguage->$bLanguage|ms=$took")
                log("  A: $aText")
                log("  B: $bText")
                if (split == null) {
                    log("  SPLIT: none")
                } else {
                    val seconds = split.cut / SR.toFloat()
                    log("  LEFT  [${split.leftLanguage}] (${"%.2f".format(seconds)}s, pause=${split.quiet}): ${split.leftText}")
                    log("  RIGHT [${split.rightLanguage}]: ${split.rightText}")
                }
            }
            log("DONE")
        }
    }

    /**
     * Debug only — `--es audiodir <dir>` transcribes every WAV in that folder under the
     * app's external files dir and logs the result, so known recordings can be checked
     * without a microphone in the room.
     */
    fun runAudioTests(dir: File) {
        if (!BuildConfig.DEBUG) return
        scope.launch {
            val report = File(dir.parentFile, "test-results.txt").apply { writeText("") }
            fun log(line: String) {
                android.util.Log.i("TESTAUDIO", line)
                report.appendText(line + "\n")
            }
            val files = dir.listFiles { f -> f.isFile && f.extension.equals("wav", true) }
                ?.sortedBy { it.name }.orEmpty()
            log("engine=${host.state.value.activeEngine} files=${files.size}")
            var waited = 0
            while (!host.isEngineReady && waited < 120_000) {
                delay(500)
                waited += 500
            }
            log("ready=${host.isEngineReady} engine=${host.state.value.activeEngine}")
            for (f in files) {
                val samples = WavFile.read(f)
                if (samples.isEmpty()) {
                    log("${f.name}|EMPTY")
                    continue
                }
                val started = System.currentTimeMillis()
                val transcript = runCatching { host.transcribeForConversation(samples) }.getOrNull()
                val took = System.currentTimeMillis() - started
                if (transcript == null) {
                    log("${f.name}|ERROR|ms=$took")
                    continue
                }
                val text = transcript.text.trim()
                val language = ConversationDetect.language(
                    transcript.language, translator.languageCandidates(text), text, settings.theirLanguage,
                )
                val roman = translator.romanize(language, text)
                log(
                    "${f.name}|ms=$took|model=${transcript.language}|lang=$language|" +
                        "${text.replace('\n', ' ')}|roman=$roman",
                )
                if (language != "en" && text.isNotEmpty()) {
                    val translated = runCatching { translator.translate(text, language) }.getOrNull()
                    log("${f.name}|EN|${translated?.english ?: "NO_PACK"}")
                }
            }
            log("DONE")
        }
    }

    // endregion

    // region Opening, closing, folding

    private var openedByUnfold = false
    private var pausedInBackground = false
    /** Last fold state seen; null until the first reading after launch. */
    private var lastUnfolded: Boolean? = null

    fun open(byUnfold: Boolean = false) {
        if (_state.value.visible) return
        openedByUnfold = byUnfold
        // Speakers are numbered afresh for each conversation (pausing keeps them).
        voices.reset()
        lastVoiceFor.clear()
        ensureEngineFitsMode()
        host.enterConversation()
        _state.update { it.copy(visible = true) }
        prepareTranslation()
        if (settings.identifyVoices) ensureVoiceModel()
        applyGlasses()
        startListening()
    }

    fun close() {
        if (!_state.value.visible) return
        openedByUnfold = false
        pausedInBackground = false
        stopListening()
        _state.update { it.copy(visible = false, live = null, message = null) }
        speech.stop()
        releaseHeld()
        glasses.stop()
        host.leaveConversation()
        // Closing ends the conversation — and the room it was having, if it was a
        // two-phone one: a session nobody is watching shouldn't keep a socket and
        // the other person's turns arriving. The mode stays; pairing is a tap away.
        if (bump.state.value.running) {
            bump.stop()
            bumpSensor.stop()
            modeBeforeBump = null
        }
        // Closing ends the conversation: nothing left to carry or to show.
        lastTranslation = null
        lastTranslationLanguage = null
        widgetText = null
        widgetTranslation = null
        syncWidget()
    }

    /**
     * Called with the window's fold state whenever it changes. Unfolding opens
     * conversation mode (if that's switched on); folding again closes it if
     * unfolding opened it.
     */
    fun onFoldStateChanged(unfolded: Boolean, fold: FoldLine? = null) {
        val previous = lastUnfolded
        lastUnfolded = unfolded
        if (_state.value.unfolded != unfolded || _state.value.fold != fold) _state.update { it.copy(unfolded = unfolded, fold = fold) }
        // Each fold state remembers its own layout: land on the one for this state —
        // on the first reading of a launch too, not only on a change. Slabs and fresh
        // installs remember nothing per state, so this is a no-op for them.
        val remembered = if (unfolded) settings.layoutUnfolded else settings.layoutFolded
        if (remembered != null && remembered != settings.layout) setLayout(remembered)
        if (previous == null || previous == unfolded) return
        if (unfolded && settings.openOnUnfold && !_state.value.visible) open(byUnfold = true)
        if (!unfolded && openedByUnfold && _state.value.visible) close()
    }

    /**
     * The app went to the background. With [ConversationService] running, the
     * microphone keeps working (and so do the glasses) until the user pauses;
     * without it Android stops giving us audio, so pause as before.
     */
    fun onAppStopped() {
        if (!_state.value.visible || !_state.value.listening) return
        // The service may have been refused after it was asked for (Android won't
        // always let a microphone service start), so ask it rather than assume.
        if (backgroundService && ConversationService.isForeground) return
        pausedInBackground = true
        stopListening()
    }

    fun onAppStarted() {
        // Returning from the system's "Display over other apps" screen: the
        // permission may have just been granted, so re-check the capsule.
        syncWidget()
        if (!_state.value.visible) return
        if (pausedInBackground) {
            pausedInBackground = false
            startListening()
            return
        }
        // Listening says on but nothing is recording (the system took the
        // service, or the microphone failed while away): start it again.
        if (_state.value.listening && session == null && finishingJob?.isActive != true) {
            startBackgroundService()
            val previous = finishingJob
            scope.launch {
                previous?.join()
                if (_state.value.listening && session == null) begin()
            }
        }
    }

    // endregion

    // region Listening

    /** One microphone channel with its own voice detector. */
    private inner class Lane(val channel: Int) {
        val detector: SpeechDetector? = runCatching { SpeechDetector(context.assets) }.getOrNull()
        var detectedUpTo = 0
        /** Last position the detector heard no speech; the current utterance began after it. */
        var quietAt = 0
        /** End of the last finished utterance. */
        var finishedUpTo = 0
        val pending = ArrayDeque<Span>()
    }

    /** One listening session: one recording, one saved note. */
    private inner class Session(val number: Int, val noteId: String, val lanes: List<Lane>) {
        val startedAt = System.currentTimeMillis()
        var silenceReported = false
        /**
         * The utterance a model call is working on right now. [step] takes it out
         * of [Lane.pending] before the call, so without this the backlog would go
         * blind exactly while the model is stalled on it; it stays the oldest
         * waiting utterance until the call returns.
         */
        var inFlight: Span? = null
    }

    private var session: Session? = null
    private var sessionCount = 0
    private var loopJob: Job? = null
    /** Previous session still finishing (its audio lives in [recorder] until then). */
    private var finishingJob: Job? = null
    /** The note [finishingJob] is still writing; swept last, never under the job. */
    private var finishingNoteId: String? = null
    private var nextTurnId = 1L
    private val translationJobs = mutableMapOf<Long, Job>()
    private var liveTranslateJob: Job? = null
    /**
     * The latest translation completed this session, carried to new turns in
     * the same language until a better one arrives, so the capsule never goes
     * blank between sentences. Reset by clearTurns() and close().
     */
    private var lastTranslation: String? = null
    private var lastTranslationLanguage: String? = null
    /** The turn held open for a thinking pause, if any. */
    private var heldTurnId: Long? = null
    private var separationTotal = 0f
    private var separationCount = 0
    /** Turns already read aloud (or that shouldn't be). */
    private val spokenTurns = mutableSetOf<Long>()
    /** Read-aloud tries per turn: a line that didn't come out is retried a few times. */
    private val speakAttempts = mutableMapOf<Long, Int>()
    /**
     * Stretches of the recording during which the phone was talking. Speech
     * found there is the phone's own voice coming back through the mic.
     */
    private val muted = mutableListOf<IntRange>()
    private var mutedFrom: Int? = null

    init {
        // Another app has the microphone (a call, another recorder) or the system muted it:
        // the room goes quiet with no error at all. The recorder keeps recording and never
        // decides what to do about it; this app says why on screen (see [MicNotices]).
        recorder.onMicBusyChanged = { busy, reason ->
            DebugLog.w("CONV", if (busy) "mic busy: ${reason ?: "no reason given"}" else "mic free again")
            _state.update { it.copy(micBusy = busy) }
        }
        // The translator reads the engine choice the same way the UI does.
        translator.translationEngine = settings.translationEngine
        // A low-memory close while the heavy model was in use is the same
        // downgrade trigger as a crash during heavy transcription: surface the
        // same "Use the smaller SenseVoice model" prompt.
        if (CrashLog.pendingIsLowMemory(context) &&
            settings.capabilityTier == CapabilityTier.FULL &&
            host.state.value.activeEngine.tooHeavyForLite
        ) {
            CrashGuard.report(CrashGuard.Risky.HEAVY_ASR)
            _state.update { it.copy(crashedDuring = CrashGuard.crashedDuring) }
        }
        scope.launch {
            speech.state.map { it.playing }.distinctUntilChanged().collect { playing ->
                if (session == null) return@collect
                val now = recorder.sampleCount
                if (playing) {
                    mutedFrom = now
                } else {
                    // The room keeps echoing for a moment after the voice stops.
                    muted += (mutedFrom ?: now)..(now + SR * 3 / 10)
                    mutedFrom = null
                }
            }
        }
        // The pairing session lives next to the conversation, not inside it: its
        // state is mirrored into the screen's state, and the other phone's turns
        // come through the same path a spoken one does.
        var lastBumpPhase: BumpSession.Phase? = null
        var lastPeerLabel: String? = null
        scope.launch {
            bump.state.collect { session ->
                _state.update { it.copy(bump = session) }
                if (session.phase != lastBumpPhase) {
                    lastBumpPhase = session.phase
                    DebugLog.i(
                        "BUMP",
                        "phase=${session.phase} room=${session.room} role=${session.role} " +
                            "peer=${session.peerName}/${session.peerLanguage} bumps=${session.bumpsSent} error=${session.error}",
                    )
                }
                val peerLabel = listOfNotNull(session.peerName, session.peerLanguage).joinToString("/")
                if (peerLabel != lastPeerLabel) {
                    lastPeerLabel = peerLabel
                    if (peerLabel.isNotEmpty()) {
                        DebugLog.i("BUMP", "peer hello: name=${session.peerName} lang=${session.peerLanguage}")
                    }
                }
                // The accelerometer only matters while the pool is waiting for a bump.
                if (session.phase == BumpSession.Phase.WAITING) {
                    bumpSensor.start(::onJolt)
                    // Where we are, to about a kilometre, so the relay can tell two phones
                    // bumped together from two strangers — only if location is already on.
                    bumpSensor.coarseLocation()?.let { (lat, lon) -> bump.located(lat, lon) }
                    // A launch-time synthetic jolt waited for the socket to be up.
                    pendingSyntheticJolt?.let { strength -> pendingSyntheticJolt = null; fireSyntheticBump(strength) }
                } else {
                    bumpSensor.stop()
                }
                // A pairing means the conversation is on: listen to this wearer from here.
                if (session.paired && settings.mode == ConversationMode.BUMP && !_state.value.listening) startListening()
            }
        }
        scope.launch { bump.turns.collect(::onPeerTurn) }
        // Retention: delete the recordings the chosen age lets go of, now and
        // every so often while the app is open, so a phone in a long conversation
        // gets its disk back without a restart. The note being recorded is never
        // a candidate (its status is RECORDING), and no note or transcript is
        // ever removed.
        scope.launch {
            while (isActive) {
                withContext(Dispatchers.IO) { host.sweepAudioRetention(busyIds = liveNoteIds()) }
                delay(AUDIO_RETENTION_INTERVAL_MS)
            }
        }
        // The capsule (Always mode) comes back with the app; permission is
        // only ever asked for from setWidgetMode, never here.
        syncWidget()
    }

    /** Notes the conversation is holding right now: never swept, whatever their saved status. */
    private fun liveNoteIds(): Set<String> = setOfNotNull(session?.noteId, finishingNoteId)

    private fun isEcho(span: Span): Boolean {
        val from = mutedFrom
        if (from != null && span.end > from) return true
        return muted.any { span.start < it.last && span.end > it.first }
    }

    fun toggleListening() = if (_state.value.listening) stopListening() else startListening()

    /**
     * Answer to "Universal closed while [risky] — turn it off?". Either way
     * the feature is no longer held back.
     */
    fun answerCrashPrompt(risky: CrashGuard.Risky, turnOff: Boolean) {
        CrashGuard.resolved(risky)
        _state.update { it.copy(crashedDuring = it.crashedDuring - risky) }
        if (turnOff) when (risky) {
            CrashGuard.Risky.MULTI_CHANNEL -> changeSettings { it.copy(channels = 1) }
            CrashGuard.Risky.VOICE_ID -> changeSettings { it.copy(identifyVoices = false) }
            CrashGuard.Risky.OUTER_SCREEN -> changeSettings { it.copy(coverScreen = false) }
            CrashGuard.Risky.LOCAL_VOICE -> speech.setUseLocalVoices(false)
            CrashGuard.Risky.LOCAL_LLM -> Unit // no on-device LLM in this build
            CrashGuard.Risky.HEAVY_ASR -> setCapabilityTier(CapabilityTier.LITE)
            CrashGuard.Risky.NPU_ASR -> host.npuCrashResolved(keep = false)
        }
        if (risky == CrashGuard.Risky.NPU_ASR && !turnOff) host.npuCrashResolved(keep = true)
        if (!_state.value.visible) return
        if (risky == CrashGuard.Risky.VOICE_ID && settings.identifyVoices) ensureVoiceModel()
        startListening()
    }

    private fun heldBack(risky: CrashGuard.Risky) = risky in _state.value.crashedDuring


    private var multiChannelMarked = false

    fun startListening() {
        if (_state.value.listening || !_state.value.visible) return
        // Don't risk the same crash again before the user has decided.
        if (heldBack(CrashGuard.Risky.MULTI_CHANNEL) && settings.channels > 1) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showMessage("Microphone access is needed for conversation mode.")
            return
        }
        _state.update { it.copy(listening = true) }
        syncWidget()
        startBackgroundService()
        val previous = finishingJob
        scope.launch {
            // The recorder still holds the previous session's audio until it's done.
            previous?.join()
            if (_state.value.listening && session == null) begin()
        }
    }

    /** Whether [ConversationService] is keeping the microphone alive while the app is away. */
    private var backgroundService = false

    private fun startBackgroundService() {
        backgroundService = try {
            ConversationService.start(context)
            true
        } catch (e: Throwable) {
            // Android 12+ refuses to start a foreground service from the background;
            // listening then pauses when the app goes away, as it used to.
            false
        }
    }

    private fun stopBackgroundService() {
        backgroundService = false
        ConversationService.stop(context)
    }

    private fun begin() {
        val wanted = settings.channels
        val fileName = "${UUID.randomUUID()}.wav"
        val file = File(store.recordingsDir, fileName)
        val device = host.beginConversationInput()
        // Mark the risky step before it runs, so a native crash while the
        // recorder opens several channels is caught too — not only one while
        // recording. It's cleared below once we're sure we're on one channel.
        if (wanted > 1 && !multiChannelMarked) {
            multiChannelMarked = true
            CrashGuard.enter(CrashGuard.Risky.MULTI_CHANNEL)
        }
        try {
            try {
                recorder.start(file, device, sourceFor(wanted), wanted)
            } catch (e: Throwable) {
                if (wanted == 1) throw e
                showMessage("${e.message ?: "This microphone can't record $wanted channels."} Recording 1 channel.")
                recorder.start(file, device, sourceFor(1), 1)
            }
        } catch (e: Throwable) {
            if (multiChannelMarked) {
                multiChannelMarked = false
                CrashGuard.exit(CrashGuard.Risky.MULTI_CHANNEL)
            }
            host.endConversationInput()
            _state.update { it.copy(listening = false) }
            stopBackgroundService()
            showMessage(e.message ?: "Could not start the microphone.")
            return
        }
        val got = recorder.channelCount
        if (got == 1 && multiChannelMarked) {
            // The mic (or the 1-channel fallback) gave one channel after all.
            multiChannelMarked = false
            CrashGuard.exit(CrashGuard.Risky.MULTI_CHANNEL)
        }
        if (got < wanted && _state.value.message == null) {
            showMessage("The microphone gave $got channel${if (got == 1) "" else "s"} instead of $wanted.")
        }
        separationTotal = 0f
        separationCount = 0
        if (got == 1 && settings.identifyVoices) ensureVoiceModel()

        val note = Note(audioFileName = fileName, status = TranscriptionStatus.RECORDING)
        store.add(note)
        val s = Session(++sessionCount, note.id, List(got) { Lane(it) })
        sessionNotes[s.number] = note.id
        session = s
        muted.clear()
        mutedFrom = if (speech.state.value.playing) 0 else null
        _state.update { it.copy(recordingChannels = got, channelsIdentical = false, live = null, behindSeconds = 0, micRestarted = false) }
        // A new conversation starts the capsule fresh; the carried-over
        // translation stays — it's still the best for these languages.
        widgetText = null
        widgetTranslation = null
        loopJob = scope.launch {
            // A loop of its own, never the one below: that one waits on the
            // model, so a stalled call would freeze the very number meant to
            // reveal it — and by the time the call returned the audio would be
            // committed and the count back at 0. A child, so stopping cancels
            // it with the rest.
            launch {
                // It also watches the stream, since it waits on nothing: a stalled AudioRecord
                // keeps its state but delivers nothing, and only a new one brings the audio
                // back (see [MicWatchdog]). Rebuilding says so on screen — a microphone that
                // went quiet without a word is worse than one that admits it.
                var lastCount = recorder.sampleCount
                var lastAdvanceAt = SystemClock.elapsedRealtime()
                while (isActive) {
                    delay(BACKLOG_TICK_MS)
                    session?.let { publishBacklog(it) }
                    val count = recorder.sampleCount
                    val nowMs = SystemClock.elapsedRealtime()
                    if (count != lastCount) {
                        lastCount = count
                        lastAdvanceAt = nowMs
                        if (_state.value.micRestarted) _state.update { it.copy(micRestarted = false) }
                    } else if (MicWatchdog.shouldRestart(
                            nowMs = nowMs,
                            lastAdvanceMs = lastAdvanceAt,
                            listening = _state.value.listening && session === s,
                            running = recorder.isRunning,
                            paused = recorder.isPaused,
                        )
                    ) {
                        // Retried at most once per interval: the clock resets even when the
                        // restart itself can't bring the stream back.
                        lastAdvanceAt = nowMs
                        DebugLog.w("CONV", "no audio for ${MicWatchdog.NO_AUDIO_RESTART_MS / 1000} s — restarting capture")
                        _state.update { it.copy(micRestarted = true) }
                        // Releasing a stuck AudioRecord waits up to 2 s for its read to end:
                        // never on the main thread.
                        withContext(Dispatchers.IO) { recorder.restartCapture() }
                    }
                }
            }
            while (isActive) {
                delay(TICK_MS)
                try {
                    step(s, final = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // While the model is being switched, calls fail; that's not worth a message.
                    if (host.isEngineReady) showMessage("Transcription failed: ${e.message ?: e}")
                }
                if (isActive && session === s && shouldCut(s)) {
                    cut()
                    return@launch
                }
            }
        }
    }

    /**
     * Close talk for one channel; several channels need a source that keeps them apart.
     * The shared recorder's [AudioSources] speak the same language, so the choice stays
     * here with the rest of the app's policy.
     */
    private fun sourceFor(channels: Int) =
        if (channels == 1) AudioSources.NEAR_FIELD else AudioSources.SPEAKER

    fun stopListening() {
        if (!_state.value.listening) return
        _state.update { it.copy(listening = false, live = null, hearing = false, working = false, behindSeconds = 0, micBusy = false, micRestarted = false) }
        syncWidget()
        stopBackgroundService()
        liveTranslateJob?.cancel()
        val s = session
        if (s == null) {
            releaseHeld()
            return
        }
        session = null
        recorder.stop()
        if (multiChannelMarked) {
            multiChannelMarked = false
            CrashGuard.exit(CrashGuard.Risky.MULTI_CHANNEL) // stopped cleanly
        }
        host.endConversationInput()
        val job = loopJob
        loopJob = null
        finishingNoteId = s.noteId
        val finishing = scope.launch {
            job?.cancelAndJoin()
            try {
                if (host.isEngineReady) step(s, final = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showMessage("Transcription failed: ${e.message ?: e}")
            }
            releaseHeld()
            // Give translations of the last turns a moment to land in the note.
            withTimeoutOrNull(15_000) { translationJobs.values.toList().joinAll() }
            // ... and read the last ones aloud too, if that's on: stopping the
            // conversation shouldn't swallow the final lines.
            if (settings.autoSpeak) speakSettled(s, recorder.sampleCount, ignoreGap = true)
            save(s)
            // "Immediately" acts the moment the text exists, rather than at the
            // next sweep: the recording has done its job once the transcript is
            // saved. The note itself stays.
            withContext(Dispatchers.IO) { host.sweepAudioRetention() }
            s.lanes.forEach { it.detector?.release() }
        }
        finishingJob = finishing
        finishing.invokeOnCompletion { if (finishingNoteId == s.noteId) finishingNoteId = null }
    }

    /**
     * Whether this session has run long enough that its note should end here
     * (see [SessionCut]): a long pause, or audio filling memory.
     */
    private fun shouldCut(s: Session): Boolean {
        if (s !== session) return false
        val now = recorder.sampleCount
        val busy = s.inFlight != null || s.lanes.any { it.pending.isNotEmpty() || it.detector?.inSpeech == true }
        return SessionCut.shouldCut(
            quietSeconds = (now - s.lanes.minOf { it.quietAt }).toDouble() / SR,
            sessionSeconds = (System.currentTimeMillis() - s.startedAt) / 1000.0,
            bufferedSeconds = recorder.bufferedSamples.toDouble() / SR,
            busy = busy,
            // A room that never spoke is not a long break in a conversation.
            hasSpeech = s.lanes.any { it.finishedUpTo > 0 },
        )
    }

    /**
     * Ends this note and begins another. Recording without end in one note is
     * what runs a phone out of memory (the audio still waiting for the
     * recogniser is held there), and a long pause is where a cut costs nothing:
     * the note is closed, its audio and text are saved, and listening carries on.
     */
    private fun cut() {
        showMessage("Long pause — new note.")
        stopListening()
        startListening()
    }

    /**
     * Finds newly finished utterances on every channel and turns them into
     * turns, oldest first; then previews speech still in progress.
     */
    private suspend fun step(s: Session, final: Boolean) {
        recorder.captureError?.let { error ->
            if (_state.value.message != error) showMessage(error)
        }
        val now = recorder.sampleCount
        // Some phones accept a stereo recording and then deliver nothing.
        if (!final && now == 0 && !s.silenceReported && System.currentTimeMillis() - s.startedAt > 3000) {
            s.silenceReported = true
            showMessage(
                if (_state.value.recordingChannels > 1) "No sound is coming from the microphone in ${_state.value.recordingChannels} channels — switch to 1 channel in settings."
                else "No sound is coming from the microphone."
            )
        }
        for (lane in s.lanes) feed(lane, now, final)
        val hearing = !final && s.lanes.any { it.detector?.inSpeech == true }
        if (_state.value.hearing != hearing) _state.update { it.copy(hearing = hearing) }
        if (!host.isEngineReady) { // audio waits in memory (and on disk) until the model is ready
            releaseHeldIfDue(s, now, hearing)
            return
        }
        try {
            while (true) {
                val lane = s.lanes.filter { it.pending.isNotEmpty() }.minByOrNull { it.pending.first().start } ?: break
                val span = lane.pending.removeFirst()
                lane.finishedUpTo = maxOf(lane.finishedUpTo, span.end)
                if (!final) _state.update { it.copy(working = true) }
                // Out of the queue but not yet transcribed: it stays the oldest
                // waiting utterance for the backlog's sake until the call
                // returns, so a stalled model keeps the notice rising instead
                // of freezing it at zero.
                s.inFlight = span
                try {
                    finishUtterance(s, lane.channel, span, final)
                } finally {
                    s.inFlight = null
                }
            }
        } finally {
            if (_state.value.working) _state.update { it.copy(working = false) }
        }
        if (final) releaseHeld() else releaseHeldIfDue(s, recorder.sampleCount, hearing)
        if (!final && session === s) {
            if (!speech.state.value.playing) updateLive(s, now)
            if (settings.autoSpeak) speakSettled(s, now)
        }
        // Audio still needed: utterances waiting for the model, and speech in progress.
        // (A channel nobody speaks on needs nothing, so it doesn't hold memory.)
        val keep = s.lanes.minOf { lane ->
            lane.pending.firstOrNull()?.start
                // Speech in progress, but never more than the live preview reads: a noisy mic
                // can keep its detector "in speech" for good, which would hold all audio in memory.
                ?: if (lane.detector?.inSpeech == true) maxOf(lane.quietAt - SR, now - MAX_LIVE - SR) else lane.detectedUpTo
        }
        recorder.discardBefore(keep - PAD - SR)
    }

    /**
     * Keeps [UiState.behindSeconds] true: audio captured, speech found, no text
     * yet. Runs on its own loop, whether or not a model is loaded or busy, so a
     * slow recogniser is visible instead of looking like a quiet room. The
     * utterance a model call is stalled on counts as waiting until the call
     * returns, so the notice keeps rising through the stall (#109's rule).
     */
    private fun publishBacklog(s: Session) {
        val now = recorder.sampleCount
        val oldest = Backlog.oldestWaiting(s.inFlight?.start, s.lanes.map { it.pending.firstOrNull()?.start })
        val behind = Backlog.behindSeconds(now, oldest, SR)
        if (behind != _state.value.behindSeconds) _state.update { it.copy(behindSeconds = behind) }
    }

    private fun feed(lane: Lane, now: Int, final: Boolean) {
        val vad = lane.detector
        if (vad == null) {
            // No detector: fixed four-second pieces of the first channel.
            if (lane.channel == 0 && now > lane.detectedUpTo && (final || now - lane.detectedUpTo >= 4 * SR)) {
                lane.pending += Span(lane.detectedUpTo, now)
                lane.detectedUpTo = now
            }
            return
        }
        if (now > lane.detectedUpTo) {
            // The detector counts from the first sample it was given: the recording's start.
            lane.pending += vad.feed(recorder.channelSamples(lane.channel, lane.detectedUpTo, now))
            lane.detectedUpTo = now
            if (!vad.inSpeech) lane.quietAt = now
        }
        if (final) lane.pending += vad.flush().map { Span(it.start, minOf(it.end, now)) }
    }

    private val multiChannel get() = _state.value.recordingChannels > 1

    /** Levels per channel over [span], frame by frame. */
    private fun levels(span: Span) = (0 until _state.value.recordingChannels).map {
        ChannelAttribution.frameLevels(recorder.channelSamples(it, span.start, span.end))
    }

    /** Translates the held turn once its pause has outlasted the thinking window with nobody speaking. */
    private fun releaseHeldIfDue(s: Session, now: Int, hearing: Boolean) {
        val id = heldTurnId ?: return
        val turn = _state.value.turns.firstOrNull { it.id == id }
        if (turn == null || turn.session != s.number) return releaseHeld()
        if (hearing || s.lanes.any { it.pending.isNotEmpty() }) return
        if (now - turn.end >= settings.thinkingPause * SR) releaseHeld()
    }

    /** Stops holding the held turn open and translates it. */
    private fun releaseHeld() {
        val id = heldTurnId ?: return
        heldTurnId = null
        _state.update { st -> st.copy(hold = null, turns = st.turns.map { if (it.id == id) it.copy(held = false) else it }) }
        translate(id)
        // Held back while it sounded unfinished; now it's what was said, the other phone gets it.
        _state.value.turns.firstOrNull { it.id == id }?.let(::sendOwnTurn)
    }

    /**
     * Feeds a finished turn's transcription speed to the hardware detector:
     * RTF = elapsed / audio duration. If the running model can't keep up with
     * live speech (rolling RTF over the last few turns), drop to Lite mode.
     */
    private fun recordRtf(samples: FloatArray, elapsedMs: Long) {
        if (settings.capabilityTier != CapabilityTier.FULL) return
        val audioMs = samples.size * 1000.0 / SR
        if (audioMs <= 0.0) return
        val rtf = elapsedMs / audioMs
        val engine = host.state.value.activeEngine
        if (CapabilityDetector.recordRtf(engine, rtf)) {
            CapabilityDetector.set(context, CapabilityTier.LITE)
            changeSettings { it.copy(capabilityTier = CapabilityTier.LITE) }
            showMessage("${engine.shortName} can't keep up on this device — switched to Lite mode (SenseVoice).")
            ensureEngineFitsMode()
        }
    }

    private suspend fun finishUtterance(s: Session, channel: Int, span: Span, final: Boolean) {
        if (isEcho(span)) return
        if (multiChannel) {
            val levels = levels(span)
            ChannelAttribution.separationDb(levels)?.let(::trackSeparation)
            // The same speech, heard louder on another mic: that one keeps it.
            if (!ChannelAttribution.owns(levels, channel)) return
        }
        val audio = recorder.channelSamples(channel, maxOf(0, span.start - PAD), span.end + PAD)
        val started = SystemClock.elapsedRealtime()
        val transcript = host.transcribeForConversation(audio)
        recordRtf(audio, SystemClock.elapsedRealtime() - started)
        val text = transcript.text.trim()
        if (text.isEmpty()) return

        val pair = settings.pair
        val mode = settings.mode
        val previous = _state.value.turns.lastOrNull { it.session == s.number }
        val byChannel = multiChannel && !_state.value.channelsIdentical
        val channelSpeaker = SpeakerRef(SpeakerSource.CHANNEL, channel).takeIf { byChannel }
        // A channel's speaker usually keeps to one language; otherwise people take turns.
        val lastForChannel = channelSpeaker?.let { ref -> _state.value.turns.lastOrNull { it.speaker == ref }?.language }
        val fallback = lastForChannel
            ?: if (mode == ConversationMode.UNIVERSAL) previous?.language
            else previous?.let { ConversationLanguages.target(pair, it.language) }
        val candidates = translator.languageCandidates(text)
        val language = if (mode == ConversationMode.UNIVERSAL) {
            ConversationDetect.language(transcript.language, candidates, text, settings.theirLanguage)
        } else {
            ConversationLanguages.spoken(pair, transcript.language, candidates, text, fallback)
        }
        val speaker = channelSpeaker ?: voiceSpeaker(audio, language, pair)

        // A different writing system is certain, and it says the clip before this one may
        // have been cut on the wrong side of the switch: its last words were the beginning
        // of this phrase, heard as the old language. Join the two, cut at the quietest
        // moment near where the switch should be, and listen to each half in its language.
        // The cut does not have to be exact — a word on the wrong side still translates.
        var turnText = text
        var turnLanguage = language
        var turnStart = span.start
        var wasSplit = false
        if (mode == ConversationMode.UNIVERSAL && previous != null && previous.session == s.number &&
            previous.language != language && previous.id !in spokenTurns && !previous.held &&
            ConversationDetect.byScript(turnText) == language &&
            span.start - previous.end in 0..(SR * 5 / 2) &&
            previous.text.length <= 40
        ) {
            val unionStart = maxOf(0, previous.start - PAD)
            val unionAudio = recorder.channelSamples(channel, unionStart, span.end + PAD)
            val recut = SwitchRecut { samples, hint ->
                host.transcribeForConversation(samples, hint)?.let { SwitchRecut.Hearing(it.text, it.language) }
            }
            val split = runCatching {
                recut.split(
                    unionAudio,
                    join = previous.end - unionStart,
                    previousLanguage = previous.language,
                    newLanguage = language,
                    syllables = LanguageCut.syllables(turnText),
                    newDurationSeconds = (span.end - span.start) / SR.toFloat(),
                )
            }.getOrNull()
            if (split != null) {
                // Two turns, each half in its own language.
                val left = previous.copy(
                    language = split.leftLanguage,
                    text = split.leftText,
                    end = unionStart + split.cut,
                    romanization = translator.romanize(split.leftLanguage, split.leftText),
                    translation = null,
                    translationFailed = false,
                    untranslatable = false,
                    pending = true,
                    held = false,
                )
                if (heldTurnId == left.id) heldTurnId = null
                _state.update { st ->
                    st.copy(turns = st.turns.map { if (it.id == left.id) left else it }, live = null)
                }
                translate(left.id)
                turnText = split.rightText
                turnLanguage = split.rightLanguage
                turnStart = unionStart + split.cut
                wasSplit = true
            } else {
                // No usable gap: treat the whole stretch as one phrase in the new language.
                val union = runCatching { host.transcribeForConversation(unionAudio, language) }.getOrNull()
                val unionText = union?.text?.trim().orEmpty()
                if (unionText.isNotEmpty() && ConversationDetect.byScript(unionText) == language) {
                    // One phrase spoken across the switch: the old turn becomes it, whole.
                    val merged = previous.copy(
                        language = language,
                        text = unionText,
                        target = UniversalPipeline.TARGET,
                        translation = null,
                        translationFailed = false,
                        untranslatable = false,
                        romanization = translator.romanize(language, unionText),
                        pending = true,
                        held = false,
                        end = span.end,
                    )
                    if (heldTurnId == merged.id) heldTurnId = null
                    _state.update { st ->
                        st.copy(turns = st.turns.map { if (it.id == merged.id) merged else it }, live = null, hold = null)
                    }
                    translate(merged.id)
                    savePartial(s)
                    return
                }
            }
        }

        val window = settings.thinkingPause
        // A turn held open for a thinking pause can be picked up again for as long as it's held.
        val maxGap = if (previous?.held == true) maxOf(window.toDouble(), Turns.MAX_GAP_SECONDS) else Turns.MAX_GAP_SECONDS
        val joinedTurn = if (
            !wasSplit &&
            Turns.continues(previous, s.number, speaker, language, turnStart, SR, maxGap) && previous === _state.value.turns.lastOrNull() &&
            previous?.id !in spokenTurns // already read aloud: what follows is read as its own turn
        ) {
            val joined = Turns.join(previous!!.text, turnText)
            previous.copy(text = joined, end = span.end, romanization = translator.romanize(turnLanguage, joined), pending = true)
        } else {
            Turn(
                id = nextTurnId++, session = s.number, speaker = speaker, language = turnLanguage, text = turnText,
                target = when (mode) {
                    ConversationMode.UNIVERSAL -> UniversalPipeline.TARGET
                    // On two phones your own words are already in your language: the
                    // other phone translates them into its wearer's, from the same text.
                    ConversationMode.BUMP -> settings.myLanguage
                    else -> ConversationLanguages.target(pair, turnLanguage)
                },
                // Until the real translation lands, the preview's is better than nothing.
                translation = _state.value.live?.takeIf { it.language == turnLanguage }?.translation,
                pending = true,
                romanization = translator.romanize(turnLanguage, turnText), start = turnStart, end = span.end,
            )
        }
        // Sounds unfinished: hold it open rather than translate a fragment.
        val hold = !final && window > 0 && Turns.looksUnfinished(joinedTurn.text) && joinedTurn.text.length < Turns.MAX_TURN_CHARS
        val turn = joinedTurn.copy(held = hold)
        if (heldTurnId != null && heldTurnId != turn.id) releaseHeld()
        heldTurnId = turn.id.takeIf { hold }
        val totalMs = window * 1000L
        val leftMs = (totalMs - (recorder.sampleCount - span.end) * 1000L / SR).coerceIn(0, totalMs)
        _state.update { st ->
            val turns = if (st.turns.lastOrNull()?.id == turn.id) st.turns.dropLast(1) + turn else st.turns + turn
            st.copy(turns = turns, live = null, hold = if (hold) Hold(turn.id, SystemClock.uptimeMillis() + leftMs, totalMs) else null)
        }
        liveTranslateJob?.cancel()
        if (hold) translationJobs.remove(turn.id)?.cancel() else translate(turn.id)
        // Bump: a settled turn is what the other phone gets to translate. A held one
        // goes when its thinking pause ends (releaseHeld), so a fragment never travels.
        if (!hold) sendOwnTurn(turn)
        // Keep the transcript on disk in case the app dies.
        savePartial(s)
    }

    /** Most recent voice per language, for utterances too short to fingerprint. */
    private val lastVoiceFor = mutableMapOf<String, SpeakerRef>()
    private val voices = SpeakerClustering()
    private var embedder: SpeakerEmbedder? = null
    private var embedderJob: Job? = null
    private val embedMutex = Mutex()

    /** Who spoke [audio] when there's one channel (or the channels are identical). */
    private suspend fun voiceSpeaker(audio: FloatArray, language: String, pair: Pair<String, String>): SpeakerRef {
        // Universal has no pair: English is the reader's side, everything else theirs.
        val byLanguage = SpeakerRef(
            SpeakerSource.LANGUAGE,
            if (settings.mode == ConversationMode.UNIVERSAL) {
                if (LanguageTags.isEnglish(language)) 0 else 1
            } else {
                if (language == pair.first) 0 else 1
            },
        )
        val model = embedder
        if (!settings.identifyVoices || model == null) return byLanguage
        val embedding = runCatching {
            embedMutex.withLock { withContext(Dispatchers.Default) { CrashGuard.during(CrashGuard.Risky.VOICE_ID) { model.embed(audio) } } }
        }.getOrNull()
        if (embedding == null) return lastVoiceFor[language] ?: byLanguage
        return SpeakerRef(SpeakerSource.VOICE, voices.assign(embedding, language)).also { lastVoiceFor[language] = it }
    }

    /**
     * Reads out translations of turns that are finished: translated, and no
     * longer able to continue (the speaker has been quiet long enough).
     * [ignoreGap] skips the quiet wait — used once the session has ended,
     * when no more words can come.
     */
    private fun speakSettled(s: Session, now: Int, ignoreGap: Boolean = false) {
        // On two phones nobody hears this phone but its wearer, and their own words
        // read back to them are noise: only the other phone's turns are spoken, as
        // they arrive. The read-aloud switch belongs to the single-phone modes.
        if (settings.mode == ConversationMode.BUMP) return
        for (turn in _state.value.turns) {
            // The other phone's turns are already read out when they arrive, in this
            // phone's language: reading them again here would say each one twice.
            if (turn.speaker?.source == SpeakerSource.PEER) continue
            if (turn.session != s.number || turn.id in spokenTurns) continue
            val translation = turn.translation ?: continue
            // Held open for a thinking pause, or its translation is being redone: not finished yet.
            if (turn.held || turn.pending) continue
            if (turn.id in translationJobs || (!ignoreGap && now - turn.end < Turns.MAX_GAP_SECONDS * SR)) continue
            spokenTurns += turn.id
            val done = speech.enqueue(speechId(turn.id, turn.target), translation, turn.target)
            // A line that couldn't be spoken unmarks its turn so a later tick tries
            // again — a voice that was still downloading, a synthesis that hiccuped.
            // A phone that can never speak it is asked only a few times, not every tick.
            val attempt = (speakAttempts[turn.id] ?: 0) + 1
            speakAttempts[turn.id] = attempt
            if (attempt <= MAX_SPEAK_ATTEMPTS) {
                scope.launch { done.invokeOnCompletion { cause -> if (cause != null) spokenTurns -= turn.id } }
            }
        }
    }

    private fun trackSeparation(db: Float) {
        separationTotal += db
        separationCount++
        if (separationCount >= 3) {
            val identical = separationTotal / separationCount < IDENTICAL_DB
            if (identical != _state.value.channelsIdentical) {
                _state.update { it.copy(channelsIdentical = identical) }
                if (identical && settings.identifyVoices) ensureVoiceModel()
            }
        }
    }

    /** Previews what's being said right now on the channel that is speaking (the loudest, if several). */
    private suspend fun updateLive(s: Session, now: Int) {
        val levels = recorder.channelLevels
        val lane = s.lanes.filter { it.detector?.inSpeech == true }.maxByOrNull { levels.getOrElse(it.channel) { 0f } }
        if (lane == null) {
            if (_state.value.live != null) _state.update { it.copy(live = null) }
            return
        }
        // The detector confirms speech ~0.25 s after it starts; back up a second.
        val from = maxOf(lane.quietAt - SR, lane.finishedUpTo, now - MAX_LIVE, 0)
        if (now - from < SR / 2) return
        val result = host.transcribeForConversation(recorder.channelSamples(lane.channel, from, now), live = true)
        val text = result.text.trim()
        if (session !== s || !_state.value.listening) return
        if (text.isEmpty()) return
        val pair = settings.pair
        val mode = settings.mode
        val speaker = SpeakerRef(SpeakerSource.CHANNEL, lane.channel).takeIf { multiChannel && !_state.value.channelsIdentical }
        val candidates = translator.languageCandidates(text)
        val language = if (mode == ConversationMode.UNIVERSAL) {
            ConversationDetect.language(result.language, candidates, text, settings.theirLanguage)
        } else {
            ConversationLanguages.spoken(
                pair, result.language, candidates, text,
                fallback = speaker?.let { ref -> _state.value.turns.lastOrNull { it.speaker == ref }?.language },
            )
        }
        val alreadyEnglish = mode == ConversationMode.UNIVERSAL && !UniversalPipeline.needsTranslation(language)
        val old = _state.value.live
        val live = Turn(
            id = -1, session = s.number, speaker = speaker, language = language, text = text,
            target = if (mode == ConversationMode.UNIVERSAL) UniversalPipeline.TARGET else ConversationLanguages.target(pair, language),
            // Keep showing the previous translation until the new one arrives —
            // the last live turn's, else the latest completed one for this language.
            translation = if (alreadyEnglish) null
                else old?.translation?.takeIf { old.language == language }
                    ?: lastTranslation?.takeIf { lastTranslationLanguage == language },
            untranslatable = !alreadyEnglish && !translator.canTranslate(language),
            romanization = translator.romanize(language, text), start = from, end = now,
        )
        _state.update { it.copy(live = live) }
        if (!alreadyEnglish && old?.text != text) {
            liveTranslateJob?.cancel()
            liveTranslateJob = scope.launch {
                delay(200) // let quick changes settle
                if (mode == ConversationMode.UNIVERSAL) {
                    val translated = runCatching { translator.translate(text, live.language) }.getOrNull() ?: return@launch
                    // Record the carryover before the text-change guard: even if
                    // newer speech arrived, this is still the best for the language.
                    lastTranslation = translated.english
                    lastTranslationLanguage = live.language
                    _state.update { st ->
                        val current = st.live
                        if (current?.text == text) {
                            st.copy(live = current.copy(translation = translated.english, romanization = translated.romanization ?: current.romanization))
                        } else st
                    }
                } else {
                    val translated = runCatching { translator.translate(text, live.language, live.target) }.getOrNull() ?: return@launch
                    lastTranslation = translated
                    lastTranslationLanguage = live.language
                    _state.update { st ->
                        val current = st.live
                        if (current?.text == text) st.copy(live = current.copy(translation = translated)) else st
                    }
                }
            }
        }
    }

    /** Translates turn [id] (again, if its text grew): into English in Universal, else the other language. */
    private fun translate(id: Long, asLanguage: String? = null) {
        translationJobs.remove(id)?.cancel()
        val turn = _state.value.turns.firstOrNull { it.id == id } ?: return
        // On two phones only the other phone's turns are translated here: your own are
        // already in the language you speak, and the other phone translates them itself.
        if (settings.mode == ConversationMode.BUMP && turn.speaker?.source != SpeakerSource.PEER) {
            _state.update { st ->
                st.copy(turns = st.turns.map { t ->
                    if (t.id == id && t.text == turn.text) t.copy(pending = false, translation = null, translationFailed = false) else t
                })
            }
            return
        }
        val source = turn.text
        val universal = settings.mode == ConversationMode.UNIVERSAL
        // Universal never translates English, and has nothing for languages with no pack:
        // those keep their transcript and romanisation, without a failure. A language the
        // reader chose by hand skips that check: they told us what it is.
        if (universal && asLanguage == null) {
            val english = UniversalPipeline.needsTranslation(turn.language)
            val available = translator.canTranslate(turn.language)
            if (!english || !available) {
                _state.update { st ->
                    st.copy(turns = st.turns.map { t ->
                        if (t.id == id && t.text == source) {
                            t.copy(
                                translation = null,
                                pending = false,
                                translationFailed = false,
                                untranslatable = english && !available,
                                romanization = t.romanization ?: translator.romanize(t.language, t.text),
                            )
                        } else t
                    })
                }
                return
            }
        }
        val job = scope.launch {
            val outcome: Result<TurnTranslation> = try {
                if (universal) {
                    val r = if (asLanguage != null) translator.translateAs(source, asLanguage)
                            else translator.translate(source, turn.language)
                    Result.success(TurnTranslation(r.english, r.language, r.romanization))
                } else {
                    Result.success(TurnTranslation(translator.translate(source, turn.language, turn.target), turn.target, null))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
            _state.update { st ->
                st.copy(turns = st.turns.map { t ->
                    if (t.id != id || t.text != source) t
                    else outcome.fold(
                        onSuccess = { result ->
                            if (universal) {
                                // The speech model's tag may have been wrong; the translator's detection is firmer.
                                t.copy(
                                    language = result.language ?: t.language,
                                    translation = result.text,
                                    romanization = result.romanization ?: t.romanization,
                                    translationFailed = false,
                                    pending = false,
                                )
                            } else {
                                t.copy(translation = result.text, translationFailed = false, pending = false, translationRomanization = result.text?.let { translator.romanize(t.target, it) })
                            }
                        },
                        onFailure = { t.copy(translationFailed = true, pending = false) },
                    )
                })
            }
            val tr = outcome.getOrNull()
            if (tr != null && tr.text != null) {
                // Record the carryover: even if newer speech arrived, this is
                // still the best translation for the language.
                lastTranslation = tr.text
                lastTranslationLanguage = if (universal) tr.language ?: turn.language else turn.language
                // Land the finished translation on the capsule when this turn is
                // still the latest and nothing is live.
                val latest = _state.value.turns.lastOrNull()
                if (_state.value.live == null && latest != null && latest.id == id && latest.text == source) {
                    widgetText = latest.text
                    widgetTranslation = tr.text
                }
            }
            outcome.exceptionOrNull()?.let { showMessage("Translation failed: ${it.message ?: it}") }
        }
        translationJobs[id] = job
        job.invokeOnCompletion { if (translationJobs[id] === job) translationJobs.remove(id) }
    }

    /** One translation result, whichever mode asked for it. */
    private data class TurnTranslation(val text: String?, val language: String?, val romanization: String?)

    private fun transcriptOf(sessionNumber: Int) =
        Turns.transcript(
            _state.value.turns.filter { it.session == sessionNumber },
            { turn -> speakerLabel(turn, settings.mode, settings.myLanguage) },
        )

    /**
     * Keeps the transcript so far on disk in case the app dies, off the main
     * thread. Only while the note is still recording: a save queued before the
     * session ended must not bring back text the final save cleared.
     */
    private fun savePartial(s: Session) {
        val text = transcriptOf(s.number)
        store.updateInBackground(s.noteId) {
            if (it.status == TranscriptionStatus.RECORDING) it.copy(partialText = text) else it
        }
    }

    /** Saves the session as a note: the speaker-labelled transcript with translations, plus its audio. */
    private fun save(s: Session) {
        val turns = _state.value.turns.filter { it.session == s.number }
        val duration = recorder.sampleCount.toDouble() / SR
        recorder.writeError?.let { showMessage("Part of this recording couldn't be saved: $it") }
        if (turns.isEmpty()) {
            if (!host.isEngineReady && duration >= NoteStore.MIN_SECONDS) {
                // The model never got ready: keep the audio, it's transcribed like any note.
                store.update(s.noteId) { it.copy(status = TranscriptionStatus.PENDING, durationSeconds = duration) }
            } else {
                store.delete(s.noteId)
            }
            return
        }
        val language = turns.groupingBy { it.language }.eachCount().maxByOrNull { it.value }?.key
        store.update(s.noteId) { note ->
            val done = note.withTranscription(
                transcriptOf(s.number), RevisionSource.TRANSCRIPTION,
                "Conversation · " + host.state.value.activeEngine.shortName, language,
            ).copy(status = TranscriptionStatus.DONE, durationSeconds = duration, partialText = null, lastError = null)
            // The translations are already in the transcript.
            val revision = done.revisions.lastOrNull()
            if (revision != null) done.copy(translation = NoteTranslation(revision.id, TranslationStatus.NOT_NEEDED)) else done
        }
    }

    // endregion

    // region Models

    /** Downloads the translation packs this mode needs in the background. */
    private var prepareJob: Job? = null

    /** Whether the phone has any network that could reach the internet right now. */
    private fun online(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    private fun prepareTranslation() {
        prepareJob?.cancel()
        val mode = settings.mode
        val (a, b) = settings.pair
        val their = settings.theirLanguage
        prepareJob = scope.launch {
            _state.update { it.copy(translation = Readiness.Preparing()) }
            try {
                // AUTO with no network doesn't wait on Google's CDN: Chinese ↔ English
                // keeps working through the bundled Bergamot, other pairs stay quiet until
                // a connection shows up — the first turn that needs a pack tries again.
                val offline = settings.translationEngine == TranslationEngine.AUTO && !online()
                if (mode == ConversationMode.BUMP) {
                    // No pair to fetch: each arriving turn names its own language, and the
                    // pack for (that language → mine) is fetched by the turn that needs it.
                } else if (offline) {
                    // Nothing to fetch right now; see above.
                } else if (mode == ConversationMode.UNIVERSAL) {
                    // Only their side's language is known; other sources download on first use.
                    translator.prepareEnglish(their)
                } else if (a != b) {
                    // In bump mode both phones may have declared the same language: there's
                    // no pair to download, and ML Kit refuses a language translated to itself.
                    translator.prepare(a, b)
                }
                _state.update { it.copy(translation = Readiness.Ready) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(translation = Readiness.Failed(e.message ?: "Couldn't get the translation packs.")) }
            }
        }
    }

    fun retryModels() {
        prepareTranslation()
        if (settings.identifyVoices) ensureVoiceModel()
    }

    private fun ensureVoiceModel() {
        if (embedder != null || embedderJob?.isActive == true) return
        if (heldBack(CrashGuard.Risky.VOICE_ID)) return
        embedderJob = scope.launch {
            val downloading = !SpeakerEmbedder.isInstalled(context)
            var progress: Double? = if (downloading) 0.0 else null
            var source = InstallSource.NETWORK
            _state.update { it.copy(voiceModel = Readiness.Preparing(progress, source)) }
            try {
                var lastPercent = -1
                embedder = SpeakerEmbedder.load(
                    context,
                    // A model restored from the folder reports no progress: the
                    // source callback re-words the line by itself.
                    onSource = { s ->
                        source = s
                        val p = progress
                        _state.update { it.copy(voiceModel = Readiness.Preparing(p, source)) }
                    },
                    onDamaged = { withContext(Dispatchers.Main) { replaceVoiceModel() } },
                ) { p ->
                    progress = p
                    val percent = (p * 100).toInt()
                    if (percent != lastPercent) {
                        lastPercent = percent
                        val s = source
                        scope.launch { _state.update { it.copy(voiceModel = Readiness.Preparing(p, s)) } }
                    }
                }
                _state.update { it.copy(voiceModel = Readiness.Ready, voiceModelDamaged = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(voiceModel = Readiness.Failed(e.message ?: "Couldn't load the voice model.")) }
            }
        }
    }

    /** The model in use turned out damaged: turns go by language until a fresh one is here. */
    private fun replaceVoiceModel() {
        // Not released here: a turn may be using it. It frees itself when collected.
        embedder = null
        _state.update { it.copy(voiceModel = Readiness.Off, voiceModelDamaged = true) }
        if (settings.identifyVoices) ensureVoiceModel()
    }

    // endregion

    // region Bump routing

    /**
     * Turns already sent to the other phone, by their text: a turn that grew
     * after it was sent (the speaker carried on) is sent again once, and the
     * other phone folds it into the line it already has.
     */
    private val sentToPeer = mutableMapOf<Long, String>()

    /** When the last turn from the other phone arrived, for folding a continued one in. */
    private var lastPeerTurnAt = 0L

    /** Pairs whose translation packs this session has already asked for. */
    private val preparedPairs = mutableSetOf<String>()

    /**
     * Hands one settled turn of ours to the other phone. Only what was finally
     * said, in the language it was said in: the other phone translates it into
     * its wearer's language itself.
     */
    private fun sendOwnTurn(turn: Turn) {
        if (settings.mode != ConversationMode.BUMP) return
        if (!_state.value.bump.paired) return
        if (sentToPeer[turn.id] == turn.text) return
        sentToPeer[turn.id] = turn.text
        bump.sendTurn(turn.text, turn.language)
    }

    /**
     * The other phone finished an utterance. It's shown at once, labelled with
     * the language it was spoken in, translated into this wearer's language,
     * and read out into their own earphones — the same voice path every other
     * line takes, so Bluetooth routing and audio focus stay the phone's
     * business, not this app's.
     */
    private fun onPeerTurn(message: BumpProtocol.Message.Turn) {
        if (settings.mode != ConversationMode.BUMP) return
        val text = message.text.trim()
        if (text.isEmpty()) return
        val mine = settings.myLanguage
        // The turn says what language it was spoken in; only a phone that forgot to
        // say is guessed at, from the writing system, then from the declared pair.
        val spoken = message.language?.let { LanguageTags.fromModel(it) }?.takeIf { it.isNotBlank() }
            ?: ConversationDetect.byScript(text)
            ?: mine
        val now = System.currentTimeMillis()
        val last = _state.value.turns.lastOrNull()
        DebugLog.i("BUMP", "peer turn ${spoken}: ${text.take(80)}")
        val continues = BumpTurns.continues(last, lastPeerTurnAt, text, spoken, now)
        lastPeerTurnAt = now
        val at = recorder.sampleCount
        val id = if (continues) last!!.id else nextTurnId++
        val arriving = Turn(
            id = id,
            // Part of the conversation being recorded, when one is: same session, same note.
            session = session?.number ?: DEMO_SESSION,
            speaker = SpeakerRef(SpeakerSource.PEER, 1),
            language = spoken,
            text = text,
            target = mine,
            // The line it replaces keeps its translation until the new one lands.
            translation = if (continues) last?.translation else null,
            pending = BumpTurns.wantsTranslation(spoken, mine),
            romanization = translator.romanize(spoken, text),
            start = at,
            end = at,
        )
        _state.update { st -> st.copy(turns = st.turns.filterNot { it.id == id } + arriving) }
        val recording = session
        if (recording != null) {
            scope.launch { store.update(recording.noteId) { it.copy(partialText = transcriptOf(recording.number)) } }
        }
        scope.launch {
            var translated: String? = null
            var failed = false
            if (arriving.pending) {
                try {
                    ensurePacks(mine, spoken)
                    translated = translator.translate(text, spoken, mine)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    failed = true
                    showMessage("Translation failed: ${e.message ?: e}")
                }
            }
            _state.update { st ->
                st.copy(turns = st.turns.map { t ->
                    if (t.id != id || t.text != text) t
                    else t.copy(
                        translation = translated,
                        translationRomanization = translated?.let { translator.romanize(mine, it) },
                        pending = false,
                        translationFailed = failed,
                    )
                })
            }
            // In the wearer's language, in the wearer's ears. Nothing when the other
            // phone already spoke it.
            speech.enqueue(speechId(id, mine), translated ?: text, mine)
        }
    }

    /** Gets the packs for this pair the first time a turn needs them (they may not be downloaded yet). */
    private suspend fun ensurePacks(a: String, b: String) {
        if (a == b) return
        val key = listOf(a, b).sorted().joinToString("|")
        if (!preparedPairs.add(key)) return
        try {
            translator.prepare(a, b)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Either side may simply have no pack; the translation itself will say so.
            preparedPairs.remove(key)
        }
    }

    // endregion
}
