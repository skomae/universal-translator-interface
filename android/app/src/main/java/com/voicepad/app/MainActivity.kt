package com.voicepad.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.voicepad.app.conversation.ConversationController
import com.voicepad.app.conversation.ConversationLayout
import com.voicepad.app.conversation.ConversationMode
import com.voicepad.app.transcription.EngineChoice
import com.voicepad.app.ui.ConversationScreen
import com.voicepad.app.ui.CrashGuardDialog
import com.voicepad.app.ui.CrashReportDialog
import com.voicepad.app.ui.OnboardingScreen
import com.voicepad.app.ui.VoicePadTheme
import com.voicepad.app.ui.isDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * First run: setup, then the conversation. After that, opening Universal puts
 * the phone straight into listening, translating each utterance both ways.
 */
class MainActivity : ComponentActivity() {
    private val app get() = application as VoicePadApplication
    private val host get() = app.host

    private companion object {
        /** Debug-only extra: `adb shell am start ... --ez demo true` shows sample turns. */
        const val EXTRA_DEMO = "demo"
        /** Debug-only extra: `--ez setup true` shows first-run setup again, for photographs. */
        const val EXTRA_SETUP = "setup"
        /** Debug-only extra: `--es audiodir langtest` transcribes every WAV there, for testing. */
        const val EXTRA_AUDIO_DIR = "audiodir"
        /** Debug-only extra: `--es engine WHISPER_TURBO` forces the speech model, for testing. */
        const val EXTRA_ENGINE = "engine"
        /** Debug-only extra: `--es switchtest <dir>` replays WAV pairs through the re-cut. */
        const val EXTRA_SWITCH_DIR = "switchtest"
        /** Debug-only extra: `--es ttsbench true` measures the speech output, for testing. */
        const val EXTRA_TTS_BENCH = "ttsbench"
        /** Debug-only extra: `--es layout transcript` starts in the transcript layout. */
        const val EXTRA_LAYOUT = "layout"
        /** Debug-only extra: `--es bumpserver ws://host:port/ws` pairs through a test relay. */
        const val EXTRA_BUMP_SERVER = "bumpserver"
        /** Debug-only extra: `--ez bump true` starts a two-phone session at launch (no tapping). */
        const val EXTRA_BUMP = "bump"
        /** Debug-only extra: `--es bumpfire 30` knocks the accelerometer from the outside. */
        const val EXTRA_BUMP_FIRE = "bumpfire"
        /** Debug-only extra: `--ez bumpstop true` presses Stop (bye) without touching the screen. */
        const val EXTRA_BUMP_STOP = "bumpstop"
        /** This fork translates into English: the reader's side is fixed. */
        const val MY_LANGUAGE = "en"
    }
    private val conversation get() = app.conversation
    private var askedForPermission = false
    /** Debug builds only: show setup even though it's finished. Cleared when setup is done again. */
    private var forcedSetup by mutableStateOf(false)
    /** Start was tapped and the microphone permission asked for: what to do once it's answered. */
    private var pendingStart: (() -> Unit)? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val pending = pendingStart
        pendingStart = null
        when {
            // Setup carries on either way: without the mic the conversation screen says so.
            pending != null -> pending()
            hasPermission(Manifest.permission.RECORD_AUDIO) -> openConversation()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Debug builds only: `--ez demo true` shows sample turns for photographs.
        if (BuildConfig.DEBUG && intent?.getBooleanExtra(EXTRA_DEMO, false) == true) conversation.injectDemo()
        // ... and `--ez setup true` shows first-run setup, without resetting it.
        forcedSetup = BuildConfig.DEBUG && intent?.getBooleanExtra(EXTRA_SETUP, false) == true
        // ... and `--es engine WHISPER_TURBO` forces a model, for testing known audio.
        if (BuildConfig.DEBUG) {
            intent?.getStringExtra(EXTRA_ENGINE)?.let { name ->
                EngineChoice.entries.firstOrNull { it.name == name }?.let(host::setEngineChoice)
            }
        }
        // ... and `--es audiodir langtest` runs the engine over known recordings.
        if (BuildConfig.DEBUG && intent?.hasExtra(EXTRA_AUDIO_DIR) == true) {
            val name = intent?.getStringExtra(EXTRA_AUDIO_DIR).orEmpty()
            getExternalFilesDir(null)?.let { root -> conversation.runAudioTests(java.io.File(root, name)) }
        }
        // ... and `--es bumpserver ws://10.0.2.2:8080/ws` pairs through a local test relay.
        if (BuildConfig.DEBUG) conversation.setBumpServer(intent?.getStringExtra(EXTRA_BUMP_SERVER))
        // ... and `--es layout transcript` shows the other conversation layout, for photographs.
        if (BuildConfig.DEBUG) {
            intent?.getStringExtra(EXTRA_LAYOUT)?.let { name ->
                ConversationLayout.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?.let(conversation::setLayout)
            }
        }
        // ... and `--es switchtest swtests` replays pairs of clips through the re-cut.
        if (BuildConfig.DEBUG && intent?.hasExtra(EXTRA_SWITCH_DIR) == true) {
            val name = intent?.getStringExtra(EXTRA_SWITCH_DIR).orEmpty()
            getExternalFilesDir(null)?.let { root -> conversation.runSwitchTests(java.io.File(root, name)) }
        }
        // ... and `--es ttsbench true` benchmarks the speech output. Waits for the
        // engine first so its load doesn't steal CPU from the voice measurements.
        if (BuildConfig.DEBUG && intent?.getStringExtra(EXTRA_TTS_BENCH) == "true") {
            lifecycleScope.launch {
                var waited = 0
                while (!host.isEngineReady && waited < 90_000) {
                    delay(1000)
                    waited += 1000
                }
                DebugLog.i("TTSBENCH", "engine ready=${host.isEngineReady} after ${waited} ms of waiting")
                app.speech.runBench()
            }
        }
        setContent {
            val state by host.state.collectAsStateWithLifecycle()
            // Status/navigation bar icons follow the app's theme, not the phone's:
            // light icons on dark themes, dark icons on light ones.
            val systemDark = isSystemInDarkTheme()
            val dark = state.themeMode.isDark(systemDark)
            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            VoicePadTheme(state.themeMode) {
                if (!state.onboarded || forcedSetup) {
                    OnboardingScreen(state.installedEngines, onStart = ::startTranslating)
                } else {
                    val conversationState by conversation.state.collectAsStateWithLifecycle()
                    val crashedDuring = conversationState.crashedDuring.firstOrNull()
                    if (crashedDuring != null) {
                        CrashGuardDialog(crashedDuring, onAnswer = { off ->
                            conversation.answerCrashPrompt(crashedDuring, off)
                        })
                    } else {
                        CrashReportDialog()
                    }
                    ConversationScreen(conversation, host, app.glasses)
                }
            }
        }
        // ... and `--ez bump true` joins the bump pool at launch, for testing with the
        // screen shut (nothing can be tapped on a closed clamshell).
        if (BuildConfig.DEBUG && intent?.getBooleanExtra(EXTRA_BUMP, false) == true) {
            openConversation()
            conversation.startBump()
        }
        // ... and `--es bumpfire 30` knocks the accelerometer from the outside, through the
        // same detector a real jolt takes, so one phone can test both sides of a pairing.
        bumpFire(intent)
        // ... and `--ez bumpstop true` presses Stop, so the far end sees a bye.
        if (BuildConfig.DEBUG && intent?.getBooleanExtra(EXTRA_BUMP_STOP, false) == true) conversation.stopBump()
        // A foldable reports a hinge (a folding feature) only while unfolded.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@MainActivity).windowLayoutInfo(this@MainActivity).collect { info ->
                    val hinge = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                    // Standing half open with the hinge across the screen: like a laptop / tabletop posture.
                    val tabletop = hinge?.takeIf {
                        it.state == FoldingFeature.State.HALF_OPENED && it.orientation == FoldingFeature.Orientation.HORIZONTAL
                    }
                    conversation.onFoldStateChanged(
                        unfolded = hinge != null,
                        fold = tabletop?.let { ConversationController.FoldLine(it.bounds.top, it.bounds.bottom) },
                    )
                }
            }
        }
        cover = CoverScreen(this, conversation, host).also { it.start() }
        dualScreen = DualScreen(this, conversation, host).also { it.start() }
    }

    private var cover: CoverScreen? = null
    private var dualScreen: DualScreen? = null

    /**
     * The activity is singleTask, so `am start … --es bumpfire 30` while the app is
     * open arrives here and fires straight into the running wait pool — which is how
     * a live pairing test controls the exact moment of the bump.
     */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        bumpFire(intent)
        if (BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_BUMP_STOP, false)) conversation.stopBump()
    }

    /** Debug only: fire the jolt [intent] carries, if it carries one. */
    private fun bumpFire(intent: android.content.Intent?): Boolean {
        if (!BuildConfig.DEBUG) return false
        val raw = intent?.getStringExtra(EXTRA_BUMP_FIRE) ?: return false
        val strength = raw.trim().toFloatOrNull() ?: return false
        conversation.fireSyntheticBump(strength)
        return true
    }

    override fun onDestroy() {
        cover?.stop()
        cover = null
        dualScreen?.stop()
        dualScreen = null
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        conversation.onAppStarted()
    }

    override fun onStop() {
        super.onStop()
        // Folding or unfolding recreates the activity; that's not leaving the app.
        if (!isChangingConfigurations) conversation.onAppStopped()
    }

    override fun onResume() {
        super.onResume()
        // Start tapped: the permission answer's callback carries on from there.
        if (pendingStart != null) return
        // First run: no model load and no listening until Start is tapped.
        if (!host.state.value.onboarded || forcedSetup) return
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) {
            host.appBecameActive()
            openConversation()
        } else if (!askedForPermission) {
            // Ask once per launch; the permission dialog itself pauses and
            // resumes the activity.
            askedForPermission = true
            permissionLauncher.launch(wantedPermissions())
        }
    }

    /**
     * Start translating: remember the pair and the model, then go straight into
     * the conversation, listening. The model loads (or downloads) behind it.
     */
    private fun startTranslating(theirLanguage: String, engine: EngineChoice, mode: ConversationMode, layout: ConversationLayout) {
        val begin = { beginConversation(theirLanguage, engine, mode, layout) }
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) {
            begin()
        } else {
            // Ask now, and carry on with setup either way: without the mic the
            // conversation screen explains what's needed.
            pendingStart = begin
            askedForPermission = true
            permissionLauncher.launch(wantedPermissions())
        }
    }

    private fun beginConversation(theirLanguage: String, engine: EngineChoice, mode: ConversationMode, layout: ConversationLayout) {
        host.completeOnboarding(MY_LANGUAGE, theirLanguage, engine, mode)
        // The controller reads the pair from prefs; this puts its live settings in step.
        conversation.setLanguages(MY_LANGUAGE, theirLanguage)
        // Persists the mode and clears anything shown under the old rule.
        conversation.setMode(mode)
        // The layout picked during onboarding; settings can change it any time.
        conversation.setLayout(layout)
        forcedSetup = false
        conversation.open()
    }

    private fun wantedPermissions() = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    /**
     * Straight into conversation mode, listening. [ConversationController.open]
     * ignores the call while it's already open, so this also brings the
     * conversation back after the notification's Leave action.
     */
    private fun openConversation() {
        if (!conversation.state.value.visible) conversation.open()
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
}
